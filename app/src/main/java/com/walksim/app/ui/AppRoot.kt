package com.walksim.app.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.walksim.app.AppContainer
import com.walksim.app.R
import com.walksim.app.core.geo.LatLon
import com.walksim.app.core.geo.LocalProjection
import com.walksim.app.core.tabs.TabId
import com.walksim.app.data.UiMessage
import com.walksim.app.data.db.PhotoEntity
import com.walksim.app.data.prefs.ThemeMode
import com.walksim.app.ui.common.AppDialog
import com.walksim.app.ui.common.BusyOverlay
import com.walksim.app.ui.common.CoordinateDownloadDialog
import com.walksim.app.ui.common.Fmt
import com.walksim.app.ui.common.currentLocale
import com.walksim.app.ui.common.rememberFileSaver
import com.walksim.app.ui.common.startPhotoDownload
import com.walksim.app.ui.common.startPhotoDownloadToFolder
import com.walksim.app.ui.map.MapScreen
import com.walksim.app.ui.places.PhotoViewer
import com.walksim.app.ui.settings.SettingsScreen
import com.walksim.app.ui.setup.CenterPickerMode
import com.walksim.app.ui.setup.CenterPickerScreen
import com.walksim.app.ui.setup.PermissionsScreen
import com.walksim.app.ui.souvenirs.SouvenirsScreen
import com.walksim.app.ui.stats.StatsScreen
import com.walksim.app.ui.theme.WalkSimTheme
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

@Composable
fun AppRoot(c: AppContainer) {
    val center by c.center.collectAsStateWithLifecycle()
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val dark = when (settings.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    WalkSimTheme(dark = dark, accent = settings.appColor) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val ctr = center
            Box(Modifier.fillMaxSize()) {
                when {
                    ctr == null -> CenterPickerScreen(c, CenterPickerMode.SET, onConfirm = { c.setCenter(it) }, onCancel = null)
                    !settings.onboarded -> PermissionsScreen(c)
                    else -> MainScreen(c, ctr)
                }
                if (settings.statusBarBackground) {
                    Box(
                        Modifier.align(Alignment.TopStart).fillMaxWidth()
                            .windowInsetsTopHeight(WindowInsets.statusBars)
                            .background(MaterialTheme.colorScheme.background),
                    )
                }
            }
            val busy by c.busy.collectAsStateWithLifecycle()
            BusyOverlay(busy)
        }
    }
}

private val TabId.label: Int
    get() = when (this) {
        TabId.MAP -> R.string.tab_map
        TabId.SOUVENIRS -> R.string.tab_souvenirs
        TabId.STATS -> R.string.tab_stats
        TabId.SETTINGS -> R.string.tab_settings
    }

private val TabId.icon: ImageVector
    get() = when (this) {
        TabId.MAP -> Icons.Outlined.Map
        TabId.SOUVENIRS -> Icons.Outlined.Collections
        TabId.STATS -> Icons.Outlined.BarChart
        TabId.SETTINGS -> Icons.Outlined.Settings
    }

@Composable
private fun MainScreen(c: AppContainer, center: LatLon) {
    val projection = remember(center) { LocalProjection(center) }
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val tabs = settings.tabs
    val visible = tabs.visible
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    val activity = context as? androidx.activity.ComponentActivity
    val locale = currentLocale()
    var currentTab by remember { mutableStateOf(if (TabId.MAP in visible) TabId.MAP else visible.first()) }
    var openPhoto by remember { mutableStateOf<PhotoEntity?>(null) }
    var locationPhotos by remember { mutableStateOf<List<PhotoEntity>?>(null) }
    var datePhoto by remember { mutableStateOf<PhotoEntity?>(null) }
    var changeStep by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    var pendingCapturePath by rememberSaveable { mutableStateOf<String?>(null) }
    val photosList by c.photos.photos.collectAsStateWithLifecycle(emptyList())
    val openIndex = openPhoto?.let { p -> photosList.indexOfFirst { it.id == p.id }.takeIf { it >= 0 } }

    val dark = when (settings.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val cameraCapture = rememberLauncherForActivityResult(QuickTakePicture()) { ok ->
        val path = pendingCapturePath
        pendingCapturePath = null
        val file = path?.let(c.media::captureFile)
        if (ok && file != null && file.length() > 0) {
            c.scope.launch {
                val ctr = c.center.value
                val projection = ctr?.let { LocalProjection(it) }
                val fallbackOffset = projection?.let { proj ->
                    c.recorder.lastFix.value?.offset ?: runCatching {
                        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
                        @Suppress("MissingPermission")
                        val last = lm?.getLastKnownLocation(android.location.LocationManager.GPS_PROVIDER)
                            ?: lm?.getLastKnownLocation(android.location.LocationManager.NETWORK_PROVIDER)
                            ?: lm?.getLastKnownLocation(android.location.LocationManager.PASSIVE_PROVIDER)
                        last?.let { proj.toOffset(it.latitude, it.longitude) }
                    }.getOrNull()
                }
                c.photos.keepCapture(file, projection, c.recorder.currentAnchor(), fallbackOffset)
                c.post(UiMessage.Info(R.string.photo_kept))
            }
        } else {
            file?.delete()
        }
    }

    fun launchCamera() {
        val (file, uri) = c.media.newCaptureTarget()
        pendingCapturePath = file.path
        try {
            cameraCapture.launch(uri)
        } catch (_: ActivityNotFoundException) {
            file.delete()
            pendingCapturePath = null
            c.post(UiMessage.Info(R.string.no_camera_app))
        }
    }

    var cameraPermissionDialog by remember { mutableStateOf(false) }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else cameraPermissionDialog = true
    }
    if (cameraPermissionDialog) {
        com.walksim.app.ui.common.PermissionDialog(R.string.permdlg_camera_title, R.string.permdlg_camera_message) { cameraPermissionDialog = false }
    }

    fun startCamera() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            launchCamera()
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    fun goToTab(tab: TabId) {
        currentTab = tab
    }

    LaunchedEffect(Unit) {
        c.openMapTab.receiveAsFlow().collect {
            if (TabId.MAP in visible) goToTab(TabId.MAP)
        }
    }

    LaunchedEffect(Unit) {
        c.messages.collect { m ->
            val text = when (m) {
                is UiMessage.CircleCompleted -> context.getString(R.string.circle_completed_message, Fmt.radius(m.radiusM, locale, settings.useMiles))
                is UiMessage.Info -> if (m.arg != null) context.getString(m.resId, m.arg) else context.getString(m.resId)
                is UiMessage.Count -> context.resources.getQuantityString(m.resId, m.count, m.count)
            }
            if (c.appVisible.value || !showSystemToast(context, text)) {
                scope.launch {
                    snackbar.showSnackbar(text, duration = if (text.length > 80) SnackbarDuration.Long else SnackbarDuration.Short)
                }
            }
        }
    }

    if (changeStep == 1) {
        BackHandler { changeStep = 0 }
        CenterPickerScreen(
            c,
            CenterPickerMode.REPLACE,
            onConfirm = { new -> changeStep = 0; c.changeCenter(new) },
            onCancel = { changeStep = 0 },
        )
        return
    }

    locationPhotos?.let { list ->
        BackHandler { locationPhotos = null }
        val photoProjection = projection
        val located = list.firstOrNull { it.x != null && it.y != null }
        CenterPickerScreen(
            c,
            CenterPickerMode.PHOTO,
            onConfirm = { ll ->
                locationPhotos = null
                c.scope.launch {
                    val offset = photoProjection.toOffset(ll.lat, ll.lon)
                    list.forEach { c.photos.setLocation(it, offset) }
                    c.post(UiMessage.Info(R.string.location_saved))
                }
            },
            onCancel = { locationPhotos = null },
            initialPoint = located?.let { photoProjection.toLatLon(it.x!!, it.y!!) },
            onRemove = if (located != null) {
                {
                    locationPhotos = null
                    c.scope.launch {
                        list.forEach { c.photos.setLocation(it, null) }
                        c.post(UiMessage.Info(R.string.location_removed))
                    }
                }
            } else null,
        )
        return
    }

    BackHandler(enabled = currentTab != tabs.startPage.tab) { goToTab(tabs.startPage.tab) }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { if (currentTab != TabId.MAP && currentTab != TabId.SOUVENIRS) SnackbarHost(snackbar) },
        bottomBar = {
            var lastTabTap by remember { mutableStateOf<Pair<TabId, Long>?>(null) }
            NavigationBar {
                visible.forEach { tab ->
                    NavigationBarItem(
                        selected = currentTab == tab,
                        onClick = {
                            val now = SystemClock.elapsedRealtime()
                            val prev = lastTabTap
                            if (prev != null && prev.first == tab && now - prev.second < 350L) {
                                lastTabTap = null
                                if (tab == TabId.SOUVENIRS) startCamera()
                            } else {
                                lastTabTap = tab to now
                                goToTab(tab)
                            }
                        },
                        icon = { Icon(tab.icon, null) },
                        label = { Text(stringResource(tab.label), maxLines = 1) },
                    )
                }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            when (currentTab) {
                TabId.MAP -> MapScreen(c, projection, active = true, snackbar = snackbar) { openPhoto = it }
                TabId.SOUVENIRS -> SouvenirsScreen(
                    c, projection,
                    snackbar = snackbar,
                    onStartCamera = { startCamera() },
                    onSetLocation = { locationPhotos = it },
                    onOpenPhoto = { openPhoto = it },
                    onShowOnMap = { offset -> c.mapFocus.value = offset; goToTab(TabId.MAP) },
                )
                TabId.STATS -> StatsScreen(c, projection)
                TabId.SETTINGS -> SettingsScreen(c, onChangeCenter = { changeStep = 1 })
            }
        }
    }

    if (openIndex != null) {
        val byDay by c.stats.byDay.collectAsStateWithLifecycle()
        var downloadTarget by remember { mutableStateOf<PhotoEntity?>(null) }
        val saver = rememberFileSaver(c)
        val photosListLocal = photosList
        PhotoViewer(
            photos = photosListLocal,
            initialIndex = openIndex,
            fileFor = { c.media.file(it.file) },
            captionFor = { photo ->
                Fmt.dateTime(photo.takenAt, locale, settings.use24h)
            },
            onDownload = { photo -> downloadTarget = photo },
            onSetDate = { photo -> datePhoto = photo },
            onSetLocation = { photo -> locationPhotos = listOf(photo) },
            onDelete = { photo ->
                c.scope.launch {
                    c.photos.delete(photo)
                    c.post(UiMessage.Count(R.plurals.photos_deleted, 1))
                }
                openPhoto = null
            },
            onDismiss = { openPhoto = null },
        )
        datePhoto?.let { p -> com.walksim.app.ui.souvenirs.PhotoDateDialog(c, listOf(p)) { datePhoto = null } }
        downloadTarget?.let { p ->
            CoordinateDownloadDialog(
                title = stringResource(R.string.download_photo_title),
                onDismiss = { downloadTarget = null },
                onDownload = { coordinates ->
                    downloadTarget = null
                    startPhotoDownload(c, saver, p, coordinates, projection)
                },
                onFolder = if (c.photos.hasSaveFolder()) { coordinates ->
                    downloadTarget = null
                    startPhotoDownloadToFolder(c, p, coordinates, projection)
                } else null,
            )
        }
    }

    DestinationReachedDialogs(c)
}

private fun showSystemToast(context: Context, text: String): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU &&
        !NotificationManagerCompat.from(context).areNotificationsEnabled()
    ) return false
    return runCatching {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        true
    }.getOrDefault(false)
}

@Composable
private fun DestinationReachedDialogs(c: AppContainer) {
    val pending by c.places.unacknowledged.collectAsStateWithLifecycle(emptyList())
    val visible by c.appVisible.collectAsStateWithLifecycle()
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val locale = currentLocale()
    val d = pending.firstOrNull() ?: return
    if (!visible) return
    AppDialog(
        title = stringResource(R.string.destination_reached_title),
        onDismiss = {},
        dismissible = false,
        dismissLabel = null,
        confirmLabel = stringResource(R.string.ok),
        onConfirm = { c.scope.launch { c.places.acknowledge(d.id) } },
    ) {
        Column {
            Text(d.name, style = MaterialTheme.typography.titleMedium)
            d.reachedAt?.let { Text(Fmt.dateTime(it, locale, settings.use24h), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

private class QuickTakePicture : ActivityResultContracts.TakePicture() {
    override fun createIntent(context: Context, input: Uri): Intent =
        super.createIntent(context, input).putExtra("android.intent.extra.quickCapture", true)
}
