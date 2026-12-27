package fi.svartafbk.halytys.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import fi.svartafbk.halytys.BuildConfig
import fi.svartafbk.halytys.data.Prefs
import fi.svartafbk.halytys.update.Updater

private fun granted(ctx: Context, p: String) =
    ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

/** Puuttuvat luvat lyhyesti. Tyhjä lista = kaikki kunnossa. */
/** Android 11+: "Keskeytä toiminta, jos käyttämättä" ei saa olla päällä, ettei puhelin poista lupia. */
fun unusedPauseOff(ctx: Context): Boolean =
    if (Build.VERSION.SDK_INT >= 30) try { ctx.packageManager.isAutoRevokeWhitelisted } catch (_: Exception) { true } else true

fun missingSetup(ctx: Context): List<String> {
    val out = mutableListOf<String>()
    if (!granted(ctx, Manifest.permission.RECEIVE_SMS)) out.add("tekstiviestit")
    if (Build.VERSION.SDK_INT >= 33 && !granted(ctx, Manifest.permission.POST_NOTIFICATIONS)) out.add("ilmoitukset")
    if (!Settings.canDrawOverlays(ctx)) out.add("näytä muiden päällä")
    if (!ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)) out.add("akun optimointi")
    if (Build.VERSION.SDK_INT >= 34 && !ctx.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()) out.add("koko näytön hälytys")
    if (!unusedPauseOff(ctx)) out.add("käyttämättömänä keskeytys")
    return out
}

/** Käyttöönoton tarkistuslista: kaikkien kohtien pitää olla vihreinä, jotta hälytys toimii varmasti. */
@SuppressLint("BatteryLife")
@Composable
fun SetupScreen() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }
    tick // luetaan, jotta tila päivittyy

    val pkg = Uri.parse("package:${ctx.packageName}")
    val pm = ctx.getSystemService(PowerManager::class.java)
    val nm = ctx.getSystemService(NotificationManager::class.java)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Käyttöönotto", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text("Kaikkien kohtien pitää olla vihreinä.", color = C.TextDim)

        Item("Tekstiviestien vastaanotto", granted(ctx, Manifest.permission.RECEIVE_SMS)) {
            val perms = mutableListOf(Manifest.permission.RECEIVE_SMS)
            if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
            launcher.launch(perms.toTypedArray())
        }
        if (Build.VERSION.SDK_INT >= 33) {
            Item("Ilmoitukset", granted(ctx, Manifest.permission.POST_NOTIFICATIONS)) {
                launcher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            }
        }
        Item("Näytä muiden sovellusten päällä", Settings.canDrawOverlays(ctx)) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))
        }
        Item("Akun optimointi pois", pm.isIgnoringBatteryOptimizations(ctx.packageName)) {
            ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))
        }
        if (Build.VERSION.SDK_INT >= 30) {
            Item("Älä keskeytä käyttämättömänä", unusedPauseOff(ctx)) {
                try { ctx.startActivity(Intent(Intent.ACTION_AUTO_REVOKE_PERMISSIONS, pkg)) }
                catch (_: Exception) { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) }
            }
        }
        if (Build.VERSION.SDK_INT >= 34) {
            Item("Koko näytön hälytys", nm.canUseFullScreenIntent()) {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg))
            }
        }
        Text(
            "Joissakin puhelimissa (esim. Samsung, Xiaomi, Huawei) on lisäksi oma virransäästö: " +
                "salli sovellukselle taustatoiminta ja automaattinen käynnistys puhelimen asetuksista.",
            color = C.TextDim, fontSize = 14.sp,
        )

        Text("Vianetsintä", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
        Text(
            "Jos hälytys ei toimi oikein, lähetä tiedot päällikölle. Mukana on vain tapahtumat ja puhelimen malli, ei hälytysten sisältöä.",
            color = C.TextDim, fontSize = 14.sp,
        )
        Button(onClick = { fi.svartafbk.halytys.data.DiagLog.share(ctx) }) { Text("Lähetä vianetsintätiedot") }

        Text("Versio ${BuildConfig.VERSION_NAME}", color = C.TextDim, modifier = Modifier.padding(top = 12.dp))
        Button(onClick = { Updater.check(ctx, manual = true) }) { Text("Tarkista päivitykset") }
        Text("Jäsen: ${Prefs(ctx).memberId}", color = C.TextDim)
    }
}

@Composable
private fun Item(title: String, ok: Boolean, fix: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(10.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (ok) "✓" else "✗", color = if (ok) C.Green else C.Red, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(title, color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
        if (!ok) Button(onClick = fix) { Text("Korjaa") }
    }
}
