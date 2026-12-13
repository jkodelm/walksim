package com.walksim.app.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.walksim.app.AppContainer
import com.walksim.app.R
import com.walksim.app.core.geo.LocalProjection
import com.walksim.app.data.PhotoRepository.DownloadCoordinates
import com.walksim.app.data.db.PhotoEntity

@Composable
fun CoordinateDownloadDialog(
    title: String,
    onDismiss: () -> Unit,
    onDownload: (DownloadCoordinates) -> Unit,
    onFolder: ((DownloadCoordinates) -> Unit)? = null,
) {
    var coordinates by remember { mutableStateOf(DownloadCoordinates.CLEAR) }
    var toFolder by remember { mutableStateOf(false) }
    AppDialog(
        title = title,
        onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.download),
        onConfirm = { if (toFolder && onFolder != null) onFolder(coordinates) else onDownload(coordinates) },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(stringResource(R.string.download_photo_coordinates), style = MaterialTheme.typography.titleSmall)
            Column(Modifier.selectableGroup()) {
                RadioRow(stringResource(R.string.download_photo_clear_coordinates), coordinates == DownloadCoordinates.CLEAR) {
                    coordinates = DownloadCoordinates.CLEAR
                }
                RadioRow(stringResource(R.string.download_photo_real_coordinates), coordinates == DownloadCoordinates.ORIGINAL) {
                    coordinates = DownloadCoordinates.ORIGINAL
                }
            }
            if (onFolder != null) {
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.download_destination), style = MaterialTheme.typography.titleSmall)
                Column(Modifier.selectableGroup()) {
                    RadioRow(stringResource(R.string.download_choice_pick), !toFolder) { toFolder = false }
                    RadioRow(stringResource(R.string.download_choice_saved_folder), toFolder) { toFolder = true }
                }
            }
        }
    }
}

@Composable
private fun RadioRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, onClick = onClick, role = Role.RadioButton).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

fun startPhotoDownload(c: AppContainer, saver: FileSaver, photo: PhotoEntity, coordinates: DownloadCoordinates, projection: LocalProjection) {
    saver.save("walksim-${photo.takenAt}.jpg", "image/jpeg", R.string.busy_saving_photo, R.string.photo_downloaded) { out ->
        c.photos.writePhoto(out, photo, coordinates, projection)
    }
}

fun startPhotoDownloadToFolder(c: AppContainer, photo: PhotoEntity, coordinates: DownloadCoordinates, projection: LocalProjection) {
    c.runBusy(R.string.busy_saving_photo, R.string.photo_saved_folder, { R.string.photo_folder_failed }) {
        c.photos.downloadToFolder(photo, coordinates, projection) ?: throw java.io.IOException("Folder unavailable")
    }
}
