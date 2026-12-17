package com.lottogroup.app649.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.lottogroup.app649.domain.SplitLogic
import com.lottogroup.app649.domain.SplitLogic.NEAR_M
import com.lottogroup.app649.domain.SplitLogic.WIDER_M
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** Free search of OpenStreetMap; gets the position only when someone asks. */
private const val PLACES = "https://photon.komoot.io/reverse"
private val WANTED = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

private fun mayLocate(context: Context) =
    WANTED.any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

/** Where the phone is now, or null when location is off or takes too long. Call only with permission. */
@SuppressLint("MissingPermission")
private suspend fun whereAmI(context: Context): Location? {
    val lm = context.getSystemService(LocationManager::class.java)
    val fine = ContextCompat.checkSelfPermission(context, WANTED[0]) == PackageManager.PERMISSION_GRANTED
    val tries = buildList {
        if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
        if (fine) add(LocationManager.GPS_PROVIDER)
        add(LocationManager.NETWORK_PROVIDER)
    }.filter { it in lm.allProviders && lm.isProviderEnabled(it) }
    for (provider in tries) {
        val at = withTimeoutOrNull(12_000) {
            suspendCancellableCoroutine<Location?> { c ->
                val stop = CancellationSignal()
                c.invokeOnCancellation { stop.cancel() }
                LocationManagerCompat.getCurrentLocation(lm, provider, stop, ContextCompat.getMainExecutor(context)) { if (c.isActive) c.resume(it) }
            }
        }
        if (at != null) return at
    }
    return null
}

private suspend fun placesNear(lat: Double, lon: Double, radius: Int): List<SplitLogic.Place> = withContext(Dispatchers.IO) {
    val url = String.format(Locale.US, "%s?lat=%.5f&lon=%.5f&radius=%.1f&limit=50&osm_tag=amenity:cafe&osm_tag=amenity:fast_food&osm_tag=shop:coffee", PLACES, lat, lon, radius / 1000.0)
    val http = URL(url).openConnection() as HttpURLConnection
    try {
        http.connectTimeout = 15_000
        http.readTimeout = 15_000
        check(http.responseCode == 200) { "Places ${http.responseCode}" }
        val found = JSONObject(http.inputStream.bufferedReader().use { it.readText() }).getJSONArray("features")
        List(found.length()) { i ->
            val f = found.getJSONObject(i)
            val p = f.getJSONObject("properties")
            val at = f.getJSONObject("geometry").getJSONArray("coordinates")
            SplitLogic.Place(p.optString("name"), p.optString("osm_value"), p.optString("housenumber"), p.optString("street"),
                p.optString("city"), p.optString("postcode"), at.getDouble(1), at.getDouble(0))
        }
    } finally {
        http.disconnect()
    }
}

/** "Find coffee shops near me": asks for the position, lists what is close, hands the chosen shop to [onPick]. */
@Composable
fun NearbyShops(onPick: (SplitLogic.Nearby) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var note by remember { mutableStateOf("Tapping sends your location once to an OpenStreetMap search service. We don't save it.") }
    var busy by remember { mutableStateOf(false) }
    var shops by remember { mutableStateOf<List<SplitLogic.Nearby>>(emptyList()) }
    /** Radius of the search on screen; 0 when there is none. */
    var searched by remember { mutableStateOf(0) }

    fun find(radius: Int) {
        if (busy) return
        busy = true
        shops = emptyList()
        searched = 0
        scope.launch {
            try {
                note = "Finding where you are…"
                val at = whereAmI(context)
                if (at == null) {
                    note = "Could not find where you are. Check that location is on and try again."
                    return@launch
                }
                note = "Looking for coffee shops…"
                val found = SplitLogic.nearbyShops(placesNear(at.latitude, at.longitude, radius), at.latitude, at.longitude, radius)
                note = (if (found.isNotEmpty()) "${found.size} within $radius metres. Tap the one you're at."
                    else "No coffee shop found within $radius metres." + if (radius == WIDER_M) " Choose Other and type its name." else "") +
                    if (at.accuracy > NEAR_M) " Your location is only accurate to about ${at.accuracy.roundToInt()} metres, so the list may be off." else ""
                shops = found
                searched = radius
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("NearbyShops", e)
                note = "Could not reach the shop search. Check your connection and try again."
            } finally {
                busy = false
            }
        }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { got ->
        if (got.values.any { it }) find(NEAR_M)
        else note = "Location is not allowed for this app. Allow it in the phone's Settings, or choose Other and type the shop."
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { if (mayLocate(context)) find(NEAR_M) else ask.launch(WANTED) }) {
            Text("Find coffee shops near me")
        }
        Muted(note)
        if (shops.isNotEmpty()) Column {
            shops.forEach { s ->
                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                        shops = emptyList()
                        searched = 0
                        note = "${s.name} is filled in. You can still change it."
                        onPick(s)
                    }.padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(s.name, fontWeight = FontWeight.Bold)
                        if (s.location.isNotEmpty()) Muted(s.location)
                    }
                    Muted("${s.metres} m")
                }
            }
            HorizontalDivider()
        }
        if (searched == NEAR_M) OutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = { find(WIDER_M) }) { Text("Look within $WIDER_M metres") }
        if (searched > 0) Text("Shop list © OpenStreetMap contributors. Some shops may be missing.",
            Modifier.clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.openstreetmap.org/copyright"))) } },
            style = MaterialTheme.typography.bodySmall, textDecoration = TextDecoration.Underline)
    }
}
