package fi.svartafbk.halytys.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fi.svartafbk.halytys.alarm.AlarmCenter
import fi.svartafbk.halytys.data.DeviceInfo
import fi.svartafbk.halytys.data.Member
import fi.svartafbk.halytys.data.Prefs
import fi.svartafbk.halytys.data.Repo
import fi.svartafbk.halytys.data.Settings
import fi.svartafbk.halytys.data.formatClock
import fi.svartafbk.halytys.data.parseAlarm
import fi.svartafbk.halytys.data.parseMemberLines
import kotlinx.coroutines.launch

private enum class AdminTab(val title: String) { DEVICES("Laitteet"), MEMBERS("Jäsenet"), SETTINGS("Asetukset"), HISTORY("Historia") }

@Composable
fun AdminScreen(prefs: Prefs) {
    var tab by remember { mutableStateOf(AdminTab.DEVICES) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            AdminTab.entries.forEach { t ->
                Text(
                    t.title, color = if (t == tab) Color.White else C.TextDim,
                    fontWeight = if (t == tab) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.weight(1f).clickable { tab = t }
                        .background(if (t == tab) C.Card else Color.Transparent, RoundedCornerShape(8.dp))
                        .padding(vertical = 10.dp, horizontal = 6.dp),
                )
            }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when (tab) {
                AdminTab.DEVICES -> DevicesTab()
                AdminTab.MEMBERS -> MembersTab()
                AdminTab.SETTINGS -> SettingsTab(prefs)
                AdminTab.HISTORY -> HistoryTab(prefs)
            }
        }
    }
}

@Composable
private fun DevicesTab() {
    var devices by remember { mutableStateOf<List<DeviceInfo>>(emptyList()) }
    var members by remember { mutableStateOf<List<Member>>(emptyList()) }
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        val a = Repo.listenDevices { devices = it }
        val b = Repo.listenMembers { members = it }
        onDispose { a.remove(); b.remove() }
    }
    // Auton tabletilla ja iPhone-sivulla on oma versionsa, joten niitä ei verrata puhelinten versioon.
    val phones = devices.filter { !it.requestedName.startsWith("TABLETTI") && !it.versionName.startsWith("iPhone") }
    val newest = maxOf(phones.maxOfOrNull { it.versionCode } ?: 0, fi.svartafbk.halytys.BuildConfig.VERSION_CODE)
    val old = phones.filter { it.approved && it.versionCode < newest }
    Text("Hyväksy uudet puhelimet ja liitä ne jäseneen.", color = C.TextDim)
    val active = devices.filter { it.approved && it.memberId.isNotEmpty() }.map { it.memberId }.toSet().size
    val pending = devices.count { !it.approved }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CountBox("Aktiivisia jäseniä", "$active / ${members.size}", C.Green, Modifier.weight(1f))
        CountBox("Odottaa hyväksyntää", "$pending", if (pending > 0) C.Yellow else C.Grey, Modifier.weight(1f))
    }
    Text(
        if (old.isEmpty()) "Kaikilla uusin versio (0.1.$newest)."
        else "Vanha versio: " + old.joinToString(", ") { it.memberId.ifEmpty { it.requestedName } },
        color = if (old.isEmpty()) C.Green else C.Yellow, fontWeight = FontWeight.Bold,
    )
    devices.forEach { d ->
        var pick by remember(d.uid) { mutableStateOf(d.memberId.ifEmpty { d.requestedName }) }
        var admin by remember(d.uid) { mutableStateOf(d.admin) }
        var open by remember(d.uid) { mutableStateOf(false) }
        var confirmRemove by remember(d.uid) { mutableStateOf(false) }
        Column(
            Modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(10.dp)).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                (if (d.approved) "✓ " else "Odottaa: ") + d.requestedName +
                    (if (d.memberId.isNotEmpty() && d.memberId != d.requestedName) " → ${d.memberId}" else "") +
                    (if (d.admin) " (ylläpitäjä)" else "") +
                    (if (d.approved) "  ·  " + d.versionName.ifEmpty { "versio ?" } else ""),
                color = if (d.approved) Color.White else C.Yellow, fontWeight = FontWeight.Bold,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (d.requestedName.startsWith("TABLETTI")) Text("Auton tabletti (ei jäsentä)", color = C.TextDim, modifier = Modifier.weight(1f))
                else Text("Jäsen: $pick", color = Color.White, modifier = Modifier.weight(1f).clickable { open = !open })
                Checkbox(checked = admin, onCheckedChange = { admin = it })
                Text("Ylläpito", color = C.TextDim, fontSize = 13.sp)
            }
            if (open) {
                members.chunked(4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { m ->
                            TextButton(onClick = { pick = m.id; open = false }) {
                                Text(m.name, color = if (m.id == pick) C.Green else Color.White, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    // Auton tabletti hyväksytään ilman jäsentä.
                    onClick = { scope.launch { try { Repo.approveDevice(d.uid, if (d.requestedName.startsWith("TABLETTI")) "" else pick, admin) } catch (_: Exception) {} } },
                    enabled = d.requestedName.startsWith("TABLETTI") || members.any { it.id == pick },
                ) { Text(if (d.approved) "Tallenna" else "Hyväksy") }
                Button(
                    onClick = { confirmRemove = true },
                    colors = ButtonDefaults.buttonColors(containerColor = C.Grey),
                ) { Text("Poista") }
            }
            // Poisto vaatii vahvistuksen, ettei ketään tipu pois vahingossa.
            if (confirmRemove) {
                Text(
                    "Poistetaanko ${d.memberId.ifEmpty { d.requestedName }}? Puhelin ei enää saa tietoja, ja se pitää rekisteröidä uudelleen.",
                    color = C.Yellow, fontWeight = FontWeight.Bold,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { confirmRemove = false; scope.launch { try { Repo.removeDevice(d.uid) } catch (_: Exception) {} } },
                        colors = ButtonDefaults.buttonColors(containerColor = C.Red),
                    ) { Text("Kyllä, poista") }
                    Button(onClick = { confirmRemove = false }, colors = ButtonDefaults.buttonColors(containerColor = C.Grey)) { Text("Peruuta") }
                }
            }
        }
    }
}

@Composable
private fun MembersTab() {
    var text by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        val reg = Repo.listenMembers { list ->
            if (!loaded) {
                text = list.joinToString("\n") { m ->
                    listOfNotNull(m.name, "SA".takeIf { m.sa }, "PI".takeIf { m.pi }, "RY".takeIf { m.ry },
                        "KU".takeIf { m.ku }, "IPHONE".takeIf { m.noApp }).joinToString(" ")
                }
                loaded = true
            }
        }
        onDispose { reg.remove() }
    }
    Text(
        "Yksi jäsen per rivi: kutsumanimi ja pätevyydet. Esim. \"BASTI SA KU\". " +
            "SA = savusukeltaja, PI = pinturi, RY = ryhmänjohtaja, KU = kuljettaja, IPHONE = ei sovellusta.",
        color = C.TextDim, fontSize = 14.sp,
    )
    OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 300.dp))
    Button(onClick = {
        val list = parseMemberLines(text)
        scope.launch {
            status = try { Repo.saveMembers(list); "Tallennettu: ${list.size} jäsentä" } catch (e: Exception) { "Virhe: ${e.message}" }
        }
    }) { Text("Tallenna jäsenlista") }
    if (status.isNotEmpty()) Text(status, color = C.Green)
}

@Composable
private fun SettingsTab(prefs: Prefs) {
    val ctx = LocalContext.current
    val s0 = remember { prefs.settings }
    var nums by remember { mutableStateOf(s0.alarmNumbers.joinToString(", ")) }
    var tests by remember { mutableStateOf(s0.testNumbers.joinToString(", ")) }
    var own by remember { mutableStateOf(s0.ownUnits.joinToString(", ")) }
    var imp by remember { mutableStateOf(s0.importantUnits.joinToString(", ")) }
    var pinta by remember { mutableStateOf(s0.pintaCodes.joinToString(", ")) }
    var thr by remember { mutableStateOf("${s0.thrStrength} ${s0.thrRy} ${s0.thrSa} ${s0.thrPi}") }
    var hold by remember { mutableStateOf(s0.holdSeconds.toString()) }
    var muni by remember { mutableStateOf(s0.defaultMunicipality) }
    var testMsg by remember { mutableStateOf(s0.testMessage) }
    var guests by remember { mutableStateOf(s0.guestBrigades.joinToString("\n")) }
    var confirmTest by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun list(t: String) = t.split(',', ' ', ';').map { it.trim() }.filter { it.isNotEmpty() }

    Field("Hälytysnumerot", nums) { nums = it }
    Field("Testinumerot", tests) { tests = it }
    Field("Omat yksiköt", own) { own = it }
    Field("Tärkeät yksiköt", imp) { imp = it }
    Field("PINTA-koodit (muut koodit: SAVUT)", pinta) { pinta = it }
    Field("Rajat: VAHVUUS JOHTO SAVUT PINTA", thr) { thr = it }
    Field("Hiljennyksen pitoaika (s)", hold) { hold = it }
    Field("Oletuskunta navigointiin (jos osoitteesta puuttuu)", muni) { muni = it }
    Field("Testihälytyksen viesti ({AIKA} = lähetyshetki)", testMsg) { testMsg = it }
    Text("Vieraat palokunnat: rivi per palokunta, ensin nimi ja sitten yksiköt. Esim. VIRKKALA, RLU631, RLU633 tai VIRKKALA, RLU63* (tähti = kaikki RLU63-alkuiset)", color = C.TextDim, fontSize = 14.sp)
    OutlinedTextField(value = guests, onValueChange = { guests = it }, label = { Text("Vieraat palokunnat") },
        modifier = Modifier.fillMaxWidth().heightIn(min = 110.dp))
    Button(onClick = {
        val t = list(thr).mapNotNull { it.toIntOrNull() }
        val s = Settings(
            alarmNumbers = list(nums), testNumbers = list(tests),
            ownUnits = list(own).map { it.uppercase() }, importantUnits = list(imp).map { it.uppercase() },
            thrStrength = t.getOrElse(0) { 4 }, thrRy = t.getOrElse(1) { 1 },
            thrSa = t.getOrElse(2) { 2 }, thrPi = t.getOrElse(3) { 2 },
            pintaCodes = list(pinta), holdSeconds = hold.toIntOrNull() ?: 5,
            defaultMunicipality = muni.trim(),
            testMessage = testMsg.trim(),
            guestBrigades = guests.lines().map { it.trim() }.filter { it.isNotEmpty() },
        )
        prefs.settings = s
        scope.launch { status = try { Repo.saveSettings(s); "Tallennettu kaikille" } catch (e: Exception) { "Virhe: ${e.message}" } }
    }) { Text("Tallenna asetukset") }
    if (status.isNotEmpty()) Text(status, color = C.Green)

    Text("Testihälytys kaikille hyväksytyille puhelimille (ei tekstiviestiä):", color = C.TextDim, modifier = Modifier.padding(top = 16.dp))
    if (!confirmTest) {
        Button(onClick = { confirmTest = true }, colors = ButtonDefaults.buttonColors(containerColor = C.Red)) {
            Text("Lähetä testihälytys kaikille")
        }
    } else {
        Text("Hälytys soi kaikkien puhelimissa. Lähetetäänkö?", color = Color.White, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                confirmTest = false
                scope.launch {
                    status = try { Repo.sendTestAlarm(testMsg.trim(), prefs.memberId); "Testihälytys lähetetty" } catch (e: Exception) { "Virhe: ${e.message}" }
                }
            }, colors = ButtonDefaults.buttonColors(containerColor = C.Red)) { Text("Kyllä, lähetä") }
            Button(onClick = { confirmTest = false }, colors = ButtonDefaults.buttonColors(containerColor = C.Grey)) { Text("Peruuta") }
        }
    }

    Text("Kokeilu omassa puhelimessa (ei lähetä tekstiviestiä):", color = C.TextDim, modifier = Modifier.padding(top = 16.dp))
    Button(onClick = {
        val now = java.time.ZonedDateTime.now(java.time.ZoneId.of("Europe/Helsinki"))
        val hake = now.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss_dd.MM.yyyy"))
        parseAlarm("402; B; $hake; Testikatu 1 / Testgatan 1, Raasepori; KOKEILU; RLU771, RLU701, ELU31", fromTest = true)
            ?.let { AlarmCenter.newAlarm(ctx, it) }
    }, colors = ButtonDefaults.buttonColors(containerColor = C.Grey)) { Text("Paikallinen testihälytys") }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun HistoryTab(prefs: Prefs) {
    var list by remember { mutableStateOf(prefs.history()) }
    Text("Historia on tallessa vain tässä puhelimessa.", color = C.TextDim)
    Button(
        onClick = { prefs.clearHistory(); list = emptyList() },
        colors = ButtonDefaults.buttonColors(containerColor = C.Red),
    ) { Text("Tyhjennä historia") }
    list.forEach { a ->
        Column(Modifier.fillMaxWidth().background(C.Card, RoundedCornerShape(8.dp)).padding(10.dp)) {
            Text("${a.hakeRaw.ifEmpty { formatClock(a.receivedAt) }}  ${a.code} ${a.urgency}", color = Color.White, fontWeight = FontWeight.Bold)
            Text(a.address, color = Color.White)
            if (a.extraText.isNotBlank()) Text(a.extraText, color = C.TextDim, fontSize = 14.sp)
            Text(a.units.joinToString(", "), color = C.TextDim, fontSize = 13.sp)
        }
    }
}

@Composable
private fun CountBox(label: String, value: String, color: Color, modifier: Modifier) {
    Column(
        modifier.background(C.Card, RoundedCornerShape(10.dp)).border(2.dp, color, RoundedCornerShape(10.dp)).padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(label, color = C.TextDim, fontSize = 13.sp)
    }
}
