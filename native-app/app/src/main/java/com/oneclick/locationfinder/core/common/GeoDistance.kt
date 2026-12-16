package com.oneclick.locationfinder.core.common

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object GeoDistance {
    const val EARTH_RADIUS_METERS = 6_371_008.8

    fun distanceMeters(
        latitude1: Double,
        longitude1: Double,
        latitude2: Double,
        longitude2: Double,
    ): Double {
        if (!latitude1.isFinite() || !longitude1.isFinite() ||
            !latitude2.isFinite() || !longitude2.isFinite()
        ) {
            return Double.NaN
        }
        val lat1 = Math.toRadians(latitude1)
        val lat2 = Math.toRadians(latitude2)
        val deltaLat = Math.toRadians(latitude2 - latitude1)
        val deltaLon = Math.toRadians(longitude2 - longitude1)
        val sinLat = sin(deltaLat / 2.0)
        val sinLon = sin(deltaLon / 2.0)
        val a = sinLat * sinLat +
            cos(lat1) * cos(lat2) * sinLon * sinLon
        val clamped = a.coerceIn(0.0, 1.0)
        val angularDistance = 2.0 * atan2(sqrt(clamped), sqrt(1.0 - clamped))
        return EARTH_RADIUS_METERS * angularDistance
    }
}
