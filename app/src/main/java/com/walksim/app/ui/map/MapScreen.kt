package com.walksim.app.ui.map

import android.Manifest
import android.content.Context
import android.view.MotionEvent
import android.graphics.drawable.BitmapDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.SystemClock
import android.view.Display
import android.view.Surface as AndroidSurface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.IconButton
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.DirectionsWalk
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LocationDisabled
import androidx.compose.material.icons.outlined.LocationSearching
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ElevatedAssistChip
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Scaffold
import com.walksim.app.data.UiMessage
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.walksim.app.AppContainer
import com.walksim.app.R
import com.walksim.app.core.geo.LocalProjection
import com.walksim.app.core.geo.Offset
import com.walksim.app.core.tracking.FilterConfig
import com.walksim.app.data.db.DestinationEntity
import com.walksim.app.data.db.PhotoEntity
import com.walksim.app.data.db.PinEntity
import com.walksim.app.data.prefs.Layers
import com.walksim.app.data.prefs.PathRange
import com.walksim.app.data.tracking.TrackRecorder
import com.walksim.app.ui.common.AppDialog
import com.walksim.app.ui.common.Fmt
import com.walksim.app.ui.common.LocalImage
import com.walksim.app.ui.common.SegmentedChoiceRow
import com.walksim.app.ui.common.ThinDivider
import com.walksim.app.ui.common.currentLocale
import com.walksim.app.ui.common.openAppSettings
import com.walksim.app.ui.common.openLocationSettings
import com.walksim.app.ui.places.PlaceCreationFlow
import com.walksim.app.ui.places.PlaceSelection
import com.walksim.app.ui.places.PlaceSelectionFlow
import com.walksim.app.ui.places.distancePinNumbers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.infowindow.MarkerInfoWindow

private const val FIX_LOST_AFTER_MS = 15_000L
private const val FIX_CHECK_INTERVAL_MS = 5_000L
private const val PENDING_TAP_COOLDOWN_MS = 2_000L

private class MainMapLayers(val map: MapView, context: Context) {
    private val density = context.resources.displayMetrics.density
    val explored = ExploredOverlay()
    val circle = CircleOverlay(density)
    val paths = PathsOverlay(density)
    val photos = PhotoOverlay(context)
    val destinations = OverlayGroup()
    val pins = OverlayGroup()
    val location = LocationOverlay(density)

    init {
        map.overlays.addAll(listOf(explored, circle, paths, photos, destinations, pins, location))
    }

    fun setProjection(p: LocalProjection) {
        explored.local = p
        circle.local = p
        circle.mapView = map
        paths.local = p
        photos.local = p
    }

    fun setPins(items: List<PinEntity>, proj: LocalProjection, color: Int, visible: Boolean, onClick: (PinEntity) -> Unit) {
        pins.isEnabled = visible
        val icon = BitmapDrawable(map.resources, MarkerIcons.pin(density, color))
        val distNumbers = distancePinNumbers(items)
        pins.replace(map, items.map { pin ->
            val pinIcon = if (pin.isDistance) {
                BitmapDrawable(map.resources, MarkerIcons.distancePin(density, distNumbers[pin.id] ?: 1))
            } else {
                icon
            }
            marker(proj.geo(pin.x, pin.y), pinIcon, 0.5f, 1f) { onClick(pin) }
        })
    }

    fun setDestinations(items: List<DestinationEntity>, proj: LocalProjection, color: Int, visible: Boolean, onClick: (DestinationEntity) -> Unit) {
        destinations.isEnabled = visible
        val toGo = BitmapDrawable(map.resources, MarkerIcons.flag(density, color))
        val reached = BitmapDrawable(map.resources, MarkerIcons.flag(density, REACHED_COLOR))
        destinations.replace(map, items.map { d ->
            marker(proj.geo(d.x, d.y), if (d.reachedAt == null) toGo else reached, MarkerIcons.FLAG_POLE_U, 1f) { onClick(d) }
        })
    }

    private fun marker(at: GeoPoint, icon: BitmapDrawable, u: Float, v: Float, onClick: () -> Unit) =
        Marker(map).apply {
            setPosition(at)
            setIcon(icon)
            setAnchor(u, v)
            setInfoWindow(null as MarkerInfoWindow?)
            setPanToView(false)
            setOnMarkerClickListener { _, _ -> onClick(); true }
        }

    companion object {
        val REACHED_COLOR = android.graphics.Color.rgb(150, 150, 150)
    }
}

@Composable
fun MapScreen(c: AppContainer, projection: LocalProjection, active: Boolean, snackbar: SnackbarHostState, onOpenPhoto: (PhotoEntity) -> Unit) {
    val context = LocalContext.current
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val layersPref = settings.layers
    val accent = Color(settings.pathColor).toArgb()
    val mapView = rememberMapView(settings.mapStyle)

    var selection by remember { mutableStateOf<PlaceSelection?>(null) }
    var addAt by remember { mutableStateOf<Offset?>(null) }
    var showLayers by remember { mutableStateOf(false) }
    var clusterList by remember { mutableStateOf<List<String>?>(null) }
    var zoomTick by remember { mutableIntStateOf(0) }
    val trackedPosition by c.recorder.lastFix.collectAsStateWithLifecycle()
    val tileVersion by c.tileCacheVersion.collectAsStateWithLifecycle()
    val heading = rememberHeading(active)

    val followingState = remember { mutableStateOf(settings.followUser) }
    var following by followingState
    LaunchedEffect(settings.followUser) { following = settings.followUser }

    val layers = remember(mapView) {
        MainMapLayers(mapView, context).also { l ->
            mapView.overlays.add(0, object : Overlay() {
                override fun onScroll(e1: MotionEvent?, e2: MotionEvent?, dx: Float, dy: Float, map: MapView?): Boolean {
                    followingState.value = false
                    return false
                }
            })
            mapView.addTapListener(
                onTap = { false },
                onLongPress = { gp -> addAt = projection.toOffset(gp.latitude, gp.longitude); true },
            )
            mapView.addCopyright()
            mapView.addMapListener(object : MapListener {
                override fun onScroll(event: ScrollEvent?): Boolean {
                    saveCamera(c, mapView)
                    return false
                }

                override fun onZoom(event: ZoomEvent?): Boolean {
                    saveCamera(c, mapView)
                    zoomTick++
                    return false
                }
            })
        }
    }
    layers.setProjection(projection)

    val shapes by c.exploration.shapes.collectAsStateWithLifecycle()
    val paths by c.paths.paths.collectAsStateWithLifecycle()
    val pins by c.places.pins.collectAsStateWithLifecycle(emptyList())
    val destinations by c.places.destinations.collectAsStateWithLifecycle(emptyList())
    val photos by c.photos.photos.collectAsStateWithLifecycle(emptyList())

    LaunchedEffect(shapes, settings.exploredColor, layersPref.explored) {
        layers.explored.shapes = shapes
        layers.explored.setColor(settings.exploredColor)
        layers.explored.isEnabled = layersPref.explored
        mapView.invalidate()
    }
LaunchedEffect(paths, accent, layersPref.paths, settings.bridgePathsSolid) {
        layers.paths.data = paths
        layers.paths.setColor(accent)
        layers.paths.isEnabled = layersPref.paths != PathRange.OFF
        layers.paths.bridgeSolid = settings.bridgePathsSolid
        mapView.invalidate()
    }
    LaunchedEffect(settings.circleRadiusM, layersPref.circle, accent) {
        layers.circle.radiusM = settings.circleRadiusM
        layers.circle.setColor(accent)
        layers.circle.isEnabled = layersPref.circle
        mapView.invalidate()
    }
    LaunchedEffect(pins, layersPref.pins, accent, projection) {
        layers.setPins(pins, projection, accent, layersPref.pins) { selection = PlaceSelection.Pin(it) }
        mapView.invalidate()
    }
    LaunchedEffect(destinations, layersPref.destinations, accent, projection) {
        layers.setDestinations(destinations, projection, accent, layersPref.destinations) { selection = PlaceSelection.Destination(it) }
        mapView.invalidate()
    }
    LaunchedEffect(photos, layersPref.photos) {
        val byId = photos.associateBy { it.id }
        layers.photos.isEnabled = layersPref.photos
        layers.photos.onPhoto = { id -> byId[id]?.let(onOpenPhoto) }
        layers.photos.onCluster = { ids, at ->
            if (mapView.zoomLevelDouble < mapView.maxZoomLevel - 0.5) {
                following = false
                mapView.controller.animateTo(at, (mapView.zoomLevelDouble + 2).coerceAtMost(mapView.maxZoomLevel), 400L)
            } else {
                clusterList = ids
            }
        }
        layers.photos.setItems(photos.mapNotNull { p -> if (p.x != null && p.y != null) p.id to Offset(p.x!!, p.y!!) else null }, mapView)
    }
    LaunchedEffect(zoomTick) {
        delay(250)
        layers.photos.recluster(mapView)
    }

    LaunchedEffect(tileVersion) {
        if (tileVersion > 0) {
            mapView.tileProvider.clearTileCache()
            mapView.invalidate()
        }
    }

    val running by c.tracking.running.collectAsStateWithLifecycle()
    val gpsOn by c.tracking.gpsEnabled.collectAsStateWithLifecycle()
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) resumeTick++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    var hasFine by remember { mutableStateOf(c.tracking.hasFineLocation()) }
    var coarseOnly by remember { mutableStateOf(c.tracking.hasCoarseOnly()) }
    var deniedOnce by remember { mutableStateOf(false) }
    var locationDialog by remember { mutableStateOf(false) }
    fun hasActivityPermission() = android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q ||
        androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
    var hasActivity by remember { mutableStateOf(hasActivityPermission()) }
    var activityDeniedOnce by remember { mutableStateOf(false) }
    val activityLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasActivity = granted
        if (granted) c.tracking.refreshPermissions(context) else activityDeniedOnce = true
    }
    LaunchedEffect(resumeTick) {
        hasActivity = hasActivityPermission()
        hasFine = c.tracking.hasFineLocation()
        coarseOnly = c.tracking.hasCoarseOnly()
        c.tracking.refreshGps()
    }
    var displayPosition by remember { mutableStateOf<TrackRecorder.LiveFix?>(null) }
    var lastKnown by remember(projection, hasFine) {
        mutableStateOf(if (hasFine) lastKnownOffset(context, projection)?.let { TrackRecorder.LiveFix(it, Float.MAX_VALUE, 0L) } else null)
    }
    LaunchedEffect(trackedPosition) { trackedPosition?.let { displayPosition = it } }
    val livePosition = trackedPosition ?: displayPosition
    val position = livePosition ?: lastKnown
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(active, lifecycle) {
        if (!active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = SystemClock.elapsedRealtime()
                delay(FIX_CHECK_INTERVAL_MS)
            }
        }
    }
    val hasGoodFix = livePosition != null && now - livePosition.goodAt < FIX_LOST_AFTER_MS
    val isLive = gpsOn && hasGoodFix
    var lastPendingTap by remember { mutableLongStateOf(0L) }
    fun onPendingClick() {
        val tappedAt = SystemClock.elapsedRealtime()
        if (tappedAt - lastPendingTap < PENDING_TAP_COOLDOWN_MS) return
        lastPendingTap = tappedAt
        c.post(UiMessage.Info(R.string.fetching_location))
    }
    DisposableEffect(active, hasFine, trackedPosition == null, projection) {
        if (!active || !hasFine || trackedPosition != null) {
            onDispose { }
        } else {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
            val listener = android.location.LocationListener { loc ->
                val offset = projection.toOffset(loc.latitude, loc.longitude)
                val accuracy = if (loc.hasAccuracy()) loc.accuracy else Float.MAX_VALUE
                val goodAt = if (accuracy <= FilterConfig().maxAccuracyM) loc.elapsedRealtimeNanos / 1_000_000L else displayPosition?.goodAt ?: 0L
                displayPosition = TrackRecorder.LiveFix(offset, accuracy, loc.time, goodAt)
            }
            val providers = buildList {
                add(android.location.LocationManager.GPS_PROVIDER to 2000L)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) add(android.location.LocationManager.FUSED_PROVIDER to 2000L)
                add(android.location.LocationManager.NETWORK_PROVIDER to 5000L)
            }
            for ((provider, interval) in providers) {
                try {
                    @Suppress("MissingPermission")
                    lm.requestLocationUpdates(provider, interval, 0f, listener, context.mainLooper)
                } catch (_: Exception) {}
            }
            onDispose { runCatching { lm.removeUpdates(listener) } }
        }
    }
    LaunchedEffect(livePosition != null) { if (livePosition != null) lastKnown = null }

    LaunchedEffect(position, heading, accent, isLive) {
        layers.location.position = position?.let { projection.geo(it.offset) }
        layers.location.accuracyM = position?.accuracy ?: 0f
        layers.location.heading = if (isLive) heading else null
        layers.location.stale = !isLive
        layers.location.color = accent
        mapView.invalidate()
    }

    val focus by c.mapFocus.collectAsStateWithLifecycle()
    var centeredOnFix by remember { mutableStateOf(c.mapCamera != null) }
    LaunchedEffect(projection) {
        val cam = c.mapCamera
        if (cam != null) {
            mapView.controller.setZoom(cam.zoom)
            mapView.controller.setCenter(GeoPoint(cam.lat, cam.lon))
        } else {
            val last = c.recorder.lastFix.value?.offset ?: lastKnownOffset(context, projection)
            val recorded = if (last == null) runCatching { c.db.trackDao().lastPoint() }.getOrNull() else null
            if (last != null) {
                mapView.controller.setZoom(17.0)
                mapView.controller.setCenter(projection.geo(last))
                centeredOnFix = true
            } else if (recorded != null) {
                mapView.controller.setZoom(17.0)
                mapView.controller.setCenter(projection.geo(recorded.x, recorded.y))
            } else {
                mapView.controller.setZoom(16.0)
                mapView.controller.setCenter(projection.geo(0.0, 0.0))
            }
        }
    }
    LaunchedEffect(focus) {
        val f = focus ?: return@LaunchedEffect
        following = false
        mapView.controller.setZoom(18.0)
        mapView.controller.animateTo(projection.geo(f))
        centeredOnFix = true
        c.mapFocus.value = null
    }
    LaunchedEffect(position) {
        val p = position ?: return@LaunchedEffect
        if (!centeredOnFix) {
            centeredOnFix = true
            mapView.controller.animateTo(projection.geo(p.offset), 17.0, 600L)
        }
    }

    LaunchedEffect(livePosition?.offset, following, isLive) {
        val p = livePosition ?: return@LaunchedEffect
        if (!following || !isLive || !centeredOnFix) return@LaunchedEffect
        runCatching { mapView.controller.animateTo(projection.geo(p.offset), mapView.zoomLevelDouble, 500L) }
    }

    fun recenterOnUser() {
        following = settings.followUser
        val p = c.recorder.lastFix.value ?: position ?: return
        runCatching {
            mapView.controller.animateTo(projection.geo(p.offset), mapView.zoomLevelDouble.coerceAtLeast(17.0), 500L)
        }
    }

    LaunchedEffect(Unit) {
        c.mapRecenterTrigger.receiveAsFlow().collect { recenterOnUser() }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasFine = c.tracking.hasFineLocation()
        coarseOnly = c.tracking.hasCoarseOnly()
        if (hasFine) c.tracking.startIfAllowed(context) else { deniedOnce = true; locationDialog = true }
    }
    fun requestLocation() = permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    if (locationDialog) {
        com.walksim.app.ui.common.PermissionDialog(R.string.permdlg_location_title, R.string.permdlg_location_message) { locationDialog = false }
    }
    fun openAppSettings() = context.openAppSettings()

    var askAfterGps by remember { mutableStateOf(false) }
    LaunchedEffect(gpsOn, resumeTick) {
        if (askAfterGps && gpsOn) {
            askAfterGps = false
            if (!c.tracking.hasFineLocation()) { if (deniedOnce) openAppSettings() else requestLocation() }
        }
    }
    fun onLocateClick() = when {
        !gpsOn -> { askAfterGps = !hasFine; context.openLocationSettings() }
        !hasFine -> if (deniedOnce) openAppSettings() else requestLocation()
        else -> recenterOnUser()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FloatingActionButton(onClick = { showLayers = true }) { Icon(Icons.Outlined.Layers, stringResource(R.string.layers)) }
                FloatingActionButton(onClick = { onLocateClick() }) {
                    when {
                        !hasFine || !gpsOn -> Icon(Icons.Outlined.LocationDisabled, stringResource(R.string.recenter))
                        !hasGoodFix -> Icon(Icons.Outlined.LocationSearching, stringResource(R.string.searching_gps))
                        following -> Icon(Icons.Filled.MyLocation, stringResource(R.string.recenter))
                        else -> Icon(Icons.Outlined.MyLocation, stringResource(R.string.recenter))
                    }
                }
            }
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
    ) { _ ->
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        AndroidView(factory = {mapView}, modifier = Modifier.fillMaxSize())

        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                !hasFine && coarseOnly -> Banner(
                    stringResource(R.string.precise_needed),
                    stringResource(if (deniedOnce) R.string.open_settings else R.string.allow),
                ) { if (deniedOnce) openAppSettings() else requestLocation() }
                !hasFine -> Banner(
                    stringResource(R.string.location_needed),
                    stringResource(if (deniedOnce) R.string.open_settings else R.string.allow),
                ) { if (deniedOnce) openAppSettings() else requestLocation() }
                !gpsOn -> Banner(stringResource(R.string.gps_off), stringResource(R.string.turn_on)) { context.openLocationSettings() }
                !hasActivity -> Banner(
                    stringResource(R.string.activity_needed),
                    stringResource(if (activityDeniedOnce) R.string.open_settings else R.string.allow),
                ) {
                    if (activityDeniedOnce) openAppSettings()
                    else activityLauncher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                }
            }
            if (hasFine && gpsOn) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TrackingChip(paused = settings.trackingPaused, running = running) {
                        if (settings.trackingPaused) c.tracking.resumeByUser(context) else c.tracking.pauseByUser()
                    }
                    Spacer(Modifier.weight(1f))
                    if (!hasGoodFix) LocationPendingIndicator { onPendingClick() }
                }
            }
        }

    }
    }

    if (showLayers) {
        LayerSheet(layers = layersPref, onChange = { change -> c.settings.updateLayers(change) }, onDismiss = { showLayers = false })
    }
    clusterList?.let { ids ->
        val byId = photos.associateBy { it.id }
        ClusterDialog(c, ids.mapNotNull { byId[it] }, onOpen = { clusterList = null; onOpenPhoto(it) }, onDismiss = { clusterList = null })
    }

    PlaceSelectionFlow(c, selection, onClear = { selection = null }, projection, onShowOnMap = null, allPins = pins, userOffset = position?.offset)
    PlaceCreationFlow(c, projection, addAt, distancePinCount = pins.count { it.isDistance }, onDone = { addAt = null })
}

internal fun lastKnownOffset(context: Context, projection: LocalProjection): Offset? {
    val granted = androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
    if (!granted) return null
    return runCatching {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
        @Suppress("MissingPermission")
        val providers = buildList {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) add(android.location.LocationManager.FUSED_PROVIDER)
            add(android.location.LocationManager.GPS_PROVIDER)
            add(android.location.LocationManager.NETWORK_PROVIDER)
            add(android.location.LocationManager.PASSIVE_PROVIDER)
        }
        @Suppress("MissingPermission")
        val loc = providers.mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }.maxByOrNull { it.time }
        loc?.let { projection.toOffset(it.latitude, it.longitude) }
    }.getOrNull()
}

private fun saveCamera(c: AppContainer, mapView: MapView) {
    val center = mapView.mapCenter
    c.mapCamera = MapCamera(center.latitude, center.longitude, mapView.zoomLevelDouble)
}

@Composable
private fun rememberHeading(active: Boolean): Float? {
    val context = LocalContext.current
    var heading by remember { mutableStateOf<Float?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(active, lifecycle) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val rotation = FloatArray(9)
        val orientation = FloatArray(3)
        var last = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val now = System.currentTimeMillis()
                if (now - last < 100) return
                last = now
                SensorManager.getRotationMatrixFromVector(rotation, event.values)
                SensorManager.getOrientation(rotation, orientation)
                var deg = Math.toDegrees(orientation[0].toDouble()).toFloat() + 90f * displayRotation(context)
                deg = ((deg % 360f) + 360f) % 360f
                val prev = heading
                heading = if (prev == null) deg else smooth(prev, deg)
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> if (active && sensor != null) sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
                Lifecycle.Event.ON_PAUSE -> sm.unregisterListener(listener)
                else -> Unit
            }
        }
        if (active && sensor != null && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            sm.unregisterListener(listener)
        }
    }
    return heading
}

private fun smooth(prev: Float, next: Float): Float {
    var diff = next - prev
    if (diff > 180f) diff -= 360f
    if (diff < -180f) diff += 360f
    return ((prev + diff * 0.25f) + 360f) % 360f
}

private fun displayRotation(context: Context): Int {
    val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    return when (dm.getDisplay(Display.DEFAULT_DISPLAY)?.rotation) {
        AndroidSurface.ROTATION_90 -> 1
        AndroidSurface.ROTATION_180 -> 2
        AndroidSurface.ROTATION_270 -> 3
        else -> 0
    }
}

@Composable
private fun LocationPendingIndicator(onClick: () -> Unit) {
    val alpha by rememberInfiniteTransition(label = "locationPending").animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "locationPendingAlpha",
    )
    IconButton(onClick = onClick) {
        Icon(
            Icons.Outlined.LocationDisabled,
            contentDescription = stringResource(R.string.location_unavailable),
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.alpha(alpha),
        )
    }
}

@Composable
private fun TrackingChip(paused: Boolean, running: Boolean, onToggle: () -> Unit) {
    if (!paused && !running) return
    ElevatedAssistChip(
        onClick = onToggle,
        label = { Text(stringResource(if (paused) R.string.tracking_paused else R.string.tracking_on)) },
        leadingIcon = {
            Icon(
                if (paused) Icons.Outlined.PauseCircle else Icons.AutoMirrored.Outlined.DirectionsWalk,
                contentDescription = null,
                modifier = Modifier.size(AssistChipDefaults.IconSize),
            )
        },
    )
}

@Composable
private fun Banner(text: String, action: String, onAction: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LayerSheet(layers: Layers, onChange: ((Layers) -> Layers) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.paths),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            SegmentedChoiceRow(
                options = listOf(
                    PathRange.OFF to stringResource(R.string.paths_off),
                    PathRange.TODAY to stringResource(R.string.paths_today),
                    PathRange.WEEK to stringResource(R.string.paths_week),
                    PathRange.MONTH to stringResource(R.string.paths_month),
                    PathRange.ALL to stringResource(R.string.paths_all),
                ),
                selected = layers.paths,
                onSelect = { range -> onChange { it.copy(paths = range) } },
            )
            ThinDivider(Modifier.padding(top = 16.dp))
            ToggleRow(stringResource(R.string.layer_explored), layers.explored) { v -> onChange { it.copy(explored = v) } }
            ToggleRow(stringResource(R.string.layer_circle), layers.circle) { v -> onChange { it.copy(circle = v) } }
            ToggleRow(stringResource(R.string.layer_pins), layers.pins) { v -> onChange { it.copy(pins = v) } }
            ToggleRow(stringResource(R.string.layer_destinations), layers.destinations) { v -> onChange { it.copy(destinations = v) } }
            ToggleRow(stringResource(R.string.layer_photos), layers.photos) { v -> onChange { it.copy(photos = v) } }
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    )
}

@Composable
private fun ClusterDialog(c: AppContainer, photos: List<PhotoEntity>, onOpen: (PhotoEntity) -> Unit, onDismiss: () -> Unit) {
    val locale = currentLocale()
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    AppDialog(
        title = pluralStringResource(R.plurals.photos_here, photos.size, photos.size),
        onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.close),
        onConfirm = onDismiss,
        dismissLabel = null,
    ) {
        LazyColumn {
            items(photos, key = { it.id }) { p ->
                ListItem(
                    headlineContent = { Text(Fmt.dateTime(p.takenAt, locale, settings.use24h)) },
                    leadingContent = { LocalImage(c.media.file(p.file), Modifier.size(48.dp), maxSide = 200) },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable { onOpen(p) },
                )
            }
        }
    }
}
