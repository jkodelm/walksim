package com.walksim.app.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import com.walksim.app.core.geo.LatLon
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.FormatStyle
import java.util.Locale

@Composable
@ReadOnlyComposable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()

object Fmt {
    fun date(ms: Long, locale: Locale): String =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
            .format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    fun date(d: LocalDate, locale: Locale): String =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(d)

    fun shortDate(d: LocalDate, locale: Locale): String =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale).format(d)

    fun dateTime(ms: Long, locale: Locale, use24h: Boolean = true): String =
        timeFormatter(FormatStyle.MEDIUM, FormatStyle.SHORT, locale, use24h)
            .format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    fun time(ms: Long, locale: Locale, use24h: Boolean = true): String =
        timeOnlyFormatter(locale, use24h)
            .format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    fun km(km: Double, locale: Locale, useMiles: Boolean = false): String =
        if (useMiles) String.format(locale, "%.2f mi", km * KM_TO_MILES) else String.format(locale, "%.2f km", km)

    fun duration(ms: Long): String {
        val totalMin = ms / 60_000
        return "%dh%02d".format(Locale.ROOT, totalMin / 60, totalMin % 60)
    }

    fun area(m2: Double, locale: Locale): String =
        if (m2 >= 1_000_000) String.format(locale, "%.2f km²", m2 / 1_000_000) else String.format(locale, "%,.0f m²", m2)

    fun percent(ratio: Double, locale: Locale): String = String.format(locale, "%.1f %%", ratio * 100)

    fun radius(m: Int, locale: Locale, useMiles: Boolean = false): String =
        if (useMiles) String.format(locale, "%.2f mi", m / 1609.344) else String.format(locale, "%.2f km", m / 1000.0)

    fun distanceM(m: Double, locale: Locale, useMiles: Boolean = false): String =
        if (useMiles) {
            val mi = m / 1609.344
            if (mi >= 0.1) String.format(locale, "%.2f mi", mi) else String.format(locale, "%,.0f ft", m * M_TO_FEET)
        } else String.format(locale, "%.0f m", m)

    fun latLon(c: LatLon): String = String.format(Locale.ROOT, "%.6f, %.6f", c.lat, c.lon)

    fun megabytes(bytes: Long, locale: Locale): String = String.format(locale, "%.1f MB", bytes / 1_048_576.0)

    private fun timeFormatter(dateStyle: FormatStyle, timeStyle: FormatStyle, locale: Locale, use24h: Boolean): DateTimeFormatter {
        val pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(dateStyle, timeStyle, java.time.chrono.IsoChronology.INSTANCE, locale)
        return DateTimeFormatter.ofPattern(adjustTimePattern(pattern, use24h), locale)
    }

    private fun timeOnlyFormatter(locale: Locale, use24h: Boolean): DateTimeFormatter {
        val pattern = DateTimeFormatterBuilder.getLocalizedDateTimePattern(null, FormatStyle.SHORT, java.time.chrono.IsoChronology.INSTANCE, locale)
        return DateTimeFormatter.ofPattern(adjustTimePattern(pattern, use24h), locale)
    }

    private fun adjustTimePattern(pattern: String, use24h: Boolean): String = if (use24h) {
        pattern.replace('h', 'H').replace(Regex("[\\s\\u202F\\u00A0]*[aAbB]+[\\s\\u202F\\u00A0]*"), " ").replace(Regex("\\s{2,}"), " ").trim()
    } else {
        val p = pattern.replace('H', 'h').replace('k', 'h').replace('K', 'h')
        if (p.contains('a') || p.contains('b') || p.contains('B')) p else "$p a"
    }

    private const val KM_TO_MILES = 0.621371
    private const val M_TO_FEET = 3.28084

    fun parseExifDate(s: String): Long? = runCatching {
        ZonedDateTime.parse(s, DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss"))
            .toInstant().toEpochMilli()
    }.getOrNull()
}

fun readableFolder(context: android.content.Context, uriString: String): String {
    val uri = android.net.Uri.parse(uriString)
    val docId = runCatching { android.provider.DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
    if (uri.authority == "com.android.externalstorage.documents" && docId != null) {
        val volume = docId.substringBefore(':')
        val path = docId.substringAfter(':', "").trim('/')
        val label = context.getString(
            if (volume == "primary") com.walksim.app.R.string.folder_internal_storage else com.walksim.app.R.string.folder_sd_card,
        )
        return when {
            path.isEmpty() -> label
            volume == "primary" -> path
            else -> "$label › $path"
        }
    }
    return runCatching { androidx.documentfile.provider.DocumentFile.fromTreeUri(context, uri)?.name }.getOrNull()
        ?: uri.lastPathSegment ?: uriString
}
