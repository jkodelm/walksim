package com.walksim.app.ui.stats

import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.walksim.app.AppContainer
import com.walksim.app.R
import com.walksim.app.core.geo.LocalProjection
import com.walksim.app.core.stats.DaySelection
import com.walksim.app.core.stats.DayStats
import com.walksim.app.core.stats.ScopeStats
import com.walksim.app.core.stats.StatsMath
import com.walksim.app.core.tracking.PathGeometry
import com.walksim.app.core.transport.TransportType
import com.walksim.app.data.Days
import com.walksim.app.data.UiMessage
import com.walksim.app.ui.common.ConfirmDialog
import com.walksim.app.ui.common.EmptyState
import com.walksim.app.ui.common.Fmt
import com.walksim.app.ui.common.SegmentedChoiceRow
import com.walksim.app.ui.common.StatLine
import com.walksim.app.ui.common.ThinDivider
import com.walksim.app.ui.common.TopTabs
import com.walksim.app.ui.common.currentLocale
import com.walksim.app.ui.common.label
import com.walksim.app.ui.common.safeStartActivity
import com.walksim.app.ui.map.PathsOverlay
import com.walksim.app.ui.map.addCopyright
import com.walksim.app.ui.map.geo
import com.walksim.app.ui.map.rememberMapView
import java.time.LocalDate
import java.util.Locale
import kotlinx.coroutines.launch
import org.osmdroid.util.BoundingBox

private enum class StatsTab { OVERVIEW, CALENDAR }
private enum class OverviewPeriod { ALL, TODAY, WEEK, MONTH, YEAR }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun StatsScreen(c: AppContainer, projection: LocalProjection) {
    val byDay by c.stats.byDay.collectAsStateWithLifecycle()
    val exploration by c.exploration.state.collectAsStateWithLifecycle()
    val settings by c.settings.settings.collectAsStateWithLifecycle()
    val locale = currentLocale()
    val useMiles = settings.useMiles
    val today = Days.today()

    var tabName by rememberSaveable { mutableStateOf(StatsTab.OVERVIEW.name) }
    val tab = StatsTab.valueOf(tabName)
    var periodName by rememberSaveable { mutableStateOf(OverviewPeriod.ALL.name) }
    val overviewPeriod = OverviewPeriod.valueOf(periodName)
    val enabledTypes = settings.transportTypes.filter { it.enabled }
    var transportFilterRaw by rememberSaveable { mutableStateOf<String?>(null) }
    val transportFilter = transportFilterRaw?.takeIf { id -> enabledTypes.any { it.id == id } }
    var calendarSelection by remember { mutableStateOf(DaySelection()) }

    val pager = rememberPagerState(initialPage = tab.ordinal) { StatsTab.entries.size }
    val scope = rememberCoroutineScope()
    LaunchedEffect(pager.currentPage) { tabName = StatsTab.entries[pager.currentPage].name }
    LaunchedEffect(tab.ordinal) { if (pager.currentPage != tab.ordinal) pager.scrollToPage(tab.ordinal) }

    val allDays = byDay.values.toList()
    val filteredDays = remember(allDays, transportFilter) {
        if (transportFilter == null) allDays else allDays.filter { it.tag == transportFilter }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
    Column(Modifier.padding(padding).statusBarsPadding().fillMaxSize()) {
        TopTabs(
            labels = listOf(stringResource(R.string.stats_overview), stringResource(R.string.stats_calendar)),
            selected = pager.currentPage,
            onSelect = { index -> scope.launch { pager.animateScrollToPage(index) } },
        )

        HorizontalPager(
            state = pager,
            userScrollEnabled = true,
            beyondViewportPageCount = 1,
            modifier = Modifier.weight(1f),
        ) { page ->
            val pageTab = StatsTab.entries[page]
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Spacer(Modifier.height(12.dp))
                when (pageTab) {
                    StatsTab.OVERVIEW -> OverviewPeriodSelector(overviewPeriod) { periodName = it.name }
                    StatsTab.CALENDAR -> {
                        CalendarPicker(
                            daysWithData = filteredDays.mapTo(mutableSetOf()) { it.day },
                            selection = calendarSelection,
                            locale = locale,
                            onSelect = { calendarSelection = it },
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                TransportChipRow(types = enabledTypes, transportFilter = transportFilter, onSelect = { transportFilterRaw = it })
                Spacer(Modifier.height(8.dp))

                val dayScope = when (pageTab) {
                    StatsTab.OVERVIEW -> overviewScope(today, overviewPeriod, filteredDays)
                    StatsTab.CALENDAR -> calendarSelection.start?.let { s ->
                        val e = calendarSelection.end ?: s
                        minOf(s, e)..maxOf(s, e)
                    }
                }

                if (dayScope == null) {
                    EmptyState(stringResource(R.string.select_a_day), Modifier.height(160.dp))
                } else {
                    val stats = remember(filteredDays, dayScope.first, dayScope.last, settings.statsActiveDaysOnly) {
                        StatsMath.scope(filteredDays, dayScope.first, dayScope.last, settings.statsActiveDaysOnly)
                    }
                    val context = LocalContext.current
                    val shareRes = when (pageTab) {
                        StatsTab.OVERVIEW -> when (overviewPeriod) {
                            OverviewPeriod.ALL -> R.string.share_stats_total
                            OverviewPeriod.TODAY -> R.string.share_stats_today
                            OverviewPeriod.WEEK -> R.string.share_stats_week
                            OverviewPeriod.MONTH -> R.string.share_stats_month
                            OverviewPeriod.YEAR -> R.string.share_stats_year
                        }
                        StatsTab.CALENDAR -> if (dayScope.first == dayScope.last) R.string.share_stats_day else R.string.share_stats_range
                    }
                    val shareText = stringResource(
                        shareRes,
                        Fmt.km(stats.totals.distanceM / 1000.0, locale, useMiles),
                        Fmt.duration(stats.totals.activeMs),
                        (if (stats.totals.stepsEstimated) "≈ " else "") + String.format(locale, "%,d", stats.totals.steps),
                        Fmt.area(stats.totals.newCells * exploration.cellAreaM2, locale),
                        Fmt.date(Days.date(dayScope.first), locale),
                        Fmt.date(Days.date(dayScope.last), locale),
                    )
                    if (pageTab != StatsTab.OVERVIEW && stats.totals.activeDays == 0 && stats.totals.distanceM == 0.0 && stats.totals.activeMs == 0L) {
                        ScopeHeader(
                            c = c,
                            types = settings.transportTypes,
                            tab = pageTab,
                            selection = calendarSelection,
                            from = dayScope.first,
                            to = dayScope.last,
                            locale = locale,
                            byDay = byDay,
                        )
                        EmptyState(stringResource(R.string.no_data_range), Modifier.height(120.dp))
                    } else {
                        ScopeHeader(
                            c = c,
                            types = settings.transportTypes,
                            tab = pageTab,
                            selection = calendarSelection,
                            from = dayScope.first,
                            to = dayScope.last,
                            locale = locale,
                            byDay = byDay,
                        )
                        StatsBlock(stats = stats, locale = locale, useMiles = useMiles, cellAreaM2 = exploration.cellAreaM2)
                        if (pageTab == StatsTab.OVERVIEW) {
                            OverviewExtras(
                                days = filteredDays,
                                period = overviewPeriod,
                                scope = dayScope,
                                stats = stats,
                                locale = locale,
                                useMiles = useMiles,
                                cellAreaM2 = exploration.cellAreaM2,
                                activeDaysOnly = settings.statsActiveDaysOnly,
                            )
                        } else {
                            StaticPathMap(c, projection, dayScope.first, dayScope.last)
                        }
                        Row(
                            Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(onClick = {
                                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, shareText)
                                context.safeStartActivity(Intent.createChooser(send, null))
                            }) { Text(stringResource(R.string.share)) }
                            if (pageTab == StatsTab.CALENDAR) DeleteDayButton(c, dayScope, byDay, locale)
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
    }
}

private fun overviewScope(today: Int, period: OverviewPeriod, days: List<DayStats>): IntRange = when (period) {
    OverviewPeriod.ALL -> StatsMath.allSpan(days, today)
    OverviewPeriod.TODAY -> today..today
    OverviewPeriod.WEEK -> StatsMath.rollingWindow(today, 7)
    OverviewPeriod.MONTH -> StatsMath.rollingWindow(today, 30)
    OverviewPeriod.YEAR -> StatsMath.rollingWindow(today, 365)
}

@Composable
private fun OverviewPeriodSelector(selected: OverviewPeriod, onSelect: (OverviewPeriod) -> Unit) {
    SegmentedChoiceRow(
        options = listOf(
            OverviewPeriod.ALL to stringResource(R.string.period_all_time),
            OverviewPeriod.TODAY to stringResource(R.string.period_today),
            OverviewPeriod.WEEK to stringResource(R.string.period_week),
            OverviewPeriod.MONTH to stringResource(R.string.period_month),
            OverviewPeriod.YEAR to stringResource(R.string.period_year),
        ),
        selected = selected,
        onSelect = onSelect,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
    )
}

private object KeepHorizontalScroll : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = available.copy(y = 0f)
    override suspend fun onPostFling(consumed: Velocity, available: Velocity) = available.copy(y = 0f)
}

@Composable
private fun TransportChipRow(types: List<TransportType>, transportFilter: String?, onSelect: (String?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().nestedScroll(KeepHorizontalScroll).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (types.size > 1) {
            FilterChip(
                selected = transportFilter == null,
                onClick = { onSelect(null) },
                label = { Text(stringResource(R.string.transport_all), maxLines = 1) },
            )
        }
        types.forEach { type ->
            FilterChip(
                selected = transportFilter == type.id || types.size == 1,
                onClick = { onSelect(type.id) },
                label = { Text(type.label(), maxLines = 1) },
            )
        }
    }
}

@Composable
private fun ScopeHeader(
    c: AppContainer,
    types: List<TransportType>,
    tab: StatsTab,
    selection: DaySelection,
    from: Int,
    to: Int,
    locale: Locale,
    byDay: Map<Int, DayStats>,
) {
    if (tab == StatsTab.OVERVIEW) return
    if ((from..to).none { it in byDay }) return
    val currentTag = if (from == to) byDay[from]?.tag else {
        val present = (from..to).filter { it in byDay }
        val tags = present.map { byDay[it]?.tag }.toSet()
        if (tags.size == 1) tags.first() else null
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(if (from == to) R.string.transport_of_day else R.string.transport_of_days),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        DayTagDropdown(types = types, currentTag = currentTag) { tag ->
            c.scope.launch {
                if (from == to) c.stats.setDayTag(from, tag) else c.stats.setDayTagRange(from, to, tag)
            }
        }
    }
}

@Composable
private fun DayTagDropdown(types: List<TransportType>, currentTag: String?, onSelect: (String?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val selectable = types.filter { it.enabled || it.id == currentTag }
    val currentLabel = types.firstOrNull { it.id == currentTag }?.label() ?: stringResource(R.string.no_tag)
    Box {
        OutlinedButton(onClick = { expanded = true }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
            Text(currentLabel, maxLines = 1)
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Outlined.ArrowDropDown, null, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.no_tag)) },
                trailingIcon = if (currentTag == null) ({ Icon(Icons.Outlined.Check, null, modifier = Modifier.size(18.dp)) }) else null,
                onClick = { expanded = false; onSelect(null) },
            )
            selectable.forEach { type ->
                DropdownMenuItem(
                    text = { Text(type.label()) },
                    trailingIcon = if (type.id == currentTag) ({ Icon(Icons.Outlined.Check, null, modifier = Modifier.size(18.dp)) }) else null,
                    onClick = { expanded = false; onSelect(type.id) },
                )
            }
        }
    }
}

@Composable
private fun StatsBlock(stats: ScopeStats, locale: Locale, useMiles: Boolean, cellAreaM2: Double) {
    StatLine(stringResource(R.string.total_distance), Fmt.km(stats.totals.distanceM / 1000.0, locale, useMiles))
    StatLine(stringResource(R.string.total_time_tracking), Fmt.duration(stats.totals.activeMs))
    StatLine(stringResource(R.string.total_steps), (if (stats.totals.stepsEstimated) "≈ " else "") + String.format(locale, "%,d", stats.totals.steps))
    StatLine(stringResource(R.string.zone_discovered), Fmt.area(stats.totals.newCells * cellAreaM2, locale))
}

@Composable
private fun OverviewExtras(
    days: List<DayStats>,
    period: OverviewPeriod,
    scope: IntRange,
    stats: ScopeStats,
    locale: Locale,
    useMiles: Boolean,
    cellAreaM2: Double,
    activeDaysOnly: Boolean,
) {
    ThinDivider(Modifier.padding(vertical = 8.dp))
    StatLine(stringResource(R.string.total_average_km_per_day), Fmt.km(stats.avgDistanceMPerDay / 1000.0, locale, useMiles))
    StatLine(stringResource(R.string.total_average_time_per_day), Fmt.duration(stats.avgActiveMsPerDay.toLong()))
    StatLine(stringResource(R.string.total_average_steps_per_day), formatAvgCount(stats.avgStepsPerDay, locale))
    StatLine(stringResource(R.string.total_average_zone_per_day), Fmt.area(stats.avgNewCellsPerDay * cellAreaM2, locale))

    val breakdown = overviewBreakdown(days, period, scope, activeDaysOnly)
    breakdown.forEach { (labelRes, km) ->
        StatLine(stringResource(labelRes), Fmt.km(km, locale, useMiles))
    }

    ThinDivider(Modifier.padding(vertical = 8.dp))
    StatLine(stringResource(R.string.most_distance_day), formatDayValue(stats.mostDistanceDay, locale) { Fmt.km(it.distanceM / 1000.0, locale, useMiles) })
    StatLine(stringResource(R.string.most_time_tracking_day), formatDayValue(stats.mostActiveDay, locale) { Fmt.duration(it.activeMs) })
    StatLine(stringResource(R.string.most_steps_day), formatDayValue(stats.mostStepsDay, locale) {
        (if (it.steps == null) "≈ " else "") + String.format(locale, "%,d", it.stepsOrEstimate)
    })
    StatLine(stringResource(R.string.most_zone_discovered_day), formatDayValue(stats.mostNewTerrainDay, locale) { Fmt.area(it.newAreaM2(cellAreaM2), locale) })
}

private fun overviewBreakdown(days: List<DayStats>, period: OverviewPeriod, scope: IntRange, activeOnly: Boolean): List<Pair<Int, Double>> {
    val from = scope.first
    val to = scope.last
    return when (period) {
        OverviewPeriod.TODAY -> emptyList()
        OverviewPeriod.WEEK -> listOf(R.string.average_km_per_day to StatsMath.avgKmPerChunk(days, from, to, 1, activeOnly))
        OverviewPeriod.MONTH -> listOf(
            R.string.average_km_per_day to StatsMath.avgKmPerChunk(days, from, to, 1, activeOnly),
            R.string.average_km_per_week to StatsMath.avgKmPerChunk(days, from, to, 7, activeOnly),
        )
        OverviewPeriod.YEAR -> listOf(
            R.string.average_km_per_day to StatsMath.avgKmPerChunk(days, from, to, 1, activeOnly),
            R.string.average_km_per_week to StatsMath.avgKmPerChunk(days, from, to, 7, activeOnly),
            R.string.average_km_per_month to StatsMath.avgKmPerCalendarMonth(days, from, to, activeOnly),
        )
        OverviewPeriod.ALL -> listOf(
            R.string.average_km_per_day to StatsMath.avgKmPerChunk(days, from, to, 1, activeOnly),
            R.string.average_km_per_week to StatsMath.avgKmPerChunk(days, from, to, 7, activeOnly),
            R.string.average_km_per_month to StatsMath.avgKmPerCalendarMonth(days, from, to, activeOnly),
            R.string.average_km_per_year to StatsMath.avgKmPerCalendarYear(days, from, to, activeOnly),
        )
    }
}

private fun formatAvgCount(value: Double, locale: Locale): String = String.format(locale, "%,.1f", value)

private fun formatDayValue(day: DayStats?, locale: Locale, value: (DayStats) -> String): String =
    day?.let { value(it) + "  ·  " + Fmt.shortDate(it.date, locale) } ?: "–"

@Composable
private fun DeleteDayButton(c: AppContainer, scope: IntRange, byDay: Map<Int, DayStats>, locale: Locale) {
    if (scope.first != scope.last) return
    val day = scope.first
    if (day !in byDay) return
    var confirm by remember { mutableStateOf(false) }
    val date = LocalDate.ofEpochDay(day.toLong())
    TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.delete_day), color = MaterialTheme.colorScheme.error) }
    if (confirm) {
        ConfirmDialog(
            title = stringResource(R.string.delete_day_title, Fmt.date(date, locale)),
            text = stringResource(R.string.delete_day_text),
            checkboxLabel = stringResource(R.string.delete_day_also),
            onConfirm = { alsoMedia ->
                confirm = false
                c.scope.launch {
                    c.stats.deleteDay(day, alsoMedia)
                    c.post(UiMessage.Info(R.string.day_deleted))
                }
            },
            onDismiss = { confirm = false },
        )
    }
}

private const val DAY_MS = 86_400_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CalendarPicker(daysWithData: Set<Int>, selection: DaySelection, locale: Locale, onSelect: (DaySelection) -> Unit) {
    val sorted = remember(daysWithData) { daysWithData.sorted() }
    LaunchedEffect(sorted.lastOrNull()) {
        if (selection.isEmpty) sorted.lastOrNull()?.let { onSelect(DaySelection(it, null)) }
    }
    val first = selection.start
    val last = selection.end ?: selection.start
    val previous = first?.let { f -> sorted.lastOrNull { it < f } }
    val next = last?.let { l -> sorted.firstOrNull { it > l } }
    val label = when {
        first == null -> stringResource(R.string.select_a_day)
        last == null || first == last -> Fmt.date(Days.date(first), locale)
        else -> Fmt.date(Days.date(minOf(first, last)), locale) + " – " + Fmt.date(Days.date(maxOf(first, last)), locale)
    }
    var pick by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { previous?.let { onSelect(DaySelection(it, null)) } }, enabled = previous != null) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(R.string.previous_day))
        }
        TextButton(onClick = { pick = true }, modifier = Modifier.weight(1f)) {
            Icon(Icons.Outlined.CalendarMonth, null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.size(ButtonDefaults.IconSpacing))
            Text(label, maxLines = 1)
        }
        IconButton(onClick = { next?.let { onSelect(DaySelection(it, null)) } }, enabled = next != null) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(R.string.next_day))
        }
    }
    if (pick) {
        val today = remember { Days.today() }
        val untilToday = remember(today) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = Math.floorDiv(utcTimeMillis, DAY_MS).toInt() <= today
                override fun isSelectableYear(year: Int) = year <= Days.date(today).year
            }
        }
        val rangeState = rememberDateRangePickerState(
            initialSelectedStartDateMillis = first?.let { it * DAY_MS },
            initialSelectedEndDateMillis = selection.end?.let { it * DAY_MS },
            selectableDates = untilToday,
        )
        DatePickerDialog(
            onDismissRequest = { pick = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        rangeState.selectedStartDateMillis?.let { start ->
                            val end = rangeState.selectedEndDateMillis?.let { Math.floorDiv(it, DAY_MS).toInt() }
                            val s0 = Math.floorDiv(start, DAY_MS).toInt()
                            onSelect(DaySelection(s0, end?.takeIf { it != s0 }))
                        }
                        pick = false
                    },
                    enabled = rangeState.selectedStartDateMillis != null,
                ) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { pick = false }) { Text(stringResource(R.string.cancel)) } },
        ) {
            DateRangePicker(state = rangeState, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun StaticPathMap(c: AppContainer, projection: LocalProjection, from: Int, to: Int) {
    val version by c.paths.dataVersion.collectAsStateWithLifecycle()
    var geometry by remember(from, to) { mutableStateOf<PathGeometry?>(null) }
    LaunchedEffect(from, to, version) { geometry = c.stats.geometry(from, to) }
    OutlinedCard(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().height(200.dp)) {
        PathMap(c, projection, geometry)
    }
}

@Composable
private fun PathMap(c: AppContainer, projection: LocalProjection, geometry: PathGeometry?) {
    val context = LocalContext.current
    val mapView = rememberMapView(c.settings.current.mapStyle, interactive = false)
    val accent = Color(c.settings.current.pathColor).toArgb()
    val overlay = remember(mapView) {
        PathsOverlay(context.resources.displayMetrics.density).also {
            mapView.overlays.add(it)
            mapView.addCopyright()
        }
    }
    LaunchedEffect(geometry, accent, projection) {
        overlay.local = projection
        overlay.setColor(accent)
        overlay.geometry = geometry
        val b = geometry?.bounds()
        if (b != null) {
            val pad = 40.0
            val sw = projection.geo(b[0] - pad, b[1] - pad)
            val ne = projection.geo(b[2] + pad, b[3] + pad)
            val box = BoundingBox(ne.latitude, ne.longitude, sw.latitude, sw.longitude)
            val frame = { mapView.zoomToBoundingBox(box, false, (16 * context.resources.displayMetrics.density).toInt()) }
            if (mapView.width > 0 && mapView.height > 0) frame() else mapView.addOnFirstLayoutListener { _, _, _, _, _ -> frame() }
        }
        mapView.invalidate()
    }
    AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
}
