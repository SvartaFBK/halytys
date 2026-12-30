package fi.svartafbk.halytys.tabletti

import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.os.Looper
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.maps.android.compose.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Geokoodauksen tulos: piste ja onko se tarkka (oikea katu ja talonumero). */
data class Place(val pos: LatLng, val exact: Boolean)

/** Kunnat ja niiden taajamat/postitoimipaikat molemmilla kielillä. */
private val AREAS = mapOf(
    "raasepori" to listOf("raasepori", "raseborg", "tammisaari", "ekenäs", "karjaa", "karis", "pohja", "pojo", "mustio", "svartå",
        "tenhola", "tenala", "snappertuna", "fiskari", "fiskars", "bromarv", "ekenäs skärgård"),
    "inkoo" to listOf("inkoo", "ingå", "degerby"),
    "lohja" to listOf("lohja", "lojo", "karjalohja", "karislojo", "sammatti", "nummi", "virkkala", "virkby"),
    "siuntio" to listOf("siuntio", "sjundeå"),
    "hanko" to listOf("hanko", "hangö"),
)

/** Osoitteen kunnan kaikki nimet; tuntematon kunta pelkällä omalla nimellään. */
private fun areaNames(municipality: String): List<String> {
    val m = municipality.lowercase().trim()
    return AREAS.values.firstOrNull { m in it } ?: listOf(m)
}

private fun norm(t: String) = t.lowercase().replace(Regex("[^a-zåäö0-9]"), "")

/**
 * Osoite kartan pisteeksi tabletissa itsessään (Androidin Geocoder). Palvelimelle ei lähetetä mitään.
 * Hyväksytään vain tulos, jonka kadunnimi täsmää: pelkkä kunnan keskusta ei kelpaa, ettei merkki johda harhaan.
 */
@Suppress("DEPRECATION")
suspend fun geocodePlace(ctx: Context, address: String): Place? = withContext(Dispatchers.IO) {
    if (address.isBlank() || !Geocoder.isPresent()) return@withContext null
    val streetPart = address.substringBefore(',').trim()
    val streetName = norm(streetPart.replace(Regex("\\s*\\d.*$"), ""))
    val rest = address.substringAfter(',', "").trim()
    val queries = linkedSetOf(address)
    // Raasepori/Raseborg ja Mustio/Svartå: kokeillaan myös toisella kielellä.
    listOf("Raasepori" to "Raseborg", "Mustio" to "Svartå", "Tammisaari" to "Ekenäs", "Karjaa" to "Karis").forEach { (fi, sv) ->
        if (rest.contains(fi, true)) queries.add(address.replace(fi, sv, true))
        if (rest.contains(sv, true)) queries.add(address.replace(sv, fi, true))
    }
    for (loc in listOf(java.util.Locale("fi", "FI"), java.util.Locale("sv", "FI"))) {
        for (q in queries) {
            val list = try { Geocoder(ctx, loc).getFromLocationName(q, 5) } catch (_: Exception) { null } ?: continue
            // Kadunnimen lisäksi kunnan pitää täsmätä (esim. "Salontie, Raasepori" ei saa osua Perniöön).
            val names = rest.substringAfterLast(' ').takeIf { rest.isNotBlank() }?.let { areaNames(it) } ?: emptyList()
            val hit = list.firstOrNull { a ->
                val streetOk = a.thoroughfare?.let { norm(it) == streetName || norm(it).startsWith(streetName) || streetName.startsWith(norm(it)) } == true
                val where = listOfNotNull(a.locality, a.subLocality, a.subAdminArea, a.getAddressLine(0)).joinToString(" ").lowercase()
                streetOk && (names.isEmpty() || names.any { it in where })
            }
            if (hit != null) {
                val exact = hasHouseNumber(address) && !hit.subThoroughfare.isNullOrBlank()
                return@withContext Place(LatLng(hit.latitude, hit.longitude), exact)
            }
        }
    }
    null
}

/** Aseman osoitteen kaltainen yksinkertainen haku (ensimmäinen tulos). */
@Suppress("DEPRECATION")
suspend fun geocode(ctx: Context, address: String): LatLng? = withContext(Dispatchers.IO) {
    if (address.isBlank() || !Geocoder.isPresent()) return@withContext null
    try { Geocoder(ctx, java.util.Locale("fi", "FI")).getFromLocationName(address, 1)?.firstOrNull()?.let { LatLng(it.latitude, it.longitude) } }
    catch (_: Exception) { null }
}

/** Sijainti noin 2 s välein, kun lupa on annettu. */
@SuppressLint("MissingPermission")
@Composable
fun rememberLocation(ctx: Context, enabled: Boolean): State<Fix?> {
    val state = remember { mutableStateOf<Fix?>(null) }
    DisposableEffect(enabled) {
        if (!enabled) return@DisposableEffect onDispose {}
        val client = LocationServices.getFusedLocationProviderClient(ctx)
        val cb = object : LocationCallback() {
            override fun onLocationResult(r: LocationResult) {
                r.lastLocation?.let { state.value = Fix(it.latitude, it.longitude, if (it.hasSpeed()) it.speed else 0f, System.currentTimeMillis(), if (it.hasAccuracy()) it.accuracy else 999f) }
            }
        }
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000).setMinUpdateIntervalMillis(1000).build()
        try { client.requestLocationUpdates(req, cb, Looper.getMainLooper()) } catch (_: Exception) {}
        onDispose { client.removeLocationUpdates(cb) }
    }
    return state
}

@Composable
fun TabletMap(
    target: LatLng?, me: Fix?, locationOn: Boolean, modifier: Modifier = Modifier, exact: Boolean = true,
    // Tila kartan päällä oleville teksteille: kartan omat napit (Kohdista, + ja −) siirtyvät niiden ohi.
    padding: androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(),
) {
    val cam = rememberCameraPositionState()
    val mePos = me?.let { LatLng(it.lat, it.lon) }
    // Rajaus: kohde ja auto samaan kuvaan; muuten se, kumpi on tiedossa.
    LaunchedEffect(target, mePos == null) {
        try {
            when {
                target != null && mePos != null -> cam.move(
                    CameraUpdateFactory.newLatLngBounds(LatLngBounds.builder().include(target).include(mePos).build(), 120)
                )
                target != null -> cam.move(CameraUpdateFactory.newLatLngZoom(target, 14f))
                mePos != null -> cam.move(CameraUpdateFactory.newLatLngZoom(mePos, 13f))
            }
        } catch (_: Exception) {}
    }
    GoogleMap(
        modifier = modifier.fillMaxSize(),
        cameraPositionState = cam,
        contentPadding = padding,
        properties = MapProperties(isMyLocationEnabled = locationOn, mapType = MapType.NORMAL),
        uiSettings = MapUiSettings(zoomControlsEnabled = true, myLocationButtonEnabled = locationOn, mapToolbarEnabled = false),
    ) {
        // Epätarkka osoite keltaisella merkillä, ettei se johda harhaan.
        target?.let {
            // Merkin tila muistetaan, ettei se luoda uudelleen joka sekunti (merkki saattoi kadota).
            val ms = remember(it) { MarkerState(it) }
            Marker(
                state = ms, title = if (exact) "Kohde" else "Kohde (epätarkka)",
                icon = com.google.android.gms.maps.model.BitmapDescriptorFactory.defaultMarker(
                    if (exact) com.google.android.gms.maps.model.BitmapDescriptorFactory.HUE_RED else com.google.android.gms.maps.model.BitmapDescriptorFactory.HUE_YELLOW
                ),
            )
        }
    }
}
