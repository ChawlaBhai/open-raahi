package app.raahi.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.raahi.nav.Geo
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Box
import app.raahi.core.Fix
import app.raahi.core.Services
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.snapshotter.MapSnapshotter
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconRotate
import org.maplibre.android.style.layers.PropertyFactory.iconRotationAlignment
import org.maplibre.android.style.layers.PropertyFactory.iconSize
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.lineBlur
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.sources.GeoJsonSource

/** Free OpenStreetMap-based dark map. No key, no account. */
object Maps {
    /** Raahi Night: OpenFreeMap's dark style recoloured so roads read at a glance on a bike. Tiles still come from OpenFreeMap. */
    @Volatile private var json: String? = null
    fun style(ctx: Context): Style.Builder = Style.Builder().fromJson(json ?: ctx.assets.open(Services.MAP_STYLE).bufferedReader().use { it.readText() }.also { json = it })
    const val CREDIT = Services.MAP_CREDIT

    fun line(pts: List<Fix>): String = if (pts.size < 2) """{"type":"FeatureCollection","features":[]}"""
        else pts.joinToString(",", """{"type":"Feature","geometry":{"type":"LineString","coordinates":[""", "]}}") { "[${it.lon},${it.lat}]" }

    fun lines(all: List<List<Fix>>): String = all.filter { it.size > 1 }.joinToString(",", """{"type":"FeatureCollection","features":[""", "]}") { line(it) }

    fun dots(list: List<Pair<Double, Double>>): String = list.joinToString(",", """{"type":"FeatureCollection","features":[""", "]}") {
        """{"type":"Feature","geometry":{"type":"Point","coordinates":[${it.second},${it.first}]}}"""
    }

    fun bounds(pts: List<Fix>): LatLngBounds? {
        if (pts.size < 2) return null
        val b = LatLngBounds.Builder(); pts.forEach { b.include(LatLng(it.lat, it.lon)) }
        return runCatching { b.build() }.getOrNull()
    }

    /** A still picture of the map under a ride, with the route's pixel positions, for the share card. */
    fun shot(ctx: Context, pts: List<Fix>, w: Int, h: Int, done: (Bitmap?, FloatArray?) -> Unit) {
        val b = bounds(pts) ?: return done(null, null)
        MapLibre.getInstance(ctx)
        // widen the box so the route keeps clear of the card edges
        val dLat = (b.latitudeNorth - b.latitudeSouth).coerceAtLeast(0.002) * 0.28
        val dLon = (b.longitudeEast - b.longitudeWest).coerceAtLeast(0.002) * 0.28
        val region = LatLngBounds.from(b.latitudeNorth + dLat, b.longitudeEast + dLon, b.latitudeSouth - dLat, b.longitudeWest - dLon)
        val snap = MapSnapshotter(ctx, MapSnapshotter.Options(w, h).withStyleBuilder(style(ctx)).withRegion(region).withLogo(false))
        var finished = false
        snap.start({ s ->
            if (!finished) { finished = true
                val xy = FloatArray(pts.size * 2)
                pts.forEachIndexed { i, p -> val px = s.pixelForLatLng(LatLng(p.lat, p.lon)); xy[i * 2] = px.x; xy[i * 2 + 1] = px.y }
                done(s.bitmap, xy) }
        }, { if (!finished) { finished = true; done(null, null) } })
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (!finished) { finished = true; runCatching { snap.cancel() }; done(null, null) } }, 9000)
    }
}

/** The button that opens the map credits: in the corner, as MapLibre leaves room for its logo, and quiet on a dark map. */
private fun org.maplibre.android.maps.UiSettings.creditInCorner(view: android.view.View) {
    val d = view.resources.displayMetrics.density
    isAttributionEnabled = true; setAttributionTintColor(0xFF8D8A80.toInt()); setAttributionMargins((14 * d).toInt(), 0, 0, (10 * d).toInt())
}

/**
 * The map with the ride drawn on it. `follow` keeps the camera behind the rider;
 * otherwise the whole route is fitted. `others` are convoy riders.
 */
@Composable fun RideMap(pts: List<Fix>, m: Modifier = Modifier, follow: Boolean = false, others: List<Pair<Double, Double>> = emptyList(), me: Pair<Double, Double>? = null, gestures: Boolean = true, plan: List<Fix> = emptyList()) {
    val ctx = LocalContext.current
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val view = rememberMapView()
    DisposableEffect(Unit) {
        view.getMapAsync { mp ->
            map = mp
            mp.uiSettings.apply { isLogoEnabled = false; isCompassEnabled = false; isRotateGesturesEnabled = gestures; isScrollGesturesEnabled = gestures; isZoomGesturesEnabled = gestures; isTiltGesturesEnabled = false; creditInCorner(view) }
            // before any position: a country, not the whole planet
            mp.cameraPosition = CameraPosition.Builder().target(LatLng(Services.MAP_START.first, Services.MAP_START.second)).zoom(3.5).build()
            mp.setStyle(Maps.style(ctx)) { st ->
                st.addSource(GeoJsonSource("plan", Maps.line(emptyList())))
                st.addSource(GeoJsonSource("route", Maps.line(emptyList())))
                st.addLayer(LineLayer("plan-line", "plan").withProperties(lineColor("#F2EFE6"), lineWidth(6f), lineOpacity(0.9f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND)))
                st.addSource(GeoJsonSource("others", Maps.dots(emptyList())))
                st.addSource(GeoJsonSource("me", Maps.dots(emptyList())))
                st.addLayer(LineLayer("route-glow", "route").withProperties(lineColor("#FF9D1F"), lineWidth(13f), lineOpacity(0.28f), lineBlur(7f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND)))
                st.addLayer(LineLayer("route-line", "route").withProperties(lineColor("#FF9D1F"), lineWidth(4.5f), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND)))
                st.addLayer(CircleLayer("others-dot", "others").withProperties(circleColor("#FFB23E"), circleRadius(8f), circleStrokeColor("#08090A"), circleStrokeWidth(3f)))
                st.addLayer(CircleLayer("me-dot", "me").withProperties(circleColor("#FFFFFF"), circleRadius(8f), circleStrokeColor("#FF9D1F"), circleStrokeWidth(4f)))
                style = st
            }
        }
        onDispose { }
    }
    val last = pts.lastOrNull()
    LaunchedEffect(style, plan) { (style?.getSource("plan") as? GeoJsonSource)?.setGeoJson(Maps.line(plan)) }
    LaunchedEffect(style, pts.size) { (style?.getSource("route") as? GeoJsonSource)?.setGeoJson(Maps.line(pts)) }
    LaunchedEffect(style, others) { (style?.getSource("others") as? GeoJsonSource)?.setGeoJson(Maps.dots(others)) }
    LaunchedEffect(style, pts.size, others, me, plan) {
        val st = style ?: return@LaunchedEffect; val mp = map ?: return@LaunchedEffect
        val here = me ?: last?.let { it.lat to it.lon }
        (st.getSource("me") as? GeoJsonSource)?.setGeoJson(Maps.dots(listOfNotNull(here)))
        if (follow) {
            if (here != null) {
                // a few metres of GPS wander must not spin the map
                val a = if (pts.size >= 4) pts[pts.size - 4] else null
                val bearing = if (a != null && Geo.dist(a.lat, a.lon, pts.last().lat, pts.last().lon) > 12) Geo.bearing(a.lat, a.lon, pts.last().lat, pts.last().lon) else mp.cameraPosition.bearing
                mp.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(here.first, here.second)).zoom(15.6).tilt(50.0).bearing(bearing).build()), 900)
            }
        } else {
            val all = plan + pts + others.map { Fix(0, it.first, it.second, 0f, 0f, 0.0) } + listOfNotNull(me?.let { Fix(0, it.first, it.second, 0f, 0f, 0.0) })
            Maps.bounds(all)?.let { runCatching { mp.moveCamera(CameraUpdateFactory.newLatLngBounds(it, 90)) } }
                ?: here?.let { mp.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(it.first, it.second), 13.5)) }
        }
    }
    // A still map must not eat the swipe that scrolls the page it sits on: a cover takes the touch instead of the map.
    if (gestures) AndroidView({ view }, m)
    else Box(m) {
        AndroidView({ view }, Modifier.matchParentSize())
        // the corner with the map credits stays open, so its button still answers a tap
        Column(Modifier.matchParentSize()) {
            Box(Modifier.fillMaxWidth().weight(1f).pointerInput(Unit) {})
            Box(Modifier.fillMaxWidth().height(48.dp).padding(start = 48.dp).pointerInput(Unit) {})
        }
    }
}

/** A MapView that pauses with the app, so a screen left in the background stops drawing and draining the battery. */
@Composable private fun rememberMapView(): MapView {
    val ctx = LocalContext.current
    val view = remember { MapLibre.getInstance(ctx); MapView(ctx).apply { onCreate(null) } }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        var started = false
        var resumed = false
        fun stop() { if (resumed) view.onPause(); if (started) view.onStop(); resumed = false; started = false }
        val watch = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> if (!started) { view.onStart(); started = true }
                Lifecycle.Event.ON_RESUME -> if (!resumed) { view.onResume(); resumed = true }
                Lifecycle.Event.ON_PAUSE -> if (resumed) { view.onPause(); resumed = false }
                Lifecycle.Event.ON_STOP -> stop()
                else -> {}
            }
        }
        owner.lifecycle.addObserver(watch)          // replays the current state straight away
        onDispose { owner.lifecycle.removeObserver(watch); stop(); view.onDestroy() }
    }
    return view
}

/** A dot on the planning map. kind: "to", "stop" or "poi". */
data class Pin(val lat: Double, val lon: Double, val kind: String)

/** Where the rider is and which way they face. */
data class Rider(val lat: Double, val lon: Double, val bearing: Double = 0.0)

private fun arrow(): Bitmap {
    val b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(b); val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    val path = android.graphics.Path().apply { moveTo(48f, 6f); lineTo(84f, 86f); lineTo(48f, 68f); lineTo(12f, 86f); close() }
    p.color = 0xFFFF9D1F.toInt(); c.drawPath(path, p)
    p.style = android.graphics.Paint.Style.STROKE; p.strokeWidth = 7f; p.strokeJoin = android.graphics.Paint.Join.ROUND; p.color = 0xFFFFFFFF.toInt(); c.drawPath(path, p)
    return b
}

/**
 * The navigation map: the chosen line, the other choices, pins and the rider's arrow.
 * With `follow` the camera stays behind the rider, heading up; a finger on the map reports `onPan`.
 * Otherwise it fits the route whenever the route or `fit` changes.
 */
@Composable fun NavMap(
    line: List<Fix>, m: Modifier = Modifier, alts: List<List<Fix>> = emptyList(), pins: List<Pin> = emptyList(),
    me: Rider? = null, follow: Boolean = false, zoom: Double = 16.0, fit: Any? = null,
    onLongPress: ((Double, Double) -> Unit)? = null, onPan: () -> Unit = {},
) {
    val view = rememberMapView()
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val press by rememberUpdatedState(onLongPress)
    val pan by rememberUpdatedState(onPan)
    DisposableEffect(Unit) {
        view.getMapAsync { mp ->
            map = mp
            mp.uiSettings.apply { isLogoEnabled = false; isCompassEnabled = false; isTiltGesturesEnabled = false; creditInCorner(view) }
            mp.cameraPosition = CameraPosition.Builder().target(LatLng(Services.MAP_START.first, Services.MAP_START.second)).zoom(3.5).build()
            mp.addOnMapLongClickListener { at -> press?.invoke(at.latitude, at.longitude); press != null }
            mp.addOnCameraMoveStartedListener { why -> if (why == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) pan() }
            mp.setStyle(Maps.style(view.context)) { st ->
                val round = arrayOf(lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND))
                st.addSource(GeoJsonSource("alts", Maps.lines(emptyList())))
                st.addSource(GeoJsonSource("nav", Maps.line(emptyList())))
                st.addLayer(LineLayer("alts-line", "alts").withProperties(lineColor("#8D8A80"), lineWidth(5f), lineOpacity(0.7f), *round))
                st.addLayer(LineLayer("nav-case", "nav").withProperties(lineColor("#08090A"), lineWidth(11f), *round))
                st.addLayer(LineLayer("nav-line", "nav").withProperties(lineColor("#FF9D1F"), lineWidth(7f), *round))
                for ((kind, color, size) in listOf(Triple("poi", "#FFD166", 7f), Triple("stop", "#F2EFE6", 8f), Triple("to", "#FF4D5E", 10f))) {
                    st.addSource(GeoJsonSource("pin-$kind", Maps.dots(emptyList())))
                    st.addLayer(CircleLayer("pin-$kind-dot", "pin-$kind").withProperties(circleColor(color), circleRadius(size), circleStrokeColor("#08090A"), circleStrokeWidth(3f)))
                }
                st.addImage("raahi-rider", arrow())
                st.addSource(GeoJsonSource("rider", Maps.dots(emptyList())))
                st.addLayer(SymbolLayer("rider-arrow", "rider").withProperties(iconImage("raahi-rider"), iconSize(0.9f), iconRotate(Expression.get("b")),
                    iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP), iconAllowOverlap(true), iconIgnorePlacement(true)))
                style = st
            }
        }
        onDispose { }
    }
    LaunchedEffect(style, line) { (style?.getSource("nav") as? GeoJsonSource)?.setGeoJson(Maps.line(line)) }
    LaunchedEffect(style, alts) { (style?.getSource("alts") as? GeoJsonSource)?.setGeoJson(Maps.lines(alts)) }
    LaunchedEffect(style, pins) { listOf("poi", "stop", "to").forEach { k -> (style?.getSource("pin-$k") as? GeoJsonSource)?.setGeoJson(Maps.dots(pins.filter { it.kind == k }.map { it.lat to it.lon })) } }
    LaunchedEffect(style, me) {
        (style?.getSource("rider") as? GeoJsonSource)?.setGeoJson(
            if (me == null) Maps.dots(emptyList()) else """{"type":"Feature","properties":{"b":${me.bearing}},"geometry":{"type":"Point","coordinates":[${me.lon},${me.lat}]}}""")
    }
    LaunchedEffect(style, me, follow, zoom) {
        val mp = map ?: return@LaunchedEffect
        if (!follow || me == null || style == null) return@LaunchedEffect
        // padding at the top keeps the rider in the lower part of the screen, with the road ahead in view
        val to = CameraPosition.Builder().target(LatLng(me.lat, me.lon)).zoom(zoom).tilt(45.0).bearing(me.bearing).padding(0.0, view.height * 0.4, 0.0, 0.0).build()
        mp.easeCamera(CameraUpdateFactory.newCameraPosition(to), 950, false)
    }
    LaunchedEffect(style, follow, fit, line, me == null) {
        val mp = map ?: return@LaunchedEffect
        if (follow || style == null) return@LaunchedEffect
        val all = line + alts.flatten() + pins.filter { it.kind != "poi" }.map { Fix(0, it.lat, it.lon, 0f, 0f, 0.0) }
        mp.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().tilt(0.0).bearing(0.0).padding(0.0, 0.0, 0.0, 0.0).build()))
        val box = Maps.bounds(all)
        if (box != null) runCatching { mp.moveCamera(CameraUpdateFactory.newLatLngBounds(box, 80, 80, 80, 80)) }
        else (all.lastOrNull()?.let { LatLng(it.lat, it.lon) } ?: me?.let { LatLng(it.lat, it.lon) })?.let { mp.moveCamera(CameraUpdateFactory.newLatLngZoom(it, 14.0)) }
    }
    AndroidView({ view }, m)
}
