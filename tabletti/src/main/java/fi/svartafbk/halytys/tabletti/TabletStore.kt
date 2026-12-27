package fi.svartafbk.halytys.tabletti

import android.content.Context
import android.content.Intent
import android.provider.Telephony
import fi.svartafbk.halytys.data.Alarm
import fi.svartafbk.halytys.data.Prefs
import fi.svartafbk.halytys.data.alarmFromJson
import fi.svartafbk.halytys.data.alarmToJson
import fi.svartafbk.halytys.data.isRelevant
import fi.svartafbk.halytys.data.parseAlarm
import fi.svartafbk.halytys.data.sameNumber
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Tabletin nykyinen hälytys. Sisältö pysyy vain tabletissa, palvelimelle menee vain tunniste ja kellonajat. */
object TabletStore {
    private const val KEY = "tablettiHalytys"
    private const val SHOW_MS = 24L * 60 * 60 * 1000
    val version = MutableStateFlow(0)

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("tabletti", Context.MODE_PRIVATE)

    fun current(ctx: Context): Alarm? {
        val js = prefs(ctx).getString(KEY, null) ?: return null
        val a = try { alarmFromJson(JSONObject(js)) } catch (_: Exception) { return null }
        if (System.currentTimeMillis() - a.receivedAt > SHOW_MS) { clear(ctx); return null }
        return a
    }

    fun set(ctx: Context, a: Alarm) {
        prefs(ctx).edit().putString(KEY, alarmToJson(a).toString()).apply()
        version.value++
    }

    fun clear(ctx: Context) {
        prefs(ctx).edit().remove(KEY).apply()
        version.value++
    }

    /** Uusi tehtävä ilman tekstiviestiä (myrskyllä päätelaitteeseen tuleva 46X). */
    fun newManual(ctx: Context) {
        val now = System.currentTimeMillis()
        val hake = Instant.ofEpochMilli(now).atZone(ZoneId.of("Europe/Helsinki"))
            .format(DateTimeFormatter.ofPattern("HH:mm:ss_dd.MM.yyyy"))
        val own = Prefs(ctx).settings.ownUnits.firstOrNull() ?: "RLU771"
        parseAlarm("46X Vahingontorjunta; ; $hake; $own", now)?.let { set(ctx, it) }
    }
}

fun isManual(a: Alarm) = a.codeField.startsWith("46X")

/** Lukee hälytysviestit. Tabletti ei koskaan soita ääntä eikä näytä ilmoituksia. */
class TabletSmsReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val sender = msgs.firstOrNull()?.originatingAddress ?: return
        val body = msgs.joinToString("") { it.messageBody ?: "" }
        val s = Prefs(ctx).settings
        val alarm = s.alarmNumbers.any { sameNumber(it, sender) }
        val test = s.testNumbers.any { sameNumber(it, sender) }
        if (!alarm && !test) return
        val a = parseAlarm(body, System.currentTimeMillis(), fromTest = test && !alarm) ?: return
        if (!isRelevant(a, s)) return // vain omat hälytykset, ei vieraita palokuntia
        val cur = TabletStore.current(ctx)
        if (cur != null && cur.raw.trim() == a.raw.trim()) return
        TabletStore.set(ctx, a)
        // Tabletti on yleensä auki koko ajan; jos ei, avataan se (sallittu, kun lupa on annettu).
        if (android.provider.Settings.canDrawOverlays(ctx)) {
            try {
                ctx.startActivity(Intent(ctx, TabletActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            } catch (_: Exception) {}
        }
    }
}
