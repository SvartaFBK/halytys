package fi.svartafbk.halytys.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.svartafbk.halytys.alarm.AlarmCenter
import fi.svartafbk.halytys.alarm.LOCK_MS
import fi.svartafbk.halytys.data.Alarm
import fi.svartafbk.halytys.data.DeviceInfo
import fi.svartafbk.halytys.data.Member
import fi.svartafbk.halytys.data.Prefs
import fi.svartafbk.halytys.data.Repo
import fi.svartafbk.halytys.data.Resp
import fi.svartafbk.halytys.data.Settings
import fi.svartafbk.halytys.data.UnitGroup
import fi.svartafbk.halytys.data.computeBoxes
import fi.svartafbk.halytys.data.formatElapsed
import fi.svartafbk.halytys.data.groupedUnits
import fi.svartafbk.halytys.update.Updater
import kotlinx.coroutines.launch

enum class Screen { HOME, SOUND, SETUP, ADMIN }

/** Punainen varoitus etusivulla, jos jokin lupa on poissa (esim. päivitys tai puhelin on poistanut sen). */
@Composable
private fun SetupWarning(onFix: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    tick
    val missing = missingSetup(ctx)
    if (missing.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            .background(C.Red, RoundedCornerShape(10.dp)).clickable { onFix() }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Hälytys ei välttämättä toimi: tarkista asetukset (${missing.joinToString(", ")})",
            color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
        )
        Text("›", color = Color.White, fontSize = 26.sp)
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { HalytysTheme { App() } }
    }
}

@Composable
private fun App() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var device by remember { mutableStateOf<DeviceInfo?>(null) }
    var deviceLoaded by remember { mutableStateOf(false) }
    var signedIn by remember { mutableStateOf(Repo.uid != null) }
    var screen by remember { mutableStateOf(Screen.HOME) }
    val scope = rememberCoroutineScope()

    DisposableEffect(signedIn) {
        if (!signedIn) scope.launch { try { Repo.signIn(); signedIn = true } catch (_: Exception) {} }
        var reported = false
        var adminSub: Boolean? = null
        val reg = if (signedIn) Repo.listenOwnDevice(ctx) {
            device = it; deviceLoaded = true
            if (it?.approved == true && !reported) { reported = true; Repo.reportVersion(); Repo.subscribeTestAlarms() }
            val wantAdmin = it?.approved == true && it.admin
            if (adminSub != wantAdmin) { adminSub = wantAdmin; try { Repo.subscribeAdmin(wantAdmin) } catch (_: Exception) {} }
        } else null
        onDispose { reg?.remove() }
    }

    val approved = device?.approved ?: prefs.approved
    Column(Modifier.fillMaxSize().background(C.Bg).statusBarsPadding()) {
        when {
            !approved && deviceLoaded -> RegisterScreen(device)
            !approved ->Text("Yhdistetään…", color = C.TextDim, modifier = Modifier.padding(24.dp))
            else -> {
                BackHandler(screen != Screen.HOME) { screen = Screen.HOME }
                TopBar(prefs, screen, isAdmin = device?.admin ?: prefs.isAdmin) { screen = it }
                Updater.Banner()
                if (screen != Screen.SETUP) SetupWarning { screen = Screen.SETUP }
                when (screen) {
                    Screen.HOME -> HomeScreen(prefs)
                    Screen.SOUND -> SoundScreen(prefs)
                    Screen.SETUP -> SetupScreen()
                    Screen.ADMIN -> AdminScreen(prefs)
                }
            }
        }
    }
}

@Composable
private fun TopBar(prefs: Prefs, screen: Screen, isAdmin: Boolean, go: (Screen) -> Unit) {
    var mode by remember { mutableStateOf(prefs.mode) }
    DisposableEffect(Unit) {
        val l = Prefs.onModeChange { mode = it }
        onDispose { Prefs.removeModeListener(l) }
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Logo vie aina etusivulle.
        Box(Modifier.weight(1f)) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(fi.svartafbk.halytys.R.drawable.logo),
                contentDescription = "Svartå FBK – etusivu",
                modifier = Modifier.size(46.dp).clickable { go(Screen.HOME) },
            )
        }
        val chipColor = when (mode) {
            fi.svartafbk.halytys.data.SoundMode.NORMAL -> C.Green
            fi.svartafbk.halytys.data.SoundMode.NIGHT -> C.Yellow
            fi.svartafbk.halytys.data.SoundMode.SILENT -> C.Red
        }
        Box(
            Modifier
                .then(if (screen == Screen.SOUND) Modifier.border(3.dp, Color.White, RoundedCornerShape(16.dp)).padding(3.dp) else Modifier)
                .background(chipColor, RoundedCornerShape(14.dp)).clickable { go(Screen.SOUND) }
                .padding(horizontal = 12.dp, vertical = 5.dp)
        ) {
            Text(mode.title.uppercase(), color = if (mode == fi.svartafbk.halytys.data.SoundMode.NIGHT) Color.Black else Color.White,
                fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
        NavItem(screen == Screen.SETUP, { go(Screen.SETUP) }) { Text("⚙", fontSize = 20.sp, color = Color.White) }
        if (isAdmin) NavItem(screen == Screen.ADMIN, { go(Screen.ADMIN) }) { Text("Ylläpito", color = Color.White) }
    }
}

/** Yläpalkin painike: valittu näkymä näkyy vaaleana taustana ja punaisena alaviivana. */
@Composable
private fun NavItem(selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.background(if (selected) C.Grey else Color.Transparent, RoundedCornerShape(10.dp))
                .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) { content() }
        Box(Modifier.padding(top = 3.dp).height(3.dp).width(28.dp).background(if (selected) C.Red else Color.Transparent, RoundedCornerShape(2.dp)))
    }
}

@Composable
private fun RegisterScreen(device: DeviceInfo?) {
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Svartå FBK – hälytykset", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if (device != null) {
            Text(
                "Pyyntö lähetetty nimellä ${device.requestedName}.\n\nOdota, että palokunnan päällikkö hyväksyy puhelimesi. Sovellus avautuu itsestään.",
                color = Color.White, fontSize = 17.sp,
            )
        } else {
            Text("Kirjoita kutsumanimesi. Päällikkö hyväksyy puhelimesi, minkä jälkeen sovellus on käytössä.", color = Color.White)
            OutlinedTextField(value = name, onValueChange = { name = it.uppercase() }, label = { Text("Kutsumanimi") }, singleLine = true)
            Button(
                onClick = {
                    busy = true; error = ""
                    scope.launch {
                        try { Repo.register(name) } catch (e: Exception) { error = "Ei onnistunut: ${e.message}" }
                        busy = false
                    }
                },
                enabled = name.isNotBlank() && !busy,
            ) { Text("Lähetä") }
            if (error.isNotEmpty()) Text(error, color = C.Red)
        }
    }
}

@Composable
private fun HomeScreen(prefs: Prefs) {
    val ctx = LocalContext.current
    AlarmCenter.version.collectAsState().value
    val alarm = AlarmCenter.current(ctx)
    // Vieraan palokunnan hälytys poistuu 20 min kohdalla, vaikka sovellus olisi auki.
    LaunchedEffect(alarm?.id, alarm?.isGuest) {
        if (alarm?.isGuest == true) {
            val wait = alarm.startMillis + fi.svartafbk.halytys.alarm.LOCK_MS - System.currentTimeMillis()
            if (wait > 0) kotlinx.coroutines.delay(wait + 1000)
            AlarmCenter.refresh()
        }
    }
    var members by remember { mutableStateOf<List<Member>>(emptyList()) }
    var settings by remember { mutableStateOf(prefs.settings) }
    var responses by remember { mutableStateOf<Map<String, Resp>>(emptyMap()) }
    var pending by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val a = Repo.listenMembers { members = it }
        val b = Repo.listenSettings(ctx) { settings = it }
        onDispose { a.remove(); b.remove() }
    }
    var truck by remember { mutableStateOf(Repo.Truck()) }
    DisposableEffect(alarm?.id, alarm?.isGuest) {
        val reg = alarm?.takeIf { !it.isGuest }?.let { Repo.listenResponses(it.id, prefs.memberId) { m, p -> responses = m; pending = p } }
        val treg = alarm?.takeIf { !it.isGuest }?.let { Repo.listenTruck(it.id) { t -> truck = t } }
        if (alarm == null) { responses = emptyMap(); truck = Repo.Truck() }
        onDispose { reg?.remove(); treg?.remove() }
    }
    // Tabletilla korjatut lähtijät menevät jäsenten omien vastausten edelle.
    val merged = responses + truck.fix

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (alarm == null) {
            Box(Modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(10.dp)).padding(20.dp)) {
                Text("Ei aktiivista hälytystä", color = C.TextDim, fontSize = 18.sp)
            }
        } else {
            AlarmDetails(alarm, settings, prefs, truck)
        }
        if (alarm?.isGuest == true) {
            Text(
                "Vieraan palokunnan hälytys näkyy vain sinun puhelimessasi. Vastauksia ja ruudukkoa ei käytetä.",
                color = C.TextDim, fontSize = 15.sp,
            )
        } else {
            val code = alarm?.code ?: ""
            StrengthRow(computeBoxes(members, merged, code, settings))
            if (pending) Text("Ei yhteyttä – vastaus lähetetään", color = C.Yellow, fontWeight = FontWeight.Bold)
            MemberGrid(members, merged, perRow = 3, fixed = truck.fix.keys)
        }
    }
}

@Composable
private fun AlarmDetails(alarm: Alarm, settings: Settings, prefs: Prefs, truck: Repo.Truck = Repo.Truck()) {
    val ctx = LocalContext.current
    val now = rememberNow()
    val elapsed = now - alarm.startMillis
    // Lukittu 20 min jälkeen tai heti kun auto on lähtenyt (korjaukset tabletilta).
    val locked = elapsed >= LOCK_MS || truck.departedAt != null
    val mine = prefs.myResponse(alarm.id)

    Column(
        Modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(10.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (alarm.isGuest) {
            Text(
                "${alarm.guest.uppercase()} HÄLYTTÄÄ", color = Color.Black, fontWeight = FontWeight.Black, fontSize = 22.sp,
                modifier = Modifier.fillMaxWidth().background(C.Orange, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${alarm.code}  ${alarm.urgency}" + if (alarm.fromTest) "  (testi)" else "",
                color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
            )
            val dep = truck.departedAt
            AlarmTimer(if (dep != null) dep - alarm.startMillis else elapsed, 38, frozen = dep != null)
        }
        val dep = truck.departedAt
        // Alkuperäinen hälytysaika (HÄKE) pienellä, ja auton lähtöaika samalla rivillä.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Hälytetty ${fi.svartafbk.halytys.data.formatClock(alarm.startMillis)}", color = C.TextDim, fontSize = 14.sp)
            if (!alarm.isGuest && dep != null) {
                Spacer(Modifier.width(14.dp))
                Text("Auto lähti ${fi.svartafbk.halytys.data.formatClock(dep)}", color = C.Green, fontWeight = FontWeight.Bold, fontSize = 17.sp)
            }
        }
        val name = fi.svartafbk.halytys.data.codeName(alarm.code)
        if (name.isNotEmpty()) Text(name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (alarm.codeField != alarm.code && alarm.codeField.isNotBlank()) Text(alarm.codeField, color = C.TextDim)
        Text(alarm.address, color = Color.White, fontSize = 18.sp)
        if (alarm.extraText.isNotBlank()) Text(alarm.extraText, color = Color.White, fontSize = 17.sp)
        groupedUnits(alarm.units, settings).forEach { (g, list) ->
            if (g == UnitGroup.GUEST) {
                // Vieraiden palokuntien yksiköt palokunnan nimellä, esim. "Virkkala: RLU631, RLU633".
                list.groupBy { fi.svartafbk.halytys.data.guestNameFor(it, settings) ?: g.title }.forEach { (name, units) ->
                    Text("$name: ${units.joinToString(", ")}", color = C.Yellow, fontSize = 14.sp)
                }
                return@forEach
            }
            val color = when (g) {
                UnitGroup.OWN -> C.Red
                UnitGroup.IMPORTANT -> C.Orange
                UnitGroup.GUEST -> C.Yellow
                else -> C.TextDim
            }
            Text(
                "${g.title}: ${list.joinToString(", ")}", color = color,
                fontWeight = if (g == UnitGroup.OWN || g == UnitGroup.IMPORTANT) FontWeight.Bold else FontWeight.Normal,
                fontSize = if (g == UnitGroup.OWN || g == UnitGroup.IMPORTANT) 16.sp else 14.sp,
            )
        }
        val nav = fi.svartafbk.halytys.data.navigationAddress(alarm.address, settings.defaultMunicipality)
        if (nav.isNotBlank()) {
            Button(
                onClick = {
                    val uri = Uri.parse("https://www.google.com/maps/dir/?api=1&travelmode=driving&destination=" + Uri.encode(nav))
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage("com.google.android.apps.maps")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).let { i ->
                            if (i.resolveActivity(ctx.packageManager) != null) i else Intent(Intent.ACTION_VIEW, uri)
                        })
                },
                colors = ButtonDefaults.buttonColors(containerColor = C.Grey),
            ) { Text("Navigoi: $nav") }
        }
    }

    if (alarm.isGuest) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        RespButton("8 min", Resp.ON_TIME, C.Green, Color.White, mine, locked, Modifier.weight(1f))
        RespButton("Yli 8", Resp.LATE, C.Yellow, Color.Black, mine, locked, Modifier.weight(1f))
        RespButton("Ei pääse", Resp.NO, C.Red, Color.White, mine, locked, Modifier.weight(1f))
    }
    if (mine == Resp.AUTO_NO) Text("Merkitty automaattisesti ei-tulevaksi (ei reagointia 4 min).", color = C.TextDim)
}

@Composable
private fun RespButton(text: String, r: Resp, bg: Color, fg: Color, mine: Resp?, locked: Boolean, modifier: Modifier) {
    val ctx = LocalContext.current
    val selected = mine == r
    Button(
        onClick = { AlarmCenter.respond(ctx, r) },
        enabled = !locked,
        modifier = modifier.height(52.dp),
        shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (selected) bg else C.Card,
            contentColor = if (selected) fg else bg,
            disabledContainerColor = if (selected) C.Grey else C.Card,
            disabledContentColor = C.TextDim,
        ),
    ) { Text((if (selected) "✓ " else "") + text, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
}
