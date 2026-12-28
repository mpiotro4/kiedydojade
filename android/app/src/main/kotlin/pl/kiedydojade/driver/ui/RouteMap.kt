package pl.kiedydojade.driver.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import pl.kiedydojade.driver.BuildConfig
import pl.kiedydojade.driver.DriveState
import pl.kiedydojade.driver.R

/** Without a connection the background cannot load: the route and the stops are then drawn on a plain one. */
private const val PLAIN_STYLE = """{"version":8,"sources":{},"layers":[{"id":"bg","type":"background","paint":{"background-color":"%s"}}]}"""

/** The trip's route with its stops and the bus; the camera follows the bus until the map is moved by hand. */
@Composable
fun RouteMap(state: DriveState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val plain = PLAIN_STYLE.format(if (isSystemInDarkTheme()) "#1a1d21" else "#f2f2f0")
    val view = remember { MapView(context).apply { onCreate(null) } }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var following by remember { mutableStateOf(true) }

    DisposableEffect(view) {
        var disposed = false
        fun show(builder: Style.Builder, m: MapLibreMap) = m.setStyle(builder) { if (!disposed) style = it.also(::addLayers) }
        view.addOnDidFailLoadingMapListener { map?.let { if (style == null) show(Style.Builder().fromJson(plain), it) } }
        view.getMapAsync { m ->
            if (disposed) return@getMapAsync
            m.uiSettings.isRotateGesturesEnabled = false
            m.addOnCameraMoveStartedListener { if (it == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) following = false }
            map = m
            show(Style.Builder().fromUri(BuildConfig.MAP_STYLE), m)
        }
        onDispose { disposed = true }
    }
    MapLifecycle(view)

    LaunchedEffect(style, state.route) {
        val s = style ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(ROUTE)?.setGeoJson(
            LineString.fromLngLats(state.route.points.map { Point.fromLngLat(it.lon, it.lat) }))
        if (state.fix == null) {
            val bounds = LatLngBounds.Builder().includes(state.route.points.map { LatLng(it.lat, it.lon) }).build()
            map?.moveCamera(CameraUpdateFactory.newLatLngBounds(bounds, 60))
        }
    }
    LaunchedEffect(style, state.current, state.trip.target) {
        style?.getSourceAs<GeoJsonSource>(STOPS)?.setGeoJson(FeatureCollection.fromFeatures(
            state.current.stops.mapIndexed { i, stop ->
                Feature.fromGeometry(Point.fromLngLat(stop.lon, stop.lat)).apply {
                    addStringProperty(KIND, if (i < state.trip.target) "passed" else if (i == state.trip.target) "next" else "ahead")
                }
            }))
    }
    LaunchedEffect(style, state.fix, following) {
        val s = style ?: return@LaunchedEffect
        val fix = state.fix ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(BUS)?.setGeoJson(Point.fromLngLat(fix.lon, fix.lat))
        if (following) {
            val camera = CameraPosition.Builder().target(LatLng(fix.lat, fix.lon)).zoom(FOLLOW_ZOOM)
                .padding(doubleArrayOf(0.0, view.height * 0.35, 0.0, 0.0))     // the bus low, more of the road ahead
            state.trip.alongM?.takeIf { !state.trip.offRoute }?.let { camera.bearing(state.route.bearingAt(it + LOOK_AHEAD_M)) }
            map?.animateCamera(CameraUpdateFactory.newCameraPosition(camera.build()), 900)
        }
    }

    Box(modifier) {
        AndroidView({ view }, Modifier.matchParentSize())
        if (!following) {
            Button({ following = true }, Modifier.align(Alignment.BottomEnd).padding(12.dp)) { Text(stringResource(R.string.center)) }
        }
    }
}

private const val ROUTE = "trip-route"
private const val STOPS = "trip-stops"
private const val BUS = "trip-bus"
private const val KIND = "kind"
private const val FOLLOW_ZOOM = 16.0
private const val LOOK_AHEAD_M = 20.0

private fun addLayers(style: Style) {
    for (id in listOf(ROUTE, STOPS, BUS)) style.addSource(GeoJsonSource(id))
    style.addLayer(LineLayer(ROUTE, ROUTE).withProperties(
        PropertyFactory.lineColor("#2b6cb0"), PropertyFactory.lineWidth(7f), PropertyFactory.lineOpacity(0.85f),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)))
    val kind = Expression.get(KIND)
    style.addLayer(CircleLayer(STOPS, STOPS).withProperties(
        PropertyFactory.circleRadius(Expression.match(kind, Expression.literal(6f), Expression.stop("next", 10f))),
        PropertyFactory.circleColor(Expression.match(kind, Expression.literal("#ffffff"),
            Expression.stop("next", "#dd6b20"), Expression.stop("passed", "#a0aec0"))),
        PropertyFactory.circleStrokeColor("#1a202c"), PropertyFactory.circleStrokeWidth(2f)))
    style.addLayer(CircleLayer(BUS, BUS).withProperties(
        PropertyFactory.circleRadius(11f), PropertyFactory.circleColor("#c53030"),
        PropertyFactory.circleStrokeColor("#ffffff"), PropertyFactory.circleStrokeWidth(3f)))
}

/** MapView is an Android view with a lifecycle of its own that has to be passed on. */
@Composable
private fun MapLifecycle(view: MapView) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, view) {
        var started = false
        var resumed = false
        fun pause() { if (resumed) { resumed = false; view.onPause() } }
        fun stop() { pause(); if (started) { started = false; view.onStop() } }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { started = true; view.onStart() }
                Lifecycle.Event.ON_RESUME -> { resumed = true; view.onResume() }
                Lifecycle.Event.ON_PAUSE -> pause()
                Lifecycle.Event.ON_STOP -> stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)      // replays the events up to the current state
        onDispose {
            lifecycle.removeObserver(observer)
            stop()
            view.onDestroy()
        }
    }
}
