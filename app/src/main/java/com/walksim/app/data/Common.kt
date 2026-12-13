package com.walksim.app.data

import com.walksim.app.core.tracking.LocalDays
import java.time.LocalDate

object Days {
    fun local(): LocalDays = LocalDays()
    fun of(epochMs: Long): Int = local().dayOf(epochMs)
    fun today(): Int = LocalDate.now().toEpochDay().toInt()
    fun date(day: Int): LocalDate = LocalDate.ofEpochDay(day.toLong())
}

sealed interface UiMessage {
    data class CircleCompleted(val radiusM: Int) : UiMessage
    data class Info(val resId: Int, val arg: Any? = null) : UiMessage
    data class Count(val resId: Int, val count: Int) : UiMessage
}
