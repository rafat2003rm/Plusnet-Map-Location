package com.oneclick.locationfinder.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.common.GeoUri
import com.oneclick.locationfinder.core.common.Validation
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.ui.strings.MessageKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Native Android intents. Navigation uses the platform `geo:` scheme so
 * the system chooser can offer Google Maps, OSM-based apps or any other
 * installed navigation app — the embedded map stays OpenStreetMap-based
 * and no Google dependency is forced. Sharing uses FileProvider.
 *
 * Every external activity/clipboard/FileProvider operation is wrapped in
 * [runCatching] and reports a localized fallback message instead of
 * crashing or silently doing nothing.
 */
object Intents {

    private fun tryStartActivity(context: Context, intent: Intent): Boolean = runCatching {
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    private fun startActivitySafely(
        context: Context,
        intent: Intent,
        onError: (MessageKey) -> Unit,
    ): Boolean = tryStartActivity(context, intent).also { started ->
        if (!started) onError(MessageKey.ERROR_INTENT_FAILED)
    }

    /** Show the saved point in any installed maps app (geo VIEW + chooser). */
    fun openInMaps(
        context: Context,
        record: CustomerLocationEntity,
        onError: (MessageKey) -> Unit = {},
    ) {
        val lat = Format.coordinate(record.latitude)
        val lng = Format.coordinate(record.longitude)
        val label = record.primaryLabel.ifBlank { "Customer location" }
        // v3.3.12 audit SEC-3: RFC 5870-safe label encoding — Android's
        // Uri.encode leaves '(' / ')' literal, which some maps apps
        // mis-parse inside the q= label (e.g. "Rahim (shop)").
        val geoUri = Uri.parse(GeoUri.viewUri(lat, lng, label))
        val geoIntent = Intent(Intent.ACTION_VIEW, geoUri)
        if (tryStartActivity(context, Intent.createChooser(geoIntent, label))) return
        val osmUri = Uri.parse("https://www.openstreetmap.org/search?query=$lat%2C$lng")
        if (tryStartActivity(context, Intent(Intent.ACTION_VIEW, osmUri))) return
        val webUri = Uri.parse("https://www.google.com/maps/search/?api=1&query=$lat,$lng")
        if (!tryStartActivity(context, Intent(Intent.ACTION_VIEW, webUri))) {
            onError(MessageKey.ERROR_INTENT_FAILED)
        }
    }

    /**
     * Turn-by-turn directions: uses the `google.navigation:` scheme when
     * Google Maps is installed (it resolves), otherwise the generic
     * geo chooser via [openInMaps].
     */
    fun navigate(
        context: Context,
        record: CustomerLocationEntity,
        onError: (MessageKey) -> Unit = {},
    ) {
        val lat = Format.coordinate(record.latitude)
        val lng = Format.coordinate(record.longitude)
        val navUri = Uri.parse("google.navigation:q=$lat,$lng&mode=d")
        val navIntent = Intent(Intent.ACTION_VIEW, navUri)
        val resolves = runCatching {
            context.packageManager.resolveActivity(navIntent, 0) != null
        }.getOrDefault(false)
        if (resolves && tryStartActivity(context, navIntent)) return
        openInMaps(context, record, onError)
    }

    fun verifyInGoogleMaps(
        context: Context,
        latitude: Double,
        longitude: Double,
        onError: (MessageKey) -> Unit = {},
    ) {
        val lat = Format.coordinate(latitude)
        val lng = Format.coordinate(longitude)
        val geoUri = Uri.parse("geo:0,0?q=$lat,$lng")
        val googleMapsIntent = Intent(Intent.ACTION_VIEW, geoUri).apply {
            setPackage("com.google.android.apps.maps")
        }
        if (tryStartActivity(context, googleMapsIntent)) return
        val webUri = Uri.parse("https://www.google.com/maps/search/?api=1&query=$lat,$lng")
        if (!tryStartActivity(context, Intent(Intent.ACTION_VIEW, webUri))) {
            onError(MessageKey.ERROR_INTENT_FAILED)
        }
    }

    /** Open an https link (attribution, licenses) in the default browser. */
    fun openUrl(
        context: Context,
        url: String,
        onError: (MessageKey) -> Unit = {},
    ) {
        startActivitySafely(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)), onError)
    }

    /**
     * Open the system phone dialer with [phone] pre-filled (one tap to call).
     * Uses ACTION_DIAL — deliberately NOT ACTION_CALL — so no CALL_PHONE
     * permission is needed and nothing dials without the user pressing Call.
     */
    fun dial(
        context: Context,
        phone: String,
        onError: (MessageKey) -> Unit = {},
    ) {
        val dialable = Validation.dialablePhone(phone)
        if (dialable.isEmpty()) return
        startActivitySafely(
            context,
            Intent(Intent.ACTION_DIAL, Uri.parse("tel:$dialable")),
            onError,
        )
    }

    fun copyCoordinates(
        context: Context,
        record: CustomerLocationEntity,
        onError: (MessageKey) -> Unit = {},
    ): Boolean {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard == null) {
            onError(MessageKey.ERROR_INTENT_FAILED)
            return false
        }
        val text = Format.coordinatePair(record.latitude, record.longitude)
        return runCatching {
            clipboard.setPrimaryClip(ClipData.newPlainText("coordinates", text))
            true
        }.onFailure {
            onError(MessageKey.ERROR_INTENT_FAILED)
        }.getOrDefault(false)
    }

    fun openAppSettings(
        context: Context,
        onError: (MessageKey) -> Unit = {},
    ) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivitySafely(context, intent, onError)
    }

    fun openLocationSettings(
        context: Context,
        onError: (MessageKey) -> Unit = {},
    ) {
        val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (tryStartActivity(context, intent)) return
        openAppSettings(context, onError)
    }

    fun openWifiScanSettings(
        context: Context,
        onError: (MessageKey) -> Unit = {},
    ) {
        val actions = listOf(
            Settings.ACTION_WIFI_SETTINGS,
            Settings.ACTION_LOCATION_SOURCE_SETTINGS,
        )
        for (action in actions) {
            val launched = runCatching {
                context.startActivity(
                    Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                true
            }.getOrDefault(false)
            if (launched) return
        }
        onError(MessageKey.ERROR_INTENT_FAILED)
    }

    /** Write [bytes] under cache/exports and return a shareable content URI. */
    suspend fun shareFile(
        context: Context,
        fileName: String,
        bytes: ByteArray,
        mimeType: String,
        onError: (MessageKey) -> Unit = {},
    ): Intent? = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            // v3.3.7 audit L-6: shared exports can be multi-MB PDFs — wipe
            // previous share files first so they cannot accumulate across
            // days of end-of-day sharing. Only this app's cache subdir is
            // ever touched.
            dir.listFiles()?.forEach { it.delete() }
            val file = File(dir, fileName)
            file.writeBytes(bytes)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }.onFailure {
            onError(MessageKey.ERROR_INTENT_FAILED)
        }.getOrNull()
    }

    fun localeFor(languageCode: String): Locale =
        if (languageCode == "en") Locale.US else Locale("bn", "BD")
}