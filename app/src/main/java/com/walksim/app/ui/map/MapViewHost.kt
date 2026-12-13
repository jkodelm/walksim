package com.walksim.app.ui.map

import android.content.Context
import android.view.MotionEvent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.walksim.app.data.prefs.MapStyle
import com.walksim.app.data.tiles.Tiles
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.MapEventsOverlay

data class MapCamera(val lat: Double, val lon: Double, val zoom: Double)

@Composable
fun rememberMapView(style: MapStyle, interactive: Boolean = true): MapView {
    val context = LocalContext.current
    val surface = MaterialTheme.colorScheme.surfaceVariant.toArgb()
    val mapView = remember { createMapView(context, style, interactive) }
    mapView.overlayManager.tilesOverlay.setLoadingBackgroundColor(surface)
    mapView.overlayManager.tilesOverlay.setLoadingLineColor(surface)

    LaunchedEffect(style) {
        val source = Tiles.source(style)
        if (mapView.tileProvider.tileSource.name() != source.name()) mapView.setTileSource(source)
        mapView.maxZoomLevel = source.maximumZoomLevel.toDouble().coerceAtMost(19.0)
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onResume()
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onDetach()
        }
    }
    return mapView
}

private class StaticMapView(context: Context) : MapView(context) {
    override fun dispatchTouchEvent(event: MotionEvent?): Boolean = false
}

private fun createMapView(context: Context, style: MapStyle, interactive: Boolean): MapView =
    (if (interactive) MapView(context) else StaticMapView(context)).apply {
        setTileSource(Tiles.source(style))
        setTilesScaledToDpi(true)
        setMultiTouchControls(interactive)
        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        setHorizontalMapRepetitionEnabled(false)
        setVerticalMapRepetitionEnabled(false)
        val ts = MapView.getTileSystem()
        setScrollableAreaLimitLatitude(ts.maxLatitude, ts.minLatitude, 0)
        minZoomLevel = 3.0
        maxZoomLevel = 19.0
        if (!interactive) isFlingEnabled = false
    }

fun MapView.addCopyright(): CopyrightOverlay =
    CopyrightOverlay(context).apply { setTextSize(9) }.also { overlays.add(it) }

fun MapView.addTapListener(
    onTap: (GeoPoint) -> Boolean = { false },
    onLongPress: (GeoPoint) -> Boolean = { false },
) {
    overlays.add(0, MapEventsOverlay(object : MapEventsReceiver {
        override fun singleTapConfirmedHelper(p: GeoPoint): Boolean = onTap(p)
        override fun longPressHelper(p: GeoPoint): Boolean = onLongPress(p)
    }))
}
