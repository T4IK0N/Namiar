package app.namiar.ui

import android.graphics.RectF
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.namiar.protocol.MemberLocation
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

// light, muted style so colored markers stand out; free tiles, no API key
// alternatives: .../styles/liberty or .../styles/bright
private const val STYLE_URL = "https://tiles.openfreemap.org/styles/positron"

// camera command: userId == null means show everyone
// tick changes on every tap, so the same target can be requested twice
data class FocusRequest(val userId: String?, val tick: Int)

// MapLibre map with one marker per member; camera padding follows the overlays (top bar, bottom sheet)
@Composable
fun MembersMap(
    members: List<MemberLocation>,
    focus: FocusRequest,
    topPx: Int,
    bottomPx: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember { MapLibre.getInstance(context); MapView(context) } // MapLibre init + view, created once
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var fitted by remember { mutableStateOf(false) }
    val latestMembers by rememberUpdatedState(members) // lets effects read the newest list without restarting

    // MapView needs the Activity lifecycle forwarded manually
    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_CREATE -> mapView.onCreate(null)
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED)) {
                mapView.onPause(); mapView.onStop(); mapView.onDestroy()
            }
        }
    }

    AndroidView(
        modifier = modifier,
        factory = {
            mapView.also { mv ->
                mv.getMapAsync { m ->
                    m.uiSettings.isLogoEnabled = false // the attribution stays visible, only the logo is hidden
                    m.uiSettings.isCompassEnabled = true // tap turns the map north
                    m.uiSettings.setCompassFadeFacingNorth(false)
                    m.addOnMapClickListener { tap -> // tap on a dot zooms to that person
                        val c = m.projection.toScreenLocation(tap)
                        val r = 16 * context.resources.displayMetrics.density
                        val hit = m.queryRenderedFeatures(
                            RectF(c.x - r, c.y - r, c.x + r, c.y + r), "members-halo", "members-circle"
                        ).firstOrNull()?.getStringProperty("userId")
                        val p = latestMembers.find { it.userId == hit }?.point
                        if (p != null) m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(p.lat, p.lon), 15.5), 700)
                        p != null
                    }
                    m.setStyle(STYLE_URL) { style ->
                        style.addSource(GeoJsonSource("members")) // one GeoJSON source holds all members
                        style.addLayer(
                            CircleLayer("members-halo", "members").withProperties( // soft halo around the marker
                                circleRadius(20f), circleColor(Expression.get("color")), circleOpacity(0.18f),
                            )
                        )
                        style.addLayer(
                            CircleLayer("members-circle", "members").withProperties( // the marker itself, with a white outline
                                circleRadius(9.5f), circleColor(Expression.get("color")),
                                circleStrokeColor("#FFFFFF"), circleStrokeWidth(3f),
                            )
                        )
                        style.addLayer(
                            SymbolLayer("members-label", "members").withProperties( // name + speed label under the marker
                                textField(Expression.get("label")),
                                textFont(arrayOf("Noto Sans Regular")),
                                textSize(12.5f),
                                textColor("#10201F"),
                                textOffset(arrayOf(0f, 2.1f)),
                                textAnchor(Property.TEXT_ANCHOR_TOP),
                                textHaloColor("#FFFFFF"), textHaloWidth(1.8f),
                                textAllowOverlap(true),
                            )
                        )
                        map = m
                    }
                }
            }
        },
    )

    // keep the camera and the attribution clear of the overlays
    LaunchedEffect(map, topPx, bottomPx) {
        val m = map ?: return@LaunchedEffect
        m.setPadding(0, topPx, 0, bottomPx)
        val margin = (8 * context.resources.displayMetrics.density).toInt()
        m.uiSettings.setAttributionMargins(margin, 0, 0, bottomPx + margin)
        m.uiSettings.setCompassMargins(0, topPx + margin, margin, 0) // just below the top bar
    }

    // push new positions into the map source (and frame everyone once)
    LaunchedEffect(members, map) {
        val m = map ?: return@LaunchedEffect
        val located = members.filter { it.point != null }
        val features = located.map { mem ->
            val p = mem.point!!
            Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).also {
                val kmh = speedKmh(mem)
                it.addStringProperty("label", if (kmh > 0) "${mem.name} · $kmh km/h" else mem.name)
                it.addStringProperty("userId", mem.userId)
                it.addStringProperty("color", memberColorHex(mem.userId))
            }
        }
        m.getStyle { style ->
            style.getSourceAs<GeoJsonSource>("members")?.setGeoJson(FeatureCollection.fromFeatures(features))
        }
        if (!fitted && located.isNotEmpty()) { // first fix: frame everyone
            fitted = true
            fitAll(m, located, animate = false)
        }
    }

    // handles taps on a member and the show-everyone button
    LaunchedEffect(focus, map) {
        val m = map ?: return@LaunchedEffect
        if (focus.tick == 0) return@LaunchedEffect
        val located = latestMembers.filter { it.point != null }
        val target = focus.userId?.let { id -> located.find { it.userId == id } }
        if (target != null) {
            val p = target.point!!
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(p.lat, p.lon), 15.5), 700)
        } else {
            fitAll(m, located, animate = true)
        }
    }
}

// frames all given members (a single member gets a fixed zoom)
private fun fitAll(m: MapLibreMap, located: List<MemberLocation>, animate: Boolean) {
    if (located.isEmpty()) return
    val pts = located.map { LatLng(it.point!!.lat, it.point!!.lon) }
    val update = if (pts.size == 1) {
        CameraUpdateFactory.newLatLngZoom(pts[0], 14.0)
    } else {
        CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(pts).build(), 100)
    }
    if (animate) m.animateCamera(update, 700) else m.moveCamera(update)
}
