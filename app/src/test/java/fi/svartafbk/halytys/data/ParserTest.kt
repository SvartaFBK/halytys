package fi.svartafbk.halytys.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParserTest {
    private val s = Settings()

    @Test
    fun basicMessage() {
        val a = parseAlarm("421; C; 17:37:09_25.10.2026; Mustion Ruukinkatu / Svartå Bruksgata, Raasepori; RLU701, RLU771")
        assertNotNull(a); a!!
        assertEquals("421", a.code)
        assertEquals("C", a.urgency)
        assertEquals("20261025-173709", a.id)
        assertEquals("Mustion Ruukinkatu / Svartå Bruksgata, Raasepori", a.address)
        assertEquals("Mustion Ruukinkatu, Raasepori", a.navAddress)
        assertEquals(listOf("RLU701", "RLU771"), a.units)
        assertEquals("", a.extraText)
        assertTrue(isRelevant(a, s))
    }

    @Test
    fun extraTextAndSeveralUnitFields() {
        val a = parseAlarm("402; B; 08:05:00_01.12.2026; Karjaantie X Pohjantie, Raasepori; Savua ikkunasta; RLU701, RLU771; ELU31 PLU1")!!
        assertEquals("Savua ikkunasta", a.extraText)
        assertEquals("Karjaantie & Pohjantie, Raasepori", a.navAddress)
        assertEquals(listOf("RLU701", "RLU771", "ELU31", "PLU1"), a.units)
        val g = groupedUnits(a.units, s)
        assertEquals(listOf("RLU771"), g[UnitGroup.OWN])
        assertEquals(listOf("RLU701"), g[UnitGroup.IMPORTANT])
        assertEquals(listOf("ELU31"), g[UnitGroup.EMS])
        assertEquals(listOf("PLU1"), g[UnitGroup.POLICE])
    }

    @Test
    fun ownUnitMatchedWhole() {
        val a = parseAlarm("203; A; 10:00:00_01.01.2027; Testitie 1, Raasepori; RLU779, RVS31")!!
        assertFalse(isRelevant(a, s)) // RLU779 ei ole RLU7793
        assertEquals(UnitGroup.RESCUE, unitGroup("RVS31", s))
        assertEquals(UnitGroup.FACTORY, unitGroup("IR1", s))
        val t = parseAlarm("203; A; 10:00:00_01.01.2027; Testitie 1, Raasepori; RLU779", fromTest = true)!!
        assertTrue(isRelevant(t, s))
    }

    @Test
    fun notAnAlarm() {
        assertNull(parseAlarm("Hei, harjoitukset huomenna klo 18"))
    }

    @Test
    fun phoneNumbers() {
        assertTrue(sameNumber("+358400112327", "0400112327"))
        assertFalse(sameNumber("+358400112327", "+358400112326"))
    }

    @Test
    fun strengthBoxes() {
        val m = listOf(
            Member("A", "A", ry = true, sa = true), Member("B", "B", sa = true), Member("C", "C"),
            Member("D", "D", pi = true), Member("E", "E", noApp = true),
        )
        val r = mapOf("A" to Resp.ON_TIME, "B" to Resp.ON_TIME, "C" to Resp.ON_TIME, "D" to Resp.LATE, "E" to Resp.ON_TIME)
        val boxes = computeBoxes(m, r, "402", s)
        assertEquals("VAHVUUS", boxes[0].label)
        assertEquals(3, boxes[0].onTime); assertEquals(1, boxes[0].late)
        assertEquals(BoxState.LATE_ONLY, boxes[0].state)
        assertEquals("3/4 (+1)", boxes[0].text)
        assertEquals(BoxState.OK, boxes[1].state)
        assertEquals("SAVUT", boxes[2].label)
        assertEquals(BoxState.OK, boxes[2].state)
        assertEquals("PINTA", computeBoxes(m, r, "221", s)[2].label)
    }

    @Test
    fun memberLinesAndSorting() {
        val list = sortMembers(parseMemberLines("TOMPPA SA RY\nBJÖRN SA PI KU\nBASTI SA KU\nCONSTA SA IPHONE"))
        assertEquals(listOf("BASTI", "BJÖRN", "CONSTA", "TOMPPA"), list.map { it.name })
        assertTrue(list[1].ku && list[1].pi)
        assertTrue(list[2].noApp)
    }

    @Test
    fun taskCodeNames() {
        assertEquals("Rakennuspalo; keskisuuri", codeName("402"))
        assertEquals("Ihmisen pelastaminen; pintapelastus", codeName("484"))
        assertEquals("", codeName("999"))
    }

    @Test
    fun truncatedIntersectionGetsMunicipality() {
        val a = parseAlarm("422; B; 22:34:17_22.12.2026; Åminnen kartanon tie X Valssaamontie / Åminne gårds väg X Valssaamo...; RLU37, RLU701, RLU7793")!!
        assertEquals("Åminnen kartanon tie & Valssaamontie, Raasepori", navigationAddress(a.address, "Raasepori"))
        assertTrue(isRelevant(a, s))
        assertEquals("Mustion Ruukinkatu, Raasepori", navigationAddress("Mustion Ruukinkatu / Svartå Bruksgata, Raasepori", "Lohja"))
    }

    @Test
    fun guestBrigades() {
        val g = s.copy(guestBrigades = listOf("VIRKKALA, RLU631, RLU633", "KARJAA, RLU731, RLU733"))
        val v = parseAlarm("402; B; 10:00:00_01.01.2027; Testitie 1, Lohja; RLU631, RLU701")!!
        assertEquals("VIRKKALA", guestBrigadeFor(v, g))
        assertFalse(isRelevant(v, g))
        val own = parseAlarm("402; B; 10:00:00_01.01.2027; Testitie 1, Raasepori; RLU731, RLU771")!!
        assertNull(guestBrigadeFor(own, g)) // oma yksikkö mukana = oma hälytys
        val none = parseAlarm("402; B; 10:00:00_01.01.2027; Testitie 1, Raasepori; RLU999")!!
        assertNull(guestBrigadeFor(none, g))
        assertEquals(listOf("RLU631"), groupedUnits(v.units, g)[UnitGroup.GUEST])
    }

    @Test
    fun guestNameWithSpace() {
        val g = s.copy(guestBrigades = listOf("Sappi TPK, IR151", "Virkkala, RLU631 RLU633"))
        val m = guestUnitMap(g)
        assertEquals("Sappi TPK", m["IR151"])
        assertEquals("Virkkala", m["RLU633"])
    }

    @Test
    fun guestPrefix() {
        val g = s.copy(guestBrigades = listOf("Virkkala, RLU63*", "Lohja tikas, RLU606"))
        assertEquals("Virkkala", guestNameFor("RLU637", g))
        assertEquals("Lohja tikas", guestNameFor("rlu606", g))
        assertNull(guestNameFor("RLU601", g))
        val a = parseAlarm("402; B; 10:00:00_01.01.2027; Testitie 1, Lohja; RLU639, RLU601")!!
        assertEquals("Virkkala", guestBrigadeFor(a, g))
    }
}
