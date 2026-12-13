package com.walksim.app.ui.common

import android.graphics.Color as AColor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.walksim.app.R
import java.util.Locale

@Composable
fun ColorRow(selected: Int, presets: List<Int>, custom: List<Int>, onSelect: (Int) -> Unit, onCustom: (Int) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        (presets + custom.filter { it !in presets }).forEach { argb -> Swatch(argb, selected == argb) { onSelect(argb) } }
        Box(
            Modifier.size(32.dp).clip(CircleShape)
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                .clickable { picking = true },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Palette, stringResource(R.string.custom_color), Modifier.size(18.dp)) }
    }
    if (picking) {
        ColorPickerDialog(initial = selected, onConfirm = { picking = false; onCustom(it) }, onDismiss = { picking = false })
    }
}

@Composable
private fun Swatch(argb: Int, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(32.dp).clip(CircleShape).background(Color(argb))
            .border(if (selected) 3.dp else 0.5.dp, if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline, CircleShape)
            .clickable(onClick = onClick),
    )
}

fun hexOf(argb: Int): String = String.format(Locale.ROOT, "#%06X", argb and 0xFFFFFF)

fun parseHex(text: String): Int? {
    val t = text.trim().removePrefix("#")
    if (t.length != 6 || !t.all { it in "0123456789abcdefABCDEF" }) return null
    return (0xFF000000L or t.toLong(16)).toInt()
}

@Composable
fun ColorPickerDialog(initial: Int, onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    val hsv = remember { FloatArray(3).also { AColor.colorToHSV(initial, it) } }
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    var sat by remember { mutableFloatStateOf(hsv[1]) }
    var value by remember { mutableFloatStateOf(hsv[2]) }
    val color = AColor.HSVToColor(floatArrayOf(hue, sat, value))
    var hex by remember { mutableStateOf(hexOf(initial)) }
    var hexError by remember { mutableStateOf(false) }

    fun fromHsv() {
        hex = hexOf(AColor.HSVToColor(floatArrayOf(hue, sat, value)))
        hexError = false
    }

    AppDialog(
        title = stringResource(R.string.custom_color),
        onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.ok),
        confirmEnabled = !hexError,
        onConfirm = { onConfirm(parseHex(hex) ?: color) },
    ) {
        Column {
            Canvas(
                Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(8.dp))
                    .pointerInput(Unit) {
                        detectTapGestures { p ->
                            sat = (p.x / size.width).coerceIn(0f, 1f)
                            value = 1f - (p.y / size.height).coerceIn(0f, 1f)
                            fromHsv()
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            sat = (change.position.x / size.width).coerceIn(0f, 1f)
                            value = 1f - (change.position.y / size.height).coerceIn(0f, 1f)
                            fromHsv()
                        }
                    },
            ) {
                val pure = Color(AColor.HSVToColor(floatArrayOf(hue, 1f, 1f)))
                drawRect(Brush.horizontalGradient(listOf(Color.White, pure)))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                val c = Offset(sat * size.width, (1f - value) * size.height)
                drawCircle(Color.White, radius = 9.dp.toPx(), center = c, style = Stroke(2.dp.toPx()))
                drawCircle(Color.Black, radius = 10.5.dp.toPx(), center = c, style = Stroke(1.dp.toPx()))
            }
            Spacer(Modifier.height(14.dp))
            Canvas(
                Modifier.fillMaxWidth().height(28.dp).clip(RoundedCornerShape(14.dp))
                    .pointerInput(Unit) {
                        detectTapGestures { p -> hue = (p.x / size.width).coerceIn(0f, 1f) * 360f; fromHsv() }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ -> hue = (change.position.x / size.width).coerceIn(0f, 1f) * 360f; fromHsv() }
                    },
            ) {
                drawRect(Brush.horizontalGradient((0..6).map { Color(AColor.HSVToColor(floatArrayOf(it * 60f % 360f, 1f, 1f))) }))
                val x = hue / 360f * size.width
                drawCircle(Color.White, radius = size.height / 2 - 2.dp.toPx(), center = Offset(x.coerceIn(size.height / 2, size.width - size.height / 2), size.height / 2), style = Stroke(3.dp.toPx()))
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(Color(color)).border(0.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)))
                Spacer(Modifier.width(12.dp))
                OutlinedTextField(
                    value = hex,
                    onValueChange = { t ->
                        hex = t
                        val parsed = parseHex(t)
                        hexError = parsed == null
                        if (parsed != null) {
                            val out = FloatArray(3)
                            AColor.colorToHSV(parsed, out)
                            hue = out[0]; sat = out[1]; value = out[2]
                        }
                    },
                    isError = hexError,
                    singleLine = true,
                    label = { Text("#RRGGBB") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
