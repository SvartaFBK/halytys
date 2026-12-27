package fi.svartafbk.halytys.data

import android.content.Context
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import java.util.Date

data class DeviceInfo(
    val uid: String,
    val requestedName: String,
    val memberId: String,
    val approved: Boolean,
    val admin: Boolean,
    val versionName: String = "",
    val versionCode: Int = 0,
)

/**
 * Palvelimelle (Firebase) menevät vain: vastaukset, hälytyksen tunniste (HÄKE-aika),
 * jäsenlista ja asetukset. Hälytyksen sisältö ei koskaan lähde puhelimesta.
 */
object Repo {
    private val db get() = FirebaseFirestore.getInstance()
    private val auth get() = FirebaseAuth.getInstance()
    private const val DAY = 24L * 60 * 60 * 1000

    val uid: String? get() = auth.currentUser?.uid

    suspend fun signIn(): String {
        auth.currentUser?.let { return it.uid }
        return auth.signInAnonymously().await().user!!.uid
    }

    suspend fun register(requestedName: String) {
        val id = signIn()
        db.collection("devices").document(id).set(
            mapOf(
                "requestedName" to requestedName.trim().uppercase(),
                "memberId" to "",
                "approved" to false,
                "admin" to false,
                "requestedAt" to FieldValue.serverTimestamp(),
            )
        ).await()
    }

    /** Kertoo palvelimelle, mikä sovellusversio tässä puhelimessa on, jotta päällikkö näkee päivitykset. */
    fun reportVersion() {
        val id = uid ?: return
        db.collection("devices").document(id).update(
            mapOf(
                "versionName" to fi.svartafbk.halytys.BuildConfig.VERSION_NAME,
                "versionCode" to fi.svartafbk.halytys.BuildConfig.VERSION_CODE,
                "lastSeen" to FieldValue.serverTimestamp(),
            )
        )
    }

    fun listenOwnDevice(context: Context, onChange: (DeviceInfo?) -> Unit): ListenerRegistration? {
        val id = uid ?: return null
        val prefs = Prefs(context)
        return db.collection("devices").document(id).addSnapshotListener { snap, _ ->
            if (snap == null) return@addSnapshotListener
            if (!snap.exists()) { onChange(null); return@addSnapshotListener }
            val d = DeviceInfo(
                id, snap.getString("requestedName") ?: "", snap.getString("memberId") ?: "",
                snap.getBoolean("approved") == true, snap.getBoolean("admin") == true,
            )
            prefs.approved = d.approved
            prefs.isAdmin = d.admin
            prefs.memberId = d.memberId
            onChange(d)
        }
    }

    fun listenSettings(context: Context, onChange: (Settings) -> Unit): ListenerRegistration {
        val prefs = Prefs(context)
        return db.collection("config").document("settings").addSnapshotListener { snap, _ ->
            val data = snap?.data ?: return@addSnapshotListener
            val s = settingsFromJson(org.json.JSONObject(data))
            prefs.settings = s
            onChange(s)
        }
    }

    fun listenMembers(onChange: (List<Member>) -> Unit): ListenerRegistration =
        db.collection("members").addSnapshotListener { snap, _ ->
            if (snap == null) return@addSnapshotListener
            onChange(sortMembers(snap.documents.map { d ->
                Member(
                    id = d.id, name = d.getString("name") ?: d.id,
                    sa = d.getBoolean("sa") == true, pi = d.getBoolean("pi") == true,
                    ry = d.getBoolean("ry") == true, ku = d.getBoolean("ku") == true,
                    noApp = d.getBoolean("noApp") == true,
                )
            }))
        }

    /** Lähettää oman vastauksen. Ilman verkkoa Firestore jonottaa sen ja lähettää myöhemmin. */
    fun sendResponse(ctx: Context, alarmId: String, memberId: String, r: Resp) {
        if (memberId.isEmpty()) return
        val expire = Timestamp(Date(System.currentTimeMillis() + DAY))
        val alarmRef = db.collection("alarms").document(alarmId)
        alarmRef.set(mapOf("expireAt" to expire), SetOptions.merge())
        val app = ctx.applicationContext
        alarmRef.collection("responses").document(memberId).set(
            mapOf("status" to r.key, "at" to FieldValue.serverTimestamp(), "expireAt" to expire)
        ).addOnSuccessListener { DiagLog.log(app, "Vastaus ${r.key} perillä palvelimella") }
            .addOnFailureListener { e -> DiagLog.log(app, "Vastaus ${r.key} EPÄONNISTUI: ${e.javaClass.simpleName}") }
    }

    /** Kuuntelee vastauksia. pendingOwn = oma vastaus ei ole vielä mennyt palvelimelle. */
    fun listenResponses(
        alarmId: String, memberId: String,
        onChange: (Map<String, Resp>, Boolean) -> Unit,
    ): ListenerRegistration =
        db.collection("alarms").document(alarmId).collection("responses")
            .addSnapshotListener(MetadataChanges.INCLUDE) { snap, _ ->
                if (snap == null) return@addSnapshotListener
                val map = snap.documents.mapNotNull { d -> Resp.from(d.getString("status"))?.let { d.id to it } }.toMap()
                val pending = snap.documents.any { it.id == memberId && it.metadata.hasPendingWrites() }
                onChange(map, pending)
            }

    /**
     * Auton tila hälytykseen (vain kellonajat, ei hälytyksen sisältöä): tabletin statukset
     * ja tabletilla korjatut lähtijät. Kentät: st_matkalla, st_kohteessa, st_vapaa, st_asemalla (ms), fix {jäsen: tila}.
     */
    data class Truck(val status: Map<String, Long> = emptyMap(), val fix: Map<String, Resp> = emptyMap()) {
        val departedAt: Long? get() = status["matkalla"]
        val ended: Boolean get() = status.containsKey("vapaa") || status.containsKey("asemalla")
    }

    fun listenTruck(alarmId: String, onChange: (Truck) -> Unit): ListenerRegistration =
        db.collection("alarms").document(alarmId).addSnapshotListener { snap, _ ->
            val d = snap?.data ?: run { onChange(Truck()); return@addSnapshotListener }
            val st = d.filterKeys { it.startsWith("st_") }.mapNotNull { (k, v) -> (v as? Number)?.let { k.removePrefix("st_") to it.toLong() } }.toMap()
            @Suppress("UNCHECKED_CAST")
            val fix = (d["fix"] as? Map<String, Any?>)?.mapNotNull { (k, v) -> Resp.from(v as? String)?.let { k to it } }?.toMap() ?: emptyMap()
            onChange(Truck(st, fix))
        }

    fun setStatus(alarmId: String, key: String, at: Long?) {
        val expire = Timestamp(Date(System.currentTimeMillis() + DAY))
        db.collection("alarms").document(alarmId).set(
            mapOf("st_$key" to (at ?: FieldValue.delete()), "expireAt" to expire), SetOptions.merge()
        )
    }

    fun clearStatuses(alarmId: String) {
        db.collection("alarms").document(alarmId).set(
            listOf("matkalla", "kohteessa", "vapaa", "asemalla").associate { "st_$it" to FieldValue.delete() },
            SetOptions.merge(),
        )
    }

    fun setFix(alarmId: String, memberId: String, r: Resp?) {
        val expire = Timestamp(Date(System.currentTimeMillis() + DAY))
        db.collection("alarms").document(alarmId).set(
            mapOf("fix" to mapOf(memberId to (r?.key ?: FieldValue.delete())), "expireAt" to expire), SetOptions.merge()
        )
    }

    /** Liittää puhelimen palokunnan testihälytyksiin. */
    fun subscribeTestAlarms() {
        com.google.firebase.messaging.FirebaseMessaging.getInstance().subscribeToTopic("halytys")
    }

    /** Ylläpitäjä saa ilmoituksen uusista hyväksyntäpyynnöistä; muut eivät. */
    fun subscribeAdmin(isAdmin: Boolean) {
        val fm = com.google.firebase.messaging.FirebaseMessaging.getInstance()
        if (isAdmin) fm.subscribeToTopic("yllapito") else fm.unsubscribeFromTopic("yllapito")
    }

    // ---------------- Ylläpito (vain päällikkö) ----------------

    /** Testihälytys kaikille: palvelintoiminto välittää sen jokaiseen hyväksyttyyn puhelimeen. */
    suspend fun sendTestAlarm(text: String, by: String) {
        db.collection("testAlarms").add(
            mapOf("text" to text, "by" to by, "created" to FieldValue.serverTimestamp())
        ).await()
    }

    fun listenDevices(onChange: (List<DeviceInfo>) -> Unit): ListenerRegistration =
        db.collection("devices").addSnapshotListener { snap, _ ->
            if (snap == null) return@addSnapshotListener
            onChange(snap.documents.map { d ->
                DeviceInfo(
                    d.id, d.getString("requestedName") ?: "", d.getString("memberId") ?: "",
                    d.getBoolean("approved") == true, d.getBoolean("admin") == true,
                    d.getString("versionName") ?: "", (d.getLong("versionCode") ?: 0L).toInt(),
                )
            }.sortedWith(compareBy({ it.approved }, { it.requestedName })))
        }

    suspend fun approveDevice(uid: String, memberId: String, admin: Boolean) {
        db.collection("devices").document(uid)
            .update(mapOf("approved" to true, "memberId" to memberId, "admin" to admin)).await()
    }

    suspend fun removeDevice(uid: String) {
        db.collection("devices").document(uid).delete().await()
    }

    suspend fun saveMembers(members: List<Member>) {
        val col = db.collection("members")
        val existing = col.get().await().documents.map { it.id }.toSet()
        val batch = db.batch()
        val ids = members.map { it.id }.toSet()
        existing.filter { it !in ids }.forEach { batch.delete(col.document(it)) }
        members.forEach { m ->
            batch.set(
                col.document(m.id), mapOf(
                    "name" to m.name, "sa" to m.sa, "pi" to m.pi, "ry" to m.ry,
                    "ku" to m.ku, "noApp" to m.noApp,
                )
            )
        }
        batch.commit().await()
    }

    suspend fun saveSettings(s: Settings) {
        val o = settingsToJson(s)
        val map = mutableMapOf<String, Any>()
        o.keys().forEach { k ->
            val v = o.get(k)
            map[k] = if (v is org.json.JSONArray) (0 until v.length()).map { v.getString(it) } else v
        }
        db.collection("config").document("settings").set(map).await()
    }
}
