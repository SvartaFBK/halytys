package fi.svartafbk.halytys.tabletti

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import fi.svartafbk.halytys.data.Prefs
import fi.svartafbk.halytys.data.parseAlarm
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Päällikön "testihälytys kaikille" myös tablettiin. Ei ääntä, ei ilmoitusta. */
class TabletPushService : FirebaseMessagingService() {
    override fun onMessageReceived(msg: RemoteMessage) {
        val d = msg.data
        if (d["type"] != "test") return
        val prefs = Prefs(this)
        if (!prefs.approved) return
        val sentAt = d["sentAt"]?.toLongOrNull() ?: System.currentTimeMillis()
        val tpl = (d["text"] ?: "").ifBlank { prefs.settings.testMessage }
        val hake = Instant.ofEpochMilli(sentAt).atZone(ZoneId.of("Europe/Helsinki"))
            .format(DateTimeFormatter.ofPattern("HH:mm:ss_dd.MM.yyyy"))
        val a = parseAlarm(tpl.replace("{AIKA}", hake), System.currentTimeMillis(), fromTest = true) ?: return
        val cur = TabletStore.current(this)
        if (cur != null && cur.raw == a.raw) return
        TabletStore.set(this, a)
    }

    override fun onNewToken(token: String) {}
}
