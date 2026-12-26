package fi.svartafbk.johtaja

import fi.svartafbk.halytys.data.parseAlarm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LeaderTest {
    @Test
    fun rows() {
        val raw = "402; B; 10:00:00_01.01.2027; Testitie 1, Raasepori; RLU771, RLU37; 0 varotietoa; Maija Esimerkki; +358401234567; Ilmoituksen tiedot: savua näkyy, asukkaat ulkona"
        val a = parseAlarm(raw)!!
        val r = leaderRows(a)
        assertEquals("Osoite", r[0].label)
        assertEquals(listOf("Varotiedot", "Ilmoittaja", "Ilmoittajan puhelin", "Ilmoituksen tiedot"), r.drop(1).map { it.label })
        assertTrue(r[3].phone)
        assertEquals("savua näkyy, asukkaat ulkona", r[4].value)
        assertEquals(listOf("RLU771", "RLU37"), a.units)
    }
}
