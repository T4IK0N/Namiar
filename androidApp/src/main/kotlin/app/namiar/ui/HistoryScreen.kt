package app.namiar.ui

import android.graphics.Bitmap
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.namiar.protocol.Trip
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.snapshotter.MapSnapshot
import org.maplibre.android.snapshotter.MapSnapshotter
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val PL = Locale("pl", "PL")

@Composable
fun HistoryScreen(h: HistoryState, onBack: () -> Unit, onRetry: () -> Unit) {
    BackHandler(onBack = onBack)
    val cs = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxSize(), color = cs.background) {
        Column(Modifier.statusBarsPadding()) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Wróć") }
                Column {
                    Text(h.member.name, style = MaterialTheme.typography.titleLarge)
                    Text("Ostatnie 7 dni", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                }
            }
            val trips = h.trips
            when {
                h.error != null -> Center { Text(h.error); TextButton(onClick = onRetry) { Text("Spróbuj ponownie") } }
                trips == null -> Center { CircularProgressIndicator() }
                trips.isEmpty() -> Center { Text("Brak podróży w tym okresie", color = cs.onSurfaceVariant) }
                else -> {
                    val days = remember(trips) { trips.groupBy { SimpleDateFormat("EEEE, d MMMM", PL).format(Date(it.startTs)) } }
                    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottom + 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        days.forEach { (day, list) ->
                            item(key = day) {
                                Text(
                                    "${day.replaceFirstChar { it.uppercase() }} · ${km(list.sumOf { it.distanceM })}",
                                    Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium,
                                )
                            }
                            items(list, key = { it.startTs }) { TripCard(it, memberColorHex(h.member.userId)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Center(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally, content,
)

private fun km(m: Int) = String.format(PL, "%.1f km", m / 1000f)

@Composable
private fun TripCard(t: Trip, color: String) {
    val time = SimpleDateFormat("HH:mm", PL)
    val mins = ((t.endTs - t.startTs) / 60_000).coerceAtLeast(1)
    Card(shape = MaterialTheme.shapes.large, colors = CardDefaults.cardColors(MaterialTheme.colorScheme.surface)) {
        RouteMap(t, color)
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "${if (t.driving) "Przejazd" else "Spacer"} · ${time.format(Date(t.startTs))}–${time.format(Date(t.endTs))}",
                style = MaterialTheme.typography.titleSmall,
            )
            Row(Modifier.fillMaxWidth()) {
                Stat("Droga", km(t.distanceM))
                Stat("Maks.", "${(t.maxSpeed * 3.6f).roundToInt()} km/h")
                Stat("Średnio", "${(t.distanceM * 60 / 1000f / mins).roundToInt()} km/h")
                Stat("Czas", if (mins < 60) "$mins min" else "${mins / 60} h ${mins % 60} min")
            }
        }
    }
}

@Composable
private fun RowScope.Stat(label: String, value: String) = Column(Modifier.weight(1f)) {
    Text(value, style = MaterialTheme.typography.labelLarge)
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// static picture instead of a live map: rendered once, only for cards on screen
private val thumbnails = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

@Composable
private fun RouteMap(t: Trip, color: String) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    BoxWithConstraints(Modifier.fillMaxWidth().height(150.dp).background(MaterialTheme.colorScheme.surfaceVariant)) {
        val width = maxWidth.value.toInt()
        val key = "${t.startTs}-${t.endTs}-$color-$width-${t.path.hashCode()}"
        var bitmap by remember(key) { mutableStateOf(thumbnails.get(key)) }
        DisposableEffect(key) {
            var shot: MapSnapshotter? = null
            if (bitmap == null) {
                MapLibre.getInstance(context)
                val south = t.path.minOf { it.lat }
                val north = t.path.maxOf { it.lat }
                val west = t.path.minOf { it.lon }
                val east = t.path.maxOf { it.lon }
                val latPad = maxOf((north - south) * 0.2, 0.001)
                val lonPad = maxOf((east - west) * 0.2, 0.0015)
                val line = LineString.fromLngLats(t.path.map { Point.fromLngLat(it.lon, it.lat) })
                val style = org.maplibre.android.maps.Style.Builder()
                    .fromUri("https://tiles.openfreemap.org/styles/positron")
                    .withSource(GeoJsonSource("route", Feature.fromGeometry(line)))
                    .withLayer(
                        LineLayer("route-line", "route").withProperties(
                            lineColor(color), lineWidth(4f),
                            lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND),
                        )
                    )
                val options = MapSnapshotter.Options(width, 150)
                    .withPixelRatio(density)
                    .withLogo(false)
                    .withStyleBuilder(style)
                    .withRegion(LatLngBounds.from(north + latPad, east + lonPad, south - latPad, west - lonPad))
                shot = MapSnapshotter(context, options).also {
                    it.start(object : MapSnapshotter.SnapshotReadyCallback {
                        override fun onSnapshotReady(snapshot: MapSnapshot) {
                            thumbnails.put(key, snapshot.bitmap)
                            bitmap = snapshot.bitmap
                        }
                    })
                }
            }
            onDispose { shot?.cancel() }
        }
        bitmap?.let { Image(it.asImageBitmap(), "Mapa trasy", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
