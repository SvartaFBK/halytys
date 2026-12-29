package fi.svartafbk.halytys.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings as SysSettings
import androidx.core.app.NotificationCompat
import fi.svartafbk.halytys.R
import fi.svartafbk.halytys.data.DiagLog
import fi.svartafbk.halytys.data.Prefs
import fi.svartafbk.halytys.data.SoundMode
import fi.svartafbk.halytys.ui.AlarmActivity

/**
 * Soittaa hälytysäänen kerran (enintään 1 min), avaa hälytysruudun myös lukitulla näytöllä.
 * Äänenvoimakkuus on puhelimen omasta voimakkuudesta riippumaton.
 */
class AlarmService : Service() {
    companion object {
        const val EXTRA_SILENT = "silent"
        const val CHANNEL = "halytys"
        /** Hiljainen kanava: ei ponnahda ruudun päälle, kun hälytysruutu avautuu suoraan. */
        const val CHANNEL_QUIET = "halytys_tausta"
        private const val NOTIF_ID = 112

        /** Onko hälytyspalvelu käynnissä (ilmoitus näkyvissä). */
        @Volatile var running = false

        /**
         * Kun hälytysruutu on jo näkyvissä, ilmoitus vaihdetaan hiljaiselle kanavalle,
         * jotta "HÄLYTYS – Avaa ja vastaa" -palkki ei jää ruudun päälle.
         */
        fun quiet(ctx: Context) {
            if (!running) return
            ensureChannel(ctx)
            val open = Intent(ctx, AlarmActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val pi = PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = NotificationCompat.Builder(ctx, CHANNEL_QUIET)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("HÄLYTYS")
                .setContentText("Hälytys käynnissä")
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setContentIntent(pi)
                .setOngoing(true)
                .setSilent(true)
                .build()
            try { ctx.getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n) } catch (_: Exception) {}
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, AlarmService::class.java))
        }

        fun ensureChannel(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL) == null) {
                val ch = NotificationChannel(CHANNEL, "Hälytykset", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Hälytysruutu ja hälytyksen tila"
                    setSound(null, null) // ääni soitetaan sovelluksesta, ei ilmoituksesta
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setBypassDnd(true)
                }
                nm.createNotificationChannel(ch)
            }
            if (nm.getNotificationChannel(CHANNEL_QUIET) == null) {
                val q = NotificationChannel(CHANNEL_QUIET, "Hälytys käynnissä", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Näkyy ilmoitusalueella, kun hälytysruutu on jo auki"
                    setSound(null, null)
                    enableVibration(false)
                }
                nm.createNotificationChannel(q)
            }
        }
    }

    private var player: MediaPlayer? = null
    private var tone: ToneGenerator? = null
    private var savedVolume = -1
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel(this)
        val silentLate = intent?.getBooleanExtra(EXTRA_SILENT, false) == true

        val open = Intent(this, AlarmActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // Jos ruutu voidaan avata suoraan, ilmoitus on hiljainen eikä peitä hälytysruutua.
        // Muuten käytetään koko näytön ilmoitusta, joka avaa ruudun.
        val direct = SysSettings.canDrawOverlays(this)
        DiagLog.log(this, "Hälytyspalvelu käynnistyi" + (if (silentLate) " (yli 20 min, äänettä)" else "") +
            ", ruutu " + if (direct) "avataan suoraan" else "ilmoituksen kautta")
        // Aina tärkeä kanava ja koko näytön ilmoitus varalle: jos Android jättää suoraan avatun ruudun
        // käytössä olevan sovelluksen taakse, ilmoitus tulee heti esiin eikä vasta myöhemmin.
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("HÄLYTYS")
            .setContentText("Avaa ja vastaa")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setContentIntent(pi)
            .setOngoing(true)
        b.setPriority(NotificationCompat.PRIORITY_MAX).setFullScreenIntent(pi, true)
        val notif = b.build()
        startForeground(NOTIF_ID, notif)
        running = true

        val pm = getSystemService(PowerManager::class.java)
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "halytys:alarm").apply { acquire(Prefs(this@AlarmService).soundMinutes * 60_000L + 10_000L) }

        // Avaa hälytysruutu suoraan, jos lupa "näytä muiden päällä" on annettu.
        if (direct) {
            try { startActivity(open) } catch (e: Exception) { DiagLog.log(this, "Ruudun avaus EPÄONNISTUI: ${e.javaClass.simpleName}") }
        }

        stopSound()
        val mode = Prefs(this).mode
        if (!silentLate && mode != SoundMode.SILENT) startSound(mode)

        handler.postDelayed({ stopSelf() }, Prefs(this).soundMinutes * 60_000L)
        return START_NOT_STICKY
    }

    /** Lopettaa edellisen hälytyksen äänen, jos uusi tulee sen aikana. */
    private fun stopSound() {
        handler.removeCallbacksAndMessages(null)
        try { player?.stop() } catch (_: Exception) {}
        player?.release(); player = null
        tone?.release(); tone = null
        getSystemService(Vibrator::class.java)?.cancel()
        if (savedVolume >= 0) {
            try {
                getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0)
            } catch (_: Exception) {}
            savedVolume = -1
        }
    }

    private fun startSound(mode: SoundMode) {
        val am = getSystemService(AudioManager::class.java)
        val inCall = am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_IN_COMMUNICATION
        vibrate(repeating = inCall)
        DiagLog.log(this, "Ääni: tila ${mode.title}, ${Prefs(this).volume(mode)} %, ${Prefs(this).soundMinutes} min" + if (inCall) ", puhelu käynnissä (merkkiääni)" else "")
        if (inCall) {
            // Puhelun aikana: toistuva lyhyt merkkiääni puhelun päälle.
            tone = ToneGenerator(AudioManager.STREAM_VOICE_CALL, 90)
            val beep = object : Runnable {
                override fun run() {
                    tone?.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 800)
                    handler.postDelayed(this, 3000)
                }
            }
            handler.post(beep)
            return
        }
        val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
        savedVolume = am.getStreamVolume(AudioManager.STREAM_ALARM)
        val vol = Prefs(this).volume(mode)
        val target = (max * vol / 100.0).toInt().coerceIn(1, max)
        try { am.setStreamVolume(AudioManager.STREAM_ALARM, target, 0) } catch (_: Exception) {}
        player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            val afd = resources.openRawResourceFd(R.raw.virve)
            setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            afd.close()
            // 1 min: ääni soi kerran kuten ennenkin. Pidempi kesto: ääni toistuu, kunnes aika täyttyy.
            isLooping = Prefs(this@AlarmService).soundMinutes > 1
            setOnCompletionListener { DiagLog.log(this@AlarmService, "Ääni soi loppuun"); stopSelf() }
            prepare()
            start()
        }
    }

    private fun vibrate(repeating: Boolean) {
        val v = getSystemService(Vibrator::class.java) ?: return
        val pattern = longArrayOf(0, 800, 400, 800, 400, 800)
        v.vibrate(VibrationEffect.createWaveform(pattern, if (repeating) 1 else -1))
    }

    override fun onDestroy() {
        running = false
        stopSound()
        wakeLock?.let { if (it.isHeld) it.release() }
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
        super.onDestroy()
    }
}
