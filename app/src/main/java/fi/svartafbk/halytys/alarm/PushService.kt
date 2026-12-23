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
        }
    }

    override fun onNewToken(token: String) {}
}
