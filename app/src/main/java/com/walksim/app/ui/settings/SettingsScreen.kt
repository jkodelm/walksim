package com.walksim.app.ui.settings

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.walksim.app.AppContainer
import com.walksim.app.BuildConfig
import com.walksim.app.R
import com.walksim.app.core.backup.BackupCodec
import com.walksim.app.core.explore.CircleProgress
import com.walksim.app.core.security.CenterController
import com.walksim.app.core.tabs.TabConfig
import com.walksim.app.core.tabs.TabId
import com.walksim.app.core.tracking.FilterConfig
import com.walksim.app.core.transport.TransportType
import com.walksim.app.core.transport.TransportTypes
import com.walksim.app.data.BackupRepository
import com.walksim.app.data.UiMessage
import com.walksim.app.data.prefs.AppSettings
import com.walksim.app.data.prefs.MapStyle
import com.walksim.app.data.prefs.Palette
import com.walksim.app.data.prefs.ThemeMode
import com.walksim.app.ui.common.AppDialog
import com.walksim.app.ui.common.ColorRow
import com.walksim.app.ui.common.ConfirmDialog
import com.walksim.app.ui.common.DeviceAuth
import com.walksim.app.ui.common.Fmt
import com.walksim.app.ui.common.SectionLabel
import com.walksim.app.ui.common.TopTabs
import com.walksim.app.ui.common.copySensitive
import com.walksim.app.ui.common.currentLocale
import com.walksim.app.ui.common.label
import com.walksim.app.ui.common.readableFolder
import com.walksim.app.ui.common.rememberFileSaver
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(c: AppContainer, onChangeCenter: () -> Unit) {
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val exploration by c.exploration.state.collectAsStateWithLifecycle()
    val center by c.center.collectAsStateWithLifecycle()
    val locale = currentLocale()
    val context = LocalContext.current
    val uiScope = rememberCoroutineScope()
    val pager = rememberPagerState { 3 }
    var pendingImport by remember { mutableStateOf<BackupRepository.PendingImport?>(null) }
    var eraseStep by remember { mutableIntStateOf(0) }
    var confirmMovePoint by remember { mutableStateOf(false) }
    var confirmParisExport by remember { mutableStateOf(false) }
    var confirmClearMap by remember { mutableStateOf(false) }
    var confirmForget by remember { mutableStateOf(false) }
    var addingTransport by remember { mutableStateOf(false) }
    var deletingTransport by remember { mutableStateOf<TransportType?>(null) }
    var confirmRestoreTypes by remember { mutableStateOf(false) }
    var cacheBytes by remember { mutableLongStateOf(-1L) }
    val today = LocalDate.now().toString()
    val saver = rememberFileSaver(c)

    LaunchedEffect(Unit) { cacheBytes = runCatching { c.tileCacheBytes() }.getOrDefault(-1L) }

    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            c.scope.launch {
                val result = runCatching { c.withBusy(R.string.busy_reading_backup) { c.backup.readImport(uri) } }
                result.onSuccess { pendingImport = it }.onFailure { e ->
                    c.post(UiMessage.Info(if (e is BackupCodec.WrongCenter) R.string.import_wrong_center else R.string.import_invalid))
                }
            }
        }
    }
    val pickSaveFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                c.app.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            c.settings.update { it.copy(savePhotosFolderUri = uri.toString(), savePhotosFolderEnabled = true) }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        Column(Modifier.padding(padding).statusBarsPadding().fillMaxSize()) {
            TopTabs(
                labels = listOf(
                    stringResource(R.string.settings_tab_tracking),
                    stringResource(R.string.settings_tab_appearance),
                    stringResource(R.string.settings_tab_other),
                ),
                selected = pager.currentPage,
                onSelect = { index -> uiScope.launch { pager.animateScrollToPage(index) } },
            )
            HorizontalPager(state = pager, beyondViewportPageCount = 1, modifier = Modifier.weight(1f)) { page ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    when (page) {
                        0 -> {
                            SwitchRow(stringResource(R.string.enable_tracking), stringResource(R.string.enable_tracking_hint), !settings.trackingPaused) { v ->
                                if (v) c.tracking.resumeByUser(c.app) else c.tracking.pauseByUser()
                            }
                            SwitchRow(stringResource(R.string.background_tracking), stringResource(R.string.background_tracking_hint), settings.backgroundTracking) { v ->
                                c.settings.update { it.copy(backgroundTracking = v) }
                            }
                            BridgeSetting(settings) { minutes -> c.settings.update { it.copy(bridgeMinutes = minutes) } }
                            SwitchRow(stringResource(R.string.bridge_paths_solid), null, settings.bridgePathsSolid) { v ->
                                c.settings.update { it.copy(bridgePathsSolid = v) }
                            }
                            SwitchRow(stringResource(R.string.follow_user), stringResource(R.string.follow_user_hint), settings.followUser) { v ->
                                c.settings.update { it.copy(followUser = v) }
                            }
                            SwitchRow(stringResource(R.string.keep_screen_on), stringResource(R.string.keep_screen_on_hint), settings.keepScreenOn) { v ->
                                c.settings.update { it.copy(keepScreenOn = v) }
                            }
                            SwitchRow(stringResource(R.string.stats_active_days_only), stringResource(R.string.stats_active_days_only_hint), settings.statsActiveDaysOnly) { v ->
                                c.settings.update { it.copy(statsActiveDaysOnly = v) }
                            }
                            HorizontalDivider()
                            SectionLabel(stringResource(R.string.section_vibrations))
                            SwitchRow(stringResource(R.string.vibrate_circle), null, settings.vibrateOnCircle) { v -> c.settings.update { it.copy(vibrateOnCircle = v) } }
                            SwitchRow(stringResource(R.string.vibrate_destination), null, settings.vibrateOnDestination) { v -> c.settings.update { it.copy(vibrateOnDestination = v) } }
                            HorizontalDivider()
                            SectionLabel(stringResource(R.string.section_zone))
                            ZoneCircleCard(c, settings, exploration.coverage)
                            DiscoveryWidthSetting(settings, exploration.rebuildProgress) { w -> c.settings.update { it.copy(discoveryWidthM = w) } }
                            Spacer(Modifier.height(16.dp))
                            HorizontalDivider()
                            SectionLabel(stringResource(R.string.section_transport))
                            TransportTypesSetting(
                                types = settings.transportTypes,
                                onToggle = { type, on ->
                                    c.settings.update { st -> st.copy(transportTypes = st.transportTypes.map { if (it.id == type.id) it.copy(enabled = on) else it }) }
                                },
                                onDelete = { deletingTransport = it },
                                onAdd = { addingTransport = true },
                                onRestore = { confirmRestoreTypes = true },
                            )
                            Spacer(Modifier.height(24.dp))
                        }

                        1 -> {
                            val currentTags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
                            ChoiceRow(
                                title = stringResource(R.string.language),
                                options = listOf("" to stringResource(R.string.lang_system), "en" to "English", "fr" to "Français"),
                                selected = when {
                                    currentTags.startsWith("fr") -> "fr"
                                    currentTags.startsWith("en") -> "en"
                                    else -> ""
                                },
                            ) { tag -> AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag)) }
                            ChoiceRow(
                                title = stringResource(R.string.theme),
                                options = listOf(
                                    ThemeMode.SYSTEM.name to stringResource(R.string.theme_system),
                                    ThemeMode.LIGHT.name to stringResource(R.string.theme_light),
                                    ThemeMode.DARK.name to stringResource(R.string.theme_dark),
                                ),
                                selected = settings.theme.name,
                            ) { name -> c.settings.update { it.copy(theme = ThemeMode.valueOf(name)) } }
                            ChoiceRow(
                                title = stringResource(R.string.map_style),
                                options = listOf(
                                    MapStyle.MAPNIK.name to stringResource(R.string.style_standard),
                                    MapStyle.TOPO.name to stringResource(R.string.style_topo),
                                    MapStyle.CYCLE.name to stringResource(R.string.style_cycle),
                                ),
                                selected = settings.mapStyle.name,
                            ) { name -> c.settings.update { it.copy(mapStyle = MapStyle.valueOf(name)) } }
                            SwitchRow(stringResource(R.string.use_miles), stringResource(R.string.use_miles_hint), settings.useMiles) { v ->
                                c.settings.update { it.copy(useMiles = v, circleRadiusM = CircleProgress.clampRadius(it.circleRadiusM, v)) }
                            }
                            SwitchRow(stringResource(R.string.use_24h), stringResource(R.string.use_24h_hint), settings.use24h) { v ->
                                c.settings.update { it.copy(use24h = v) }
                            }
                            SwitchRow(stringResource(R.string.status_bar_background), stringResource(R.string.status_bar_background_hint), settings.statusBarBackground) { v ->
                                c.settings.update { it.copy(statusBarBackground = v) }
                            }
                            HorizontalDivider()
                            SectionLabel(stringResource(R.string.section_colors))
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.path_color)) },
                                supportingContent = { Text(stringResource(R.string.path_color_hint)) },
                            )
                            ColorRow(
                                selected = settings.pathColor, presets = Palette.presets, custom = settings.customColors,
                                onSelect = { col -> c.settings.update { it.copy(pathColor = col) } },
                                onCustom = { col -> c.settings.addCustomColor(col); c.settings.update { it.copy(pathColor = col) } },
                            )
                            ListItem(headlineContent = { Text(stringResource(R.string.explored_color)) })
                            ColorRow(
                                selected = settings.exploredColor, presets = Palette.presets, custom = settings.customColors,
                                onSelect = { col -> c.settings.update { it.copy(exploredColor = col) } },
                                onCustom = { col -> c.settings.addCustomColor(col); c.settings.update { it.copy(exploredColor = col) } },
                            )
                            ListItem(headlineContent = { Text(stringResource(R.string.app_color)) })
                            ColorRow(
                                selected = settings.appColor, presets = Palette.presets, custom = settings.customColors,
                                onSelect = { col -> c.settings.update { it.copy(appColor = col) } },
                                onCustom = { col -> c.settings.addCustomColor(col); c.settings.update { it.copy(appColor = col) } },
                            )
                            Spacer(Modifier.height(8.dp))
                            HorizontalDivider()
                            SectionLabel(stringResource(R.string.section_tabs))
                            TabsSetting(settings.tabs) { cfg -> c.settings.update { it.copy(tabs = cfg) } }
                            Spacer(Modifier.height(24.dp))
                        }

                        else -> {
                            SectionLabel(stringResource(R.string.center_point))
                            center?.let { ctr ->
                                ActionRow(stringResource(R.string.copy_center_point), stringResource(R.string.center_point_copy_hint)) {
                                    DeviceAuth.request(context, context.getString(R.string.copy_center_point), context.getString(R.string.center_point_auth)) {
                                        copySensitive(c, context, context.getString(R.string.center_point), Fmt.latLon(ctr))
                                    }
                                }
                            }
                            ActionRow(stringResource(R.string.change_center_point), stringResource(R.string.change_center_point_hint)) {
                                DeviceAuth.request(context, context.getString(R.string.change_center_point), context.getString(R.string.change_center_auth)) { onChangeCenter() }
                            }
                            ActionRow(stringResource(R.string.move_point), stringResource(R.string.move_point_hint)) { confirmMovePoint = true }
                            HorizontalDivider()

                            SectionLabel(stringResource(R.string.section_photos))
                            SwitchRow(stringResource(R.string.save_photos_folder), stringResource(R.string.save_photos_folder_hint), settings.savePhotosFolderEnabled) { v ->
                                if (v && settings.savePhotosFolderUri == null) pickSaveFolder.launch(null)
                                else c.settings.update { it.copy(savePhotosFolderEnabled = v) }
                            }
                            if (settings.savePhotosFolderEnabled) {
                                ActionRow(
                                    stringResource(R.string.choose_folder),
                                    settings.savePhotosFolderUri?.let { u -> remember(u) { readableFolder(c.app, u) } },
                                ) { pickSaveFolder.launch(null) }
                            }
                            HorizontalDivider()

                            SectionLabel(stringResource(R.string.section_data))
                            ActionRow(stringResource(R.string.export_stats_json), stringResource(R.string.export_stats_json_hint)) {
                                saver.save("walksim-stats-$today.json", "application/json", R.string.busy_exporting, R.string.export_done) { out ->
                                    val s = c.exploration.state.value
                                    c.backup.exportStatsJson(out, c.stats.general.value, s.radiusM, s.coverage, c.stats.days.value, s.cellAreaM2)
                                }
                            }
                            ActionRow(stringResource(R.string.export_paths_json), stringResource(R.string.export_paths_json_hint)) {
                                saver.save("walksim-paths-$today.json", "application/json", R.string.busy_exporting, R.string.export_done) { out -> c.backup.exportPathsJson(out) }
                            }
                            ActionRow(stringResource(R.string.export_backup), stringResource(R.string.export_backup_hint)) {
                                if (center == CenterController.PARIS) confirmParisExport = true
                                else saver.save("walksim-backup-$today.zip", "application/zip", R.string.busy_exporting, R.string.export_done) { out -> c.backup.exportBackup(out) }
                            }
                            ActionRow(stringResource(R.string.import_backup), stringResource(R.string.import_backup_hint)) {
                                importBackup.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                            }
                            val rebuild = exploration.rebuildProgress
                            if (rebuild != null) {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                    Text(stringResource(R.string.rebuilding))
                                    Spacer(Modifier.height(6.dp))
                                    LinearProgressIndicator(progress = { rebuild }, modifier = Modifier.fillMaxWidth())
                                }
                            } else {
                                ActionRow(stringResource(R.string.rebuild_derived), stringResource(R.string.rebuild_derived_hint)) {
                                    c.scope.launch { c.exploration.rebuild(silent = true) }
                                }
                            }
                            ActionRow(
                                stringResource(R.string.clear_map_data),
                                if (cacheBytes >= 0) stringResource(R.string.clear_map_data_hint, Fmt.megabytes(cacheBytes, locale)) else null,
                            ) { confirmClearMap = true }
                            HorizontalDivider()

                            SectionLabel(stringResource(R.string.section_reset))
                            ActionRow(stringResource(R.string.forget_center), stringResource(R.string.forget_center_hint), danger = true) { confirmForget = true }
                            ActionRow(stringResource(R.string.erase_all), stringResource(R.string.erase_all_hint), danger = true) { eraseStep = 1 }
                            HorizontalDivider()
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.about_line, BuildConfig.VERSION_NAME)) },
                            )
                            Spacer(Modifier.height(24.dp))
                        }
                    }
                }
            }
        }
    }

    pendingImport?.let { pending ->
        val summary = pending.summary
        AppDialog(
            title = stringResource(R.string.import_confirm_title),
            onDismiss = { pendingImport = null },
            confirmLabel = stringResource(R.string.import_apply),
            onConfirm = {
                pendingImport = null
                c.runBusy(R.string.busy_importing_backup, R.string.import_done) { c.backup.applyImport(pending) }
            },
        ) {
            Text(
                stringResource(
                    R.string.import_summary,
                    summary.newSessions, summary.newPoints, summary.duplicateSessions,
                    summary.newPins, summary.duplicatePins,
                    summary.newDestinations, summary.duplicateDestinations,
                    summary.newPhotos, summary.duplicatePhotos,
                ) + "\n" + stringResource(
                    if (summary.radiusApplied) R.string.import_radius_applied else R.string.import_radius_kept,
                    Fmt.radius(if (summary.radiusApplied) summary.backupRadiusM else settings.circleRadiusM, locale, settings.useMiles),
                )
            )
        }
    }

    if (addingTransport) {
        var name by remember { mutableStateOf("") }
        val trimmed = name.trim()
        AppDialog(
            title = stringResource(R.string.add_transport_title),
            onDismiss = { addingTransport = false },
            confirmLabel = stringResource(R.string.save),
            confirmEnabled = trimmed.isNotEmpty(),
            onConfirm = {
                addingTransport = false
                c.settings.update { st -> st.copy(transportTypes = st.transportTypes + TransportType(TransportTypes.newId(), trimmed)) }
            },
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(TRANSPORT_NAME_MAX) },
                label = { Text(stringResource(R.string.name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    deletingTransport?.let { type ->
        ConfirmDialog(
            title = stringResource(R.string.delete_transport_title, type.label()),
            text = stringResource(R.string.delete_transport_text),
            onConfirm = {
                deletingTransport = null
                c.settings.update { st -> st.copy(transportTypes = st.transportTypes.filter { it.id != type.id }) }
                c.scope.launch { c.stats.clearTag(type.id) }
            },
            onDismiss = { deletingTransport = null },
        )
    }
    if (confirmRestoreTypes) {
        ConfirmDialog(
            title = stringResource(R.string.restore_default_types),
            text = stringResource(R.string.restore_default_types_text),
            confirmLabel = stringResource(R.string.restore),
            danger = false,
            onConfirm = {
                confirmRestoreTypes = false
                c.settings.update { st -> st.copy(transportTypes = TransportTypes.withDefaultsRestored(st.transportTypes)) }
            },
            onDismiss = { confirmRestoreTypes = false },
        )
    }
    if (confirmParisExport) {
        ConfirmDialog(
            title = stringResource(R.string.paris_backup_title),
            text = stringResource(R.string.paris_backup_message),
            confirmLabel = stringResource(R.string.export_anyway),
            danger = true,
            onConfirm = {
                confirmParisExport = false
                saver.save("walksim-backup-$today.zip", "application/zip", R.string.busy_exporting, R.string.export_done) { out -> c.backup.exportBackup(out) }
            },
            onDismiss = { confirmParisExport = false },
        )
    }
    if (confirmMovePoint) {
        ConfirmDialog(
            title = stringResource(R.string.move_point),
            text = stringResource(R.string.move_point_confirm),
            confirmLabel = stringResource(R.string.move_to_paris),
            danger = false,
            onConfirm = { confirmMovePoint = false; c.moveCenterToParis() },
            onDismiss = { confirmMovePoint = false },
        )
    }
    if (confirmClearMap) {
        ConfirmDialog(
            title = stringResource(R.string.clear_map_data_title),
            text = stringResource(R.string.clear_map_data_text),
            confirmLabel = stringResource(R.string.clear),
            danger = false,
            onConfirm = {
                confirmClearMap = false
                uiScope.launch {
                    runCatching { c.withBusy(R.string.busy_clearing_map) { c.clearMapData() } }
                        .onSuccess { c.post(UiMessage.Info(R.string.map_data_cleared)) }
                        .onFailure { c.post(UiMessage.Info(R.string.operation_failed)) }
                    cacheBytes = runCatching { c.tileCacheBytes() }.getOrDefault(-1L)
                }
            },
            onDismiss = { confirmClearMap = false },
        )
    }
    if (confirmForget) {
        ConfirmDialog(
            title = stringResource(R.string.forget_center_title),
            text = stringResource(R.string.forget_center_text),
            confirmLabel = stringResource(R.string.forget_center_confirm),
            onConfirm = {
                confirmForget = false
                c.scope.launch { runCatching { c.withBusy(R.string.busy_forgetting_center) { c.logout() } } }
            },
            onDismiss = { confirmForget = false },
        )
    }
    when (eraseStep) {
        1 -> ConfirmDialog(
            title = stringResource(R.string.erase_title),
            text = stringResource(R.string.erase_text),
            confirmLabel = stringResource(R.string.erase_continue),
            onConfirm = { eraseStep = 2 },
            onDismiss = { eraseStep = 0 },
        )
        2 -> ConfirmDialog(
            title = stringResource(R.string.erase_title_2),
            text = stringResource(R.string.erase_text_2),
            confirmLabel = stringResource(R.string.erase_all),
            onConfirm = {
                eraseStep = 0
                c.scope.launch {
                    runCatching { c.withBusy(R.string.busy_erasing) { c.eraseAll() } }
                        .onFailure { c.post(UiMessage.Info(R.string.operation_failed)) }
                }
            },
            onDismiss = { eraseStep = 0 },
        )
    }
}

@Composable
private fun BridgeSetting(settings: AppSettings, onCommit: (Int) -> Unit) {
    var draft by remember(settings.bridgeMinutes) { mutableFloatStateOf(settings.bridgeMinutes.toFloat()) }
    var text by remember(settings.bridgeMinutes) { mutableStateOf(settings.bridgeMinutes.toString()) }
    ListItem(
        headlineContent = { Text(pluralStringResource(R.plurals.bridge_gaps, draft.roundToInt(), draft.roundToInt())) },
        supportingContent = { Text(stringResource(R.string.bridge_gaps_hint)) },
    )
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Slider(
            value = draft,
            onValueChange = { draft = it; text = it.roundToInt().toString() },
            onValueChangeFinished = { onCommit(draft.roundToInt()) },
            valueRange = 0f..FilterConfig.MAX_BRIDGE_MINUTES.toFloat(),
            steps = FilterConfig.MAX_BRIDGE_MINUTES - 1,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        NumberField(text, Modifier.width(88.dp), suffix = "min", onChange = { text = it }) {
            val v = text.toDoubleOrNull()?.roundToInt()?.coerceIn(0, FilterConfig.MAX_BRIDGE_MINUTES) ?: settings.bridgeMinutes
            draft = v.toFloat()
            text = v.toString()
            onCommit(v)
        }
    }
}

@Composable
private fun DiscoveryWidthSetting(settings: AppSettings, progress: Float?, onCommit: (Int) -> Unit) {
    val min = AppSettings.MIN_DISCOVERY_WIDTH_M
    val max = AppSettings.MAX_DISCOVERY_WIDTH_M
    var draft by remember(settings.discoveryWidthM) { mutableFloatStateOf(settings.discoveryWidthM.toFloat()) }
    var text by remember(settings.discoveryWidthM) { mutableStateOf(settings.discoveryWidthM.toString()) }
    fun snap(v: Float) = ((v / 5f).roundToInt() * 5).coerceIn(min, max)
    ListItem(
        headlineContent = { Text(stringResource(R.string.discovery_width)) },
        supportingContent = { Text(stringResource(R.string.discovery_width_hint)) },
    )
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Slider(
                value = draft,
                onValueChange = { draft = it; text = snap(it).toString() },
                onValueChangeFinished = { onCommit(snap(draft)) },
                valueRange = min.toFloat()..max.toFloat(),
                steps = (max - min) / 5 - 1,
                enabled = progress == null,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(12.dp))
            NumberField(text, Modifier.width(88.dp), suffix = "m", enabled = progress == null, onChange = { text = it }) {
                val v = snap(text.toFloatOrNull() ?: settings.discoveryWidthM.toFloat())
                draft = v.toFloat()
                text = v.toString()
                onCommit(v)
            }
        }
        if (progress != null) {
            Text(stringResource(R.string.rebuilding), style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        }
    }
}

private const val TRANSPORT_NAME_MAX = 30

@Composable
private fun TransportTypesSetting(
    types: List<TransportType>,
    onToggle: (TransportType, Boolean) -> Unit,
    onDelete: (TransportType) -> Unit,
    onAdd: () -> Unit,
    onRestore: () -> Unit,
) {
    types.forEach { type ->
        ListItem(
            headlineContent = { Text(type.label()) },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onDelete(type) }) { Icon(Icons.Outlined.Delete, stringResource(R.string.delete)) }
                    Switch(checked = type.enabled, onCheckedChange = { onToggle(type, it) })
                }
            },
        )
    }
    Row(Modifier.padding(horizontal = 8.dp)) {
        TextButton(onClick = onAdd) { Text(stringResource(R.string.add_transport)) }
        TextButton(onClick = onRestore) { Text(stringResource(R.string.restore_default_types)) }
    }
}

@Composable
private fun TabsSetting(config: TabConfig, onChange: (TabConfig) -> Unit) {
    config.order.forEachIndexed { i, tab ->
        ListItem(
            headlineContent = { Text(stringResource(tabLabel(tab))) },
            trailingContent = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { onChange(config.moveUp(tab)) }, enabled = i > 0) {
                        Icon(Icons.Outlined.KeyboardArrowUp, stringResource(R.string.move_up))
                    }
                    IconButton(onClick = { onChange(config.moveDown(tab)) }, enabled = i < config.order.size - 1) {
                        Icon(Icons.Outlined.KeyboardArrowDown, stringResource(R.string.move_down))
                    }
                    Switch(
                        checked = tab !in config.hidden,
                        onCheckedChange = { show -> onChange(config.setHidden(tab, !show)) },
                        enabled = tab != TabId.SETTINGS,
                    )
                }
            },
        )
    }
    TextButton(onClick = { onChange(TabConfig.DEFAULT) }, modifier = Modifier.padding(horizontal = 8.dp)) {
        Text(stringResource(R.string.reset_default))
    }
}

fun tabLabel(tab: TabId) = when (tab) {
    TabId.MAP -> R.string.tab_map
    TabId.SOUVENIRS -> R.string.tab_souvenirs
    TabId.STATS -> R.string.tab_stats
    TabId.SETTINGS -> R.string.tab_settings
}

@Composable
fun NumberField(
    value: String,
    modifier: Modifier,
    suffix: String? = null,
    enabled: Boolean = true,
    onChange: (String) -> Unit,
    onDone: () -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.replace(',', '.').take(7)) },
        singleLine = true,
        enabled = enabled,
        suffix = suffix?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier,
    )
}

@Composable
private fun ChoiceRow(title: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(options.firstOrNull { it.first == selected }?.second ?: "") },
        modifier = Modifier.clickable { open = true },
    )
    if (open) {
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title) },
            text = {
                Column {
                    options.forEach { (key, label) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(selected = key == selected, role = Role.RadioButton) {
                                    open = false
                                    if (key != selected) onSelect(key)
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = key == selected, onClick = null)
                            Spacer(Modifier.width(16.dp))
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
fun ActionRow(title: String, hint: String? = null, danger: Boolean = false, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) },
        supportingContent = hint?.let { { Text(it) } },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
fun SwitchRow(title: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = hint?.let { { Text(it) } },
        trailingContent = { Switch(checked = checked, onCheckedChange = null) },
        modifier = Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
    )
}
