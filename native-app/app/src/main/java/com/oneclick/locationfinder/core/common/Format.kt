package com.oneclick.locationfinder.core.common

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure formatting helpers. Coordinates/accuracy always use Latin digits and
 * US decimal points so exports stay machine-readable in one tap; UI dates
 * honour the selected Bangla/English locale.
 */
object Format {
    /** Standard coordinate display/export precision. */
    fun coordinate(value: Double): String = String.format(Locale.US, "%.6f", value)

    fun coordinatePair(lat: Double, lng: Double): String = "${coordinate(lat)}, ${coordinate(lng)}"

    /** "±12 m" style accuracy without a trailing ".0". Empty when unknown. */
    fun accuracy(value: Float?, includeSign: Boolean = true): String {
        if (value == null || !value.isFinite()) return ""
        val whole = value.toDouble()
        val text = if (whole == whole.toLong().toDouble()) {
            whole.toLong().toString()
        } else {
            String.format(Locale.US, "%.1f", whole)
        }
        return if (includeSign) "±$text m" else "$text m"
    }

    fun date(millis: Long, locale: Locale): String =
        SimpleDateFormat("d MMM yyyy", locale).format(Date(millis))

    fun time(millis: Long, locale: Locale): String =
        SimpleDateFormat("h:mm a", locale).format(Date(millis))

    fun dateTime(millis: Long, locale: Locale): String = "${date(millis, locale)} · ${time(millis, locale)}"

    // CSV/PDF columns: locale-independent, Excel-friendly values.
    fun csvDate(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))

    fun csvTime(millis: Long): String =
        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(millis))

    fun fileStamp(millis: Long): String =
        SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(millis))

    /** Local start-of-day (epoch ms) for "today" filters/counts. */
    fun startOfDay(millis: Long): Long {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    fun endOfDay(millis: Long): Long = startOfDay(millis) + 86_400_000L - 1L
}
