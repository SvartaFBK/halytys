package fi.svartafbk.halytys.tabletti

/** Sijaintipiste: leveys, pituus, nopeus m/s, aika ms. */
data class Fix(val lat: Double, val lon: Double, val speed: Float, val at: Long)

fun distanceM(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
    val r = 6371000.0
    val dLat = Math.toRadians(bLat - aLat)
    val dLon = Math.toRadians(bLon - aLon)
    val h = Math.sin(dLat / 2).let { it * it } +
        Math.cos(Math.toRadians(aLat)) * Math.cos(Math.toRadians(bLat)) * Math.sin(dLon / 2).let { it * it }
    return 2 * r * Math.asin(Math.sqrt(h))
}

/**
 * Automaattiset statukset GPS:n perusteella. Käsin painettu status voittaa aina; automatiikka
 * merkitsee vain puuttuvan statuksen.
 *  - Matkalla: auto on liikkunut yli 150 m hälytyksen aikaisesta paikasta tai ajaa yli 20 km/h.
 *  - Kohteessa: Matkalla on merkitty, auto on alle 150 m kohteesta ja seisoo (alle 2 m/s) 20 s.
 *  - Asemalla: Matkalla on merkitty, auto on palannut alle 100 m lähtöpaikasta, seisoo 60 s,
 *    ja lähdöstä on kulunut yli 5 min (ettei heti peruttu lähtö merkitse paluuta).
 */
class AutoStatus {
    private var home: Fix? = null          // paikka hälytyksen tullessa = yleensä asema
    private var stillSince: Long? = null

    fun reset() { home = null; stillSince = null }

    /** Palauttaa merkittävän statuksen avaimen tai null. */
    fun update(f: Fix, status: Map<String, Long>, target: Pair<Double, Double>?): String? {
        val h = home ?: f.also { home = it }
        val moving = f.speed > 2f
        stillSince = if (moving) null else (stillSince ?: f.at)
        val stillFor = stillSince?.let { f.at - it } ?: 0L
        val dep = status["matkalla"]
        if (dep == null) {
            val moved = distanceM(h.lat, h.lon, f.lat, f.lon)
            return if (moved > 150 || f.speed > 5.5f) "matkalla" else null
        }
        if (!status.containsKey("kohteessa") && target != null) {
            val d = distanceM(target.first, target.second, f.lat, f.lon)
            if (d < 150 && stillFor >= 20_000) return "kohteessa"
        }
        if (!status.containsKey("asemalla") && f.at - dep > 5 * 60_000) {
            val d = distanceM(h.lat, h.lon, f.lat, f.lon)
            if (d < 100 && stillFor >= 60_000) return "asemalla"
        }
        return null
    }
}
