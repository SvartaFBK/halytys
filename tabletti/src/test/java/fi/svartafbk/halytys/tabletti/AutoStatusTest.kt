package fi.svartafbk.halytys.tabletti

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoStatusTest {
    private val station = 60.1700 to 23.8600
    private val target = 60.1900 to 23.9000

    @Test
    fun flow() {
        val a = AutoStatus()
        var st = mutableMapOf<String, Long>()
        assertNull(a.update(Fix(station.first, station.second, 0f, 0), st, target))
        // liikkeelle
        assertEquals("matkalla", a.update(Fix(60.1720, 23.8600, 8f, 60_000), st, target))
        st["matkalla"] = 60_000
        // kohteessa, seisoo 25 s
        assertNull(a.update(Fix(target.first, target.second, 0f, 300_000), st, target))
        assertEquals("kohteessa", a.update(Fix(target.first, target.second, 0f, 325_000), st, target))
        st["kohteessa"] = 325_000
        // ajo takaisin asemalle, sitten seisoo 70 s
        assertNull(a.update(Fix(60.1800, 23.8800, 12f, 1_990_000), st, target))
        assertNull(a.update(Fix(station.first, station.second, 0f, 2_000_000), st, target))
        assertEquals("asemalla", a.update(Fix(station.first, station.second, 0f, 2_070_000), st, target))
    }

    @Test
    fun noReturnRightAfterDeparture() {
        val a = AutoStatus()
        val st = mutableMapOf("matkalla" to 0L)
        a.update(Fix(station.first, station.second, 0f, 0), st, target)
        assertNull(a.update(Fix(station.first, station.second, 0f, 120_000), st, target))
    }
}
