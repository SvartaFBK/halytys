package fi.svartafbk.halytys.tabletti

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import fi.svartafbk.halytys.R
import fi.svartafbk.halytys.alarm.LOCK_MS
import fi.svartafbk.halytys.data.*
import fi.svartafbk.halytys.ui.AlarmTimer
import fi.svartafbk.halytys.ui.C
import fi.svartafbk.halytys.ui.HalytysTheme
import fi.svartafbk.halytys.ui.MemberGrid
import fi.svartafbk.halytys.ui.StrengthRow
import fi.svartafbk.halytys.ui.rememberNow
import kotlinx.coroutines.launch

private val STATUSES = listOf("matkalla" to "Matkalla", "kohteessa" to "Kohteessa", "vapaa" to "Vapaa", "asemalla" to "Asemalla")

class TabletActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) // näyttö pysyy päällä autossa
        setContent { HalytysTheme { Root() } }
    }
}

@Composable
private fun Root() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var approved by remember { mutableStateOf(prefs.approved) }
    var registered by remember { mutableStateOf(false) }
    var device by remember { mutableStateOf<DeviceInfo?>(null) }
    DisposableEffect(Unit) {
        var reg: com.google.firebase.firestore.ListenerRegistration? = null
        val job = kotlinx.coroutines.MainScope().launch {
            try {
                Repo.signIn()
                var reported = false
                reg = Repo.listenOwnDevice(ctx) { d ->
                    device = d; registered = d != null; approved = d?.approved == true
                    // Tabletin versio näkyy päällikölle Ylläpito → Laitteet (oma numerointi 1.x).
                    if (approved && !reported) { reported = true; try { Repo.reportVersion(); Repo.subscribeTestAlarms() } catch (_: Exception) {} }
                }
            } catch (_: Exception) {}
        }
        onDispose { job.cancel(); reg?.remove() }
    }
    Box(Modifier.fillMaxSize().background(C.Bg)) {
        if (!approved) Register(registered) else Main()
    }
}

@Composable
private fun Register(registered: Boolean) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("TABLETTI") }
    var sent by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(40.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Image(painterResource(R.drawable.logo), null, Modifier.size(80.dp))
        Text("Auton tabletti", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
        if (registered || sent) {
            Text("Odottaa päällikön hyväksyntää (Ylläpito → Laitteet).", color = C.Yellow, fontSize = 20.sp)
        } else {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Laitteen nimi") })
            Box(
                Modifier.background(C.Red, RoundedCornerShape(10.dp)).clickable {
                    scope.launch { try { Repo.register(name.ifBlank { "TABLETTI" }); sent = true } catch (_: Exception) {} }
                }.padding(horizontal = 24.dp, vertical = 14.dp)
            ) { Text("Pyydä hyväksyntää", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun Main() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    TabletStore.version.collectAsState().value
    val alarm = TabletStore.current(ctx)
    var settings by remember { mutableStateOf(prefs.settings) }
    var members by remember { mutableStateOf<List<Member>>(emptyList()) }
    var responses by remember { mutableStateOf<Map<String, Resp>>(emptyMap()) }
    var truck by remember { mutableStateOf(Repo.Truck()) }
    var fixMode by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    var showSetup by remember { mutableStateOf(false) }
    val now = rememberNow()

    DisposableEffect(Unit) {
        val a = Repo.listenSettings(ctx) { settings = it }
        val b = Repo.listenMembers { members = sortMembers(it) }
        onDispose { a.remove(); b.remove() }
    }
    DisposableEffect(alarm?.id) {
        val a = alarm?.let { Repo.listenResponses(it.id, "") { m, _ -> responses = m } }
        val b = alarm?.let { Repo.listenTruck(it.id) { t -> truck = t } }
        if (alarm == null) { responses = emptyMap(); truck = Repo.Truck() }
        fixMode = false
        onDispose { a?.remove(); b?.remove() }
    }
    val merged = responses + truck.fix
    val st = truck.status
    val ended = st.containsKey("vapaa") || (st.containsKey("asemalla") && st.containsKey("matkalla"))

    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Yläpalkki
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.logo), null, Modifier.size(40.dp).clickable { showSetup = false })
            Spacer(Modifier.width(10.dp))
            Text("Svartå FBK", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            when {
                showSetup -> SmallBtn("Sulje", C.Grey) { showSetup = false }
                missing(ctx).isNotEmpty() -> SmallBtn("Asetukset kesken", C.Red) { showSetup = true }
                else -> SmallBtn("Asetukset", C.Grey) { showSetup = true }
            }
            Spacer(Modifier.width(10.dp))
            // Tasaleveät numerot, ettei yläpalkki hypi kellon mukana.
            // Kiinteä leveys: tabletin oma fontti ei tue tasaleveitä numeroita, joten nappi pysyy paikallaan näin.
            Box(Modifier.width(150.dp), contentAlignment = Alignment.CenterEnd) {
                Text(formatClock(now), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        // Takaisin-ele sulkee asetukset.
        androidx.activity.compose.BackHandler(enabled = showSetup) { showSetup = false }
        if (showSetup) { Setup(); return@Column }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // Vasen puoli
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (alarm == null) {
                    Box(Modifier.fillMaxWidth().weight(1f).background(C.Card, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                        Text("Ei aktiivista hälytystä", color = C.TextDim, fontSize = 26.sp)
                    }
                } else {
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f).fillMaxHeight().background(C.Red, RoundedCornerShape(12.dp)).padding(12.dp)) {
                            val title = if (isManual(alarm)) alarm.codeField else "${alarm.code}  ${alarm.urgency}"
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(title, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
                                if (alarm.fromTest) Text("TESTI", color = Color.Black, fontWeight = FontWeight.Black,
                                    modifier = Modifier.background(C.Yellow, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
                            }
                            val name = codeName(alarm.code)
                            if (!isManual(alarm) && name.isNotEmpty()) Text(name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            if (alarm.address.isNotBlank()) Text(alarm.address, color = Color.White, fontSize = 22.sp)
                            Text("HÄKE " + alarm.hakeRaw.replace('_', ' '), color = Color(0xFFFFE0E0), fontSize = 15.sp)
                        }
                        Column(
                            Modifier.width(230.dp).fillMaxHeight().background(C.Card, RoundedCornerShape(12.dp)).padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                        ) {
                            val dep = st["matkalla"]
                            AlarmTimer(if (dep != null) dep - alarm.startMillis else now - alarm.startMillis, 56, frozen = dep != null)
                            when {
                                dep != null -> Text("Auto lähti ${formatClock(dep)}", color = C.Green, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                now - alarm.startMillis >= LOCK_MS -> Text("Auto ei lähtenyt", color = C.TextDim, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            }
                        }
                    }
                    // Lisäteksti ja yksiköt, reilusti tilaa
                    Column(
                        Modifier.fillMaxWidth().weight(1f).background(C.Card, RoundedCornerShape(12.dp)).verticalScroll(rememberScrollState()).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (alarm.extraText.isNotBlank()) Text(alarm.extraText, color = Color.White, fontSize = 26.sp, lineHeight = 32.sp)
                        groupedUnits(alarm.units, settings).forEach { (g, list) ->
                            val label = if (g == UnitGroup.GUEST) null else g.title
                            if (g == UnitGroup.GUEST) {
                                list.groupBy { guestNameFor(it, settings) ?: g.title }.forEach { (n, u) ->
                                    Text("$n: ${u.joinToString(", ")}", color = C.Yellow, fontSize = 17.sp)
                                }
                            } else Text(
                                "$label: ${list.joinToString(", ")}",
                                color = when (g) { UnitGroup.OWN -> C.Red; UnitGroup.IMPORTANT -> C.Orange; else -> C.TextDim },
                                fontWeight = if (g == UnitGroup.OWN || g == UnitGroup.IMPORTANT) FontWeight.Bold else FontWeight.Normal,
                                fontSize = if (g == UnitGroup.OWN || g == UnitGroup.IMPORTANT) 20.sp else 17.sp,
                            )
                        }
                    }
                }
                // Vahvuus ja jäsenet alareunassa
                Column(Modifier.alpha(if (ended) 0.45f else 1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (ended) Text("Tehtävä päättynyt", color = C.TextDim, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    StrengthRow(computeBoxes(members, merged, alarm?.code ?: "", settings))
                    MemberGrid(
                        members, merged, perRow = 6, fixed = truck.fix.keys, cellHeight = 42, fontSize = 16,
                        onClick = if (fixMode && alarm != null) { m ->
                            // Korjaus: ei vastausta → tulossa → ei tule → (alkuperäinen)
                            val next = when (truck.fix[m.id]) { null -> Resp.ON_TIME; Resp.ON_TIME -> Resp.NO; else -> null }
                            Repo.setFix(alarm.id, m.id, next)
                        } else null,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (alarm != null) SmallBtn(if (fixMode) "Korjaus valmis" else "Korjaa lähtijät", if (fixMode) C.Yellow else C.Grey, if (fixMode) Color.Black else Color.White) { fixMode = !fixMode }
                    SmallBtn("+ Uusi tehtävä", C.Grey) { confirm = "uusi" }
                    if (fixMode) Text("Napauta nimeä: tulossa → ei tule → alkuperäinen", color = C.Yellow, fontSize = 15.sp, modifier = Modifier.align(Alignment.CenterVertically))
                }
            }
            // Oikea puoli
            Column(Modifier.width(400.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                STATUSES.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { (key, label) ->
                            val at = st[key]
                            Column(
                                Modifier.weight(1f).height(86.dp)
                                    .background(if (at != null) C.Green else C.Card, RoundedCornerShape(12.dp))
                                    .border(2.dp, if (at != null) C.Green else C.Grey, RoundedCornerShape(12.dp))
                                    .clickable(enabled = alarm != null && at == null) { alarm?.let { Repo.setStatus(it.id, key, System.currentTimeMillis()) } }
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(label, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black)
                                Text(at?.let { formatClock(it) } ?: "–", color = if (at != null) Color.White else C.TextDim, fontSize = 18.sp)
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallBtn("Kumoa", C.Grey, modifier = Modifier.weight(1f)) {
                        val last = st.maxByOrNull { it.value }?.key
                        if (alarm != null && last != null) Repo.setStatus(alarm.id, last, null)
                    }
                    SmallBtn("Tyhjennä", C.Grey, modifier = Modifier.weight(1f)) { if (alarm != null && st.isNotEmpty()) confirm = "tyhjenna" }
                }
                // Kartta tulee seuraavaan versioon; nyt navigointi Google Mapsiin.
                Column(
                    Modifier.fillMaxWidth().weight(1f).background(C.Card, RoundedCornerShape(12.dp)).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom),
                ) {
                    Text("Kartta lisätään seuraavaan versioon.", color = C.TextDim, fontSize = 15.sp)
                    val nav = alarm?.let { navigationAddress(it.address, settings.defaultMunicipality) } ?: ""
                    if (nav.isNotBlank()) Box(
                        Modifier.fillMaxWidth().background(C.Green, RoundedCornerShape(10.dp)).clickable {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(nav))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }.padding(16.dp), contentAlignment = Alignment.Center,
                    ) { Text("Navigoi: $nav", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }

    confirm?.let { what ->
        Box(Modifier.fillMaxSize().background(Color(0xAA000000)).clickable { confirm = null }, contentAlignment = Alignment.Center) {
            Column(Modifier.background(C.Card, RoundedCornerShape(14.dp)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    if (what == "uusi") "Aloitetaanko uusi tehtävä 46X Vahingontorjunta?\nAjastin käynnistyy nyt. Jäsenten puhelimet eivät hälytä."
                    else "Tyhjennetäänkö kaikki statukset?",
                    color = Color.White, fontSize = 20.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SmallBtn("Kyllä", C.Red) {
                        if (what == "uusi") TabletStore.newManual(ctx) else alarm?.let { Repo.clearStatuses(it.id) }
                        confirm = null
                    }
                    SmallBtn("Peruuta", C.Grey) { confirm = null }
                }
            }
        }
    }
}

@Composable
private fun SmallBtn(text: String, bg: Color, fg: Color = Color.White, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.background(bg, RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = fg, fontSize = 17.sp, fontWeight = FontWeight.Bold) }
}

private fun missing(ctx: android.content.Context): List<String> {
    val out = mutableListOf<String>()
    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) out.add("tekstiviestit")
    if (!Settings.canDrawOverlays(ctx)) out.add("näytä muiden päällä")
    val pm = ctx.getSystemService(android.os.PowerManager::class.java)
    if (!pm.isIgnoringBatteryOptimizations(ctx.packageName)) out.add("akun optimointi")
    return out
}

@android.annotation.SuppressLint("BatteryLife")
@Composable
private fun Setup() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1500); tick++ } }
    tick
    val pkg = Uri.parse("package:${ctx.packageName}")
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Tabletti ei koskaan soita hälytysääntä. Hälytysnumerot tulevat päällikön asetuksista.", color = C.TextDim, fontSize = 16.sp)
        Check("Tekstiviestien vastaanotto", ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED) {
            launcher.launch(Manifest.permission.RECEIVE_SMS)
        }
        Check("Näytä muiden sovellusten päällä", Settings.canDrawOverlays(ctx)) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))
        }
        Check("Akun optimointi pois", ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)) {
            // Avaa Androidin oman kysymyksen "Salli sovelluksen toimia aina taustalla?"; varalla sovelluksen asetukset.
            try { ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)) }
            catch (_: Exception) { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) }
        }
        Text("Versio ${fi.svartafbk.halytys.BuildConfig.VERSION_NAME}", color = C.TextDim, fontSize = 14.sp)
    }
}

@Composable
private fun Check(title: String, ok: Boolean, fix: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(10.dp))
            .border(2.dp, if (ok) C.Green else C.Red, RoundedCornerShape(10.dp))
            .clickable(enabled = !ok, onClick = fix).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (ok) "✓" else "!", color = if (ok) C.Green else C.Red, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.width(12.dp))
        Text(title, color = Color.White, fontSize = 18.sp, modifier = Modifier.weight(1f))
        if (!ok) Text("Korjaa", color = C.Red, fontWeight = FontWeight.Bold)
    }
}
