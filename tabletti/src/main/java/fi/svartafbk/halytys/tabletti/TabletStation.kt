package fi.svartafbk.halytys.tabletti

import android.content.Context
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions

/** Aseman sijainti tabletissa: oletuksena osoitteesta, tarkemmin "Tallenna nykyinen sijainti". */
object TabletStation {
    const val ADDRESS = "Koivukummuntie 1, 10360 Mustio"
    private fun p(ctx: Context) = ctx.applicationContext.getSharedPreferences("tabletti", Context.MODE_PRIVATE)

    fun get(ctx: Context): Pair<Double, Double>? {
        val s = p(ctx)
        if (!s.contains("stLat")) return null
        return s.getFloat("stLat", 0f).toDouble() to s.getFloat("stLon", 0f).toDouble()
    }

    /** "osoite" tai "paikka". */
    fun source(ctx: Context): String = p(ctx).getString("stSrc", "") ?: ""

    fun save(ctx: Context, lat: Double, lon: Double, src: String) {
        p(ctx).edit().putFloat("stLat", lat.toFloat()).putFloat("stLon", lon.toFloat()).putString("stSrc", src).apply()
    }

    suspend fun ensure(ctx: Context) {
        if (get(ctx) != null) return
        geocode(ctx, ADDRESS)?.let { save(ctx, it.latitude, it.longitude, "osoite") }
    }
}

/** Merkintä "(auto)" statukselle: vain tieto siitä, että GPS merkitsi sen. Ei hälytyksen sisältöä. */
object AutoFlags {
    private val db get() = FirebaseFirestore.getInstance()

    fun mark(alarmId: String, key: String, auto: Boolean) {
        db.collection("alarms").document(alarmId)
            .set(mapOf("au_$key" to (if (auto) true else FieldValue.delete())), SetOptions.merge())
    }

    fun listen(alarmId: String, onChange: (Set<String>) -> Unit): ListenerRegistration =
        db.collection("alarms").document(alarmId).addSnapshotListener { snap, _ ->
            onChange(snap?.data?.filter { it.key.startsWith("au_") && it.value == true }?.keys?.map { it.removePrefix("au_") }?.toSet() ?: emptySet())
        }
}
