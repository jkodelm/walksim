package com.walksim.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.walksim.app.AppContainer
import com.walksim.app.R
import com.walksim.app.core.explore.CircleProgress
import com.walksim.app.core.geo.LocalProjection
import com.walksim.app.data.prefs.AppSettings
import com.walksim.app.ui.common.Fmt
import com.walksim.app.ui.common.currentLocale
import com.walksim.app.ui.map.CircleOverlay
import com.walksim.app.ui.map.ExploredOverlay
import com.walksim.app.ui.map.addCopyright
import com.walksim.app.ui.map.geo
import com.walksim.app.ui.map.rememberMapView
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.osmdroid.util.BoundingBox

private const val KM_M = 1000.0
private const val MI_M = 1609.344

private fun unitM(miles: Boolean) = if (miles) MI_M else KM_M

private fun toUnits(r: Int, miles: Boolean): Double = r / unitM(miles)

private fun fromUnits(v: Double, miles: Boolean): Int = CircleProgress.clampRadius((v * unitM(miles)).roundToInt(), miles)

private fun radiusText(r: Int, miles: Boolean): String = String.format(Locale.ROOT, "%.2f", toUnits(r, miles))

@Composable
fun ZoneCircleCard(c: AppContainer, settings: AppSettings, currentCoverage: Double) {
    val locale = currentLocale()
    val miles = settings.useMiles
    var draft by remember { mutableIntStateOf(CircleProgress.clampRadius(settings.circleRadiusM, miles)) }
    var text by remember { mutableStateOf(radiusText(settings.circleRadiusM, miles)) }
    var syncedRadius by remember { mutableIntStateOf(settings.circleRadiusM) }
    var syncedMiles by remember { mutableStateOf(miles) }
    if (syncedMiles != miles) {
        draft = CircleProgress.clampRadius(settings.circleRadiusM, miles)
        text = radiusText(draft, miles)
        syncedMiles = miles
        syncedRadius = settings.circleRadiusM
    } else if (syncedRadius != settings.circleRadiusM) {
        draft = CircleProgress.clampRadius(settings.circleRadiusM, miles)
        text = radiusText(settings.circleRadiusM, miles)
        syncedRadius = settings.circleRadiusM
    }
    var coverage by remember { mutableStateOf<Double?>(currentCoverage) }
    LaunchedEffect(draft) {
        delay(150)
        coverage = c.exploration.coverageFor(draft)
    }

    OutlinedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.zone_circle), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NumberField(text, Modifier.width(110.dp), onChange = { t ->
                    text = t
                    t.replace(',', '.').toDoubleOrNull()?.let { v -> draft = fromUnits(v, miles) }
                }) { text = radiusText(draft, miles) }
                Text(stringResource(if (miles) R.string.unit_mi else R.string.unit_km))
            }
            Slider(
                value = toUnits(draft, miles).toFloat().coerceIn(0.1f, 10f),
                onValueChange = { v ->
                    draft = fromUnits(v.toDouble(), miles)
                    text = radiusText(draft, miles)
                },
                valueRange = 0.1f..10f,
                steps = 0,
            )
            CirclePreview(c, draft)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.radius_explored, Fmt.radius(draft, locale, settings.useMiles), coverage?.let { Fmt.percent(it, locale) } ?: "…"),
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { c.settings.update { it.copy(circleRadiusM = draft) } },
                enabled = draft != settings.circleRadiusM,
            ) { Text(stringResource(R.string.save)) }
        }
    }
}

@Composable
private fun CirclePreview(c: AppContainer, radiusM: Int) {
    val context = LocalContext.current
    val center by c.center.collectAsStateWithLifecycle()
    val shapes by c.exploration.shapes.collectAsStateWithLifecycle()
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val accent = Color(settings.pathColor).toArgb()
    val ctr = center ?: return
    val projection = remember(ctr) { LocalProjection(ctr) }
    val mapView = rememberMapView(settings.mapStyle, interactive = false)
    val overlays = remember(mapView) {
        val d = context.resources.displayMetrics.density
        val explored = ExploredOverlay()
        val circle = CircleOverlay(d)
        mapView.overlays.add(explored)
        mapView.overlays.add(circle)
        mapView.addCopyright()
        explored to circle
    }
    LaunchedEffect(shapes, settings.exploredColor, projection) {
        overlays.first.local = projection
        overlays.first.shapes = shapes
        overlays.first.setColor(settings.exploredColor)
        mapView.invalidate()
    }
    LaunchedEffect(radiusM, accent, projection) {
        overlays.second.local = projection
        overlays.second.radiusM = radiusM
        overlays.second.isEnabled = true
        overlays.second.setColor(accent)
        val r = radiusM * 1.08
        val sw = projection.geo(-r, -r)
        val ne = projection.geo(r, r)
        val box = BoundingBox(ne.latitude, ne.longitude, sw.latitude, sw.longitude)
        val frame = { mapView.zoomToBoundingBox(box, false, 0) }
        if (mapView.width > 0 && mapView.height > 0) frame() else mapView.addOnFirstLayoutListener { _, _, _, _, _ -> frame() }
        mapView.invalidate()
    }
    OutlinedCard(Modifier.fillMaxWidth().height(200.dp)) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
    }
}
