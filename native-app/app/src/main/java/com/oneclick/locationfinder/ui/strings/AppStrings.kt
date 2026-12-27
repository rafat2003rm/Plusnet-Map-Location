package com.oneclick.locationfinder.ui.strings

import com.oneclick.locationfinder.core.location.AccuracyTier
import com.oneclick.locationfinder.core.preferences.AppLanguage
import java.util.Locale

/** Snack-bar / toast message keys emitted by the ViewModel, localized by the UI. */
enum class MessageKey {
    DRAFT_SAVED,
    NAME_SAVED,
    UPDATED,
    DELETED,
    COPIED,
    EXPORT_DONE,
    BACKUP_DONE,
    IMPORT_DONE,
    ERROR_GENERIC,
    ERROR_INTENT_FAILED,
    NO_FIX,

    /** v3.3.7 audit M-2: an active capture was cancelled by ON_PAUSE (call, screen off). */
    CAPTURE_INTERRUPTED,
}

/**
 * Every user-visible string for the active language (English by default).
 * Kept in code (not Android resources) so the toggle is instant and the
 * whole Bangla/English surface is reviewable in one file.
 */
data class AppStrings(
    val isBangla: Boolean,
    val appName: String,
    val appTagline: String,
    val tabHome: String,
    val tabMap: String,
    val tabSaved: String,
    val tabExport: String,
    val settingsTitle: String,
    val captureLocation: String,
    val capturingLocation: String,
    val locatingHint: String,
    val gpsReady: String,
    val gpsSearching: String,
    val gpsOffShort: String,
    val noPermissionShort: String,
    val totalSaved: String,
    val todaysCaptures: String,
    val pendingNames: String,
    val recentCustomers: String,
    val pendingDraftsTitle: String,
    val noCustomersYet: String,
    val noCustomersYetHint: String,
    val addCustomerName: String,
    val unnamedLocation: String,
    val customerNameLabel: String,
    val customerNameHint: String,
    val notesOptional: String,
    val notesHint: String,
    val categoryOptional: String,
    val categoryHint: String,
    val addressOptional: String,
    val addressHint: String,
    val coordsLabel: String,
    val accuracyLabel: String,
    val savedOnLabel: String,
    val sourceLabel: String,
    val addressLabel: String,
    val categoryLabel: String,
    val notesLabel: String,
    val phoneLabel: String,
    val phoneOptional: String,
    val phoneHint: String,
    val phoneInvalidError: String,
    val photoAddTitle: String,
    val photoTake: String,
    val photoGallery: String,
    val photoRemove: String,
    val photoMissing: String,
    val photoDescription: String,
    val customerCodeLabel: String,
    val customerCodeHint: String,
    val customerCodeRequiredError: String,
    val floorFlatOptional: String,
    val floorFlatHint: String,
    val boxInfoOptional: String,
    val boxInfoHint: String,
    val callAction: String,
    val longPressCopyHint: String,
    val activityTitle: String,
    val activityNoCaptures: String,
    val mapLayersTitle: String,
    val layerStreet: String,
    val layerStreetDesc: String,
    val layerRasterStreet: String,
    val layerRasterStreetDesc: String,
    val layerSatellite: String,
    val layerSatelliteDesc: String,
    val layerDark: String,
    val layerDarkDesc: String,
    val save: String,
    val cancel: String,
    val retry: String,
    val edit: String,
    val delete: String,
    val deleteTitle: String,
    val deleteMessage: String,
    val detailsTitle: String,
    val navigate: String,
    val showOnMap: String,
    val openInMaps: String,
    val openInMapsShort: String,
    val copyCoordinates: String,
    val copyCoordsShort: String,
    val searchHint: String,
    val homeSearchHint: String,
    val mapSearchHint: String,
    val clearSearch: String,
    val searchEmptyHint: String,
    val mapSearchNoResults: String,
    val exportPreviewTitle: String,
    val exportGenerating: String,
    val noResults: String,
    val sortNewest: String,
    val sortOldest: String,
    val sortNearest: String,
    val nearestUnavailable: String,
    val filterAll: String,
    val filterToday: String,
    val filterWeek: String,
    val permissionTitle: String,
    val permissionMessage: String,
    val permissionCoarseTitle: String,
    val permissionCoarseMessage: String,
    val openSettings: String,
    val gpsOffTitle: String,
    val gpsOffMessage: String,
    val openLocationSettings: String,
    val noFixTitle: String,
    val noFixMessage: String,
    val lowAccuracyTitle: String,
    val lowAccuracyMessage: String,
    val saveAnyway: String,
    val satellitesLabel: String, // {used} / {visible}
    val accuracyExcellent: String,
    val accuracyGood: String,
    val accuracyWeak: String,
    val refiningPrecision: String, // {n} / {m}
    val useCurrentFixNow: String,
    val captureStepAcquiring: String,
    val captureStepStabilizing: String,
    val captureStepLocked: String,
    val captureIndoorHint: String,
    val captureSignalQuality: String,
    val verifyInGoogleMaps: String,
    val adjustPinHighlighted: String,
    val networkFallbackWarning: String,
    val saveApproximateAnyway: String,
    val adjustPinButton: String,
    val wifiScanLimitedTitle: String,
    val wifiScanLimitedBody: String,
    val openWifiScanSettings: String,
    val roofSnapTitle: String,
    val roofSnapBody: String,
    val roofSnapAction: String,
    val pinAdjustTitle: String,
    val pinAdjustHint: String,
    val pinAdjustConfirm: String,
    val pinAdjustOffline: String,
    val fastGpsPrewarmTitle: String,
    val fastGpsPrewarmDesc: String,
    val duplicateTitle: String,
    val duplicateMessage: String,
    val exportTitle: String,
    val exportSubtitle: String,
    val rangeAll: String,
    val rangeToday: String,
    val rangeWeek: String,
    val rangeCustom: String,
    val fromLabel: String,
    val toLabel: String,
    val recordsSelected: String, // contains {n}
    val pdfTitle: String,
    val pdfDesc: String,
    val csvTitle: String,
    val csvDesc: String,
    val kmlTitle: String,
    val kmlDesc: String,
    val saveFile: String,
    val shareFile: String,
    val exportEmpty: String,
    val settingsLanguage: String,
    val languageBn: String,
    val languageEn: String,
    val settingsTheme: String,
    val themeSystem: String,
    val themeLight: String,
    val themeDark: String,
    val themeSystemHint: String,
    val settingsAppearance: String,
    val backupTitle: String,
    val backupDesc: String,
    val exportBackup: String,
    val importBackup: String,
    val backupPasswordLabel: String,
    val backupPasswordHint: String,
    val usePassword: String,
    val importPreviewTitle: String,
    val importWillImport: String, // {n}
    val importDuplicates: String, // {n}
    val importInvalidSkipped: String, // {n}
    val importEncryptedNote: String,
    val importConfirm: String,
    val backupPasswordRequired: String,
    val mapLoading: String,
    val mapUnavailableTitle: String,
    val mapUnavailableBody: String,
    val mapEmptyHint: String,
    val locateMe: String,
    val getAddress: String,
    val addressLookupFailed: String,
    val aboutTitle: String,
    val licensesTitle: String,
    val developerLabel: String,
    val founderLabel: String,
    val createdBy: String,
    val companyLabel: String,
    val aboutBody: String,
    val aboutVersion: String,
    val aboutPackage: String,
    val privacyNote: String,
    val updateTitle: String,
    val checkForUpdates: String,
    val checkingForUpdates: String,
    val upToDateVersion: String, // contains {v}
    val updateStatusPrompt: String,
    val lastCheckedLabel: String, // contains {t}
    val updateAvailableTitle: String,
    val updateAvailableBody: String, // contains {v}
    val updateLater: String,
    val updateNow: String,
    val updateRequiredTitle: String,
    val updateRequiredBody: String,
    val releaseNotesLabel: String,
    val downloadUpdate: String,
    val installUpdate: String,
    val downloadingUpdate: String,
    val verifyingUpdate: String,
    val updateReadyToInstall: String,
    val updateInstallPermissionBody: String,
    val openInstallSettings: String,
    val updateOfflineBody: String,
    val updateErrorNetwork: String,
    val updateErrorHttp: String,
    val updateErrorTls: String,
    val updateErrorManifestNotAvailable: String,
    val updateErrorInvalidManifest: String,
    val updateErrorDownload: String,
    val updateErrorChecksum: String,
    val updateErrorPackage: String,
    val updateErrorSignature: String,
    val updateErrorVersionTooLow: String,
    val updateErrorInvalidApk: String,
    val updateErrorSignatureMigration: String,
    val errorGeneric: String,
    val intentFailed: String,
    val pdfHeaders: List<String>,
    val pdfReportTitle: String,
    val rangeAllLabel: String,
    val rangeTodayLabel: String,
    val rangeWeekLabel: String,
    val notificationChannelName: String,
    val notificationChannelDesc: String,
    val enableUpdateNotifications: String,
    val updateNotificationsEnabled: String,
    val updateNotificationsDenied: String,
) {
    fun message(key: MessageKey): String = when (key) {
        MessageKey.DRAFT_SAVED -> msgDraftSaved
        MessageKey.NAME_SAVED -> msgNameSaved
        MessageKey.UPDATED -> msgUpdated
        MessageKey.DELETED -> msgDeleted
        MessageKey.COPIED -> msgCopied
        MessageKey.EXPORT_DONE -> msgExportDone
        MessageKey.BACKUP_DONE -> msgBackupDone
        MessageKey.IMPORT_DONE -> msgImportDone
        MessageKey.ERROR_GENERIC -> errorGeneric
        MessageKey.ERROR_INTENT_FAILED -> intentFailed
        MessageKey.NO_FIX -> noFixMessage
        MessageKey.CAPTURE_INTERRUPTED -> msgCaptureInterrupted
    }

    fun updateNotificationTitle(versionName: String): String =
        if (isBangla) "Plusweb Location v$versionName এসেছে" else "Plusweb Location v$versionName Available"

    fun mandatoryUpdateNotificationTitle(): String =
        if (isBangla) "আপডেট বাধ্যতামূলক" else "Mandatory Update Required"

    private val msgDraftSaved get() = if (isBangla) "লোকেশন সংরক্ষিত হয়েছে — এখন PPPoE / কাস্টমার আইডি দিন" else "Location saved — now add the PPPoE / Customer ID"
    private val msgNameSaved get() = if (isBangla) "কাস্টমার সংরক্ষিত হয়েছে" else "Customer saved"
    private val msgUpdated get() = if (isBangla) "আপডেট হয়েছে" else "Updated"
    private val msgDeleted get() = if (isBangla) "মুছে ফেলা হয়েছে" else "Deleted"
    private val msgCopied get() = if (isBangla) "স্থানাঙ্ক কপি হয়েছে" else "Coordinates copied"
    private val msgExportDone get() = if (isBangla) "ফাইল তৈরি হয়েছে" else "File created"
    private val msgBackupDone get() = if (isBangla) "ব্যাকআপ তৈরি হয়েছে" else "Backup created"
    private val msgImportDone get() = if (isBangla) "ব্যাকআপ ইম্পোর্ট হয়েছে" else "Backup imported"

    /**
     * v3.3.7 audit M-2: ON_PAUSE (incoming call, screen off, task switch)
     * cancelled an active capture. The radios are already torn down; this
     * message tells the worker exactly what happened instead of silently
     * reverting to Idle.
     */
    private val msgCaptureInterrupted get() =
        if (isBangla) "লোকেশন নেওয়া বন্ধ হয়েছে — আবার চেষ্টা করুন।"
        else "Location capture interrupted — tap Capture to retry."

    /**
     * v3.3.7 audit H-2: honest photo-exclusion notice shown in the Backup
     * section, the export confirmation and the import preview. Backups stay
     * lightweight JSON-only by design — embedding Base64 photos would OOM
     * 2–3 GB devices with hundreds of gate/pole photos.
     *
     * Deliberately a computed property, not a constructor parameter: the
     * data-class constructor is already at the JVM's practical method-arity
     * ceiling (the generated `copy$default` would exceed 255 arguments).
     */
    val backupPhotoNote: String
        get() = if (isBangla) {
            "ব্যাকআপে কাস্টমার রেকর্ড, PPPoE আইডি, স্থানাঙ্ক ও নোট সংরক্ষিত হয়। গেট/পোলের ছবি এই ফোনেই থাকে — ব্যাকআপ ফাইলে ছবি অন্তর্ভুক্ত হয় না।"
        } else {
            "Backups include customer records, PPPoE IDs, coordinates and notes. Gate/pole photos stay on this device and are not included in backup files."
        }

    /** Long-press copy feedback, e.g. "Address copied" / "ঠিকানা কপি হয়েছে". */
    fun copiedField(label: String): String =
        if (isBangla) "$label কপি হয়েছে" else "$label copied"

    fun distanceAway(meters: Double): String {
        if (!meters.isFinite() || meters < 0.0) return ""
        return if (meters < 1_000.0) {
            val value = String.format(Locale.US, "%.0f", meters)
            if (isBangla) "$value মিটার দূরে" else "$value m away"
        } else {
            val value = String.format(Locale.US, "%.1f", meters / 1_000.0)
            if (isBangla) "$value কিমি দূরে" else "$value km away"
        }
    }

    /**
     * Human-readable, localized label for a raw GPS provider string stored
     * in records ("network", "gps", "fused", "passive", "backup", …).
     * Details sheets never show raw lowercase provider names.
     */
    fun gpsSourceLabel(raw: String?): String = when (raw?.trim()?.lowercase(Locale.US)) {
        "gps" -> if (isBangla) "GPS স্যাটেলাইট" else "GPS Satellite"
        "gps_averaged" -> if (isBangla) "GPS (প্রিসিশন গড়)" else "GPS (precision averaged)"
        "fused_averaged" -> if (isBangla) "ফিউজড GPS (প্রিসিশন গড়)" else "Fused GPS (precision averaged)"
        "pin_adjusted" -> if (isBangla) "ম্যাপে পিন সমন্বয় করা" else "Pin adjusted on map"
        "manual_pin" -> if (isBangla) "ম্যাপে ম্যানুয়ালি পিন করা" else "Manual pin on map"
        "network_fallback" -> if (isBangla) "আনুমানিক (নেটওয়ার্ক)" else "Approximate (network)"
        "network" -> if (isBangla) "নেটওয়ার্ক / Wi-Fi" else "Network / Wi-Fi"
        "fused", "fused_gps" -> if (isBangla) "ফিউজড GPS" else "Fused GPS"
        "passive" -> if (isBangla) "ডিভাইস (প্যাসিভ)" else "Device (Passive)"
        "backup" -> if (isBangla) "ব্যাকআপ থেকে ইম্পোর্ট" else "Backup import"
        // v3.3.13 manually placed sources (labels live in ExtraStrings.kt —
        // the constructor is at the JVM ceiling, see backupPhotoNote).
        "pasted_link" -> pastedLinkSourceLabel
        "pasted_coords" -> pastedCoordsSourceLabel
        "csv_import" -> csvImportSourceLabel
        else -> if (isBangla) "অজানা" else "Unknown"
    }

    /**
     * v3.3.8 unified accuracy tier label (computed — not a constructor
     * parameter, keeping the data class below the JVM 255-arg ceiling).
     */
    fun accuracyTierLabel(tier: AccuracyTier): String = when (tier) {
        AccuracyTier.HIGH -> accuracyExcellent
        AccuracyTier.FAIR -> accuracyGood
        AccuracyTier.INDOOR_DRIFT -> accuracyWeak
    }

    /**
     * v3.3.8 live refinement header pill while the PPPoE form is open:
     * e.g. `Refining GPS… ±12.1 m → ±5.4 m`.
     */
    fun refinementProgress(startAccuracyText: String, currentAccuracyText: String): String {
        val current = currentAccuracyText.ifBlank { "—" }
        val start = startAccuracyText.ifBlank { current }
        return if (isBangla) {
            if (start == current) "GPS উন্নত হচ্ছে… $current"
            else "GPS উন্নত হচ্ছে… $start → $current"
        } else {
            if (start == current) "Refining GPS… $current"
            else "Refining GPS… $start → $current"
        }
    }

    /** v3.3.8 locked refinement pill: `✓ Precision locked · ±4.8 m`. */
    fun refinementLocked(accuracyText: String): String =
        if (isBangla) "✓ নির্ভুলতা নিশ্চিত · $accuracyText"
        else "✓ Precision locked · $accuracyText"

    // ---- v3.3.10 foreground hot-lock + direct capture (computed — the
    // data-class constructor is already at the JVM 255-arg ceiling; see
    // backupPhotoNote) ----

    /**
     * Home GPS pill while the hot-lock engine warms:
     * `Warming GPS… ±14.2 m (4 sats)`. Accuracy/satellite parts are omitted
     * honestly while unknown; data digits stay Latin.
     */
    fun gpsWarming(accuracyText: String?, satellitesText: String?): String {
        val base = if (isBangla) "GPS লক হচ্ছে…" else "Warming GPS…"
        val accuracy = accuracyText?.takeIf { it.isNotBlank() }
        val satellites = satellitesText?.takeIf { it.isNotBlank() }
        return when {
            accuracy != null && satellites != null -> "$base $accuracy ($satellites sats)"
            accuracy != null -> "$base $accuracy"
            else -> base
        }
    }

    /**
     * Home GPS pill once the buffer converges (fresh <= 6 s, <= 8.5 m):
     * `✓ Pinpoint Ready · ±4.6 m (11 sats)`.
     */
    fun gpsPinpointReady(accuracyText: String, satellitesText: String?): String {
        val base = if (isBangla) "✓ পিনপয়েন্ট প্রস্তুত" else "✓ Pinpoint Ready"
        val accuracy = accuracyText.takeIf { it.isNotBlank() }
        val satellites = satellitesText?.takeIf { it.isNotBlank() }
        return when {
            accuracy != null && satellites != null -> "$base · $accuracy ($satellites sats)"
            accuracy != null -> "$base · $accuracy"
            else -> base
        }
    }

    /** Path B bounded-tighten card title: `Locking pinpoint location…`. */
    val pinpointLockingTitle: String
        get() = if (isBangla) "পিনপয়েন্ট লক হচ্ছে…" else "Locking pinpoint location…"

    /** Path B live accuracy transition: `±13 m → ±6.2 m`. */
    fun pinpointLockingProgress(startAccuracyText: String, currentAccuracyText: String): String =
        "$startAccuracyText → $currentAccuracyText"
}

private val Bangla = AppStrings(
    isBangla = true,
    appName = "Plusweb Location",
    appTagline = "ভিজিটের সময় এক ট্যাপে GPS লোকেশন সংরক্ষণ করুন",
    tabHome = "হোম",
    tabMap = "ম্যাপ",
    tabSaved = "সংরক্ষিত",
    tabExport = "এক্সপোর্ট",
    settingsTitle = "সেটিংস",
    captureLocation = "লোকেশন ক্যাপচার করুন",
    capturingLocation = "GPS লোকেশন খোঁজা হচ্ছে…",
    locatingHint = "আকাশ দেখা যায় এমন জায়গায় থাকুন। ভালো সিগন্যাল পেলে স্বয়ংক্রিয়ভাবে সংরক্ষণ হবে।",
    gpsReady = "GPS প্রস্তুত — ট্যাপ করলেই ক্যাপচার হবে",
    gpsSearching = "GPS খোঁজা হচ্ছে…",
    gpsOffShort = "লোকেশন বন্ধ আছে",
    noPermissionShort = "লোকেশন অনুমতি নেই",
    totalSaved = "মোট সংরক্ষিত",
    todaysCaptures = "আজকের ক্যাপচার",
    pendingNames = "তথ্য বাকি",
    recentCustomers = "সাম্প্রতিক কাস্টমার",
    pendingDraftsTitle = "PPPoE / কাস্টমার আইডি দেওয়া বাকি আছে",
    noCustomersYet = "এখনো কোনো কাস্টমার নেই",
    noCustomersYetHint = "প্রথম কাস্টমারের জায়গায় গিয়ে “লোকেশন ক্যাপচার করুন” বোতামে ট্যাপ করুন।",
    addCustomerName = "PPPoE / কাস্টমার আইডি দিন",
    unnamedLocation = "তথ্য বাকি লোকেশন",
    customerNameLabel = "কাস্টমারের নাম (ঐচ্ছিক)",
    customerNameHint = "যেমন: রহিম ট্রেডার্স (ঐচ্ছিক)",
    notesOptional = "নোট (ঐচ্ছিক)",
    notesHint = "যেকোনো তথ্য লিখুন…",
    categoryOptional = "বিভাগ (ঐচ্ছিক)",
    categoryHint = "যেমন: দোকান, অফিস, গুদাম",
    addressOptional = "ঠিকানা (ঐচ্ছিক)",
    addressHint = "ঠিকানা লিখুন (ঐচ্ছিক)",
    coordsLabel = "স্থানাঙ্ক",
    accuracyLabel = "GPS নির্ভুলতা",
    savedOnLabel = "সংরক্ষণের সময়",
    sourceLabel = "উৎস",
    addressLabel = "ঠিকানা",
    categoryLabel = "বিভাগ",
    notesLabel = "নোট",
    phoneLabel = "ফোন নম্বর",
    phoneOptional = "ফোন নম্বর (ঐচ্ছিক)",
    phoneHint = "যেমন: 01712-345678",
    phoneInvalidError = "সঠিক ফোন নম্বর দিন",
    photoAddTitle = "গেট / পোল ছবি যোগ করুন",
    photoTake = "ছবি তুলুন",
    photoGallery = "গ্যালারি থেকে বেছে নিন",
    photoRemove = "ছবি সরান",
    photoMissing = "ছবিটি পাওয়া যাচ্ছে না",
    photoDescription = "গেট বা পোলের ছবি",
    customerCodeLabel = "PPPoE / কাস্টমার আইডি",
    customerCodeHint = "যেমন: rafat_net বা ISP-1042",
    customerCodeRequiredError = "PPPoE / কাস্টমার আইডি আবশ্যক",
    floorFlatOptional = "ফ্লোর / ফ্ল্যাট / ল্যান্ডমার্ক (ঐচ্ছিক)",
    floorFlatHint = "যেমন: ২য় তলা, বাঁ পাশের জানালা",
    boxInfoOptional = "TJ বক্স / স্প্লিটার / পোল (ঐচ্ছিক)",
    boxInfoHint = "যেমন: TJ-14, পোর্ট ৩",
    callAction = "কল করুন",
    longPressCopyHint = "পরামর্শ: যেকোনো তথ্য লং-প্রেস করলে কপি হবে।",
    activityTitle = "শেষ ৭ দিনের ক্যাপচার কার্যকলাপ",
    activityNoCaptures = "শেষ ৭ দিনে কোনো ক্যাপচার নেই",
    mapLayersTitle = "ম্যাপ স্তর",
    layerStreet = "রাস্তা (স্ট্যান্ডার্ড)",
    layerStreetDesc = "স্পষ্ট রাস্তা ও লেবেলসহ উজ্জ্বল স্ট্যান্ডার্ড ম্যাপ",
    layerRasterStreet = "ওপেনস্ট্রিটম্যাপ রাস্তা",
    layerRasterStreetDesc = "ওপেনস্ট্রিটম্যাপ স্ট্যান্ডার্ড রাস্তার রাস্টার ম্যাপ",
    layerSatellite = "স্যাটেলাইট হাইব্রিড",
    layerSatelliteDesc = "স্যাটেলাইট ছবির উপরে রাস্তা ও জায়গার নাম",
    layerDark = "ডার্ক স্ট্রিট",
    layerDarkDesc = "রাতের জন্য স্পষ্ট রাস্তা, লেবেল ও ভবনের বিস্তার",
    save = "সংরক্ষণ করুন",
    cancel = "বাতিল",
    retry = "আবার চেষ্টা করুন",
    edit = "সম্পাদনা",
    delete = "মুছে ফেলুন",
    deleteTitle = "মুছে ফেলবেন?",
    deleteMessage = "এই রেকর্ডটি স্থায়ীভাবে মুছে যাবে। এই কাজটি পূর্বাবস্থায় ফেরানো যাবে না।",
    detailsTitle = "কাস্টমারের বিবরণ",
    navigate = "নেভিগেট করুন",
    showOnMap = "ম্যাপে দেখান",
    openInMaps = "ম্যাপ অ্যাপে খুলুন",
    openInMapsShort = "ম্যাপে খুলুন",
    copyCoordinates = "স্থানাঙ্ক কপি করুন",
    copyCoordsShort = "কপি করুন",
    searchHint = "নাম, ফোন, নোট বা স্থানাঙ্ক খুঁজুন…",
    // v3.3.7 audit M-7: PPPoE / Customer ID is the primary field — the
    // hints must lead with it in both languages.
    homeSearchHint = "PPPoE আইডি, নাম, ফোন বা নোট খুঁজুন…",
    mapSearchHint = "PPPoE আইডি, নাম বা ঠিকানা খুঁজুন…",
    clearSearch = "খোঁজ মুছুন",
    searchEmptyHint = "অন্য নামে চেষ্টা করুন, অথবা সংরক্ষিত তালিকা দেখুন।",
    mapSearchNoResults = "এই নাম, ফোন বা ঠিকানায় কোনো সংরক্ষিত কাস্টমার পাওয়া যাচ্ছে না।",
    exportPreviewTitle = "এক্সপোর্টের পূর্বরূপ",
    exportGenerating = "ফাইল তৈরি হচ্ছে…",
    noResults = "কোনো রেকর্ড পাওয়া যায়নি",
    sortNewest = "সর্বশেষ আগে",
    sortOldest = "আগের আগে",
    sortNearest = "নিকটতম আগে",
    nearestUnavailable = "নিকটতম লোকেশনের জন্য বর্তমান GPS ফিক্স প্রয়োজন।",
    filterAll = "সব",
    filterToday = "আজ",
    filterWeek = "৭ দিন",
    permissionTitle = "লোকেশন অনুমতি প্রয়োজন",
    permissionMessage = "সঠিক GPS অবস্থান পেতে উচ্চ-নির্ভুল লোকেশন অনুমতি দিন। অনুমতি ছাড়া ক্যাপচার করা যাবে না।",
    permissionCoarseTitle = "আনুমানিক লোকেশন পাওয়া গেছে",
    permissionCoarseMessage = "আপনি আনুমানিক লোকেশনের অনুমতি দিয়েছেন। নির্ভুলতা কম হতে পারে। তবুও চালিয়ে যাবেন?",
    openSettings = "সেটিংস খুলুন",
    gpsOffTitle = "লোকেশন বন্ধ আছে",
    gpsOffMessage = "GPS ক্যাপচারের জন্য ফোনের লোকেশন চালু করুন, তারপর আবার চেষ্টা করুন।",
    openLocationSettings = "লোকেশন সেটিংস খুলুন",
    noFixTitle = "GPS পাওয়া যায়নি",
    noFixMessage = "নির্দিষ্ট সময়ে ভালো সিগন্যাল পাওয়া যায়নি। খোলা জায়গায় গিয়ে আবার চেষ্টা করুন।",
    lowAccuracyTitle = "নির্ভুলতা কম",
    lowAccuracyMessage = "পাওয়া লোকেশনের নির্ভুলতা কম। তবুও এটি সংরক্ষণ করবেন?",
    saveAnyway = "তবুও সংরক্ষণ করুন",
    satellitesLabel = "স্যাটেলাইট: {used} / {visible}",
    accuracyExcellent = "উচ্চ নির্ভুলতা",
    accuracyGood = "মাঝারি নির্ভুলতা — উন্নত হচ্ছে / ম্যাপ দেখুন",
    accuracyWeak = "ইনডোর ড্রিফট — স্যাটেলাইট ম্যাপে পিন ঠিক করুন",
    refiningPrecision = "নির্ভুলতা উন্নত করা হচ্ছে ({n}/{m})…",
    useCurrentFixNow = "এই ফিক্সটি এখনই ব্যবহার করুন",
    captureStepAcquiring = "স্যাটেলাইট অন্বেষণ হচ্ছে",
    captureStepStabilizing = "নির্ভুলতা স্থিতিশীল হচ্ছে",
    captureStepLocked = "সঠিক অবস্থান নিশ্চিত",
    captureIndoorHint = "ভবনের ভেতরে নির্ভুলতা পাওয়া যাচ্ছে না। ম্যাপে পিন সমন্বয় করুন।",
    captureSignalQuality = "সিগন্যাল মান",
    verifyInGoogleMaps = "Google Maps-এ যাচাই করুন",
    adjustPinHighlighted = "স্যাটেলাইট ম্যাপে পিন পর্যালোচনা / সমন্বয়",
    networkFallbackWarning = "স্যাটেলাইট GPS পাওয়া যায়নি। নেটওয়ার্ক-ভিত্তিক আনুমানিক লোকেশন (নির্ভুলতা কম) ব্যবহার করা হবে।",
    saveApproximateAnyway = "আনুমানিক লোকেশন সংরক্ষণ করুন",
    adjustPinButton = "ম্যাপে পিন পর্যালোচনা / সমন্বয়",
    // v3.3.5: shown ONLY when Wi-Fi is genuinely switched OFF, so the copy
    // asks the user to turn Wi-Fi on (never reports scan throttling).
    wifiScanLimitedTitle = "Wi-Fi বন্ধ আছে",
    wifiScanLimitedBody = "দ্রুত ইনডোর লোকেশনের জন্য ফোনের Wi-Fi চালু করুন।",
    openWifiScanSettings = "Wi-Fi / লোকেশন সেটিংস খুলুন",
    roofSnapTitle = "ইনডোর ড্রিফট শনাক্ত",
    roofSnapBody = "GPS ফিক্স দুর্বল। ছাদ বা গেটের সঠিক জায়গা স্যাটেলাইট ছবিতে চিহ্নিত করে প্রায় ১–২ মিটার নির্ভুলতা পান।",
    roofSnapAction = "স্যাটেলাইট রুফ ভিউয়ে সঠিক পিন করুন",
    pinAdjustTitle = "পিনের অবস্থান সমন্বয় করুন",
    pinAdjustHint = "ক্রসহেয়ারটি সঠিক বাড়ি/গেটের ওপর রাখুন, তারপর নিশ্চিত করুন।",
    pinAdjustConfirm = "এই অবস্থান ব্যবহার করুন",
    pinAdjustOffline = "ম্যাপ টাইলস পাওয়া যাচ্ছে না — GPS স্থানাঙ্ক অপরিবর্তিত থাকবে।",
    fastGpsPrewarmTitle = "দ্রুত GPS প্রি-ওয়ার্ম",
    fastGpsPrewarmDesc = "Optional — ম্যাপ ট্যাবে স্যাটেলাইট লক গরম রাখে দ্রুত ক্যাপচারের জন্য; বেশি ব্যাটারি খরচ করে।",
    duplicateTitle = "একই রেকর্ড ইতোমধ্যে আছে",
    duplicateMessage = "একই নামে একই স্থানাঙ্কের রেকর্ড ইতোমধ্যে সংরক্ষিত আছে। আবার সংরক্ষণ করবেন?",
    exportTitle = "দিন শেষের এক্সপোর্ট",
    exportSubtitle = "সব কাস্টমারের রেকর্ড এক ট্যাপে PDF, CSV বা Google Earth KML হিসেবে নিন।",
    rangeAll = "সব রেকর্ড",
    rangeToday = "আজ",
    rangeWeek = "শেষ ৭ দিন",
    rangeCustom = "নিজের তারিখ",
    fromLabel = "থেকে",
    toLabel = "পর্যন্ত",
    recordsSelected = "{n}টি রেকর্ড নির্বাচিত",
    pdfTitle = "PDF রিপোর্ট",
    pdfDesc = "ছাপার জন্য সুন্দর টেবিল — SL, নাম, স্থানাঙ্ক, নির্ভুলতা, নোট, তারিখ ও সময়।",
    csvTitle = "CSV ফাইল",
    csvDesc = "Excel-এ খোলার জন্য — সব কলামসহ UTF-8 CSV।",
    kmlTitle = "KML (Google Earth)",
    kmlDesc = "Google Earth Pro ও ফাইবার প্ল্যানিংয়ের জন্য স্থানাঙ্ক ও ISP তথ্য।",
    saveFile = "সংরক্ষণ করুন",
    shareFile = "শেয়ার করুন",
    exportEmpty = "এই সময়ে কোনো রেকর্ড নেই",
    settingsLanguage = "ভাষা",
    languageBn = "বাংলা",
    languageEn = "English",
    settingsTheme = "থিম",
    themeSystem = "সিস্টেম",
    themeLight = "হালকা",
    themeDark = "গাঢ়",
    themeSystemHint = "সিস্টেম হলে ফোনের হালকা/গাঢ় সেটিং অনুসরণ করবে।",
    settingsAppearance = "চেহারা ও ভাষা",
    backupTitle = "ব্যাকআপ",
    backupDesc = "সব রেকর্ড একটি ফাইলে সংরক্ষণ করুন। আগের (v2) অ্যাপের ব্যাকআপও এখান থেকে ইম্পোর্ট করা যাবে।",
    exportBackup = "ব্যাকআপ এক্সপোর্ট করুন",
    importBackup = "ব্যাকআপ ইম্পোর্ট করুন",
    backupPasswordLabel = "ব্যাকআপ পাসওয়ার্ড",
    backupPasswordHint = "ঐচ্ছিক — পাসওয়ার্ড দিলে ব্যাকআপ এনক্রিপ্ট হবে (কমপক্ষে ৮ অক্ষর)",
    usePassword = "পাসওয়ার্ড ব্যবহার করুন",
    importPreviewTitle = "ব্যাকআপের বিবরণ",
    importWillImport = "{n}টি রেকর্ড ইম্পোর্ট হবে",
    importDuplicates = "{n}টি ডুপ্লিকেট বাদ দেওয়া হবে",
    importInvalidSkipped = "{n}টি অবৈধ রেকর্ড বাদ দেওয়া হয়েছে",
    importEncryptedNote = "এটি পাসওয়ার্ড-সুরক্ষিত ব্যাকআপ। চালিয়ে যেতে পাসওয়ার্ড লিখুন।",
    importConfirm = "ইম্পোর্ট করুন",
    backupPasswordRequired = "পাসওয়ার্ড লিখুন",
    mapLoading = "ম্যাপ লোড হচ্ছে…",
    mapUnavailableTitle = "ম্যাপ টাইলস পাওয়া যাচ্ছে না",
    mapUnavailableBody = "এই মুহূর্তে ম্যাপ টাইলস পাওয়া যাচ্ছে না (ইন্টারনেট প্রয়োজন)। আপনার সব সংরক্ষিত লোকেশন ও মার্কার নিরাপদে এই ফোনেই আছে — GPS ক্যাপচার আগের মতোই কাজ করবে। সংযোগ ফিরলে “আবার চেষ্টা করুন” ট্যাপ করুন।",
    mapEmptyHint = "এখনো কোনো সংরক্ষিত লোকেশন নেই — হোম থেকে প্রথম লোকেশন ক্যাপচার করুন।",
    locateMe = "আমার অবস্থান",
    getAddress = "ঠিকানা খুঁজুন (OpenStreetMap)",
    addressLookupFailed = "ঠিকানা পাওয়া যায়নি — ইন্টারনেট সংযোগ দেখে আবার চেষ্টা করুন। স্থানাঙ্ক আগের মতোই সংরক্ষিত আছে।",
    aboutTitle = "সম্পর্কে",
    licensesTitle = "ওপেন সোর্স লাইসেন্স",
    developerLabel = "ডেভেলপার",
    founderLabel = "প্রতিষ্ঠাতা",
    createdBy = "তৈরি করেছেন রাফাত",
    companyLabel = "কোম্পানি",
    aboutBody = "Plusweb Location সম্পর্কে\n\nPlusweb Location একটি হালকা, অফলাইন-প্রথম Android অ্যাপ্লিকেশন, যা কাস্টমার লোকেশন সংগ্রহ এবং ফিল্ড কার্যক্রম সহজ করার জন্য তৈরি।\n\nএই অ্যাপ্লিকেশনের মাধ্যমে ব্যবহারকারীরা এক ট্যাপে সঠিক GPS স্থানাঙ্ক ক্যাপচার করতে পারেন, কাস্টমারের তথ্য সংরক্ষণ করতে পারেন, লোকেশন রেকর্ড সাজাতে পারেন, OpenStreetMap-চালিত ম্যাপে সংরক্ষিত অবস্থান দেখতে পারেন এবং কাঠামোবদ্ধ PDF ও CSV রিপোর্ট তৈরি করতে পারেন।\n\nএই প্রকল্পটি রাফাত শুরু করেছেন — ফিল্ড উৎপাদনশীলতা বাড়ানো এবং দৈনন্দিন কাস্টমার লোকেশন ব্যবস্থাপনা সহজ করার জন্য একটি ব্যবহারিক অবদান হিসেবে।\n\nসহজতা, নির্ভরযোগ্যতা, গোপনীয়তা এবং দক্ষ মোবাইল কার্যকারিতার উপর গুরুত্ব দিয়ে তৈরি।",
    aboutVersion = "সংস্করণ",
    aboutPackage = "প্যাকেজ",
    privacyNote = "সব তথ্য এই ফোনেই থাকে — কোনো অ্যাকাউন্ট, সার্ভার বা আপলোড নেই। GPS ক্যাপচার ও এক্সপোর্ট ইন্টারনেট ছাড়াই কাজ করে; শুধু ম্যাপ টাইলস দেখতে অনলাইন লাগে।",
    updateTitle = "অ্যাপ আপডেট",
    checkForUpdates = "আপডেট পরীক্ষা করুন",
    checkingForUpdates = "আপডেট পরীক্ষা করা হচ্ছে…",
    upToDateVersion = "আপনার অ্যাপ হালনাগাদ আছে (সংস্করণ v{v})।",
    updateStatusPrompt = "নতুন সংস্করণ এসেছে কিনা দেখতে আপডেট পরীক্ষা করুন।",
    lastCheckedLabel = "সর্বশেষ পরীক্ষা: {t}",
    updateAvailableTitle = "নতুন সংস্করণ এসেছে",
    updateAvailableBody = "সংস্করণ {v} পাওয়া যাচ্ছে। আপনার সব রেকর্ড আগের মতোই থাকবে।",
    updateLater = "পরে",
    updateNow = "এখনই আপডেট করুন",
    updateRequiredTitle = "আপডেট প্রয়োজন",
    updateRequiredBody = "এই সংস্করণটি আর সমর্থিত নয়। চালিয়ে যেতে অনুগ্রহ করে আপডেট ইনস্টল করুন — আপনার সব সংরক্ষিত রেকর্ড অপরিবর্তিত থাকবে।",
    releaseNotesLabel = "এই আপডেটে যা আছে",
    downloadUpdate = "আপডেট ডাউনলোড করুন",
    installUpdate = "আপডেট ইনস্টল করুন",
    downloadingUpdate = "আপডেট ডাউনলোড হচ্ছে…",
    verifyingUpdate = "নিরাপত্তা যাচাই করা হচ্ছে…",
    updateReadyToInstall = "ডাউনলোড সম্পূর্ণ ও যাচাই করা হয়েছে। ইনস্টল করতে ট্যাপ করুন।",
    updateInstallPermissionBody = "ইনস্টল করার আগে ফোনের সেটিংসে এই অ্যাপ থেকে ইনস্টলের অনুমতি দিন।",
    openInstallSettings = "ইনস্টল অনুমতির সেটিংস খুলুন",
    updateOfflineBody = "আপডেট ডাউনলোড করতে ইন্টারনেট প্রয়োজন। সংযোগ ফিরলে আবার চেষ্টা করুন — আপনার রেকর্ড নিরাপদে এই ফোনেই আছে।",
    updateErrorNetwork = "আপডেট পরীক্ষার জন্য ইন্টারনেট প্রয়োজন। সংযোগ দেখে আবার চেষ্টা করুন।",
    updateErrorHttp = "আপডেট সার্ভারে পৌঁছানো যাচ্ছে না। কিছুক্ষণ পরে আবার চেষ্টা করুন।",
    updateErrorTls = "আপডেট সার্ভারের নিরাপত্তা যাচাই ব্যর্থ হয়েছে। সংযোগ দেখে আবার চেষ্টা করুন।",
    updateErrorManifestNotAvailable = "আপডেটের তথ্য এখনো প্রকাশিত হয়নি। পরে আবার চেষ্টা করুন।",
    updateErrorInvalidManifest = "আপডেটের তথ্য যাচাই করা যায়নি। আবার চেষ্টা করুন।",
    updateErrorDownload = "ডাউনলোড সম্পূর্ণ হয়নি। আবার চেষ্টা করুন।",
    updateErrorChecksum = "ডাউনলোড করা ফাইলটি যাচাই ব্যর্থ হয়েছে। আবার ডাউনলোড করুন।",
    updateErrorPackage = "ডাউনলোড করা ফাইলটি এই অ্যাপের আপডেট নয়।",
    updateErrorSignature = "আপডেটের সাইন যাচাই করা যায়নি। অফিসিয়াল আপডেট ব্যবহার করুন।",
    updateErrorVersionTooLow = "ডাউনলোড করা ফাইলটি প্রয়োজনীয় সংস্করণ নয়।",
    updateErrorInvalidApk = "ডাউনলোড করা ফাইলটি ব্যবহার করা যায়নি। আবার চেষ্টা করুন।",
    updateErrorSignatureMigration = "এই আপডেটটি ইনস্টল করা যাচ্ছে না, কারণ এর সাইনিং সার্টিফিকেট আপনার বর্তমান অ্যাপের সঙ্গে মিলছে না। আপনি যদি টেস্ট/ডিবাগ বিল্ড থেকে প্রোডাকশন রিলিজে যাচ্ছেন, তাহলে একবার ম্যানুয়ালি মাইগ্রেট করতে হবে: (১) পুরোনো অ্যাপে সেটিংস থেকে ব্যাকআপ এক্সপোর্ট করুন, (২) টেস্ট অ্যাপটি আনইনস্টল করুন, (৩) প্রোডাকশন APK একবার ইনস্টল করুন, (৪) সেটিংস থেকে ব্যাকআপ ইম্পোর্ট করুন। এর পর থেকে সব আপডেট আগের মতো স্বয়ংক্রিয়ভাবে ইনস্টল হবে।",
    errorGeneric = "কিছু একটা ভুল হয়েছে। আবার চেষ্টা করুন।",
        intentFailed = "এই কাজটি করা যায়নি। অনুগ্রহ করে আবার চেষ্টা করুন।",
    pdfHeaders = listOf("SL", "কাস্টমার / PPPoE ID", "কাস্টমারের নাম", "ফোন নম্বর", "ফ্লোর / ফ্ল্যাট", "TJ বক্স / স্প্লিটার", "অক্ষাংশ", "দ্রাঘিমাংশ", "GPS নির্ভুলতা", "ঠিকানা", "নোট", "তারিখ", "সময়"),
    pdfReportTitle = "Plusweb Location — কাস্টমার লোকেশন রিপোর্ট",
    rangeAllLabel = "সব রেকর্ড",
    rangeTodayLabel = "আজকের রেকর্ড",
    rangeWeekLabel = "শেষ ৭ দিনের রেকর্ড",
    notificationChannelName = "অ্যাপ আপডেট",
    notificationChannelDesc = "নতুন অ্যাপ সংস্করণ উপলব্ধ হলে বিজ্ঞপ্তি পান",
    enableUpdateNotifications = "আপডেট বিজ্ঞপ্তি চালু করুন",
    updateNotificationsEnabled = "আপডেট বিজ্ঞপ্তি চালু আছে",
    updateNotificationsDenied = "আপডেট বিজ্ঞপ্তি ব্লক করা হয়েছে — সিস্টেম সেটিংস থেকে চালু করুন",
)

private val English = AppStrings(
    isBangla = false,
    appName = "Plusweb Location",
    appTagline = "Capture customer GPS locations with one tap",
    tabHome = "Home",
    tabMap = "Map",
    tabSaved = "Saved",
    tabExport = "Export",
    settingsTitle = "Settings",
    captureLocation = "CAPTURE LOCATION",
    capturingLocation = "Finding GPS location…",
    locatingHint = "Stay where the sky is visible. A good fix is saved automatically.",
    gpsReady = "GPS ready — tap to capture",
    gpsSearching = "Searching for GPS…",
    gpsOffShort = "Location is off",
    noPermissionShort = "No location permission",
    totalSaved = "Total saved",
    todaysCaptures = "Today",
    pendingNames = "Details pending",
    recentCustomers = "Recent customers",
    pendingDraftsTitle = "Waiting for PPPoE / Customer ID",
    noCustomersYet = "No customers yet",
    noCustomersYetHint = "Visit your first customer, then tap “Capture Location”.",
    addCustomerName = "Add PPPoE / Customer ID",
    unnamedLocation = "Pending location",
    customerNameLabel = "Customer Name (optional)",
    customerNameHint = "e.g. Rahim Traders (optional)",
    notesOptional = "Notes (optional)",
    notesHint = "Anything worth remembering…",
    categoryOptional = "Category (optional)",
    categoryHint = "e.g. Shop, Office, Warehouse",
    addressOptional = "Address (optional)",
    addressHint = "Type the address (optional)",
    coordsLabel = "Coordinates",
    accuracyLabel = "GPS accuracy",
    savedOnLabel = "Saved on",
    sourceLabel = "Source",
    addressLabel = "Address",
    categoryLabel = "Category",
    notesLabel = "Notes",
    phoneLabel = "Phone number",
    phoneOptional = "Phone number (optional)",
    phoneHint = "e.g. 01712-345678",
    phoneInvalidError = "Please enter a valid phone number",
    photoAddTitle = "Add Gate / Pole Photo",
    photoTake = "Take photo",
    photoGallery = "Choose from gallery",
    photoRemove = "Remove photo",
    photoMissing = "Photo file is missing",
    photoDescription = "Gate or pole photo",
    customerCodeLabel = "PPPoE / Customer ID",
    customerCodeHint = "e.g. rafat_net or ISP-1042",
    customerCodeRequiredError = "PPPoE / Customer ID is required",
    floorFlatOptional = "Floor / Flat / Landmark (optional)",
    floorFlatHint = "e.g. 2nd Floor, Left Window",
    boxInfoOptional = "TJ Box / Splitter / Pole (optional)",
    boxInfoHint = "e.g. TJ-14, Port 3",
    callAction = "Call",
    longPressCopyHint = "Tip: long-press any item to copy it.",
    activityTitle = "Capture activity — last 7 days",
    activityNoCaptures = "No captures in the last 7 days",
    mapLayersTitle = "Map layers",
    layerStreet = "Street",
    layerStreetDesc = "Bright Esri street map with OpenStreetMap fallback",
    layerRasterStreet = "OpenStreetMap Street",
    layerRasterStreetDesc = "OpenStreetMap Standard raster map with roads and labels",
    layerSatellite = "Satellite Hybrid",
    layerSatelliteDesc = "Satellite imagery with roads and place labels",
    layerDark = "Dark Street",
    layerDarkDesc = "High-contrast Esri dark-gray roads and labels for night use",
    save = "Save",
    cancel = "Cancel",
    retry = "Retry",
    edit = "Edit",
    delete = "Delete",
    deleteTitle = "Delete this record?",
    deleteMessage = "This record will be permanently deleted. This cannot be undone.",
    detailsTitle = "Customer details",
    navigate = "Navigate",
    showOnMap = "Show on map",
    openInMaps = "Open in Maps app",
    openInMapsShort = "Open in Maps",
    copyCoordinates = "Copy coordinates",
    copyCoordsShort = "Copy coords",
    searchHint = "Search name, phone, notes or coordinates…",
    // v3.3.7 audit M-7: PPPoE / Customer ID is the primary field — the
    // hints must lead with it in both languages.
    homeSearchHint = "Search PPPoE ID, name, phone or notes…",
    mapSearchHint = "Search PPPoE ID, name or address…",
    clearSearch = "Clear search",
    searchEmptyHint = "Try a different name, or check the Saved list.",
    mapSearchNoResults = "No saved customer matches that name, phone or address.",
    exportPreviewTitle = "Export preview",
    exportGenerating = "Preparing your file…",
    noResults = "No records found",
    sortNewest = "Newest first",
    sortOldest = "Oldest first",
    sortNearest = "Nearest first",
    nearestUnavailable = "A current GPS fix is required for nearest-first sorting.",
    filterAll = "All",
    filterToday = "Today",
    filterWeek = "7 days",
    permissionTitle = "Location permission needed",
    permissionMessage = "Allow precise (high-accuracy) location so the app can capture the exact GPS position. Capture cannot start without it.",
    permissionCoarseTitle = "Approximate location only",
    permissionCoarseMessage = "You allowed approximate location, so accuracy may be low. Continue anyway?",
    openSettings = "Open Settings",
    gpsOffTitle = "Location is turned off",
    gpsOffMessage = "Turn on device location to capture GPS, then try again.",
    openLocationSettings = "Open Location Settings",
    noFixTitle = "No GPS fix found",
    noFixMessage = "No good signal arrived in time. Move into the open and try again.",
    lowAccuracyTitle = "Low accuracy",
    lowAccuracyMessage = "The fix we got is not very accurate. Save it anyway?",
    saveAnyway = "Save anyway",
    satellitesLabel = "Satellites: {used} / {visible}",
    accuracyExcellent = "High precision",
    accuracyGood = "Fair accuracy — refining / check map",
    accuracyWeak = "Indoor drift — pinpoint on Satellite Map",
    refiningPrecision = "Refining precision ({n}/{m})…",
    useCurrentFixNow = "Use current fix now",
    captureStepAcquiring = "Acquiring satellites",
    captureStepStabilizing = "Stabilizing precision",
    captureStepLocked = "Locked",
    captureIndoorHint = "The building is blocking satellite precision. Adjust the pin on the map.",
    captureSignalQuality = "Signal quality",
    verifyInGoogleMaps = "Verify in Google Maps",
    adjustPinHighlighted = "Review / Adjust Pin on Satellite Map",
    networkFallbackWarning = "No satellite GPS lock. An approximate network-based location (low accuracy) will be used.",
    saveApproximateAnyway = "Save approximate location anyway",
    adjustPinButton = "Review / Adjust Pin on Map",
    wifiScanLimitedTitle = "Wi-Fi is off",
    wifiScanLimitedBody = "Turn on Wi-Fi for faster indoor positioning.",
    openWifiScanSettings = "Open Wi-Fi / Location settings",
    roofSnapTitle = "Indoor drift detected",
    roofSnapBody = "The GPS fix is weak. Pinpoint the exact roof or gate on satellite imagery for roughly 1–2 m accuracy.",
    roofSnapAction = "Pinpoint on Satellite Roof View",
    pinAdjustTitle = "Adjust pin position",
    pinAdjustHint = "Place the crosshair on the exact building/gate, then confirm.",
    pinAdjustConfirm = "Use this position",
    pinAdjustOffline = "Map tiles unavailable — your GPS coordinate stays unchanged.",
    fastGpsPrewarmTitle = "Fast GPS Pre-warm",
    fastGpsPrewarmDesc = "Optional — keeps GPS warm on Map for faster lock; uses more battery.",
    duplicateTitle = "Record already exists",
    duplicateMessage = "A record with the same name at the same coordinates already exists. Save another copy?",
    exportTitle = "End-of-day export",
    exportSubtitle = "Take all customer records in one tap as PDF, CSV, or Google Earth KML.",
    rangeAll = "All records",
    rangeToday = "Today",
    rangeWeek = "Last 7 days",
    rangeCustom = "Custom dates",
    fromLabel = "From",
    toLabel = "To",
    recordsSelected = "{n} records selected",
    pdfTitle = "PDF report",
    pdfDesc = "A neat printable table — serial, name, coordinates, accuracy, notes, date and time.",
    csvTitle = "CSV file",
    csvDesc = "For Excel — full UTF-8 CSV with every column.",
    kmlTitle = "KML (Google Earth)",
    kmlDesc = "Coordinates and ISP details for Google Earth Pro and fiber planning.",
    saveFile = "Save file",
    shareFile = "Share",
    exportEmpty = "No records in this range",
    settingsLanguage = "Language",
    languageBn = "বাংলা",
    languageEn = "English",
    settingsTheme = "Theme",
    themeSystem = "System",
    themeLight = "Light",
    themeDark = "Dark",
    themeSystemHint = "System follows your phone's light or dark setting.",
    settingsAppearance = "Appearance & language",
    backupTitle = "Backup",
    backupDesc = "Save every record into a single file. Backups from the previous (v2) app can also be imported here.",
    exportBackup = "Export backup",
    importBackup = "Import backup",
    backupPasswordLabel = "Backup password",
    backupPasswordHint = "Optional — set one to encrypt the backup (min 8 characters)",
    usePassword = "Use a password",
    importPreviewTitle = "Backup contents",
    importWillImport = "{n} record(s) will be imported",
    importDuplicates = "{n} duplicate(s) will be skipped",
    importInvalidSkipped = "{n} invalid record(s) were skipped",
    importEncryptedNote = "This is a password-protected backup. Enter its password to continue.",
    importConfirm = "Import",
    backupPasswordRequired = "Enter the password",
    mapLoading = "Loading map…",
    mapUnavailableTitle = "Map tiles unavailable",
    mapUnavailableBody = "Map tiles can't be reached right now (an internet connection is needed). All your saved locations and markers are safe on this phone — GPS capture keeps working as normal. Tap Retry when you're back online.",
    mapEmptyHint = "No saved locations yet — capture your first one from Home.",
    locateMe = "My location",
    getAddress = "Find address (OpenStreetMap)",
    addressLookupFailed = "No address found — check your internet connection and try again. Your coordinates are saved either way.",
    aboutTitle = "About",
    licensesTitle = "Open Source Licenses",
    developerLabel = "Developer",
    founderLabel = "Founder",
    createdBy = "Created by Rafat",
    companyLabel = "Company",
    aboutBody = "About Plusweb Location\n\nPlusweb Location is a lightweight, offline-first Android application designed to simplify customer location collection and field operations.\n\nThe application enables users to capture accurate GPS coordinates with a single tap, save customer information, organize location records, view saved positions on an OpenStreetMap-powered map, and generate structured PDF and CSV reports.\n\nThe project was initiated by Rafat as a practical contribution to improving field productivity and simplifying everyday customer location management.\n\nDeveloped with a focus on simplicity, reliability, privacy, and efficient mobile performance.",
    aboutVersion = "Version",
    aboutPackage = "Package",
    privacyNote = "Everything stays on this phone — no account, no server, no uploads. GPS capture and exports work fully offline; only map tiles need a connection.",
    updateTitle = "App update",
    checkForUpdates = "Check for updates",
    checkingForUpdates = "Checking for updates…",
    upToDateVersion = "You're on the latest version (v{v}).",
    updateStatusPrompt = "Run a check to see whether a new version is available.",
    lastCheckedLabel = "Last checked: {t}",
    updateAvailableTitle = "New version available",
    updateAvailableBody = "Version {v} is available. All your records stay exactly as they are.",
    updateLater = "Later",
    updateNow = "Update now",
    updateRequiredTitle = "Update required",
    updateRequiredBody = "This version is no longer supported. Please install the update to continue — all your saved records remain unchanged.",
    releaseNotesLabel = "What's in this update",
    downloadUpdate = "Download update",
    installUpdate = "Install update",
    downloadingUpdate = "Downloading update…",
    verifyingUpdate = "Verifying security…",
    updateReadyToInstall = "Download complete and verified. Tap Install to continue.",
    updateInstallPermissionBody = "Before installing, allow installs from this app in your phone's settings.",
    openInstallSettings = "Open install permission settings",
    updateOfflineBody = "An internet connection is needed to download the update. Reconnect and try again — your records are safe on this phone.",
    updateErrorNetwork = "An internet connection is needed to check for updates. Check your connection and try again.",
    updateErrorHttp = "The update server is unavailable right now. Please try again in a little while.",
    updateErrorTls = "The update server's security check failed. Check your connection and try again.",
    updateErrorManifestNotAvailable = "Update information is not available yet. Please try again later.",
    updateErrorInvalidManifest = "Update information could not be verified. Please try again.",
    updateErrorDownload = "The download did not finish. Please try again.",
    updateErrorChecksum = "The downloaded file failed verification. Please download it again.",
    updateErrorPackage = "The downloaded file is not an update for this app.",
    updateErrorSignature = "The update signature could not be verified. Use the official update.",
    updateErrorVersionTooLow = "The downloaded file is not the required version.",
    updateErrorInvalidApk = "The downloaded file could not be used. Please try again.",
    updateErrorSignatureMigration = "This update can't be installed because its signing certificate doesn't match your current app. If you're switching from a test/debug build to the production release, migrate once manually: (1) in the old app, Settings → Export backup, (2) uninstall the test app, (3) install the production APK once, (4) Settings → Import backup. After that, every update installs in place as normal.",
    errorGeneric = "Something went wrong. Please try again.",
        intentFailed = "We couldn't do that. Please try again.",
    pdfHeaders = listOf("SL", "Customer / PPPoE ID", "Customer Name", "Phone Number", "Floor / Flat", "TJ Box / Splitter", "Latitude", "Longitude", "GPS Accuracy", "Address", "Notes", "Date", "Time"),
    pdfReportTitle = "Plusweb Location — Customer Location Report",
    rangeAllLabel = "All records",
    rangeTodayLabel = "Today's records",
    rangeWeekLabel = "Last 7 days",
    notificationChannelName = "App Updates",
    notificationChannelDesc = "Get notified when a new app version is available",
    enableUpdateNotifications = "Enable update notifications",
    updateNotificationsEnabled = "Update notifications enabled",
    updateNotificationsDenied = "Update notifications blocked — enable in system settings",
)

fun stringsFor(language: AppLanguage): AppStrings =
    if (language == AppLanguage.ENGLISH) English else Bangla
