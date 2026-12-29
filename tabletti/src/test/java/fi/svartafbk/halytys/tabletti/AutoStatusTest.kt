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
        assertEquals(AutoAction.Set("matkalla", -10_000), a.update(Fix(60.1703, 23.8603, 4f, 14_000), st, station, target, true)) // asemalta: -20 s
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

    @Test
    fun noisyIndoorIgnored() {
        val a = AutoStatus()
        val st = mutableMapOf<String, Long>()
        // hallissa: epätarkka piste hyppää ja näyttää nopeutta
        assertNull(a.update(Fix(60.1700, 23.8600, 4f, 0, acc = 60f), st, station, target, true))
        assertNull(a.update(Fix(60.1710, 23.8620, 5f, 5_000, acc = 80f), st, station, target, true))
        // tarkka piste mutta paikallaan nopeus-kohinasta huolimatta (ei siirtymää)
        assertNull(a.update(Fix(60.1700, 23.8600, 3f, 6_000), st, station, target, true))
        assertNull(a.update(Fix(60.17001, 23.86001, 3f, 11_000), st, station, target, true))
    }

    @Test
    fun standingElsewhereNoAutoDeparture() {
        val a = AutoStatus()
        val st = mutableMapOf<String, Long>()
        // auto seisoo 2 km asemalta, kun hälytys tulee: ei Matkalla-statusta ennen kuin se lähtee liikkeelle
        assertNull(a.update(Fix(60.1900, 23.8600, 0f, 0), st, station, target, true))
        assertNull(a.update(Fix(60.1900, 23.8600, 0f, 5_000), st, station, target, true))
        assertNull(a.update(Fix(60.1900, 23.8600, 0f, 70_000), st, station, target, true))
    }

    @Test
    fun noArrivalQuestionWithoutDriving() {
        val a = AutoStatus()
        val st = mutableMapOf("matkalla" to 0L)
        assertNull(a.update(Fix(60.1900, 23.8600, 0f, 0), st, station, target, false))
        assertNull(a.update(Fix(60.1900, 23.8600, 0f, 70_000), st, station, target, false))
    }
}
