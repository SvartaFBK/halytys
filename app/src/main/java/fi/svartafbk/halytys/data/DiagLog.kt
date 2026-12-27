package fi.svartafbk.halytys.data

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import fi.svartafbk.halytys.BuildConfig
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Vianetsintäloki. Kirjaa vain tapahtumat (viesti tuli / ohitettiin, ääni, ruutu, vastaus),
 * ei koskaan hälytyksen sisältöä. Pysyy puhelimessa, kunnes jäsen itse lähettää sen.
 */
object DiagLog {
    private const val MAX_LINES = 400
    private val fmt = DateTimeFormatter.ofPattern("dd.MM. HH:mm:ss").withZone(ZoneId.of("Europe/Helsinki"))

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, "vianetsinta.log")

    @Synchronized
    fun log(ctx: Context, msg: String) {
        try {
            val f = file(ctx)
            val lines = if (f.exists()) f.readLines() else emptyList()
            val line = "${fmt.format(Instant.now())}  $msg"
            f.writeText((lines + line).takeLast(MAX_LINES).joinToString("\n") + "\n")
        } catch (_: Exception) {}
    }

    fun clear(ctx: Context) { file(ctx).delete() }

    fun report(ctx: Context): String {
        val p = Prefs(ctx)
        val pm = ctx.getSystemService(PowerManager::class.java)
        val head = buildString {
            appendLine("Svartå FBK hälytys – vianetsintätiedot")
            appendLine("Jäsen: ${p.memberId}")
            appendLine("Versio: ${BuildConfig.VERSION_NAME}")
            appendLine("Puhelin: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Äänitila: ${p.mode.title}, voimakkuus ${p.volume(p.mode)} %")
            appendLine("Näytä muiden päällä: ${if (Settings.canDrawOverlays(ctx)) "kyllä" else "EI"}")
            appendLine("Akun optimointi pois: ${if (pm.isIgnoringBatteryOptimizations(ctx.packageName)) "kyllä" else "EI"}")
            appendLine("Ei keskeytystä käyttämättömänä: ${if (fi.svartafbk.halytys.ui.unusedPauseOff(ctx)) "kyllä" else "EI"}")
            appendLine("Hälytysnumeroita: ${p.settings.alarmNumbers.size}, testinumeroita: ${p.settings.testNumbers.size}")
            appendLine("---")
        }
        val body = file(ctx).takeIf { it.exists() }?.readText() ?: "(loki on tyhjä)\n"
        return head + body
    }

    fun share(ctx: Context) {
        val i = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Hälytyssovellus: vianetsintätiedot (${Prefs(ctx).memberId})")
            .putExtra(Intent.EXTRA_TEXT, report(ctx))
        ctx.startActivity(Intent.createChooser(i, "Lähetä vianetsintätiedot").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
