package fi.svartafbk.halytys.tabletti

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Arvioitu ajoaika ja matka. */
data class Eta(val seconds: Long, val meters: Int, val at: Long)

/** Sovelluksen allekirjoituksen SHA-1, jota Google vaatii Android-rajatulla avaimella. */
@Suppress("DEPRECATION")
private fun certSha1(ctx: Context): String? = try {
    val sig = if (Build.VERSION.SDK_INT >= 28) {
        ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            .signingInfo?.apkContentsSigners?.firstOrNull()
    } else {
        ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_SIGNATURES).signatures?.firstOrNull()
    }
    sig?.let { MessageDigest.getInstance("SHA-1").digest(it.toByteArray()).joinToString("") { b -> "%02X".format(b) } }
} catch (_: Exception) { null }

/**
 * Googlen Routes API: ajoaika autosta kohteeseen. Lähtee vain kaksi koordinaattia, ei hälytyksen sisältöä.
 * Halvin taso (ei liikennetietoa), haetaan vain suurennettua karttaa avattaessa.
 */
suspend fun fetchEta(ctx: Context, from: LatLng, to: LatLng): Eta? = withContext(Dispatchers.IO) {
    try {
        val key = ctx.getString(ctx.resources.getIdentifier("google_api_key", "string", ctx.packageName))
        val body = JSONObject().apply {
            put("origin", JSONObject().put("location", JSONObject().put("latLng", JSONObject().put("latitude", from.latitude).put("longitude", from.longitude))))
            put("destination", JSONObject().put("location", JSONObject().put("latLng", JSONObject().put("latitude", to.latitude).put("longitude", to.longitude))))
            put("travelMode", "DRIVE")
            put("routingPreference", "TRAFFIC_UNAWARE")
        }
        val c = URL("https://routes.googleapis.com/directions/v2:computeRoutes").openConnection() as HttpURLConnection
        c.requestMethod = "POST"; c.connectTimeout = 8000; c.readTimeout = 8000; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("X-Goog-Api-Key", key)
        c.setRequestProperty("X-Goog-FieldMask", "routes.duration,routes.distanceMeters")
        c.setRequestProperty("X-Android-Package", ctx.packageName)
        certSha1(ctx)?.let { c.setRequestProperty("X-Android-Cert", it) }
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        if (c.responseCode != 200) return@withContext null
        val r = JSONObject(c.inputStream.bufferedReader().readText()).optJSONArray("routes")?.optJSONObject(0) ?: return@withContext null
        val sec = r.optString("duration").removeSuffix("s").toLongOrNull() ?: return@withContext null
        Eta(sec, r.optInt("distanceMeters"), System.currentTimeMillis())
    } catch (_: Exception) { null }
}
