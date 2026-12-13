package com.walksim.app.core.stats

data class DaySelection(val start: Int? = null, val end: Int? = null) {
    val isEmpty: Boolean get() = start == null

    fun contains(day: Int): Boolean = when {
        start == null -> false
        end == null -> day == start
        else -> day in start..end
    }

    fun tap(day: Int, rangeMode: Boolean): DaySelection {
        if (!rangeMode) return DaySelection(day, null)
        val s = start ?: return DaySelection(day, null)
        val e = end
        if (e == null) {
            return when {
                day == s -> DaySelection()
                day < s -> DaySelection(day, s)
                else -> DaySelection(s, day)
            }
        }
        return when {
            day == s -> DaySelection()
            day == e -> DaySelection(s, null)
            day < s -> DaySelection(day, s)
            else -> DaySelection(s, day)
        }
    }
}
