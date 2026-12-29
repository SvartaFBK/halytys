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

/** Osoite kartan pisteeksi tabletissa itsessään (Androidin Geocoder). Palvelimelle ei lähetetä mitään. */
@Suppress("DEPRECATION")
suspend fun geocode(ctx: Context, address: String): LatLng? = withContext(Dispatchers.IO) {
    if (address.isBlank() || !Geocoder.isPresent()) return@withContext null
    try {
        Geocoder(ctx, java.util.Locale("fi", "FI")).getFromLocationName(address, 1)
            ?.firstOrNull()?.let { LatLng(it.latitude, it.longitude) }
    } catch (_: Exception) { null }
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
fun TabletMap(target: LatLng?, me: Fix?, locationOn: Boolean, modifier: Modifier = Modifier, exact: Boolean = true) {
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
