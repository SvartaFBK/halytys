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
import androidx.compose.ui.draw.clip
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

    // Sijainti, kartta ja automaattiset statukset
    var locTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(3000); locTick++ } }
    val locationOn = remember(locTick) { hasLocation(ctx) }
    val fix by rememberLocation(ctx, locationOn && alarm != null)
    var target by remember { mutableStateOf<com.google.android.gms.maps.model.LatLng?>(null) }
    var targetExact by remember { mutableStateOf(false) }
    var geocoded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { TabletStation.ensure(ctx) }
    LaunchedEffect(alarm?.id) {
        target = null; geocoded = false; targetExact = false
        if (alarm != null && !isManual(alarm)) {
            val nav = navigationAddress(alarm.address, settings.defaultMunicipality)
            val place = geocodePlace(ctx, nav)
            target = place?.pos
            targetExact = place?.exact == true
        }
        geocoded = true
    }
    var autoKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    DisposableEffect(alarm?.id) {
        val r = alarm?.let { AutoFlags.listen(it.id) { k -> autoKeys = k } }
        if (alarm == null) autoKeys = emptySet()
        onDispose { r?.remove() }
    }
    val auto = remember(alarm?.id) { AutoStatus() }
    val sent = remember(alarm?.id) { mutableSetOf<String>() }
    var askStop by remember(alarm?.id) { mutableStateOf<Long?>(null) }
    fun autoSet(key: String, at: Long) {
        val a = alarm ?: return
        if (st.containsKey(key) || !sent.add(key)) return
        // Status ei voi olla ennen hälytystä.
        Repo.setStatus(a.id, key, maxOf(at, a.startMillis)); AutoFlags.mark(a.id, key, true)
    }
    LaunchedEffect(fix) {
        val f = fix ?: return@LaunchedEffect
        if (alarm == null || ended || st.containsKey("vapaa")) return@LaunchedEffect
        // Automatiikka toimii vain 4 tunnin ajan hälytyksestä.
        if (f.at - alarm.startMillis > 4 * 3600_000L) return@LaunchedEffect
        if (askStop != null && f.speed > 1.5f) askStop = null // auto lähti liikkeelle: kysymys pois
        when (val act = auto.update(f, st, TabletStation.get(ctx), target?.let { it.latitude to it.longitude }, targetExact)) {
            is AutoAction.Set -> autoSet(act.key, act.at)
            is AutoAction.AskArrived -> askStop = act.stopAt
            null -> {}
        }
    }
    // "Kohteessa?" -kysymys: 60 s alaslaskenta, sitten kuitataan automaattisesti pysähtymishetkeen.
    LaunchedEffect(askStop) {
        val stop = askStop ?: return@LaunchedEffect
        kotlinx.coroutines.delay(60_000)
        if (askStop == stop && !st.containsKey("kohteessa")) autoSet("kohteessa", stop)
        askStop = null
    }
    var bigMap by remember { mutableStateOf(false) }
    // Arvioitu ajoaika suurennetussa kartassa (vain tarkalla osoitteella), haetaan avattaessa ja enintään minuutin välein.
    var eta by remember(alarm?.id) { mutableStateOf<Eta?>(null) }
    LaunchedEffect(bigMap, targetExact, fix != null) {
        val f = fix; val t = target
        if (!bigMap || !targetExact || f == null || t == null) return@LaunchedEffect
        if (eta != null && System.currentTimeMillis() - eta!!.at < 60_000) return@LaunchedEffect
        fetchEta(ctx, com.google.android.gms.maps.model.LatLng(f.lat, f.lon), t)?.let { eta = it }
    }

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
            // Suurennettu kartta tulee vasemman puolen tilalle; statukset jäävät oikealle näkyviin.
            if (bigMap && alarm != null) Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(12.dp))) {
                // Ajoaika-teksti yläreunassa: kartan napit alkavat sen alapuolelta, ettei Kohdista jää piiloon.
                TabletMap(
                    target, fix, locationOn, exact = targetExact,
                    padding = androidx.compose.foundation.layout.PaddingValues(top = if (eta != null) 64.dp else 0.dp),
                )
                eta?.let { e ->
                    val mins = ((e.seconds + 59) / 60).toInt()
                    Text(
                        "Arvioitu ajoaika $mins min · ${"%.1f".format(e.meters / 1000.0)} km · perillä noin ${formatClock(e.at + e.seconds * 1000).take(5)}",
                        color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.TopCenter).padding(10.dp).background(Color(0xDD111214), RoundedCornerShape(10.dp)).padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
                if (!targetExact && !isManual(alarm)) Text(
                    if (target == null) "Osoitetta ei löytynyt kartalta" else "Epätarkka osoite – merkki näyttää vain tien tai alueen",
                    color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    // Oikealle jää tilaa kartan + ja − -napeille.
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 10.dp, bottom = 10.dp, end = 72.dp).background(C.Yellow, RoundedCornerShape(6.dp)).padding(8.dp),
                )
            } else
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
                                    .clickable(enabled = alarm != null && at == null) { alarm?.let { Repo.setStatus(it.id, key, System.currentTimeMillis()); AutoFlags.mark(it.id, key, false) } }
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(label, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black)
                                Text(at?.let { formatClock(it) + if (key in autoKeys) " (auto)" else "" } ?: "–", color = if (at != null) Color.White else C.TextDim, fontSize = 18.sp)
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallBtn("Kumoa", C.Grey, modifier = Modifier.weight(1f)) {
                        val last = st.maxByOrNull { it.value }?.key
                        if (alarm != null && last != null) { Repo.setStatus(alarm.id, last, null); AutoFlags.mark(alarm.id, last, false) }
                    }
                    SmallBtn("Tyhjennä", C.Grey, modifier = Modifier.weight(1f)) { if (alarm != null && st.isNotEmpty()) confirm = "tyhjenna" }
                }
                // Kartta: kohde ja auto. Suurenna avaa koko näytön kartan.
                Column(
                    Modifier.fillMaxWidth().weight(1f).background(C.Card, RoundedCornerShape(12.dp)).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(10.dp))) {
                        if (bigMap && alarm != null) Text("Kartta suurennettuna vasemmalla.", color = C.TextDim, fontSize = 15.sp, modifier = Modifier.align(Alignment.Center))
                        else if (alarm != null || locationOn) TabletMap(target, fix, locationOn, exact = targetExact)
                        else Text("Kartta näkyy hälytyksen aikana.", color = C.TextDim, fontSize = 15.sp, modifier = Modifier.align(Alignment.Center))
                        if (!bigMap && alarm != null && geocoded && !targetExact && !isManual(alarm)) Text(
                            if (target == null) "Osoitetta ei löytynyt kartalta – käytä Navigoi-nappia"
                            else "Epätarkka osoite – merkki näyttää vain tien tai alueen",
                            color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            // Kapeampi ruutu: oikealle jää tilaa kartan + ja − -napeille.
                            modifier = Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 6.dp, end = 64.dp).background(C.Yellow, RoundedCornerShape(6.dp)).padding(6.dp),
                        )
                    }
                    // GPS-tila testauksen avuksi: tarkkuus ja nopeus. Yli 25 m tarkkuudella automatiikka ei tee päätöksiä.
                    fix?.let { f ->
                        Text(
                            "GPS ±${f.acc.toInt()} m · ${(f.speed * 3.6f).toInt()} km/h" + if (f.acc > MAX_ACC_M) " · epätarkka, automatiikka odottaa" else "",
                            color = if (f.acc > MAX_ACC_M) C.Yellow else C.TextDim, fontSize = 13.sp,
                        )
                    }
                    val nav = alarm?.let { navigationAddress(it.address, settings.defaultMunicipality) } ?: ""
                    // Navigoi ja Suurenna alareunassa vierekkäin, ettei mikään peitä karttaa tai tekstiä.
                    if (alarm != null) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (nav.isNotBlank()) Box(
                            Modifier.weight(1f).fillMaxHeight().background(C.Green, RoundedCornerShape(10.dp)).clickable {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(nav))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }.padding(14.dp), contentAlignment = Alignment.Center,
                        ) { Text("Navigoi: $nav", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold) }
                        Box(
                            Modifier.fillMaxHeight().background(C.Grey, RoundedCornerShape(10.dp)).clickable { bigMap = !bigMap }.padding(horizontal = 16.dp, vertical = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) { Text(if (bigMap) "Pienennä" else "Suurenna", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }

    androidx.activity.compose.BackHandler(enabled = bigMap) { bigMap = false }

    askStop?.let { stop ->
        val left = (60 - (now - stop - 60_000) / 1000).coerceIn(0, 60)
        Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
            Column(Modifier.background(C.Card, RoundedCornerShape(14.dp)).padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Kohteessa?", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black)
                Text("Auto on pysähtynyt klo ${formatClock(stop)}. Kuitataan automaattisesti $left s kuluttua.", color = C.TextDim, fontSize = 18.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SmallBtn("Kohteessa", C.Green) { autoSet("kohteessa", stop); askStop = null }
                    SmallBtn("Peruuta", C.Grey) { askStop = null }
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

fun hasLocation(ctx: android.content.Context) =
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

private fun missing(ctx: android.content.Context): List<String> {
    val out = mutableListOf<String>()
    if (!hasLocation(ctx)) out.add("sijainti")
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
        Check("Sijainti (kartta ja automaattiset statukset)", hasLocation(ctx)) {
            launcher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        Check("Näytä muiden sovellusten päällä", Settings.canDrawOverlays(ctx)) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))
        }
        Check("Akun optimointi pois", ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)) {
            // Avaa Androidin oman kysymyksen "Salli sovelluksen toimia aina taustalla?"; varalla sovelluksen asetukset.
            try { ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)) }
            catch (_: Exception) { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) }
        }
        val stn = TabletStation.get(ctx)
        val src = TabletStation.source(ctx)
        Text(
            "Asema: " + when {
                stn == null -> "sijaintia ei vielä tiedossa"
                src == "paikka" -> "tallennettu paikan päällä"
                else -> "osoitteesta ${TabletStation.ADDRESS}"
            }, color = Color.White, fontSize = 17.sp,
        )
        Box(
            Modifier.background(if (hasLocation(ctx)) C.Grey else C.Card, RoundedCornerShape(10.dp)).clickable(enabled = hasLocation(ctx)) {
                @android.annotation.SuppressLint("MissingPermission")
                fun go() = com.google.android.gms.location.LocationServices.getFusedLocationProviderClient(ctx)
                    .getCurrentLocation(com.google.android.gms.location.Priority.PRIORITY_HIGH_ACCURACY, null)
                    .addOnSuccessListener { l -> if (l != null) { TabletStation.save(ctx, l.latitude, l.longitude, "paikka"); tick++ } }
                try { go() } catch (_: Exception) {}
            }.padding(horizontal = 18.dp, vertical = 12.dp)
        ) { Text("Tallenna nykyinen sijainti asemaksi (auto asemalla)", color = Color.White, fontWeight = FontWeight.Bold) }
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
