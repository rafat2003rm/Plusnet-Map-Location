package com.oneclick.locationfinder.core.common

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure formatting helpers. Coordinates/accuracy always use Latin digits and
 * US decimal points so exports stay machine-readable in one tap; UI dates
 * honour the selected Bangla/English locale.
 *
 * Performance (v3.2.3): [SimpleDateFormat] instances are cached per-thread
 * via [ThreadLocal] (keyed by pattern + locale) so scrolling lists never
 * allocate a new formatter on every card recomposition.
 */
object Format {
    private val formatterCache: ThreadLocal<MutableMap<String, SimpleDateFormat>> =
        object : ThreadLocal<MutableMap<String, SimpleDateFormat>>() {
            override fun initialValue(): MutableMap<String, SimpleDateFormat> = HashMap()
        }

    private fun formatter(pattern: String, locale: Locale): SimpleDateFormat {
        val map = formatterCache.get() ?: HashMap<String, SimpleDateFormat>().also { formatterCache.set(it) }
        val key = "$pattern|${locale.toLanguageTag()}"
        return map.getOrPut(key) { SimpleDateFormat(pattern, locale) }
    }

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

    /**
     * UI-safe accuracy string using non-breaking spaces (`\u00A0`) so the
     * unit `"m"` can never wrap alone onto an orphan line (e.g. `±14.6\u00A0m`).
     * CSV/PDF exports keep regular ASCII spaces via [accuracy].
     */
    fun accuracyUi(value: Float?): String =
        accuracy(value, includeSign = true).replace(' ', '\u00A0')

    fun date(millis: Long, locale: Locale): String =
        formatter("d MMM yyyy", locale).format(Date(millis))

    fun time(millis: Long, locale: Locale): String =
        formatter("h:mm a", locale).format(Date(millis))

    fun dateTime(millis: Long, locale: Locale): String = "${date(millis, locale)} · ${time(millis, locale)}"

    // CSV/PDF columns: locale-independent, Excel-friendly values.
    fun csvDate(millis: Long): String =
        formatter("yyyy-MM-dd", Locale.US).format(Date(millis))

    fun csvTime(millis: Long): String =
        formatter("HH:mm:ss", Locale.US).format(Date(millis))

    fun fileStamp(millis: Long): String =
        formatter("yyyyMMdd-HHmmss", Locale.US).format(Date(millis))

    /** Short weekday label ("Mon", "সোম") for the 7-day activity chart. */
    fun weekdayShort(millis: Long, locale: Locale): String =
        formatter("EEE", locale).format(Date(millis))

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

    /**
     * Local end-of-day (epoch ms, …59.999) for "today" filters/counts.
     *
     * v3.3.7 audit L-3: DST-safe. The old `startOfDay + 86_400_000 - 1`
     * assumed every local day is exactly 24 h — on a DST spring-forward day
     * it leaked into the NEXT day (up to 00:59:59.999), and on a fall-back
     * day it cut off the last real hour (23:00–23:59:59.999 local). Advancing
     * the Calendar by +1 day at midnight and subtracting 1 ms follows the
     * zone's actual day length.
     */
    fun endOfDay(millis: Long): Long {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = millis
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
        return cal.timeInMillis - 1L
    }
}
