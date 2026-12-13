package com.walksim.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.ColorUtils
import kotlin.math.pow

val LocalAppAccent = compositionLocalOf { 0xFF2F6FED.toInt() }

@Composable
fun WalkSimTheme(dark: Boolean, accent: Int, content: @Composable () -> Unit) {
    val scheme = remember(dark, accent) { AccentScheme.build(accent, dark) }
    CompositionLocalProvider(LocalAppAccent provides accent) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

object AccentScheme {
    private class Tones(val hue: Float, val saturation: Float) {
        fun at(tone: Int): Color = Color(argbAtTone(hue, saturation, tone.toDouble()))
    }

    fun build(seed: Int, dark: Boolean): ColorScheme {
        val hsl = FloatArray(3).also { ColorUtils.colorToHSL(seed, it) }
        val hue = hsl[0]
        val sat = hsl[1].coerceAtMost(0.85f)
        val primary = Tones(hue, sat)
        val secondary = Tones(hue, sat * 0.35f)
        val tertiary = Tones((hue + 60f) % 360f, sat * 0.5f)
        val neutral = Tones(hue, (sat * 0.12f).coerceAtMost(0.1f))
        val neutralVariant = Tones(hue, (sat * 0.2f).coerceAtMost(0.16f))
        val base = if (dark) darkColorScheme() else lightColorScheme()
        return if (dark) {
            base.copy(
                primary = primary.at(80), onPrimary = primary.at(20),
                primaryContainer = primary.at(30), onPrimaryContainer = primary.at(90),
                inversePrimary = primary.at(40),
                secondary = secondary.at(80), onSecondary = secondary.at(20),
                secondaryContainer = secondary.at(30), onSecondaryContainer = secondary.at(90),
                tertiary = tertiary.at(80), onTertiary = tertiary.at(20),
                tertiaryContainer = tertiary.at(30), onTertiaryContainer = tertiary.at(90),
                background = neutral.at(6), onBackground = neutral.at(90),
                surface = neutral.at(6), onSurface = neutral.at(90),
                surfaceVariant = neutralVariant.at(30), onSurfaceVariant = neutralVariant.at(80),
                surfaceTint = primary.at(80),
                inverseSurface = neutral.at(90), inverseOnSurface = neutral.at(20),
                outline = neutralVariant.at(60), outlineVariant = neutralVariant.at(30),
                surfaceDim = neutral.at(6), surfaceBright = neutral.at(24),
                surfaceContainerLowest = neutral.at(4), surfaceContainerLow = neutral.at(10),
                surfaceContainer = neutral.at(12), surfaceContainerHigh = neutral.at(17),
                surfaceContainerHighest = neutral.at(22),
            )
        } else {
            base.copy(
                primary = primary.at(40), onPrimary = primary.at(100),
                primaryContainer = primary.at(90), onPrimaryContainer = primary.at(10),
                inversePrimary = primary.at(80),
                secondary = secondary.at(40), onSecondary = secondary.at(100),
                secondaryContainer = secondary.at(90), onSecondaryContainer = secondary.at(10),
                tertiary = tertiary.at(40), onTertiary = tertiary.at(100),
                tertiaryContainer = tertiary.at(90), onTertiaryContainer = tertiary.at(10),
                background = neutral.at(98), onBackground = neutral.at(10),
                surface = neutral.at(98), onSurface = neutral.at(10),
                surfaceVariant = neutralVariant.at(90), onSurfaceVariant = neutralVariant.at(30),
                surfaceTint = primary.at(40),
                inverseSurface = neutral.at(20), inverseOnSurface = neutral.at(95),
                outline = neutralVariant.at(50), outlineVariant = neutralVariant.at(80),
                surfaceDim = neutral.at(87), surfaceBright = neutral.at(98),
                surfaceContainerLowest = neutral.at(100), surfaceContainerLow = neutral.at(96),
                surfaceContainer = neutral.at(94), surfaceContainerHigh = neutral.at(92),
                surfaceContainerHighest = neutral.at(90),
            )
        }
    }

    private fun argbAtTone(hue: Float, saturation: Float, tone: Double): Int {
        if (tone <= 0.0) return 0xFF000000.toInt()
        if (tone >= 100.0) return 0xFFFFFFFF.toInt()
        var lo = 0f
        var hi = 1f
        repeat(24) {
            val mid = (lo + hi) / 2f
            val argb = ColorUtils.HSLToColor(floatArrayOf(hue, saturation, mid))
            if (lStar(argb) < tone) lo = mid else hi = mid
        }
        return ColorUtils.HSLToColor(floatArrayOf(hue, saturation, (lo + hi) / 2f))
    }

    private fun lStar(argb: Int): Double {
        val y = ColorUtils.calculateLuminance(argb)
        val f = if (y > 216.0 / 24389.0) y.pow(1.0 / 3.0) else (24389.0 / 27.0 * y + 16.0) / 116.0
        return 116.0 * f - 16.0
    }
}
