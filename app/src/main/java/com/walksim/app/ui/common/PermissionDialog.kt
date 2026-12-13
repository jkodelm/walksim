package com.walksim.app.ui.common

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.walksim.app.R

@Composable
fun PermissionDialog(
    title: Int,
    message: Int,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    AppDialog(
        title = stringResource(title),
        onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.open_settings),
        onConfirm = {
            onDismiss()
            context.openAppSettings()
        },
    ) { Text(stringResource(message)) }
}
