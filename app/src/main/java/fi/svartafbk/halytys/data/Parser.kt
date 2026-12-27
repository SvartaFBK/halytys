package fi.svartafbk.halytys.data

import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val HAKE_RE = Regex("""(\d{1,2}):(\d{2}):(\d{2})_(\d{1,2})\.(\d{1,2})\.(\d{4})""")
private val UNIT_RE = Regex("""^[A-ZÅÄÖ]{1,5}\d{1,6}$""")
private val ZONE: ZoneId = ZoneId.of("Europe/Helsinki")

fun alarmIdFromHake(hake: String): String? {
    val m = HAKE_RE.find(hake) ?: return null
    val (h, mi, s, d, mo, y) = m.destructured
    return "%s%02d%02d-%02d%s%s".format(y, mo.toInt(), d.toInt(), h.toInt(), mi, s)
}

fun hakeToMillis(hake: String): Long? {
    val m = HAKE_RE.find(hake) ?: return null
    val (h, mi, s, d, mo, y) = m.destructured
    return try {
        LocalDateTime.of(y.toInt(), mo.toInt(), d.toInt(), h.toInt(), mi.toInt(), s.toInt())
            .atZone(ZONE).toInstant().toEpochMilli()
    } catch (e: Exception) {
        null
    }
}

private fun isUnitList(field: String): Boolean {
    val tokens = field.split(',', ' ').map { it.trim() }.filter { it.isNotEmpty() }
    return tokens.isNotEmpty() && tokens.all { UNIT_RE.matches(it.uppercase()) }
}

private fun unitTokens(field: String): List<String> =
    field.split(',', ' ').map { it.trim().uppercase() }.filter { it.isNotEmpty() }

/**
 * Tulkitsee HÄKE-viestin, esim.
 * "421; C; 17:37:09_25.10.2026; Mustion Ruukinkatu / Svartå Bruksgata, Raasepori; RLU701, RLU771"
 * Palauttaa null, jos viesti ei näytä hälytykseltä.
 */
fun parseAlarm(raw: String, receivedAt: Long = System.currentTimeMillis(), fromTest: Boolean = false): Alarm? {
    val fields = raw.split(';').map { it.trim() }
    if (fields.size < 3) return null
    val timeIdx = fields.indexOfFirst { HAKE_RE.containsMatchIn(it) }
    if (timeIdx < 1) return null

    val codeField = fields[0]
    val code = Regex("""^\s*(\d{2,4})""").find(codeField)?.groupValues?.get(1) ?: codeField
    val urgency = if (timeIdx >= 2) fields[1] else ""
    val hakeRaw = HAKE_RE.find(fields[timeIdx])!!.value

    val rest = fields.drop(timeIdx + 1).filter { it.isNotEmpty() }
    val address = rest.firstOrNull { !isUnitList(it) } ?: ""
    val units = mutableListOf<String>()
    val extra = mutableListOf<String>()
    var addressTaken = false
    for (f in rest) {
        when {
            isUnitList(f) -> unitTokens(f).forEach { if (it !in units) units.add(it) }
            !addressTaken && f == address -> addressTaken = true
            else -> extra.add(f)
        }
    }

    return Alarm(
        raw = raw,
        code = code,
        codeField = codeField,
        urgency = urgency,
        hakeRaw = hakeRaw,
        hakeMillis = hakeToMillis(hakeRaw),
        address = address,
        navAddress = navigationAddress(address),
        extraText = extra.joinToString("\n"),
        units = units,
        receivedAt = receivedAt,
        fromTest = fromTest,
    )
}

/**
 * Navigointiin yksikielinen osoite: kaksikielisestä otetaan ensimmäinen kieliversio,
 * kunta perään, risteyksen X muutetaan &-merkiksi. Katkennut osoite menee sellaisenaan.
 */
fun navigationAddress(address: String, defaultMunicipality: String = ""): String {
    if (address.isBlank()) return ""
    val parts = address.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    val firstLang = { s: String -> s.split(" / ").first().split("/").first().trim() }
    val street = firstLang(parts.first())
        .replace(Regex("""\s+[xX]\s+"""), " & ")
    val muni = if (parts.size > 1) firstLang(parts.last()) else defaultMunicipality.trim()
    return if (muni.isNotEmpty() && muni != street) "$street, $muni" else street
}

fun unitGroup(unit: String, s: Settings): UnitGroup {
    val u = unit.uppercase()
    return when {
        s.ownUnits.any { it.equals(u, true) } -> UnitGroup.OWN
        s.importantUnits.any { it.equals(u, true) } -> UnitGroup.IMPORTANT
        u.startsWith("IR") -> UnitGroup.FACTORY
        u.startsWith("R") -> UnitGroup.RESCUE
        u.startsWith("E") -> UnitGroup.EMS
        u.startsWith("P") -> UnitGroup.POLICE
        else -> UnitGroup.OTHER
    }
}

fun groupedUnits(units: List<String>, s: Settings): Map<UnitGroup, List<String>> {
    return units.groupBy { u ->
        val g = unitGroup(u, s)
        if (g != UnitGroup.OWN && g != UnitGroup.IMPORTANT && guestNameFor(u, s) != null) UnitGroup.GUEST else g
    }.toSortedMap(compareBy { it.ordinal })
}

/**
 * Vieraan palokunnan nimi yksikölle. Tarkka tunnus menee ensin; "RLU63*" kattaa kaikki
 * RLU63-alkuiset (aseman numero on tunnuksen kaksi ensimmäistä numeroa).
 */
fun guestNameFor(unit: String, s: Settings): String? {
    val u = unit.trim().uppercase()
    guestUnitMap(s)[u]?.let { return it }
    return guestPrefixes(s).firstOrNull { (p, _) -> u.startsWith(p) }?.second
}

private fun guestPrefixes(s: Settings): List<Pair<String, String>> =
    guestUnitMap(s).filterKeys { it.endsWith("*") && it.length > 1 }
        .map { (k, v) -> k.dropLast(1) to v }.sortedByDescending { it.first.length }

/** Vieraiden palokuntien yksiköt: yksikkö → palokunnan nimi. */
fun guestUnitMap(s: Settings): Map<String, String> {
    val m = LinkedHashMap<String, String>()
    for (line in s.guestBrigades) {
        // Nimi on ensimmäinen pilkulla erotettu osa (voi sisältää välilyönnin, esim. "Sappi TPK").
        val parts = line.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size < 2) continue
        val name = parts[0]
        parts.drop(1).flatMap { it.split(' ') }.map { it.trim().uppercase() }.filter { it.isNotEmpty() }
            .forEach { u -> m.putIfAbsent(u, name) }
    }
    return m
}

fun hasOwnUnit(alarm: Alarm, s: Settings): Boolean =
    alarm.units.any { u -> s.ownUnits.any { it.equals(u, true) } }

/** Vieraan palokunnan nimi, jos viestissä ei ole omaa yksikköä mutta vieraan palokunnan yksikkö on. */
fun guestBrigadeFor(alarm: Alarm, s: Settings): String? {
    if (hasOwnUnit(alarm, s)) return null
    return alarm.units.firstNotNullOfOrNull { guestNameFor(it, s) }
}

/** Reagoidaanko viestiin: testinumerosta aina, muuten vain jos omat yksiköt ovat mukana. */
fun isRelevant(alarm: Alarm, s: Settings): Boolean =
    alarm.fromTest || alarm.units.any { u -> s.ownUnits.any { it.equals(u, true) } }

/** Vertaa puhelinnumeroita viimeisten 9 numeron perusteella (+358 / 0 -alku ei haittaa). */
fun sameNumber(a: String, b: String): Boolean {
    val da = a.filter { it.isDigit() }.takeLast(9)
    val db = b.filter { it.isDigit() }.takeLast(9)
    return da.length >= 6 && da == db
}

fun computeBoxes(members: List<Member>, responses: Map<String, Resp>, code: String, s: Settings): List<StrengthBox> {
    val active = members.filter { !it.noApp }
    fun count(pred: (Member) -> Boolean): Pair<Int, Int> {
        var on = 0; var late = 0
        for (m in active) if (pred(m)) when (responses[m.id]) {
            Resp.ON_TIME -> on++
            Resp.LATE -> late++
            else -> {}
        }
        return on to late
    }
    val all = count { true }
    val ry = count { it.ry }
    val third = if (code in s.pintaCodes) {
        val pi = count { it.pi }; StrengthBox("PINTA", pi.first, pi.second, s.thrPi)
    } else {
        val sa = count { it.sa }; StrengthBox("SAVUT", sa.first, sa.second, s.thrSa)
    }
    return listOf(
        StrengthBox("VAHVUUS", all.first, all.second, s.thrStrength),
        StrengthBox("JOHTO", ry.first, ry.second, s.thrRy),
        third,
    )
}

/** Kutsumanimet aakkosjärjestykseen suomalaisittain (Å, Ä, Ö lopussa). */
fun sortMembers(members: List<Member>): List<Member> {
    val c = java.text.Collator.getInstance(java.util.Locale("fi", "FI"))
    return members.sortedWith { a, b -> c.compare(a.name, b.name) }
}

/** Jäsenlistan liittäminen tekstinä: rivi per jäsen, esim. "BASTI SA KU" tai "CONSTA SA IPHONE". */
fun parseMemberLines(text: String): List<Member> =
    text.lines().map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { line ->
        val t = line.split(Regex("""[\s;,]+""")).filter { it.isNotEmpty() }
        if (t.isEmpty()) return@mapNotNull null
        val name = t[0].uppercase()
        val flags = t.drop(1).map { it.uppercase() }.toSet()
        Member(
            id = name, name = name,
            sa = "SA" in flags, pi = "PI" in flags, ry = "RY" in flags, ku = "KU" in flags,
            noApp = "IPHONE" in flags || "EI" in flags,
        )
    }

fun formatClock(millis: Long): String =
    java.time.Instant.ofEpochMilli(millis).atZone(ZONE).format(DateTimeFormatter.ofPattern("HH:mm:ss"))

fun formatElapsed(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%02d:%02d".format(s / 60, s % 60)
}
