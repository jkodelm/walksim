package com.walksim.app.ui.places

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.walksim.app.R
import com.walksim.app.core.geo.Offset
import com.walksim.app.core.transport.TransportType
import com.walksim.app.core.transport.TransportTypes
import com.walksim.app.data.db.PhotoEntity
import com.walksim.app.data.media.MediaStorage
import com.walksim.app.ui.common.AppDialog
import com.walksim.app.ui.common.ConfirmDialog
import com.walksim.app.ui.common.FullScreenDialogWindow
import com.walksim.app.ui.common.LocalImage
import com.walksim.app.ui.common.label
import java.io.File
import kotlinx.coroutines.launch

data class PlaceDraft(val name: String = "", val description: String = "", val photo: String? = null, val transportMode: String = "none", val photoOffset: Offset? = null)

@Composable
fun AddPlaceChooser(
    onPin: () -> Unit,
    onDistancePin: () -> Unit,
    onDestination: () -> Unit,
    onDismiss: () -> Unit,
    distancePinEnabled: Boolean = true,
) {
    AppDialog(title = stringResource(R.string.add_here), onDismiss = onDismiss) {
        Column {
            ChooserRow(stringResource(R.string.destination), stringResource(R.string.destination_hint), onClick = onDestination)
            ChooserRow(stringResource(R.string.pin), stringResource(R.string.pin_hint), onClick = onPin)
            ChooserRow(
                stringResource(R.string.distance_pin),
                stringResource(if (distancePinEnabled) R.string.distance_pin_hint else R.string.max_distance_pins),
                enabled = distancePinEnabled,
                onClick = onDistancePin,
            )
        }
    }
}

@Composable
private fun ChooserRow(title: String, hint: String, enabled: Boolean = true, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(hint) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaceEditorDialog(
    title: String,
    initial: PlaceDraft,
    media: MediaStorage,
    importPicture: suspend (Uri) -> Pair<String, Offset?>?,
    onSave: (PlaceDraft) -> Unit,
    onDismiss: () -> Unit,
    allowPicture: Boolean = true,
    isDestination: Boolean = false,
    transportMode: String = "none",
    onTransportModeChange: (String) -> Unit = {},
    transportTypes: List<TransportType> = TransportTypes.DEFAULT,
    autofocusTitle: Boolean = false,
) {
    var name by remember { mutableStateOf(initial.name.take(200)) }
    var description by remember { mutableStateOf(initial.description.take(2000)) }
    var photo by remember { mutableStateOf(initial.photo) }
    var photoOffset by remember { mutableStateOf(initial.photoOffset) }
    var transportMode by remember { mutableStateOf(initial.transportMode) }
    val scope = rememberCoroutineScope()
    val titleFocus = remember { FocusRequester() }

    LaunchedEffect(autofocusTitle) {
        if (autofocusTitle) titleFocus.requestFocus()
    }

    fun replacePhoto(newName: String?, newOffset: Offset? = null) {
        val old = photo
        if (old != null && old != initial.photo) media.delete(old)
        photo = newName
        photoOffset = newOffset
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val imported = importPicture(uri) ?: return@launch
            replacePhoto(imported.first, imported.second)
        }
    }

    fun cancel() {
        if (photo != null && photo != initial.photo) media.delete(photo)
        onDismiss()
    }

    Dialog(onDismissRequest = ::cancel, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val lightSurface = MaterialTheme.colorScheme.surface.luminance() > 0.5f
        FullScreenDialogWindow(lightTop = lightSurface, lightBottom = lightSurface)
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = ::cancel) { Icon(Icons.Filled.Close, stringResource(R.string.cancel)) } },
                    title = { Text(title) },
                    actions = {
                        TextButton(onClick = { onSave(PlaceDraft(name.trim().take(200), description.trim(), photo, transportMode, photoOffset)) }, enabled = name.isNotBlank()) {
                            Text(stringResource(R.string.save))
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).imePadding()
                    .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            ) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    name,
                    { name = it.take(200) },
                    label = { Text(stringResource(R.string.name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().focusRequester(titleFocus),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    description, { description = it.take(2000) }, label = { Text(stringResource(R.string.description)) },
                    minLines = 3, modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(20.dp))
                if (isDestination) {
                    Text(stringResource(R.string.transport_mode), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                    Row(Modifier.padding(top = 4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        androidx.compose.material3.FilterChip(
                            selected = transportMode == "none",
                            onClick = { transportMode = "none"; onTransportModeChange("none") },
                            label = { Text(stringResource(R.string.transport_none), maxLines = 1) },
                        )
                        transportTypes.filter { it.enabled || it.id == transportMode }.forEach { type ->
                            androidx.compose.material3.FilterChip(
                                selected = transportMode == type.id,
                                onClick = { transportMode = type.id; onTransportModeChange(type.id) },
                                label = { Text(type.label(), maxLines = 1) },
                            )
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
                val p = photo
                if (!allowPicture) {
                } else if (p != null) {
                    LocalImage(media.file(p), Modifier.fillMaxWidth().aspectRatio(4f / 3f), maxSide = 1200)
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                            Text(stringResource(R.string.change_picture))
                        }
                        TextButton(onClick = { replacePhoto(null) }) { Text(stringResource(R.string.remove_picture)) }
                    }
                } else {
                    OutlinedButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                        Text(stringResource(R.string.add_picture))
                    }
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlaceDetailSheet(
    name: String,
    description: String,
    photo: File?,
    lines: List<String>,
    deleteTitle: String,
    onEdit: (() -> Unit)?,
    onDelete: () -> Unit,
    onDeleteAll: (() -> Unit)? = null,
    onShowOnMap: (() -> Unit)?,
    onCopyCoordinates: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var confirm by remember { mutableStateOf<Boolean?>(null) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
        ) {
            if (photo != null) {
                LocalImage(photo, Modifier.fillMaxWidth().aspectRatio(4f / 3f), maxSide = 1200)
                Spacer(Modifier.height(16.dp))
            }
            Text(name, style = MaterialTheme.typography.headlineSmall)
            if (description.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(description, style = MaterialTheme.typography.bodyLarge)
            }
            Spacer(Modifier.height(8.dp))
            lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Spacer(Modifier.height(16.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (onShowOnMap != null) OutlinedButton(onClick = onShowOnMap) { Text(stringResource(R.string.show_on_map)) }
                if (onCopyCoordinates != null) OutlinedButton(onClick = onCopyCoordinates) { Text(stringResource(R.string.copy_coordinates)) }
                if (onEdit != null) OutlinedButton(onClick = onEdit) { Text(stringResource(R.string.edit)) }
                if (onDeleteAll != null) {
                    TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.remove_all_pins), color = MaterialTheme.colorScheme.error) }
                }
                TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (confirm == true) {
        ConfirmDialog(title = deleteTitle, onConfirm = { confirm = null; onDelete() }, onDismiss = { confirm = null })
    }
    if (confirm == false) {
        ConfirmDialog(title = stringResource(R.string.remove_all_pins_title), onConfirm = { confirm = null; onDeleteAll?.invoke() }, onDismiss = { confirm = null })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoViewer(
    photos: List<PhotoEntity>,
    initialIndex: Int,
    fileFor: (PhotoEntity) -> File,
    captionFor: (PhotoEntity) -> String,
    onDownload: (PhotoEntity) -> Unit,
    onSetDate: (PhotoEntity) -> Unit,
    onSetLocation: (PhotoEntity) -> Unit,
    onDelete: (PhotoEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    if (photos.isEmpty()) return
    val pagerState = rememberPagerState(initialPage = initialIndex.coerceIn(0, photos.lastIndex)) { photos.size }
    var confirm by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var showUi by remember { mutableStateOf(true) }
    BackHandler(onBack = onDismiss)

    val view = LocalView.current
    val window = remember(view) { view.context.findActivity()?.window }
    DisposableEffect(window) {
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        val oldTop = controller?.isAppearanceLightStatusBars
        val oldBottom = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            if (oldTop != null) controller.isAppearanceLightStatusBars = oldTop
            if (oldBottom != null) controller?.isAppearanceLightNavigationBars = oldBottom
        }
    }
    LaunchedEffect(window, showUi) {
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) } ?: return@LaunchedEffect
        if (showUi) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    val accent = com.walksim.app.ui.theme.LocalAppAccent.current
    MaterialTheme(colorScheme = remember(accent) { com.walksim.app.ui.theme.AccentScheme.build(accent, true) }) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false) } },
        ) {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                key = { photos[it].id },
                modifier = Modifier.fillMaxSize(),
            ) { idx ->
                LocalImage(
                    file = fileFor(photos[idx]),
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(interactionSource = null, indication = null) { showUi = !showUi },
                    maxSide = 2400,
                    contentScale = ContentScale.Fit,
                    placeholderColor = Color.Black,
                )
            }
            val current = photos.getOrNull(pagerState.currentPage)
            if (showUi) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black),
                    navigationIcon = {
                        IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.close)) }
                    },
                    title = { Text(current?.let(captionFor) ?: "", style = MaterialTheme.typography.titleMedium) },
                    actions = {
                        IconButton(onClick = { current?.let(onDownload) }) {
                            Icon(Icons.Outlined.FileDownload, stringResource(R.string.download))
                        }
                        Box {
                            IconButton(onClick = { menu = true }) {
                                Icon(Icons.Filled.MoreVert, stringResource(R.string.more_options))
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.set_date)) },
                                    leadingIcon = { Icon(Icons.Outlined.CalendarMonth, null) },
                                    onClick = { menu = false; current?.let(onSetDate) },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.set_location)) },
                                    leadingIcon = { Icon(Icons.Outlined.Place, null) },
                                    onClick = { menu = false; current?.let(onSetLocation) },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.delete)) },
                                    leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                                    onClick = { menu = false; confirm = true },
                                )
                            }
                        }
                    },
                )
            }
        }
        if (confirm) {
            val current = photos.getOrNull(pagerState.currentPage)
            ConfirmDialog(
                title = stringResource(R.string.delete_photo_title),
                onConfirm = {
                    confirm = false
                    if (current != null) onDelete(current)
                },
                onDismiss = { confirm = false },
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
