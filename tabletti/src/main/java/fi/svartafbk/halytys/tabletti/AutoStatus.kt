package fi.svartafbk.halytys.tabletti

/** Sijaintipiste: leveys, pituus, nopeus m/s, aika ms, tarkkuus m. */
data class Fix(val lat: Double, val lon: Double, val speed: Float, val at: Long, val acc: Float = 5f)

/** Epätarkempia pisteitä ei käytetä päätöksiin (esim. hallissa sijainti hyppii). */
const val MAX_ACC_M = 25f

fun distanceM(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double {
    val r = 6371000.0
    val dLat = Math.toRadians(bLat - aLat)
    val dLon = Math.toRadians(bLon - aLon)
    val h = Math.sin(dLat / 2).let { it * it } +
        Math.cos(Math.toRadians(aLat)) * Math.cos(Math.toRadians(bLat)) * Math.sin(dLon / 2).let { it * it }
    return 2 * r * Math.asin(Math.sqrt(h))
}

/** Mitä automatiikka haluaa tehdä. */
sealed class AutoAction {
    /** Merkitse status tähän aikaan. */
    data class Set(val key: String, val at: Long) : AutoAction()
    /** Kysy "Kohteessa?" alaslaskennalla; pysähdys alkoi hetkellä [stopAt]. */
    data class AskArrived(val stopAt: Long) : AutoAction()
}

/**
 * Automaattiset statukset suunnitelman mukaan. Käsin painettu status voittaa aina.
 *  - Matkalla: yli 10 km/h vähintään 4 s, tai auto on yli 300 m asemalta.
 *  - Kohteessa: pysähdyksissä 25 s alle 300 m tarkasta kohteesta. Epätarkalla osoitteella tai jos auto
 *    seisoo minuutin muualla kuin asemalla, kysytään "Kohteessa?" (alaslaskenta, Peruuta).
 *  - Asemalla: aikaisintaan 5 min lähdön jälkeen auto seisoo minuutin alle 150 m asemalta.
 *  - Vapaa: aina käsin.
 */
class AutoStatus {
    private var fastSince: Long? = null
    private var fastFrom: Fix? = null
    private var farCount = 0
    private var startedAtStation: Boolean? = null  // oliko auto asemalla hälytyksen tullessa
    private var movedAfterDeparture = false        // onko auto liikkunut Matkalla-statuksen jälkeen
    private var stillSince: Long? = null
    private var askedForStop: Long? = null   // tähän pysähdykseen on jo kysytty

    fun update(
        f: Fix, status: Map<String, Long>,
        station: Pair<Double, Double>?, target: Pair<Double, Double>?, targetExact: Boolean,
    ): AutoAction? {
        if (f.acc > MAX_ACC_M) return null // hyppivä sijainti: ei päätöksiä
        if (f.speed > 2.8f) { if (fastSince == null) { fastSince = f.at; fastFrom = f } } else { fastSince = null; fastFrom = null }
        val still = f.speed < 1.5f
        if (!still) { stillSince = null; askedForStop = null } else if (stillSince == null) stillSince = f.at
        val stillFor = stillSince?.let { f.at - it } ?: 0L
        val fromStation = station?.let { distanceM(it.first, it.second, f.lat, f.lon) }

        if (startedAtStation == null && fromStation != null) startedAtStation = fromStation < 150
        val dep = status["matkalla"]
        if (dep != null && f.speed > 2.8f) movedAfterDeparture = true
        if (dep == null) {
            // Nopeus yli 10 km/h 4 s JA auto on oikeasti siirtynyt vähintään 10 m (ei pelkkää GPS-kohinaa).
            val from = fastFrom
            // Asemalta lähdettäessä vähennetään 18 s (videolta mitattu): hallista ulos ajaessa GPS ei vielä näe liikettä.
            fastSince?.let { if (f.at - it >= 4_000 && from != null && distanceM(from.lat, from.lon, f.lat, f.lon) >= 10)
                return AutoAction.Set("matkalla", if (startedAtStation == true) it - 18_000 else it) }
            // Varalla: auto lähti asemalta ja on nyt yli 300 m päässä (kaksi peräkkäistä tarkkaa pistettä).
            // Jos auto oli hälytyksen tullessa jo muualla (esim. edellisellä keikalla), vain nopeus ratkaisee.
            farCount = if (startedAtStation == true && fromStation != null && fromStation > 300) farCount + 1 else 0
            if (farCount >= 2) return AutoAction.Set("matkalla", f.at)
            return null
        }
        val stop = stillSince
        if (!status.containsKey("kohteessa") && stop != null) {
            val toTarget = target?.let { distanceM(it.first, it.second, f.lat, f.lon) }
            if (targetExact && toTarget != null && toTarget < 300 && stillFor >= 25_000) return AutoAction.Set("kohteessa", stop)
            val atStation = fromStation != null && fromStation < 150
            // Kysytään vain, jos auto on oikeasti ajanut Matkalla-statuksen jälkeen (ei paikallaan seistessä).
            if (!atStation && movedAfterDeparture && stillFor >= 60_000 && askedForStop != stop) {
                askedForStop = stop
                return AutoAction.AskArrived(stop)
            }
        }
        if (!status.containsKey("asemalla") && fromStation != null && f.at - dep > 5 * 60_000 &&
            fromStation < 150 && stillFor >= 60_000 && stop != null
        ) return AutoAction.Set("asemalla", stop)
        return null
    }
}

/** Onko osoitteessa talonumero (ensimmäisessä osassa numero). Ilman sitä osoite on epätarkka. */
fun hasHouseNumber(address: String): Boolean =
    address.substringBefore(',').substringBefore('/').any { it.isDigit() }
