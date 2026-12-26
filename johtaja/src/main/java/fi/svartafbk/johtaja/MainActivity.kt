package fi.svartafbk.johtaja

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import fi.svartafbk.halytys.data.codeName
import fi.svartafbk.halytys.data.parseAlarm
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private object C {
    val Red = Color(0xFFD0202A)
    val Green = Color(0xFF2E9E44)
    val Yellow = Color(0xFFF2C200)
    val Bg = Color(0xFF111214)
    val Card = Color(0xFF23252A)
    val Grey = Color(0xFF3A3D44)
    val Dim = Color(0xFFA8ABB2)
}

private val ZONE = ZoneId.of("Europe/Helsinki")
private fun fmt(ms: Long, p: String) = Instant.ofEpochMilli(ms).atZone(ZONE).format(DateTimeFormatter.ofPattern(p))

private enum class Screen { MAIN, HISTORY, SETTINGS }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) // näyttö pysyy päällä koko ajan
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = C.Red, background = C.Bg, surface = C.Card)) { Root() } }
    }

    override fun onResume() {
        super.onResume()
        getSystemService(NotificationManager::class.java)?.cancel(1)
    }

    // Kun näyttö jää jonkin muun alle, se palaa itsestään asetetun ajan kuluttua.
    override fun onStart() { super.onStart(); cancelReturn(this) }
    override fun onStop() { super.onStop(); if (!isChangingConfigurations) scheduleReturn(this) }
}

fun missing(ctx: Context): List<String> {
    val out = mutableListOf<String>()
    val s = Store(ctx)
    if (s.alarmNumbers.isEmpty()) out.add("hälytysnumerot")
    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) out.add("tekstiviestit")
    if (!Settings.canDrawOverlays(ctx)) out.add("näytä muiden päällä")
    if (!ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)) out.add("akun optimointi")
    if (Build.VERSION.SDK_INT >= 30 && !ctx.packageManager.isAutoRevokeWhitelisted) out.add("käyttämättömänä keskeytys")
    if (Build.VERSION.SDK_INT >= 34 && !ctx.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()) out.add("koko näytön ilmoitus")
    return out
}

@Composable
private fun Root() {
    val ctx = LocalContext.current
    val store = remember { Store(ctx) }
    var tick by remember { mutableIntStateOf(0) }
    var screen by remember { mutableStateOf(Screen.MAIN) }
    var selected by remember { mutableStateOf<Long?>(null) } // null = uusin
    var scale by remember { mutableFloatStateOf(store.fontScale) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    DisposableEffect(Unit) {
        val stop = store.listen { tick++; selected = null; screen = Screen.MAIN }
        onDispose { stop() }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    tick
    val msgs = store.messages()
    val miss = missing(ctx)

    Column(Modifier.fillMaxSize().background(C.Bg).systemBarsPadding().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.logo), null, Modifier.size(44.dp).clickable { screen = Screen.MAIN; selected = null })
            Spacer(Modifier.width(10.dp))
            Text(fmt(now, "HH:mm"), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            if (screen == Screen.MAIN) {
                TopBtn("A−") { scale = (scale - 0.1f).coerceAtLeast(0.8f); store.fontScale = scale }
                TopBtn("A+") { scale = (scale + 0.1f).coerceAtMost(2.4f); store.fontScale = scale }
            }
            TopBtn(if (screen == Screen.HISTORY) "Sulje" else "Aiemmat") {
                screen = if (screen == Screen.HISTORY) Screen.MAIN else Screen.HISTORY
            }
            TopBtn("⚙") { screen = if (screen == Screen.SETTINGS) Screen.MAIN else Screen.SETTINGS }
        }
        if (miss.isNotEmpty() && screen != Screen.SETTINGS) {
            Text(
                "Asetukset kesken: " + miss.joinToString(", "),
                color = Color.White, fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth().background(C.Red, RoundedCornerShape(8.dp)).clickable { screen = Screen.SETTINGS }.padding(10.dp),
            )
            Spacer(Modifier.height(8.dp))
        }
        when (screen) {
            Screen.MAIN -> {
                val picked = msgs.firstOrNull { it.receivedAt == selected }
                // Oletuksena: uusin alle 24 h vanha hälytys ja sen jälkeen tulleet tekstiviestit.
                val recent = msgs.filter { now - it.receivedAt < SHOW_MS }
                val head = picked ?: recent.firstOrNull { isAlarm(it) } ?: recent.firstOrNull()
                if (head == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Ei voimassa olevaa hälytystä.\nAiemmat löytyvät historiasta.", color = C.Dim, fontSize = 20.sp)
                    }
                } else {
                    val follow = if (isAlarm(head)) followUps(head, msgs) else emptyList()
                    AlarmView(head, follow, store.ownUnits, scale, fromHistory = picked != null) { selected = null }
                }
            }
            Screen.HISTORY -> History(msgs, onPick = { selected = it.receivedAt; screen = Screen.MAIN },
                onClear = { store.clear(); tick++ }, onRemove = { store.remove(it); tick++ })
            Screen.SETTINGS -> SettingsView(store) { tick++ }
        }
    }
}

@Composable
private fun TopBtn(text: String, onClick: () -> Unit) {
    Box(
        Modifier.padding(start = 6.dp).background(C.Grey, RoundedCornerShape(8.dp)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) { Text(text, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
}

fun isAlarm(m: Msg) = parseAlarm(m.raw) != null

/** Hälytyksen jälkeen tulleet pelkät tekstiviestit, seuraavaan hälytykseen asti. */
fun followUps(alarm: Msg, all: List<Msg>): List<Msg> {
    val next = all.filter { isAlarm(it) && it.receivedAt > alarm.receivedAt }.minOfOrNull { it.receivedAt } ?: Long.MAX_VALUE
    return all.filter { !isAlarm(it) && it.receivedAt > alarm.receivedAt && it.receivedAt < next }.sortedBy { it.receivedAt }
}

@Composable
private fun TextMsg(m: Msg, scale: Float) {
    val body = (22 * scale).sp
    Column(Modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(12.dp)).border(2.dp, C.Yellow, RoundedCornerShape(12.dp)).padding(14.dp)) {
        Text("Viesti klo ${fmt(m.receivedAt, "HH:mm")}" + if (m.fromTest) " · testi" else "", color = C.Yellow, fontSize = (14 * scale).sp, fontWeight = FontWeight.Bold)
        Text(m.raw, color = Color.White, fontSize = body, lineHeight = body * 1.25f)
    }
}

@Composable
private fun AlarmView(m: Msg, follow: List<Msg>, ownUnits: List<String>, scale: Float, fromHistory: Boolean, onNewest: () -> Unit) {
    val ctx = LocalContext.current
    val body = (22 * scale).sp
    val label = (14 * scale).sp
    val a = parseAlarm(m.raw, m.receivedAt, m.fromTest)
    var showRaw by remember(m.receivedAt) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (fromHistory) {
            Row(
                Modifier.fillMaxWidth().background(C.Yellow, RoundedCornerShape(8.dp)).clickable(onClick = onNewest).padding(10.dp)
            ) { Text("Historiasta (${fmt(m.receivedAt, "d.M. HH:mm")}) – palaa nykyiseen", color = Color.Black, fontWeight = FontWeight.Bold) }
        }
        if (a == null) { TextMsg(m, scale); return@Column }
        // Matala otsikkopalkki: koodi ja kiireellisyys vasemmalla, selitys ja HÄKE-aika oikealla.
        Row(
            Modifier.fillMaxWidth().background(C.Red, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("${a.code} ${a.urgency}", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Black, maxLines = 1)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                val name = codeName(a.code).ifEmpty { if (a.codeField != a.code) a.codeField else "" }
                if (name.isNotEmpty()) Text(name, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, lineHeight = 22.sp)
                Text("HÄKE " + a.hakeRaw.replace('_', ' ').removeSuffix(a.hakeRaw.takeLast(5)), color = Color(0xFFFFE0E0), fontSize = 13.sp)
            }
            if (m.fromTest) Text("TESTI", color = Color.Black, fontWeight = FontWeight.Black,
                modifier = Modifier.background(C.Yellow, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 3.dp))
        }
        Column(Modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(12.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            leaderRows(a).forEach { r ->
                Column {
                    if (r.label.isNotEmpty()) Text(r.label, color = C.Dim, fontSize = label, fontWeight = FontWeight.Bold)
                    if (r.phone) Text(
                        r.value, color = Color(0xFF8AB4FF), fontSize = body, fontWeight = FontWeight.Bold, textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable {
                            ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + r.value.filter { it.isDigit() || it == '+' })))
                        },
                    ) else Text(r.value, color = Color.White, fontSize = body, lineHeight = body * 1.25f)
                }
            }
            if (a.units.isNotEmpty()) Column {
                Text("Yksiköt", color = C.Dim, fontSize = label, fontWeight = FontWeight.Bold)
                val own = a.units.filter { u -> ownUnits.any { it.equals(u, true) } }
                val other = a.units - own.toSet()
                if (own.isNotEmpty()) Text(own.joinToString(", "), color = C.Red, fontSize = body, fontWeight = FontWeight.Bold)
                if (other.isNotEmpty()) Text(other.joinToString(", "), color = Color.White, fontSize = body)
            }
        }
        Text(
            if (showRaw) "Piilota alkuperäinen viesti" else "Näytä alkuperäinen viesti",
            color = C.Dim, fontSize = 16.sp, modifier = Modifier.clickable { showRaw = !showRaw }.padding(vertical = 6.dp),
        )
        if (showRaw) Text(m.raw, color = Color.White, fontSize = (18 * scale).sp,
            modifier = Modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(12.dp)).padding(14.dp))
        follow.forEach { TextMsg(it, scale) }
        Text("Vastaanotettu ${fmt(m.receivedAt, "d.M. HH:mm:ss")} · näytöltä pois 24 h kuluttua, historiassa kunnes tyhjennät", color = C.Dim, fontSize = 13.sp)
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun History(msgs: List<Msg>, onPick: (Msg) -> Unit, onClear: () -> Unit, onRemove: (Msg) -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    var confirmOne by remember { mutableStateOf<Long?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Historia (${msgs.size}) – säilyy, kunnes poistat", color = C.Dim, fontSize = 16.sp)
        if (msgs.isEmpty()) Text("Ei viestejä.", color = Color.White, fontSize = 20.sp)
        msgs.forEach { m ->
            val a = parseAlarm(m.raw, m.receivedAt, m.fromTest)
            Row(Modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(10.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { onPick(m) }) {
                    Text(fmt(m.receivedAt, "d.M. HH:mm") + if (m.fromTest) "  · testi" else "", color = C.Dim, fontSize = 15.sp)
                    if (a != null) Text("${a.code}  ${a.urgency}   ${codeName(a.code)}", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    else Text("Viesti: " + m.raw.take(60) + if (m.raw.length > 60) "…" else "", color = C.Yellow, fontSize = 18.sp)
                }
                if (confirmOne == m.receivedAt) {
                    Text("Poista", color = C.Red, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { onRemove(m); confirmOne = null }.padding(8.dp))
                    Text("Ei", color = C.Dim, modifier = Modifier.clickable { confirmOne = null }.padding(8.dp))
                } else Text("✕", color = C.Dim, fontSize = 22.sp, modifier = Modifier.clickable { confirmOne = m.receivedAt }.padding(8.dp))
            }
        }
        if (msgs.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            if (!confirm) Button(onClick = { confirm = true }, colors = ButtonDefaults.buttonColors(containerColor = C.Grey)) { Text("Tyhjennä kaikki") }
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onClear(); confirm = false }, colors = ButtonDefaults.buttonColors(containerColor = C.Red)) { Text("Kyllä, poista kaikki") }
                Button(onClick = { confirm = false }, colors = ButtonDefaults.buttonColors(containerColor = C.Grey)) { Text("Peruuta") }
            }
        }
    }
}

@SuppressLint("BatteryLife")
@Composable
private fun SettingsView(store: Store, changed: () -> Unit) {
    val ctx = LocalContext.current
    var alarm by remember { mutableStateOf(store.alarmNumbers.joinToString("\n")) }
    var test by remember { mutableStateOf(store.testNumbers.joinToString("\n")) }
    var own by remember { mutableStateOf(store.ownUnits.joinToString("\n")) }
    var saved by remember { mutableStateOf(false) }
    var tick by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++; changed() }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    tick
    val pkg = Uri.parse("package:${ctx.packageName}")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Asetukset", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text("Sovelluksella ei ole internet-yhteyttä: viestit pysyvät vain tässä puhelimessa. Näyttö tyhjenee 24 tunnin kuluttua, ja historia säilyy, kunnes tyhjennät sen.", color = C.Dim)
        Field("Hälytysnumerot (rivi per numero)", alarm) { alarm = it; saved = false }
        Field("Testinumerot (esim. oma puhelimesi)", test) { test = it; saved = false }
        Field("Omat yksiköt (näytetään punaisella)", own) { own = it; saved = false }
        Button(onClick = {
            fun l(t: String) = t.lines().map { it.trim() }.filter { it.isNotEmpty() }
            store.alarmNumbers = l(alarm); store.testNumbers = l(test); store.ownUnits = l(own).map { it.uppercase() }
            saved = true; changed()
        }, colors = ButtonDefaults.buttonColors(containerColor = C.Red)) { Text(if (saved) "Tallennettu ✓" else "Tallenna") }

        Text("Palaa näyttöön automaattisesti, jos jokin muu jää auki", color = Color.White, fontSize = 17.sp)
        var ret by remember { mutableIntStateOf(store.autoReturnMin) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0, 2, 5, 10, 30).forEach { v ->
                Box(
                    Modifier.background(if (ret == v) C.Red else C.Grey, RoundedCornerShape(8.dp))
                        .clickable { ret = v; store.autoReturnMin = v }.padding(horizontal = 12.dp, vertical = 8.dp)
                ) { Text(if (v == 0) "Pois" else "$v min", color = Color.White, fontWeight = FontWeight.Bold) }
            }
        }
        Text("Huom: jos käytät navigointia samassa puhelimessa, valitse pidempi aika tai Pois.", color = C.Dim, fontSize = 13.sp)

        Text("Luvat", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Check("Tekstiviestien vastaanotto", ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED) {
            val perms = mutableListOf(Manifest.permission.RECEIVE_SMS)
            if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
            launcher.launch(perms.toTypedArray())
        }
        Check("Näytä muiden sovellusten päällä", Settings.canDrawOverlays(ctx)) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))
        }
        Check("Akun optimointi pois", ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)) {
            ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg))
        }
        if (Build.VERSION.SDK_INT >= 30) Check("Älä keskeytä käyttämättömänä", ctx.packageManager.isAutoRevokeWhitelisted) {
            try { ctx.startActivity(Intent(Intent.ACTION_AUTO_REVOKE_PERMISSIONS, pkg)) }
            catch (_: Exception) { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) }
        }
        if (Build.VERSION.SDK_INT >= 34) Check("Koko näytön ilmoitus", ctx.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg))
        }
        Text("Testaus: lähetä testinumerosta tekstiviesti hälytysmuodossa tähän puhelimeen.", color = C.Dim)
        val v = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName } catch (_: Exception) { "" }
        Text("Johtajan näyttö $v", color = C.Dim, fontSize = 13.sp)
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp))
}

@Composable
private fun Check(title: String, ok: Boolean, fix: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(10.dp))
            .border(2.dp, if (ok) C.Green else C.Red, RoundedCornerShape(10.dp))
            .clickable(enabled = !ok, onClick = fix).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (ok) "✓" else "!", color = if (ok) C.Green else C.Red, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.width(12.dp))
        Text(title, color = Color.White, fontSize = 17.sp, modifier = Modifier.weight(1f))
        if (!ok) Text("Korjaa", color = C.Red, fontWeight = FontWeight.Bold)
    }
}
