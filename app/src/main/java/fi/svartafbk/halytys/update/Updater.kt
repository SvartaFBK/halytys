package fi.svartafbk.halytys.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import fi.svartafbk.halytys.BuildConfig
import fi.svartafbk.halytys.data.Prefs
import fi.svartafbk.halytys.ui.C
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

data class Release(val versionCode: Int, val name: String, val apkUrl: String)

/**
 * Päivitys GitHubista: sama allekirjoitusavain joka versiossa, joten uusi versio asentuu vanhan päälle
 * ja asetukset säilyvät. Jäsenlista ja asetukset päivittyvät palvelimelta ilman uutta versiota.
 */
object Updater {
    val available = MutableStateFlow<Release?>(null)
    val status = MutableStateFlow("")

    fun check(ctx: Context, manual: Boolean = false) {
        val app = ctx.applicationContext
        thread {
            try {
                val c = URL("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
                    .openConnection() as HttpURLConnection
                c.setRequestProperty("Accept", "application/vnd.github+json")
                c.connectTimeout = 10_000; c.readTimeout = 10_000
                val o = JSONObject(c.inputStream.bufferedReader().readText())
                val tag = o.getString("tag_name") // muotoa v12
                val code = tag.trimStart('v', 'V').toIntOrNull() ?: 0
                val assets = o.getJSONArray("assets")
                val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                    .firstOrNull { it.getString("name").endsWith(".apk") }?.getString("browser_download_url")
                Prefs(app).lastUpdateCheck = System.currentTimeMillis()
                if (apk != null && code > BuildConfig.VERSION_CODE) {
                    val r = Release(code, o.optString("name", tag), apk)
                    available.value = r
                    Prefs(app).knownRelease = "${r.versionCode}|${r.name}|${r.apkUrl}"
                } else if (manual) toast(app, "Sovellus on ajan tasalla (${BuildConfig.VERSION_NAME})")
            } catch (e: Exception) {
                if (manual) toast(app, "Päivitystä ei voitu tarkistaa")
            }
        }
    }

    private fun toast(ctx: Context, msg: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post { Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show() }
    }

    fun install(ctx: Context, r: Release) {
        val app = ctx.applicationContext
        if (!app.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        status.value = "Ladataan…"
        thread {
            try {
                val dir = File(app.cacheDir, "updates").apply { mkdirs() }
                val f = File(dir, "halytys.apk")
                var url = URL(r.apkUrl)
                var conn: HttpURLConnection
                var hops = 0
                while (true) {
                    conn = url.openConnection() as HttpURLConnection
                    conn.instanceFollowRedirects = false
                    conn.connectTimeout = 15_000; conn.readTimeout = 30_000
                    val code = conn.responseCode
                    if (code in 300..399 && hops++ < 5) { url = URL(url, conn.getHeaderField("Location")); continue }
                    break
                }
                conn.inputStream.use { inp -> f.outputStream().use { inp.copyTo(it) } }
                val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", f)
                val i = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                status.value = ""
                app.startActivity(i)
            } catch (e: Exception) {
                status.value = "Lataus epäonnistui"
            }
        }
    }

    @Composable
    fun Banner() {
        val ctx = LocalContext.current
        // Banneri pysyy näkyvissä, kunnes päivitys on asennettu: muistettu julkaisu näytetään heti,
        // ja GitHubista tarkistetaan joka kerta, kun sovellus avataan.
        LaunchedEffect(Unit) {
            if (available.value == null) {
                val parts = Prefs(ctx).knownRelease.split('|', limit = 3)
                val code = parts.getOrNull(0)?.toIntOrNull() ?: 0
                if (parts.size == 3 && code > BuildConfig.VERSION_CODE) available.value = Release(code, parts[1], parts[2])
            }
            check(ctx)
        }
        val r by available.collectAsState()
        val st by status.collectAsState()
        val rel = r ?: return
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp).background(C.Yellow, RoundedCornerShape(10.dp)).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                if (st.isNotEmpty()) st else "Päivitys saatavilla: ${rel.name}",
                color = Color.Black, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
            )
            Button(onClick = { install(ctx, rel) }) { Text("Päivitä") }
        }
    }
}
