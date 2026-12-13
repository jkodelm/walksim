package com.walksim.app.ui.souvenirs

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.walksim.app.AppContainer
import com.walksim.app.R
import com.walksim.app.core.geo.LocalProjection
import com.walksim.app.core.geo.Offset
import com.walksim.app.data.Days
import com.walksim.app.data.UiMessage
import com.walksim.app.data.db.PhotoEntity
import com.walksim.app.ui.common.AppDialog
import com.walksim.app.ui.common.ConfirmDialog
import com.walksim.app.ui.common.CoordinateDownloadDialog
import com.walksim.app.ui.common.EmptyState
import com.walksim.app.ui.common.Fmt
import com.walksim.app.ui.common.LocalImage
import com.walksim.app.ui.common.SectionLabel
import com.walksim.app.ui.common.TopTabs
import com.walksim.app.ui.common.currentLocale
import com.walksim.app.ui.common.rememberBitmap
import com.walksim.app.ui.common.rememberFileSaver
import com.walksim.app.ui.common.startPhotoDownload
import com.walksim.app.ui.common.startPhotoDownloadToFolder
import com.walksim.app.ui.map.lastKnownOffset
import com.walksim.app.ui.places.PlaceSelection
import com.walksim.app.ui.places.PlaceSelectionFlow
import com.walksim.app.ui.places.distancePinNumbers
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class PhotoPageState {
    var selected by mutableStateOf(emptySet<String>())
    val selecting: Boolean get() = selected.isNotEmpty()

    var confirmDelete by mutableStateOf(false)
    var download by mutableStateOf(false)
    var setDate by mutableStateOf(false)
    var setLocation by mutableStateOf(false)

    fun exitSelection() {
        selected = emptySet()
    }

    fun toggle(id: String) {
        selected = if (id in selected) selected - id else selected + id
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SouvenirsScreen(
    c: AppContainer,
    projection: LocalProjection,
    snackbar: SnackbarHostState,
    onStartCamera: () -> Unit,
    onSetLocation: (List<PhotoEntity>) -> Unit,
    onOpenPhoto: (PhotoEntity) -> Unit,
    onShowOnMap: (Offset) -> Unit,
) {
    val pager = rememberPagerState { 3 }
    val scope = rememberCoroutineScope()
    val photoState = remember { PhotoPageState() }
    val photos by c.photos.photos.collectAsStateWithLifecycle(emptyList())
    val onPhotos = pager.currentPage == 0

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            c.scope.launch {
                var count = 0
                c.withBusy(R.string.busy_importing_photos) {
                    val anchor = c.recorder.currentAnchor()
                    uris.forEach { uri -> if (runCatching { c.photos.importExternal(uri, projection, anchor) }.getOrNull() != null) count++ }
                }
                c.post(if (count > 0) UiMessage.Count(R.plurals.import_photos_done, count) else UiMessage.Info(R.string.import_photos_none))
            }
        }
    }

    LaunchedEffect(photos) {
        val ids = photos.mapTo(HashSet()) { it.id }
        if (photoState.selected.any { it !in ids }) photoState.selected = photoState.selected.filterTo(HashSet()) { it in ids }
    }
    LaunchedEffect(onPhotos) { if (!onPhotos) photoState.exitSelection() }
    BackHandler(enabled = photoState.selecting) { photoState.exitSelection() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (!photoState.selecting) {
                FloatingActionButton(onClick = onStartCamera) { Icon(Icons.Outlined.PhotoCamera, stringResource(R.string.take_photo)) }
            }
        },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
    ) { padding ->
        Column(Modifier.padding(padding).statusBarsPadding().fillMaxSize()) {
            TopTabs(
                labels = listOf(stringResource(R.string.photos), stringResource(R.string.destinations), stringResource(R.string.pins)),
                selected = pager.currentPage,
                onSelect = { index -> scope.launch { pager.animateScrollToPage(index) } },
            )
            HorizontalPager(
                state = pager,
                userScrollEnabled = !photoState.selecting,
                beyondViewportPageCount = 1,
                modifier = Modifier.weight(1f),
            ) { index ->
                when (index) {
                    0 -> PhotosPage(c, projection, photoState, onImport = { importPicker.launch(arrayOf("image/*")) }, onSetLocation, onOpenPhoto, onShowOnMap)
                    1 -> DestinationsPage(c, projection, onShowOnMap)
                    2 -> PinsPage(c, projection, onShowOnMap)
                }
            }
        }
    }
}

@Composable
fun PhotosPage(
    c: AppContainer,
    projection: LocalProjection,
    state: PhotoPageState,
    onImport: () -> Unit,
    onSetLocation: (List<PhotoEntity>) -> Unit,
    onOpen: (PhotoEntity) -> Unit,
    onShowOnMap: (Offset) -> Unit,
) {
    val photos by c.photos.photos.collectAsStateWithLifecycle(emptyList())
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val locale = currentLocale()
    val groups = remember(photos) { photos.groupBy { it.day }.toSortedMap(compareByDescending { it }) }
    val saver = rememberFileSaver(c)
    val selectedPhotos = photos.filter { it.id in state.selected }

    fun tap(p: PhotoEntity) = if (state.selecting) state.toggle(p.id) else onOpen(p)

    if (photos.isEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(R.string.empty_photos),
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = onImport) {
                Icon(Icons.Outlined.AddPhotoAlternate, null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.size(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.import_photos))
            }
        }
    } else {
        val listState = rememberLazyListState()
        val ordered = remember(groups) { groups.values.flatten().map { it.id } }
        val rowsByKey = remember(groups) {
            groups.flatMap { (day, list) -> list.chunked(3).map { row -> "g_${day}_${row.first().id}" to row } }.toMap()
        }
        val haptics = LocalHapticFeedback.current
        val edge = with(LocalDensity.current) { 64.dp.toPx() }
        var dragAt by remember { mutableStateOf<androidx.compose.ui.geometry.Offset?>(null) }
        var listHeight by remember { mutableIntStateOf(0) }
        var dragStart by remember { mutableStateOf<Int?>(null) }
        var dragBase by remember { mutableStateOf(emptySet<String>()) }
        var dragSelects by remember { mutableStateOf(true) }

        fun hit(pos: androidx.compose.ui.geometry.Offset, width: Int): String? {
            val item = listState.layoutInfo.visibleItemsInfo.firstOrNull { pos.y >= it.offset && pos.y < it.offset + it.size } ?: return null
            val key = item.key as? String ?: return null
            val row = rowsByKey[key] ?: return key.takeIf { it in ordered }
            val col = (pos.x / (width / 3f)).toInt().coerceIn(0, 2)
            return row.getOrNull(col)?.id
        }

        fun dragTo(id: String) {
            val start = dragStart ?: return
            val i = ordered.indexOf(id).takeIf { it >= 0 } ?: return
            val range = ordered.subList(minOf(start, i), maxOf(start, i) + 1)
            state.selected = if (dragSelects) dragBase + range else dragBase - range.toSet()
        }

        LaunchedEffect(dragAt != null) {
            while (dragAt != null) {
                val y = dragAt?.y ?: break
                val dy = when {
                    y < edge -> -(edge - y) / 3f
                    y > listHeight - edge -> (y - (listHeight - edge)) / 3f
                    else -> 0f
                }
                if (dy != 0f) {
                    listState.scrollBy(dy)
                    dragAt?.let { pos -> hit(pos, listState.layoutInfo.viewportSize.width)?.let(::dragTo) }
                }
                delay(16)
            }
        }

        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { listHeight = it.height }
                    .pointerInput(ordered, rowsByKey) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                            val ended = withTimeoutOrNull<Boolean>(viewConfiguration.longPressTimeoutMillis) {
                                while (true) {
                                    val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull true
                                    if (!ch.pressed || ch.isConsumed) return@withTimeoutOrNull true
                                    if ((ch.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull true
                                }
                                @Suppress("UNREACHABLE_CODE")
                                true
                            }
                            if (ended != null) return@awaitEachGesture
                            val first = hit(down.position, size.width) ?: return@awaitEachGesture
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            dragStart = ordered.indexOf(first)
                            dragBase = state.selected
                            dragSelects = first !in state.selected
                            dragTo(first)
                            dragAt = down.position
                            while (true) {
                                val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                                ch.consume()
                                if (!ch.pressed) break
                                dragAt = ch.position
                                hit(ch.position, size.width)?.let(::dragTo)
                            }
                            dragAt = null
                            dragStart = null
                        }
                    },
                contentPadding = PaddingValues(bottom = 88.dp),
            ) {
                item(key = "toolbar") {
                    Row(
                        Modifier.fillMaxWidth().height(BAR_HEIGHT).padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onImport) { Icon(Icons.Outlined.AddPhotoAlternate, stringResource(R.string.import_photos)) }
                        VerticalDivider(Modifier.height(24.dp))
                        IconButton(onClick = { c.settings.update { it.copy(photosAsGrid = !it.photosAsGrid) } }) {
                            if (settings.photosAsGrid) Icon(Icons.Outlined.ViewAgenda, stringResource(R.string.view_list))
                            else Icon(Icons.Outlined.GridView, stringResource(R.string.view_grid))
                        }
                    }
                }
                groups.forEach { (day, list) ->
                    item(key = "h$day") {
                        ListItem(headlineContent = { Text(Fmt.date(Days.date(day), locale), style = MaterialTheme.typography.titleSmall) })
                    }
                    if (settings.photosAsGrid) {
                        val rows = list.chunked(3)
                        items(rows, key = { row -> "g_${day}_${row.first().id}" }) { row ->
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 1.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                row.forEach { p ->
                                    val isSelected = p.id in state.selected
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                            .clickable { tap(p) },
                                    ) {
                                        LocalImage(c.media.file(p.file), Modifier.fillMaxSize().padding(if (isSelected) 8.dp else 0.dp), maxSide = 400)
                                        if (state.selecting) SelectionMark(isSelected, Modifier.align(Alignment.TopStart).padding(4.dp))
                                    }
                                }
                                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    } else {
                        items(list, key = { it.id }) { p ->
                            val isSelected = p.id in state.selected
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { tap(p) }
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                            ) {
                                Box {
                                    FullWidthImage(c.media.file(p.file))
                                    if (state.selecting) SelectionMark(isSelected, Modifier.align(Alignment.TopStart).padding(8.dp))
                                }
                                Text(
                                    Fmt.time(p.takenAt, locale, settings.use24h),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
            if (state.selecting) {
                val spot = selectedPhotos.singleOrNull()?.let { p -> if (p.x != null && p.y != null) Offset(p.x, p.y) else null }
                SelectionBar(
                    state,
                    total = photos.size,
                    onSelectAll = { state.selected = ordered.toSet() },
                    onShowOnMap = spot?.let { s -> { state.exitSelection(); onShowOnMap(s) } },
                )
            }
        }
    }

    if (state.download && selectedPhotos.isNotEmpty()) {
        val single = selectedPhotos.singleOrNull()
        CoordinateDownloadDialog(
            title = if (single != null) stringResource(R.string.download_photo_title) else stringResource(R.string.download_photos_title),
            onDismiss = { state.download = false },
            onDownload = { coordinates ->
                state.download = false
                state.exitSelection()
                if (single != null) {
                    startPhotoDownload(c, saver, single, coordinates, projection)
                } else {
                    saver.save("walksim-photos-${System.currentTimeMillis()}.zip", "application/zip", R.string.busy_saving_photo, R.string.photos_saved_zip) { out ->
                        c.photos.writePhotosZip(out, selectedPhotos, coordinates, projection)
                    }
                }
            },
            onFolder = if (single != null && c.photos.hasSaveFolder()) { coordinates ->
                state.download = false
                state.exitSelection()
                startPhotoDownloadToFolder(c, single, coordinates, projection)
            } else null,
        )
    }

    if (state.setDate) {
        if (selectedPhotos.isEmpty()) state.setDate = false
        else PhotoDateDialog(c, selectedPhotos) { state.setDate = false; state.exitSelection() }
    }

    LaunchedEffect(state.setLocation) {
        if (state.setLocation) {
            state.setLocation = false
            if (selectedPhotos.isNotEmpty()) {
                val chosen = selectedPhotos
                state.exitSelection()
                onSetLocation(chosen)
            }
        }
    }

    if (state.confirmDelete && selectedPhotos.isNotEmpty()) {
        ConfirmDialog(
            title = if (selectedPhotos.size == 1) stringResource(R.string.delete_photo_title)
            else pluralStringResource(R.plurals.delete_selected_photos, selectedPhotos.size, selectedPhotos.size),
            onConfirm = {
                state.confirmDelete = false
                val toDelete = selectedPhotos
                state.exitSelection()
                c.scope.launch {
                    toDelete.forEach { p -> c.photos.delete(p) }
                    c.post(UiMessage.Count(R.plurals.photos_deleted, toDelete.size))
                }
            },
            onDismiss = { state.confirmDelete = false },
        )
    }
}

@Composable
private fun SelectionBar(state: PhotoPageState, total: Int, onSelectAll: () -> Unit, onShowOnMap: (() -> Unit)?) {
    var menu by remember { mutableStateOf(false) }
    val count = state.selected.size
    Surface(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(BAR_HEIGHT).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { state.exitSelection() }) { Icon(Icons.Outlined.Close, stringResource(R.string.close)) }
            Text(pluralStringResource(R.plurals.selected_count, count, count), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = onSelectAll, enabled = count < total) { Icon(Icons.Outlined.SelectAll, stringResource(R.string.select_all)) }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, stringResource(R.string.more_options)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (onShowOnMap != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.show_on_map)) },
                            leadingIcon = { Icon(Icons.Outlined.Map, null) },
                            onClick = { menu = false; onShowOnMap() },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.set_date)) },
                        leadingIcon = { Icon(Icons.Outlined.CalendarMonth, null) },
                        onClick = { menu = false; state.setDate = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.set_location)) },
                        leadingIcon = { Icon(Icons.Outlined.Place, null) },
                        onClick = { menu = false; state.setLocation = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.download)) },
                        leadingIcon = { Icon(Icons.Outlined.FileDownload, null) },
                        onClick = { menu = false; state.download = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.delete)) },
                        leadingIcon = { Icon(Icons.Outlined.Delete, null) },
                        onClick = { menu = false; state.confirmDelete = true },
                    )
                }
            }
        }
    }
}

private val BAR_HEIGHT = 56.dp

@Composable
private fun SelectionMark(selected: Boolean, modifier: Modifier) {
    Icon(
        if (selected) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
        contentDescription = null,
        tint = if (selected) MaterialTheme.colorScheme.primary else Color.White,
        modifier = modifier,
    )
}

@Composable
private fun FullWidthImage(file: File) {
    val b = rememberBitmap(file, 1400)
    if (b == null) {
        Box(Modifier.fillMaxWidth().aspectRatio(4f / 3f).background(MaterialTheme.colorScheme.surfaceVariant))
    } else {
        Image(
            b.asImageBitmap(), null,
            modifier = Modifier.fillMaxWidth().aspectRatio(b.width.toFloat() / b.height),
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
private fun rememberDisplayPosition(c: AppContainer, proj: LocalProjection): Offset? {
    val context = LocalContext.current
    return remember(proj) { c.recorder.lastFix.value?.offset ?: lastKnownOffset(context, proj) }
}

@Composable
fun PinsPage(c: AppContainer, proj: LocalProjection, onShowOnMap: (Offset) -> Unit) {
    val pins by c.places.pins.collectAsStateWithLifecycle(emptyList())
    val position = rememberDisplayPosition(c, proj)
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val locale = currentLocale()
    val distNumbers = remember(pins) { distancePinNumbers(pins) }
    var selection by remember { mutableStateOf<PlaceSelection?>(null) }
    if (pins.isEmpty()) {
        EmptyState(stringResource(R.string.empty_pins))
    } else {
        LazyColumn(Modifier.fillMaxSize()) {
            items(pins, key = { it.id }) { pin ->
                val title = if (pin.isDistance) {
                    stringResource(R.string.distance_pin_number, distNumbers[pin.id] ?: 1)
                } else {
                    pin.name.take(200)
                }
                val subtitle = if (pin.isDistance) "" else pin.description
                val pinOffset = Offset(pin.x, pin.y)
                val meta = position?.let { Fmt.distanceM(pinOffset.distanceTo(it), locale, settings.useMiles) } ?: ""
                PlaceRow(
                    photo = if (pin.isDistance) null else pin.photo?.let(c.media::file),
                    title = title,
                    subtitle = subtitle,
                    meta = meta,
                    onClick = { selection = PlaceSelection.Pin(pin) },
                )
                HorizontalDivider()
            }
        }
    }
    PlaceSelectionFlow(c, selection, onClear = { selection = null }, proj, onShowOnMap = onShowOnMap, allPins = pins, userOffset = position)
}

@Composable
fun DestinationsPage(c: AppContainer, proj: LocalProjection, onShowOnMap: (Offset) -> Unit) {
    val all by c.places.destinations.collectAsStateWithLifecycle(emptyList())
    val position = rememberDisplayPosition(c, proj)
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val locale = currentLocale()
    var selection by remember { mutableStateOf<PlaceSelection?>(null) }
    val toGo = all.filter { it.reachedAt == null }
    val reached = all.filter { it.reachedAt != null }.sortedByDescending { it.reachedAt }
    if (all.isEmpty()) {
        EmptyState(stringResource(R.string.empty_destinations))
    } else {
        LazyColumn(Modifier.fillMaxSize()) {
            if (toGo.isEmpty()) item {
                Text(
                    stringResource(R.string.nothing_to_go),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            items(toGo, key = { it.id }) { d ->
                val meta = position?.let { Fmt.distanceM(Offset(d.x, d.y).distanceTo(it), locale, settings.useMiles) } ?: ""
                PlaceRow(d.photo?.let(c.media::file), d.name, d.description, meta) {
                    selection = PlaceSelection.Destination(d)
                }
                HorizontalDivider()
            }
            if (reached.isNotEmpty()) {
                item { SectionLabel(stringResource(R.string.reached_section)) }
                items(reached, key = { it.id }) { d ->
                    val meta = position?.let { Fmt.distanceM(Offset(d.x, d.y).distanceTo(it), locale, settings.useMiles) } ?: ""
                    PlaceRow(
                        photo = d.photo?.let(c.media::file),
                        title = d.name,
                        subtitle = d.description,
                        meta = meta,
                        onClick = { selection = PlaceSelection.Destination(d) },
                    )
                    HorizontalDivider()
                }
            }
        }
    }
    PlaceSelectionFlow(c, selection, onClear = { selection = null }, proj, onShowOnMap = onShowOnMap, allPins = emptyList(), userOffset = position)
}

@Composable
private fun PlaceRow(photo: File?, title: String, subtitle: String, meta: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = if (subtitle.isNotBlank()) {
            { Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        } else null,
        leadingContent = photo?.let { f -> { LocalImage(f, Modifier.size(52.dp), maxSide = 200) } },
        trailingContent = if (meta.isNotEmpty()) {
            { Text(meta) }
        } else null,
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoDateDialog(c: AppContainer, photos: List<PhotoEntity>, onDismiss: () -> Unit) {
    val p = photos.first()
    val local = remember(p.id, p.takenAt) { Instant.ofEpochMilli(p.takenAt).atZone(ZoneId.systemDefault()) }
    val initialUtcMillis = local.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val dateState = rememberDatePickerState(initialSelectedDateMillis = initialUtcMillis)
    val use24h = c.settings.settings.collectAsStateWithLifecycle().value.use24h
    val timeState = androidx.compose.material3.rememberTimePickerState(
        initialHour = local.hour,
        initialMinute = local.minute,
        is24Hour = use24h,
    )
    val roomForDial = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 380
    var pickTime by remember(p.id) { mutableStateOf(false) }
    if (!pickTime) {
        DatePickerDialog(
            onDismissRequest = { onDismiss() },
            confirmButton = {
                TextButton(onClick = {
                    if (dateState.selectedDateMillis != null) pickTime = true
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = { onDismiss() }) { Text(stringResource(R.string.cancel)) }
            },
        ) {
            DatePicker(state = dateState)
        }
    } else {
        AppDialog(
            title = stringResource(R.string.set_date_time),
            onDismiss = { onDismiss() },
            confirmLabel = stringResource(R.string.save),
            onConfirm = {
                val ms = dateState.selectedDateMillis
                if (ms != null) {
                    val newDate = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                    val newTakenAt = java.time.ZonedDateTime.of(newDate, java.time.LocalTime.of(timeState.hour, timeState.minute), ZoneId.systemDefault()).toInstant().toEpochMilli()
                    onDismiss()
                    c.scope.launch {
                        photos.forEach { c.photos.updateDateTime(it, newTakenAt) }
                        c.post(UiMessage.Info(R.string.date_changed))
                    }
                }
            },
        ) {
            if (roomForDial) androidx.compose.material3.TimePicker(state = timeState)
            else androidx.compose.material3.TimeInput(state = timeState)
        }
    }
}
