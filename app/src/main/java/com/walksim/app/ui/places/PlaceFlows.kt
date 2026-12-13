package com.walksim.app.ui.places

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.walksim.app.AppContainer
import com.walksim.app.R
import com.walksim.app.core.geo.LocalProjection
import com.walksim.app.core.geo.Offset
import com.walksim.app.data.Days
import com.walksim.app.data.UiMessage
import com.walksim.app.data.db.DestinationEntity
import com.walksim.app.data.db.PinEntity
import com.walksim.app.ui.common.Fmt
import com.walksim.app.ui.common.currentLocale
import com.walksim.app.ui.common.label
import kotlinx.coroutines.launch

const val MAX_DISTANCE_PINS = 99

fun distancePinNumbers(pins: List<PinEntity>): Map<String, Int> =
    pins.filter { it.isDistance }
        .sortedBy { it.createdAt }
        .mapIndexed { index, pin -> pin.id to (index + 1) }
        .toMap()

private fun timeEstimate(distM: Double, mode: String): Int {
    val kmh = when (mode) { "walk" -> 5.0; "jog" -> 9.0; "bike" -> 15.0; else -> 5.0 }
    return ((distM / 1000.0 / kmh * 60.0).coerceAtLeast(1.0)).toInt()
}

sealed interface PlaceSelection {
    data class Pin(val pin: PinEntity) : PlaceSelection
    data class Destination(val destination: DestinationEntity) : PlaceSelection
}

@Composable
fun PlaceSelectionFlow(
    c: AppContainer,
    selection: PlaceSelection?,
    onClear: () -> Unit,
    proj: LocalProjection,
    onShowOnMap: ((Offset) -> Unit)?,
    allPins: List<PinEntity> = emptyList(),
    userOffset: Offset? = null,
) {
    val locale = currentLocale()
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    fun copyRealPosition(text: String) {
        com.walksim.app.ui.common.copySensitive(c, context, context.getString(R.string.copy_coordinates), text)
    }
    var editing by remember(selection) { mutableStateOf(false) }
    val distNumbers = remember(allPins) { distancePinNumbers(allPins) }
    when (selection) {
        null -> Unit
        is PlaceSelection.Pin -> {
            val pin = selection.pin
            if (editing) {
                PlaceEditorDialog(
                    title = stringResource(R.string.edit_pin),
                    initial = PlaceDraft(pin.name.take(200), pin.description, pin.photo),
                    media = c.media,
                    importPicture = { uri -> c.places.importPicture(uri, proj) },
                    onSave = { d ->
                        c.scope.launch {
                            c.places.savePin(pin.copy(name = d.name.trim().take(200), description = d.description, photo = d.photo), pin.photo)
                            c.post(UiMessage.Info(R.string.pin_saved))
                        }
                        editing = false
                        onClear()
                    },
                    onDismiss = { editing = false },
                )
            } else {
                val showPinOnMap: (() -> Unit)? = if (onShowOnMap != null) {
                    { onShowOnMap.invoke(Offset(pin.x, pin.y)); onClear() }
                } else null
                val pinOffset = Offset(pin.x, pin.y)
                val distanceLines = buildList {
                    add(stringResource(R.string.pinned_on, Fmt.date(pin.createdAt, locale)))
                    userOffset?.let { uo ->
                        val d = pinOffset.distanceTo(uo)
                        add(stringResource(R.string.distance_from_you, Fmt.distanceM(d, locale, settings.useMiles), timeEstimate(d, "walk"), timeEstimate(d, "bike")))
                    }
                    val otherDistancePins = allPins.filter { it.isDistance && it.id != pin.id }
                    for (other in otherDistancePins) {
                        val d = pinOffset.distanceTo(Offset(other.x, other.y))
                        val label = "#${distNumbers[other.id] ?: 1}"
                        add(stringResource(R.string.distance_to_pin, label, Fmt.distanceM(d, locale, settings.useMiles), timeEstimate(d, "walk"), timeEstimate(d, "bike")))
                    }
                }
                val distancePinCount = allPins.count { it.isDistance }
                val onDeleteAll: (() -> Unit)? = if (pin.isDistance && distancePinCount > 2) {
                    val toDelete = allPins.filter { it.isDistance }
                    val action: () -> Unit = {
                        c.scope.launch {
                            for (p in toDelete) c.places.deletePin(p)
                            c.post(UiMessage.Count(R.plurals.pins_deleted, toDelete.size))
                        }
                        onClear()
                    }
                    action
                } else null
                val displayName = if (pin.isDistance) {
                    stringResource(R.string.distance_pin_number, distNumbers[pin.id] ?: 1)
                } else {
                    pin.name.take(200)
                }
                PlaceDetailSheet(
                    name = displayName,
                    description = if (pin.isDistance) "" else pin.description,
                    photo = if (pin.isDistance) null else pin.photo?.let(c.media::file),
                    lines = distanceLines,
                    deleteTitle = stringResource(R.string.delete_pin_title),
                    onEdit = { editing = true }.takeIf { !pin.isDistance },
                    onDelete = {
                        c.scope.launch {
                            c.places.deletePin(pin)
                            c.post(UiMessage.Count(R.plurals.pins_deleted, 1))
                        }
                        onClear()
                    },
                    onDeleteAll = onDeleteAll,
                    onShowOnMap = showPinOnMap,
                    onCopyCoordinates = {
                        copyRealPosition(Fmt.latLon(proj.toLatLon(pin.x, pin.y)))
                    },
                    onDismiss = onClear,
                )
            }
        }
        is PlaceSelection.Destination -> {
            val d = selection.destination
            if (editing) {
                PlaceEditorDialog(
                    title = stringResource(R.string.edit_destination),
                    initial = PlaceDraft(d.name, d.description, d.photo, d.transportMode),
                    media = c.media,
                    importPicture = { uri -> c.places.importPicture(uri, proj) },
                    allowPicture = false,
                    isDestination = true,
                    transportMode = d.transportMode,
                    onTransportModeChange = { _ -> },
                    transportTypes = settings.transportTypes,
                    onSave = { draft ->
                        c.scope.launch {
                            c.places.saveDestination(d.copy(name = draft.name, description = draft.description, photo = draft.photo, transportMode = draft.transportMode), d.photo)
                            c.post(UiMessage.Info(R.string.destination_saved))
                        }
                        editing = false
                        onClear()
                    },
                    onDismiss = { editing = false },
                )
            } else {
                    val destOffset = Offset(d.x, d.y)
                    val lines = buildList {
                        add(stringResource(R.string.added_on, Fmt.date(d.createdAt, locale)))
                        if (d.reachedAt != null) add(stringResource(R.string.reached_on, Fmt.dateTime(d.reachedAt, locale, settings.use24h)))
                        else add(stringResource(R.string.to_go))
                        userOffset?.let { uo -> add(stringResource(R.string.distance_from_you, Fmt.distanceM(destOffset.distanceTo(uo), locale, settings.useMiles), timeEstimate(destOffset.distanceTo(uo), "walk"), timeEstimate(destOffset.distanceTo(uo), "bike"))) }
                        if (d.transportMode != "none") {
                            val distM = destOffset.distanceTo(Offset(0.0, 0.0))
                            val timeMin = timeEstimate(distM, d.transportMode)
                            val modeLabel = settings.transportTypes.firstOrNull { it.id == d.transportMode }?.label()
                                ?: stringResource(R.string.transport_none)
                            add(stringResource(R.string.destination_time_estimate, Fmt.distanceM(distM, locale, settings.useMiles), timeMin, modeLabel))
                        }
                    }
                val showDestOnMap: (() -> Unit)? = if (onShowOnMap != null) {
                    { onShowOnMap.invoke(Offset(d.x, d.y)); onClear() }
                } else null
                PlaceDetailSheet(
                    name = d.name,
                    description = d.description,
                    photo = d.photo?.let(c.media::file),
                    lines = lines,
                    deleteTitle = stringResource(R.string.delete_destination_title),
                    onEdit = { editing = true }.takeIf { d.reachedAt == null },
                    onDelete = {
                        c.scope.launch {
                            c.places.deleteDestination(d)
                            c.post(UiMessage.Info(R.string.destination_deleted))
                        }
                        onClear()
                    },
                    onShowOnMap = showDestOnMap,
                    onCopyCoordinates = {
                        copyRealPosition(Fmt.latLon(proj.toLatLon(d.x, d.y)))
                    },
                    onDismiss = onClear,
                )
            }
        }
    }
}

@Composable
fun PlaceCreationFlow(c: AppContainer, proj: LocalProjection, at: Offset?, distancePinCount: Int = 0, onDone: () -> Unit) {
    if (at == null) return
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    var kind by remember(at) { mutableStateOf<Int?>(null) }
    when (kind) {
        null -> AddPlaceChooser(
            onPin = { kind = 0 },
            onDistancePin = {
                if (distancePinCount >= MAX_DISTANCE_PINS) {
                    c.post(UiMessage.Info(R.string.max_distance_pins))
                    onDone()
                    return@AddPlaceChooser
                }
                val now = System.currentTimeMillis()
                c.scope.launch {
                    c.places.savePin(
                        PinEntity(c.places.newId(), (distancePinCount + 1).toString(), "", null, at.x, at.y, now, Days.of(now), true),
                        null,
                    )
                    c.post(UiMessage.Info(R.string.pin_placed))
                }
                onDone()
            },
            onDestination = { kind = 2 },
            onDismiss = onDone,
            distancePinEnabled = distancePinCount < MAX_DISTANCE_PINS,
        )
        else -> {
            val isDestination = kind == 2
            PlaceEditorDialog(
                title = stringResource(if (isDestination) R.string.new_destination else R.string.new_pin),
                initial = PlaceDraft(),
                media = c.media,
                importPicture = { uri -> c.places.importPicture(uri, proj) },
                allowPicture = !isDestination,
                isDestination = isDestination,
                transportTypes = settings.transportTypes,
                autofocusTitle = true,
                onSave = { d ->
                    val now = System.currentTimeMillis()
                    val trimmedTitle = d.name.trim().take(200)
                    c.scope.launch {
                        if (isDestination) {
                            c.places.saveDestination(
                                DestinationEntity(c.places.newId(), trimmedTitle, d.description, null, at.x, at.y, now, null, null, true, d.transportMode), null,
                            )
                            c.post(UiMessage.Info(R.string.destination_added))
                        } else {
                            val pinAt = d.photoOffset ?: at
                            c.places.savePin(PinEntity(c.places.newId(), trimmedTitle, d.description, d.photo, pinAt.x, pinAt.y, now, Days.of(now), false), null)
                            c.post(UiMessage.Info(R.string.pin_placed))
                        }
                    }
                    onDone()
                },
                onDismiss = onDone,
            )
        }
    }
}
