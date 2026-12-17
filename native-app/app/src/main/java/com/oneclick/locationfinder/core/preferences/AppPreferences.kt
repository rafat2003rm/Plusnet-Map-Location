package com.oneclick.locationfinder.core.preferences

import android.content.Context
import android.content.SharedPreferences

/** UI language. English is the fresh-install default; Bangla is one tap away. */
enum class AppLanguage(val code: String) {
    BANGLA("bn"),
    ENGLISH("en"),
    ;

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: ENGLISH
    }
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Embedded-map basemap selected explicitly in the floating Layers switcher. */
enum class MapLayerMode { STREET, RASTER_STREET, SATELLITE, DARK }

/**
 * Tiny SharedPreferences-backed settings store (language/theme). Record data
 * never lives here — Room is the only store for customer information.
 */
class AppPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)

    var language: AppLanguage
        get() = AppLanguage.fromCode(prefs.getString(KEY_LANGUAGE, AppLanguage.ENGLISH.code))
        set(value) {
            prefs.edit().putString(KEY_LANGUAGE, value.code).apply()
        }

    var themeMode: ThemeMode
        get() = runCatching {
            ThemeMode.valueOf(prefs.getString(KEY_THEME, ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM)
        set(value) {
            prefs.edit().putString(KEY_THEME, value.name).apply()
        }

    /**
     * Optional Fast GPS Pre-warm (default OFF, v3.3.3 thermal fix).
     * When enabled it keeps satellite lock warm only on the Map tab while
     * the app is resumed — it NEVER runs in the background (no service,
     * lifecycle-bound). Uses more battery; off by default so the phone
     * stays cool on Home/Saved/Export.
     */
    var fastGpsPrewarm: Boolean
        get() = prefs.getBoolean(KEY_FAST_GPS_PREWARM, false)
        set(value) {
            prefs.edit().putBoolean(KEY_FAST_GPS_PREWARM, value).apply()
        }

    /** Persisted map layer choice (Street / Satellite Hybrid / Dark Street). */
    var mapLayerMode: MapLayerMode
        get() = runCatching {
            MapLayerMode.valueOf(
                prefs.getString(KEY_MAP_LAYER, MapLayerMode.STREET.name) ?: MapLayerMode.STREET.name,
            )
        }.getOrDefault(MapLayerMode.STREET)
        set(value) {
            prefs.edit().putString(KEY_MAP_LAYER, value.name).apply()
        }

    // ---- Persisted map camera (convenience only; never customer data) ----

    var mapLatitude: Double?
        get() = if (prefs.contains(KEY_MAP_LAT)) prefs.getFloat(KEY_MAP_LAT, 0f).toDouble() else null
        set(value) { putFloatOrRemove(KEY_MAP_LAT, value) }

    var mapLongitude: Double?
        get() = if (prefs.contains(KEY_MAP_LNG)) prefs.getFloat(KEY_MAP_LNG, 0f).toDouble() else null
        set(value) { putFloatOrRemove(KEY_MAP_LNG, value) }

    var mapZoom: Float?
        get() = if (prefs.contains(KEY_MAP_ZOOM)) prefs.getFloat(KEY_MAP_ZOOM, 0f) else null
        set(value) { putFloatOrRemove(KEY_MAP_ZOOM, value?.toDouble()) }

    private fun putFloatOrRemove(key: String, value: Double?) {
        val editor = prefs.edit()
        if (value == null) editor.remove(key) else editor.putFloat(key, value.toFloat())
        editor.apply()
    }

    companion object {
        private const val KEY_LANGUAGE = "language"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_MAP_LAT = "map_lat"
        private const val KEY_MAP_LNG = "map_lng"
        private const val KEY_MAP_ZOOM = "map_zoom"
        private const val KEY_MAP_LAYER = "map_layer_mode"
        private const val KEY_FAST_GPS_PREWARM = "fast_gps_prewarm"
    }
}
