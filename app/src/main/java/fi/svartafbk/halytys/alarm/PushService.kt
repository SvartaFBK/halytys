package fi.svartafbk.halytys.alarm

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** Vastaanottaa päällikön testihälytyksen palvelimen kautta. Oikeat hälytykset tulevat aina tekstiviestinä. */
class PushService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val d = message.data
        if (d["type"] == "test") {
            val sentAt = d["sentAt"]?.toLongOrNull() ?: System.currentTimeMillis()
            AlarmCenter.onTestBroadcast(this, d["text"] ?: "", sentAt)
        } else if (d["type"] == "approval") {
            showApproval(d["name"] ?: "")
        }
    }

    override fun onNewToken(token: String) {}

    /** Tavallinen ilmoitus ylläpitäjälle: uusi puhelin odottaa hyväksyntää. */
    private fun showApproval(name: String) {
        val nm = getSystemService(android.app.NotificationManager::class.java) ?: return
        if (android.os.Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel("yllapito") == null) {
            nm.createNotificationChannel(
                android.app.NotificationChannel("yllapito", "Hyväksyntäpyynnöt", android.app.NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val open = android.app.PendingIntent.getActivity(
            this, 7, android.content.Intent(this, fi.svartafbk.halytys.ui.MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = androidx.core.app.NotificationCompat.Builder(this, "yllapito")
            .setSmallIcon(fi.svartafbk.halytys.R.drawable.ic_notif)
            .setContentTitle(if (name.isNotEmpty()) "$name pyytää hyväksyntää" else "Uusi puhelin pyytää hyväksyntää")
            .setContentText("Avaa Ylläpito → Laitteet")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try { nm.notify(1000 + (name.hashCode() and 0xfff), n) } catch (_: SecurityException) {}
    }
}
