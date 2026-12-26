package fi.svartafbk.johtaja

import fi.svartafbk.halytys.data.Alarm

/** Yksi näytettävä rivi: otsikko (voi olla tyhjä) ja sisältö. */
data class Row(val label: String, val value: String, val phone: Boolean = false)

private val PHONE_RE = Regex("""^\+?[\d\s\-]{7,}$""")

/**
 * Johtajan viestin lisäkentät yksiköiden jälkeen, järjestyksessä:
 * varotiedot; ilmoittajan nimi; ilmoittajan puhelin; Ilmoituksen tiedot: vapaa teksti.
 * Otsikot päätellään sisällöstä, joten puuttuva kenttä ei sotke muita.
 */
fun leaderRows(a: Alarm): List<Row> {
    val out = mutableListOf<Row>()
    if (a.address.isNotBlank()) out.add(Row("Osoite", a.address))
    val extras = a.extraText.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val phoneIdx = extras.indexOfFirst { PHONE_RE.matches(it) }
    extras.forEachIndexed { i, f ->
        val lower = f.lowercase()
        out.add(
            when {
                "varotie" in lower -> Row("Varotiedot", f)
                lower.startsWith("ilmoituksen tiedot") ->
                    Row("Ilmoituksen tiedot", f.substringAfter(':', "").trim().ifEmpty { f })
                i == phoneIdx -> Row("Ilmoittajan puhelin", f, phone = true)
                phoneIdx >= 0 && i == phoneIdx - 1 -> Row("Ilmoittaja", f)
                else -> Row("", f)
            }
        )
    }
    return out
}
