package com.walksim.app.core.geo

import kotlin.math.cos
import kotlin.math.hypot

data class LatLon(val lat: Double, val lon: Double)

data class Offset(val x: Double, val y: Double) {
    fun distanceTo(other: Offset): Double = hypot(x - other.x, y - other.y)
}

class LocalProjection(val origin: LatLon) {
    private val metresPerDegLat = Math.toRadians(1.0) * EARTH_RADIUS_M
    private val metresPerDegLon = metresPerDegLat * cos(Math.toRadians(origin.lat))

    fun toOffset(lat: Double, lon: Double): Offset {
        val dLon = normalizeLon(lon - origin.lon)
        return Offset(x = dLon * metresPerDegLon, y = (lat - origin.lat) * metresPerDegLat)
    }

    fun toOffset(p: LatLon): Offset = toOffset(p.lat, p.lon)

    fun toLatLon(x: Double, y: Double): LatLon {
        val lat = (origin.lat + y / metresPerDegLat).coerceIn(-MAX_LAT, MAX_LAT)
        val lon = normalizeLon(origin.lon + x / metresPerDegLon)
        return LatLon(lat, lon)
    }

    fun toLatLon(o: Offset): LatLon = toLatLon(o.x, o.y)

    companion object {
        const val EARTH_RADIUS_M = 6_371_008.8
        const val MAX_LAT = 85.0

        val NEUTRAL = LocalProjection(LatLon(0.0, 0.0))

        fun normalizeLon(lon: Double): Double {
            var l = lon
            while (l >= 180.0) l -= 360.0
            while (l < -180.0) l += 360.0
            return l
        }
    }
}
