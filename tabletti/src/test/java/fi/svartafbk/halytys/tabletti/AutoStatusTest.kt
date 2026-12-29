package fi.svartafbk.halytys.tabletti

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoStatusTest {
    private val station = 60.1700 to 23.8600
    private val target = 60.1900 to 23.9000

    @Test
    fun departureBySpeedInYard() {
        val a = AutoStatus()
        val st = mutableMapOf<String, Long>()
        // pihalla pyöriminen hitaasti: ei vielä
        assertNull(a.update(Fix(60.1701, 23.8601, 2f, 0), st, station, target, true))
        // yli 10 km/h 4 s
        assertNull(a.update(Fix(60.1702, 23.8602, 3.5f, 10_000), st, station, target, true))
        assertEquals(AutoAction.Set("matkalla", 10_000), a.update(Fix(60.1703, 23.8603, 4f, 14_000), st, station, target, true))
    }

    @Test
    fun arrivedExactAndReturn() {
        val a = AutoStatus()
        val st = mutableMapOf("matkalla" to 0L)
        a.update(Fix(target.first, target.second, 10f, 290_000), st, station, target, true)
        assertNull(a.update(Fix(target.first, target.second, 0f, 300_000), st, station, target, true))
        assertEquals(AutoAction.Set("kohteessa", 300_000), a.update(Fix(target.first, target.second, 0f, 326_000), st, station, target, true))
        st["kohteessa"] = 300_000
        a.update(Fix(60.18, 23.88, 12f, 1_990_000), st, station, target, true)
        assertNull(a.update(Fix(station.first, station.second, 0f, 2_000_000), st, station, target, true))
        assertEquals(AutoAction.Set("asemalla", 2_000_000), a.update(Fix(station.first, station.second, 0f, 2_061_000), st, station, target, true))
    }

    @Test
    fun inexactAsks() {
        val a = AutoStatus()
        val st = mutableMapOf("matkalla" to 0L)
        a.update(Fix(target.first, target.second, 10f, 100_000), st, station, target, false)
        assertNull(a.update(Fix(target.first, target.second, 0f, 110_000), st, station, target, false))
        assertEquals(AutoAction.AskArrived(110_000), a.update(Fix(target.first, target.second, 0f, 171_000), st, station, target, false))
        assertNull(a.update(Fix(target.first, target.second, 0f, 180_000), st, station, target, false)) // ei kysytä uudelleen
    }

    @Test
    fun houseNumber() {
        assertTrue(hasHouseNumber("Koivukummuntie 1, Raasepori"))
        assertFalse(hasHouseNumber("Eteläinen Salontie, Raasepori"))
    }
}
