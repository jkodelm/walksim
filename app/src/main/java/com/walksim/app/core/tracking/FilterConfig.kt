package com.walksim.app.core.tracking

data class FilterConfig(
    val maxAccuracyM: Double = 50.0,
    val minMoveM: Double = 5.0,
    val stepWindowMs: Long = 10_000L,
    val movingSpeedMps: Double = 1.0,
    val displacementMoveM: Double = 30.0,
    val displacementWindowMs: Long = 30_000L,
    val smoothingSpeedMps: Double = 3.0,
    val maxPlausibleSpeedMps: Double = 70.0,
    val inSessionAlwaysConnectGapMs: Long = 60_000L,
    val bridgeLimitMs: Long = DEFAULT_BRIDGE_MINUTES * 60_000L,
    val maxFixAgeMs: Long = 15_000L,
    val dwellPersistIntervalMs: Long = 30_000L,
) {
    val inSessionGapLimitMs: Long get() = maxOf(bridgeLimitMs, inSessionAlwaysConnectGapMs)

    companion object {
        const val GPS_INTERVAL_MS = 2_000L
        const val GPS_MIN_DISTANCE_M = 0f
        const val DEFAULT_BRIDGE_MINUTES = 10
        const val MAX_BRIDGE_MINUTES = 30

        fun forBridgeMinutes(minutes: Int) =
            FilterConfig(bridgeLimitMs = minutes.coerceIn(0, MAX_BRIDGE_MINUTES) * 60_000L)
    }
}
