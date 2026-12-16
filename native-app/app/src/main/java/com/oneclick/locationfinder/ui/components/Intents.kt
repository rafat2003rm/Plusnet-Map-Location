package com.oneclick.locationfinder.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.common.Validation
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import java.io.File
import java.util.Locale

/**
 * Native Android intents. Navigation uses the platform `geo:` scheme so
 * the system chooser can offer Google Maps, OSM-based apps or any other
 * installed navigation app — the embedded map stays OpenStreetMap-based
 * and no Google dependency is forced. Sharing uses FileProvider.
 */
object Intents {

    /** Show the saved point in any installed maps app (geo VIEW + chooser). */
    fun openInMaps(context: Context, record: CustomerLocationEntity) {
        val lat = Format.coordinate(record.latitude)
        val lng = Format.coordinate(record.longitude)
        val label = record.name.ifBlank { "Customer location" }
        val geoUri = Uri.parse("geo:$lat,$lng?q=$lat,$lng(${Uri.encode(label)})")
        val geoIntent = Intent(Intent.ACTION_VIEW, geoUri)
        try {
            context.startActivity(Intent.createChooser(geoIntent, label))
            return
        } catch (e: Exception) {
            // No maps app at all — fall through to the browser.
        }
        val osmUri = Uri.parse("https://www.openstreetmap.org/search?query=$lat%2C$lng")
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, osmUri))
            return
        } catch (e: Exception) {
            // Fall through to the generic web search URL.
        }
        val webUri = Uri.parse("https://www.google.com/maps/search/?api=1&query=$lat,$lng")
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, webUri))
        } catch (e: Exception) {
            // No browser either; nothing more we can do (record stays safe).
        }
    }

    /**
     * Turn-by-turn directions: uses the `google.navigation:` scheme when
     * Google Maps is installed (it resolves), otherwise the generic
     * geo chooser via [openInMaps].
     */
    fun navigate(context: Context, record: CustomerLocationEntity) {
        val lat = Format.coordinate(record.latitude)
        val lng = Format.coordinate(record.longitude)
        val navUri = Uri.parse("google.navigation:q=$lat,$lng&mode=d")
        val navIntent = Intent(Intent.ACTION_VIEW, navUri)
        val resolves = try {
            context.packageManager.resolveActivity(navIntent, 0) != null
        } catch (e: Exception) {
            false
        }
        if (resolves) {
            try {
                context.startActivity(navIntent)
                return
            } catch (e: Exception) {
                // Resolved but refused — generic chooser below.
            }
        }
        openInMaps(context, record)
    }

    fun verifyInGoogleMaps(context: Context, latitude: Double, longitude: Double) {
        val lat = Format.coordinate(latitude)
        val lng = Format.coordinate(longitude)
        val geoUri = Uri.parse("geo:0,0?q=$lat,$lng")
        val googleMapsIntent = Intent(Intent.ACTION_VIEW, geoUri).apply {
            setPackage("com.google.android.apps.maps")
        }
        try {
            context.startActivity(googleMapsIntent)
            return
        } catch (e: Exception) {
            val webUri = Uri.parse("https://www.google.com/maps/search/?api=1&query=$lat,$lng")
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, webUri))
            } catch (e: Exception) {
                return
            }
        }
    }

    /** Open an https link (attribution, licenses) in the default browser. */
    fun openUrl(context: Context, url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            // No browser installed; link simply does nothing.
        }
    }

    /**
     * Open the system phone dialer with [phone] pre-filled (one tap to call).
     * Uses ACTION_DIAL — deliberately NOT ACTION_CALL — so no CALL_PHONE
     * permission is needed and nothing dials without the user pressing Call.
     */
    fun dial(context: Context, phone: String) {
        val dialable = Validation.dialablePhone(phone)
        if (dialable.isEmpty()) return
        try {
            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$dialable")))
        } catch (e: Exception) {
            // No dialer installed; the number stays copyable from the details sheet.
        }
    }

    fun copyCoordinates(context: Context, record: CustomerLocationEntity) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val text = Format.coordinatePair(record.latitude, record.longitude)
        clipboard?.setPrimaryClip(ClipData.newPlainText("coordinates", text))
    }

    fun openAppSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun openLocationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            openAppSettings(context)
        }
    }

    /** Write [bytes] under cache/exports and return a shareable content URI. */
    fun shareFile(context: Context, fileName: String, bytes: ByteArray, mimeType: String): Intent {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, fileName)
        file.writeBytes(bytes)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun localeFor(languageCode: String): Locale =
        if (languageCode == "en") Locale.US else Locale("bn", "BD")
}
