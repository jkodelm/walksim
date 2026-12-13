package com.walksim.app.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.walksim.app.R
import com.walksim.app.core.transport.TransportType
import com.walksim.app.core.transport.TransportTypes

@Composable
fun TransportType.label(): String = when (id) {
    TransportTypes.WALK -> stringResource(R.string.tag_walk)
    TransportTypes.BIKE -> stringResource(R.string.tag_bike)
    TransportTypes.JOG -> stringResource(R.string.tag_jog)
    else -> name ?: id
}
