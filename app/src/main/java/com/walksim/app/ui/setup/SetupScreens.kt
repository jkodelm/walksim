package com.walksim.app.ui.setup

import android.Manifest
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.walksim.app.AppContainer
import com.walksim.app.R
import com.walksim.app.core.geo.LatLon
import com.walksim.app.ui.common.Fmt
import com.walksim.app.ui.common.ThinDivider
import com.walksim.app.ui.common.copySensitive
import com.walksim.app.ui.map.MarkerIcons
import com.walksim.app.ui.map.addCopyright
import com.walksim.app.ui.map.addTapListener
import com.walksim.app.ui.map.rememberMapView
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.infowindow.MarkerInfoWindow

private const val MIN_PICK_ZOOM = 15.0

enum class CenterPickerMode { SET, REPLACE, PHOTO }

@Composable
fun CenterPickerScreen(
    c: AppContainer,
    mode: CenterPickerMode,
    onConfirm: (LatLon) -> Unit,
    onCancel: (() -> Unit)?,
    initialPoint: LatLon? = null,
    onRemove: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val mapView = rememberMapView(c.settings.current.mapStyle)
    val accent = Color(c.settings.current.pathColor).toArgb()
    val initial = remember {
        when (mode) {
            CenterPickerMode.REPLACE -> c.center.value
            CenterPickerMode.PHOTO -> initialPoint ?: c.center.value
            CenterPickerMode.SET -> null
        }
    }
    var chosen by remember { mutableStateOf<GeoPoint?>(null) }
    var zoomHint by remember { mutableStateOf(false) }
    var coordInput by remember { mutableStateOf(if (mode == CenterPickerMode.PHOTO && initialPoint != null) Fmt.latLon(initialPoint) else "") }
    var coordVisible by remember { mutableStateOf(false) }
    var pendingPoint by remember { mutableStateOf<LatLon?>(null) }

    remember(mapView) {
        Marker(mapView).apply {
            setIcon(BitmapDrawable(context.resources, MarkerIcons.pin(context.resources.displayMetrics.density, accent)))
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            setInfoWindow(null as MarkerInfoWindow?)
            isEnabled = false
        }.also { m ->
            mapView.overlays.add(m)
            mapView.addTapListener(
                onTap = { p ->
                    if (mapView.zoomLevelDouble < MIN_PICK_ZOOM) {
                        zoomHint = true
                    } else {
                        zoomHint = false
                        chosen = p
                        coordInput = Fmt.latLon(LatLon(p.latitude, p.longitude))
                        m.position = p
                        m.isEnabled = true
                        mapView.invalidate()
                    }
                    true
                },
                onLongPress = { false },
            )
            if (mode == CenterPickerMode.PHOTO && initialPoint != null) {
                val gp = GeoPoint(initialPoint.lat, initialPoint.lon)
                chosen = gp
                m.position = gp
                m.isEnabled = true
            }
            if (initial != null) {
                mapView.controller.setZoom(16.0)
                mapView.controller.setCenter(GeoPoint(initial.lat, initial.lon))
            } else {
                mapView.controller.setZoom(3.0)
                mapView.controller.setCenter(GeoPoint(30.0, 5.0))
            }
        }
    }

    val copyright = remember(mapView) { mapView.addCopyright() }
    var bottomBarHeight by remember { mutableIntStateOf(0) }
    val creditGap = with(LocalDensity.current) { 4.dp.roundToPx() }
    LaunchedEffect(copyright, bottomBarHeight) {
        copyright.setOffset(0, bottomBarHeight + creditGap)
        mapView.invalidate()
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
        ElevatedCard(Modifier.statusBarsPadding().padding(12.dp).fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                val (titleRes, explainRes) = when (mode) {
                    CenterPickerMode.SET -> R.string.center_title to R.string.center_explain
                    CenterPickerMode.REPLACE -> R.string.center_replace_title to R.string.center_replace_explain
                    CenterPickerMode.PHOTO -> R.string.photo_location_title to R.string.photo_location_explain
                }
                Text(stringResource(titleRes), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(explainRes),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (zoomHint) {
                    Spacer(Modifier.height(6.dp))
                    Text(stringResource(R.string.center_zoom_in), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = coordInput,
                    onValueChange = { coordInput = it },
                    label = { Text(stringResource(R.string.center_coords)) },
                    singleLine = true,
                    visualTransformation = if (coordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    trailingIcon = {
                        IconButton(onClick = { coordVisible = !coordVisible }) {
                            Icon(if (coordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, null)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Surface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { bottomBarHeight = it.height },
            tonalElevation = 3.dp,
        ) {
            Row(
                Modifier.navigationBarsPadding().imePadding().padding(16.dp).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (onCancel != null) {
                    OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.cancel)) }
                }
                if (onRemove != null) {
                    OutlinedButton(onClick = onRemove, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.photo_location_remove)) }
                }
                Button(
                    onClick = {
                        parseCoords(coordInput)?.let { point ->
                            if (mode == CenterPickerMode.PHOTO) onConfirm(point)
                            else pendingPoint = point
                        }
                    },
                    enabled = parseCoords(coordInput) != null,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        stringResource(
                            when (mode) {
                                CenterPickerMode.SET -> R.string.center_confirm
                                CenterPickerMode.REPLACE -> R.string.change_center_point
                                CenterPickerMode.PHOTO -> R.string.photo_location_confirm
                            }
                        )
                    )
                }
            }
        }
    }
    pendingPoint?.let { point ->
        CenterConfirmDialog(c, mode, point, onBack = { pendingPoint = null }, onConfirm = { pendingPoint = null; onConfirm(point) })
    }
}

@Composable
private fun CenterConfirmDialog(
    c: AppContainer,
    mode: CenterPickerMode,
    point: LatLon,
    onBack: () -> Unit,
    onConfirm: () -> Unit,
) {
    val context = LocalContext.current
    val coords = Fmt.latLon(point)
    AlertDialog(
        onDismissRequest = onBack,
        title = { Text(stringResource(R.string.center_save_title)) },
        text = {
            Column {
                Text(stringResource(if (mode == CenterPickerMode.REPLACE) R.string.center_replace_save_text else R.string.center_save_text))
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = coords,
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text(stringResource(R.string.center_point)) },
                    visualTransformation = PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { copySensitive(c, context, context.getString(R.string.center_point), coords) }) {
                            Icon(Icons.Outlined.ContentCopy, stringResource(R.string.copy_coordinates))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(if (mode == CenterPickerMode.REPLACE) R.string.change_center_point else R.string.continue_label))
            }
        },
        dismissButton = { TextButton(onClick = onBack) { Text(stringResource(R.string.back)) } },
    )
}

@Composable
fun PermissionsScreen(c: AppContainer) {
    val context = LocalContext.current
    val groups = remember {
        buildList {
            add(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            add(arrayOf(Manifest.permission.CAMERA))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(arrayOf(Manifest.permission.ACTIVITY_RECOGNITION))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        }
    }
    var step by rememberSaveable { mutableIntStateOf(0) }
    lateinit var launcher: ManagedActivityResultLauncher<Array<String>, Map<String, Boolean>>
    launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        step++
        if (step < groups.size) {
            launcher.launch(groups[step])
        } else {
            c.settings.update { it.copy(onboarded = true) }
            c.tracking.startIfAllowed(context)
        }
    }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        Text(stringResource(R.string.permissions_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.permissions_intro), color = MaterialTheme.colorScheme.onSurfaceVariant)
        ThinDivider()
        PermissionItem(stringResource(R.string.perm_location_title), stringResource(R.string.perm_location_text))
        PermissionItem(stringResource(R.string.perm_camera_title), stringResource(R.string.perm_camera_text))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            PermissionItem(stringResource(R.string.perm_activity_title), stringResource(R.string.perm_activity_text))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            PermissionItem(stringResource(R.string.perm_notifications_title), stringResource(R.string.perm_notifications_text))
        }
        ThinDivider()
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = { step = 0; launcher.launch(groups[0]) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(R.string.continue_label))
        }
        TextButton(onClick = { c.settings.update { it.copy(onboarded = true) } }, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.not_now))
        }
    }
}

@Composable
private fun PermissionItem(title: String, text: String) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun parseCoords(input: String): LatLon? {
    val text = input.trim()
    val parts = when {
        ';' in text -> text.split(';')
        text.count { it == ',' } == 1 && text.split(',').all { it.isNotBlank() } && !text.contains(Regex("""\d,\d+\s""")) -> text.split(',')
        else -> text.split(Regex("""\s+|,\s+""")).filter { it.isNotBlank() }
    }.map { it.trim().trimEnd(',').replace(',', '.') }
    if (parts.size != 2) return null
    val lat = parts[0].toDoubleOrNull() ?: return null
    val lon = parts[1].toDoubleOrNull() ?: return null
    if (lat.isNaN() || lon.isNaN()) return null
    return LatLon(lat, lon).takeIf { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 }
}
