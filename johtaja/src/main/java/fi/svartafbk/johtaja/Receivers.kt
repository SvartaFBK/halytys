package fi.svartafbk.johtaja

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.provider.Telephony
import fi.svartafbk.halytys.data.sameNumber

const val CHANNEL = "johtaja"

/** Ottaa vastaan hälytysviestit hälytys- ja testinumeroista. Muut viestit jätetään huomiotta. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val sender = msgs.firstOrNull()?.originatingAddress ?: return
        val body = msgs.joinToString("") { it.messageBody ?: "" }
        val s = Store(ctx)
        val isAlarm = s.alarmNumbers.any { sameNumber(it, sender) }
        val isTest = s.testNumbers.any { sameNumber(it, sender) }
        if (!isAlarm && !isTest) return
        // Myös pelkkää tekstiä sisältävä viesti näytetään (lisätieto edelliseen hälytykseen).
        if (body.isBlank()) return
        if (!s.add(Msg(body, System.currentTimeMillis(), isTest && !isAlarm))) return
        bringToFront(ctx)
    }
}

/** Ajastettu paluu näyttöön, jos jokin muu sovellus on jäänyt auki. */
class ReturnReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        // Puhelun aikana ei hypätä puhelunäkymän päälle; yritetään uudelleen myöhemmin.
        val am = ctx.getSystemService(android.media.AudioManager::class.java)
        if (am != null && (am.mode == android.media.AudioManager.MODE_IN_CALL || am.mode == android.media.AudioManager.MODE_IN_COMMUNICATION)) {
            scheduleReturn(ctx); return
        }
        bringToFront(ctx, "Johtajan näyttö", "Palaa näyttöön")
    }
}

private fun returnIntent(ctx: Context) = PendingIntent.getBroadcast(
    ctx, 2, Intent(ctx, ReturnReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

fun scheduleReturn(ctx: Context) {
    val min = Store(ctx).autoReturnMin
    if (min <= 0) return
    val am = ctx.getSystemService(android.app.AlarmManager::class.java) ?: return
    am.setAndAllowWhileIdle(
        android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP,
        android.os.SystemClock.elapsedRealtime() + min * 60_000L, returnIntent(ctx),
    )
}

fun cancelReturn(ctx: Context) {
    ctx.getSystemService(android.app.AlarmManager::class.java)?.cancel(returnIntent(ctx))
}

/** Tuo näytön eteen. Varalla koko näytön ilmoitus, jos Android ei salli suoraa avausta. */
fun bringToFront(ctx: Context, title: String = "Uusi hälytys", text: String = "Avaa johtajan näyttö") {
    val open = Intent(ctx, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
    if (Settings.canDrawOverlays(ctx)) {
        try { ctx.startActivity(open) } catch (_: Exception) {}
    }
    val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
    if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Johtajan näyttö", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null); enableVibration(false)
        })
    }
    val pi = PendingIntent.getActivity(ctx, 1, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    val n = androidx.core.app.NotificationCompat.Builder(ctx, CHANNEL)
        .setSmallIcon(R.drawable.ic_notif)
        .setContentTitle(title)
        .setContentText(text)
        .setPriority(androidx.core.app.NotificationCompat.PRIORITY_MAX)
        .setCategory(androidx.core.app.NotificationCompat.CATEGORY_ALARM)
        .setSilent(true)
        .setFullScreenIntent(pi, true)
        .setContentIntent(pi)
        .setAutoCancel(true)
        .build()
    try { nm.notify(1, n) } catch (_: SecurityException) {}
}
