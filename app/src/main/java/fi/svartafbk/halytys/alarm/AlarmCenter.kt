package fi.svartafbk.halytys.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import androidx.core.content.ContextCompat
import fi.svartafbk.halytys.data.Alarm
import fi.svartafbk.halytys.data.DiagLog
import fi.svartafbk.halytys.data.Prefs
import fi.svartafbk.halytys.data.Repo
import fi.svartafbk.halytys.data.Resp
import fi.svartafbk.halytys.data.guestBrigadeFor
import fi.svartafbk.halytys.data.isRelevant
import fi.svartafbk.halytys.data.parseAlarm
import fi.svartafbk.halytys.data.sameNumber
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

const val LOCK_MS = 20L * 60 * 1000
const val AUTO_NO_MS = 4L * 60 * 1000
const val SHOW_MS = 24L * 60 * 60 * 1000

/** Hälytyksen käsittely puhelimessa: vastaanotto, vastaukset, ohitus, 4 min sääntö. */
object AlarmCenter {
    private val _version = MutableStateFlow(0)
    /** Kasvaa aina kun paikallinen hälytystila muuttuu, jotta näkymät päivittyvät. */
    val version: StateFlow<Int> = _version

    fun changed() { _version.value = _version.value + 1 }

    fun onSms(ctx: Context, sender: String, body: String) {
        val prefs = Prefs(ctx)
        val s = prefs.settings
        val isTest = s.testNumbers.any { sameNumber(it, sender) }
        val isAlarm = s.alarmNumbers.any { sameNumber(it, sender) }
        if (!isTest && !isAlarm) return
        val src = if (isTest) "testinumerosta" else "hälytysnumerosta"
        val alarm = parseAlarm(body, System.currentTimeMillis(), fromTest = isTest)
        if (alarm == null) { DiagLog.log(ctx, "Viesti $src: ei hälytysmuotoa, ohitettu"); return }
        val guestName = guestBrigadeFor(alarm, s)
        if (guestName != null) { onGuest(ctx, alarm.copy(guest = guestName), src); return }
        if (!isRelevant(alarm, s)) { DiagLog.log(ctx, "Viesti $src: ei omaa yksikköä, ohitettu"); return }
        // Täsmälleen sama viesti toiseen kertaan (esim. kahdesta numerosta) ohitetaan.
        // Saman tehtävän päivitys (sama HÄKE-aika, esim. kiireellisyys nousee) hälyttää uudelleen.
        val cur = prefs.currentAlarm
        if (cur != null && normalize(cur.raw) == normalize(alarm.raw)) {
            DiagLog.log(ctx, "Viesti $src: sama viesti uudelleen, ohitettu"); return
        }
        val delay = (System.currentTimeMillis() - alarm.startMillis) / 1000
        DiagLog.log(ctx, "Viesti $src hyväksytty: hälytys ${alarm.id}" +
            (if (cur?.id == alarm.id) " (saman tehtävän päivitys)" else "") + ", HÄKE-ajasta ${delay} s")
        newAlarm(ctx, alarm)
    }

    /** Päällikön testihälytys palvelimen kautta. {AIKA} = lähetyshetki HÄKE-muodossa. */
    fun onTestBroadcast(ctx: Context, template: String, sentAt: Long) {
        val prefs = Prefs(ctx)
        if (!prefs.approved) return
        val tpl = template.ifBlank { prefs.settings.testMessage }
        val hake = java.time.Instant.ofEpochMilli(sentAt).atZone(java.time.ZoneId.of("Europe/Helsinki"))
            .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss_dd.MM.yyyy"))
        val alarm = parseAlarm(tpl.replace("{AIKA}", hake), System.currentTimeMillis(), fromTest = true)
        if (alarm == null) { DiagLog.log(ctx, "Testihälytys: viestipohja ei kelpaa"); return }
        if (prefs.currentAlarm?.raw == alarm.raw) return
        DiagLog.log(ctx, "Testihälytys päälliköltä vastaanotettu, viive ${(System.currentTimeMillis() - sentAt) / 1000} s")
        newAlarm(ctx, alarm)
    }

    /**
     * Vieraan palokunnan hälytys: näytetään vain tässä puhelimessa, palvelimelle ei lähde mitään.
     * Ei korvaa meidän omaa käynnissä olevaa hälytystä.
     */
    private fun onGuest(ctx: Context, alarm: Alarm, src: String) {
        val prefs = Prefs(ctx)
        if (!prefs.showGuest) { DiagLog.log(ctx, "Viesti $src: vieras palokunta ${alarm.guest}, näyttö pois päältä"); return }
        val cur = prefs.currentAlarm
        if (cur != null && normalize(cur.raw) == normalize(alarm.raw)) return
        if (cur != null && !cur.isGuest && !isLocked(cur) && System.currentTimeMillis() - cur.receivedAt < SHOW_MS) {
            DiagLog.log(ctx, "Viesti $src: vieras palokunta ${alarm.guest}, oma hälytys käynnissä, ohitettu"); return
        }
        DiagLog.log(ctx, "Viesti $src: vieras palokunta ${alarm.guest} hälyttää")
        if (cur != null && !cur.isGuest) prefs.previousOwnAlarm = cur
        prefs.currentAlarm = alarm
        if (prefs.isAdmin) prefs.addHistory(alarm)
        cancelAutoNo(ctx)
        changed()
        val late = System.currentTimeMillis() - alarm.startMillis >= LOCK_MS
        ContextCompat.startForegroundService(ctx, Intent(ctx, AlarmService::class.java).putExtra(AlarmService.EXTRA_SILENT, late))
    }

    /** Vieraan hälytyksen kuittaus: ääni pois, ei mitään palvelimelle. */
    fun acknowledgeGuest(ctx: Context) {
        AlarmService.stop(ctx)
        changed()
    }

    private fun normalize(t: String) = t.replace(Regex("\\s+"), " ").trim()

    fun newAlarm(ctx: Context, alarm: Alarm) {
        val prefs = Prefs(ctx)
        prefs.previousOwnAlarm = null
        prefs.currentAlarm = alarm
        if (prefs.isAdmin) prefs.addHistory(alarm)
        changed()

        val now = System.currentTimeMillis()
        val elapsed = now - alarm.startMillis
        val late = elapsed >= LOCK_MS
        if (!late) {
            val at = if (elapsed < AUTO_NO_MS) alarm.startMillis + AUTO_NO_MS else now + 2 * 60 * 1000
            scheduleAutoNo(ctx, at)
        }
        val i = Intent(ctx, AlarmService::class.java).putExtra(AlarmService.EXTRA_SILENT, late)
        ContextCompat.startForegroundService(ctx, i)
    }

    fun current(ctx: Context): Alarm? {
        val prefs = Prefs(ctx)
        var a = prefs.currentAlarm ?: return null
        // Vieraan palokunnan hälytys poistuu 20 min kuluttua; näkymä palaa edelliseen omaan hälytykseen.
        if (a.isGuest && isLocked(a)) {
            val prev = prefs.previousOwnAlarm?.takeIf { System.currentTimeMillis() - it.receivedAt <= SHOW_MS }
            prefs.previousOwnAlarm = null
            prefs.currentAlarm = prev
            a = prev ?: return null
        }
        // 24 h jälkeen hälytyksen tiedot poistetaan puhelimesta kokonaan (tietosuojaliitteen mukaisesti).
        if (System.currentTimeMillis() - a.receivedAt > SHOW_MS) { prefs.currentAlarm = null; return null }
        return a
    }

    /** Pakottaa näkymän päivityksen (esim. vieraan hälytyksen poistuminen). */
    fun refresh() = changed()

    fun isLocked(a: Alarm) = System.currentTimeMillis() - a.startMillis >= LOCK_MS

    fun respond(ctx: Context, r: Resp) {
        val prefs = Prefs(ctx)
        val a = prefs.currentAlarm ?: return
        if (a.isGuest) { acknowledgeGuest(ctx); return }
        if (r != Resp.AUTO_NO && isLocked(a)) return
        prefs.setMyResponse(a.id, r)
        DiagLog.log(ctx, "Vastaus: ${r.key}" + if (prefs.memberId.isEmpty()) " (EI JÄSENTÄ, ei lähetetty)" else "")
        Repo.sendResponse(ctx, a.id, prefs.memberId, r)
        cancelAutoNo(ctx)
        AlarmService.stop(ctx)
        changed()
    }

    /** Tietoinen ohitus: näkyy muille viivana, ja hälytyksen tiedot poistuvat tästä puhelimesta. */
    fun dismiss(ctx: Context) {
        val prefs = Prefs(ctx)
        val a = prefs.currentAlarm ?: return
        respond(ctx, Resp.DISMISSED)
        prefs.markDismissed(a.id)
        prefs.currentAlarm = null
        changed()
    }

    private fun autoNoIntent(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 4, Intent(ctx, AutoNoReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun scheduleAutoNo(ctx: Context, at: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        try {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, autoNoIntent(ctx))
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, autoNoIntent(ctx))
        }
    }

    private fun cancelAutoNo(ctx: Context) {
        ctx.getSystemService(AlarmManager::class.java).cancel(autoNoIntent(ctx))
    }
}

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val sender = msgs.firstOrNull()?.originatingAddress ?: return
        val body = msgs.joinToString("") { it.messageBody ?: "" }
        AlarmCenter.onSms(ctx, sender, body)
    }
}

/** 4 minuutin sääntö: jos puhelimessa ei ole reagoitu, merkitään automaattisesti ei-tulevaksi (tähti). */
class AutoNoReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val prefs = Prefs(ctx)
        val a = prefs.currentAlarm ?: return
        if (prefs.myResponse(a.id) != null) return
        DiagLog.log(ctx, "4 min: ei reagointia, merkitään automaattisesti")
        AlarmCenter.respond(ctx, Resp.AUTO_NO)
    }
}
