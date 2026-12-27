package com.oneclick.locationfinder.ui.strings

import com.oneclick.locationfinder.core.location.GoogleLinkResolveFailure

/**
 * v3.3.13 localized strings — paste-by-link / share-to-app, zero-server
 * team sync (smart merge + CSV import).
 *
 * **CRITICAL JVM GUARD (owner directive):** `AppStrings` already carries 245
 * constructor parameters and the JVM `copy$default` ceiling is 255 — NO new
 * constructor parameter may ever be added to it. Every v3.3.13 string lives
 * here as an extension property/function keyed by `AppStrings.isBangla`
 * (derived from `AppLanguage`), so the whole Bangla/English surface stays in
 * one reviewable file with identical parity rules (English default, instant
 * Bangla toggle, Latin data digits). The same computed-property precedent is
 * documented on `AppStrings.backupPhotoNote`.
 */

// ---- v3.3.13 paste-by-link / share-to-app ----

/** Home hero secondary action beside Capture Location. */
val AppStrings.pasteLinkAction: String
    get() = if (isBangla) "লিংক / কো-অর্ডিনেট পেস্ট করুন" else "Paste Link / Coords"

val AppStrings.pasteSheetTitle: String
    get() = if (isBangla) "লিংক বা কো-অর্ডিনেট দিয়ে যুক্ত করুন" else "Add by Link / Coordinates"

val AppStrings.pasteFieldHint: String
    get() = if (isBangla) "Google Maps লিংক অথবা 23.4670, 91.1657… পেস্ট করুন"
    else "Paste Google Maps link or 23.4670, 91.1657…"

val AppStrings.pasteButton: String
    get() = if (isBangla) "পেস্ট করুন" else "Paste"

val AppStrings.pasteFoundLocation: String
    get() = if (isBangla) "লোকেশন পাওয়া গেছে" else "Location found"

val AppStrings.pasteResolvingLink: String
    get() = if (isBangla) "Google Maps লিংক রেজোলভ করা হচ্ছে…" else "Resolving Google Maps link…"

val AppStrings.pasteNoCoords: String
    get() = if (isBangla) "এই লেখায় কোনো সঠিক স্থানাঙ্ক পাওয়া যায়নি।"
    else "No valid coordinate found in this text."

val AppStrings.pasteContinue: String
    get() = if (isBangla) "সংরক্ষণে যান" else "Continue to Save"

val AppStrings.pasteRetry: String
    get() = if (isBangla) "আবার চেষ্টা করুন" else "Retry"

/** Honest mapping of every [GoogleLinkResolveFailure] to a retryable message. */
fun AppStrings.pasteResolveError(reason: GoogleLinkResolveFailure): String = when (reason) {
    GoogleLinkResolveFailure.INSECURE_OR_DISALLOWED ->
        if (isBangla) "শুধুমাত্র নিরাপদ https:// Google Maps লিংক সমর্থিত।"
        else "Only secure https:// Google Maps links are supported."
    GoogleLinkResolveFailure.NETWORK ->
        if (isBangla) "লিংকতে পৌঁছানো যায়নি — ইন্টারনেট সংযোগ পরীক্ষা করে আবার চেষ্টা করুন।"
        else "Could not reach the link. Check your internet connection and try again."
    GoogleLinkResolveFailure.LINK_NOT_FOUND ->
        if (isBangla) "এই Google Maps লিংকটি আর নেই (404)।"
        else "This Google Maps link no longer exists (404)."
    GoogleLinkResolveFailure.TOO_MANY_REDIRECTS ->
        if (isBangla) "এই লিংকটি অনেকবার রিডাইরেক্ট হয়েছে — লিংকটি পরীক্ষা করুন।"
        else "This link redirected too many times — please check the link."
    GoogleLinkResolveFailure.NO_COORDINATES ->
        if (isBangla) "এই Google Maps লিংকে কোনো স্থানাঙ্ক পাওয়া যায়নি।"
        else "No coordinates found in this Google Maps link."
    GoogleLinkResolveFailure.HTTP_ERROR ->
        if (isBangla) "লিংকটি খোলা যায়নি — কিছুক্ষণ পরে আবার চেষ্টা করুন।"
        else "The link could not be opened — please try again later."
}

// ---- v3.3.13 gpsSource labels for manually placed sources ----
// (consumed by AppStrings.gpsSourceLabel's added branches)

val AppStrings.pastedLinkSourceLabel: String
    get() = if (isBangla) "Google Maps লিংক" else "Google Maps link"

val AppStrings.pastedCoordsSourceLabel: String
    get() = if (isBangla) "পেস্ট করা স্থানাঙ্ক" else "Pasted coordinates"

val AppStrings.csvImportSourceLabel: String
    get() = if (isBangla) "সিএসভি ইম্পোর্ট" else "CSV import"

// ---- v3.3.13 zero-server team sync (smart merge + CSV import) ----

val AppStrings.teamSyncTitle: String
    get() = if (isBangla) "টিম সিঙ্ক (জিরো সার্ভার)" else "Team Sync (Zero Server)"

val AppStrings.teamSyncDesc: String
    get() = if (isBangla) {
        "দলের স্প্রেডশিট অথবা ব্যাকআপ থেকে কাস্টমার ইম্পোর্ট করুন — একই PPPoE আইডি কখনো ডুপ্লিকেট হয় না, আগের তথ্য কখনো মুছে যায় না।"
    } else {
        "Import customers from a teammate's spreadsheet or backup — the same PPPoE ID is never duplicated and existing details are never overwritten."
    }

val AppStrings.importModeSmartMerge: String
    get() = if (isBangla) "স্মার্ট মার্জ" else "Smart Merge"

val AppStrings.importModeSmartMergeFull: String
    get() = if (isBangla) "স্মার্ট মার্জ (টিম সিঙ্কের জন্য সুপারিশকৃত)"
    else "Smart Merge (Recommended for Team Sync)"

val AppStrings.importModeSmartMergeDesc: String
    get() = if (isBangla) {
        "ম্যাচ করা রেকর্ডে শুধু খালি ফিল্ড পূরণ হয়; মানের দ্বন্দ্ব হলে নতুন রেকর্ডটি গ্রহণ করা হয়। লোকাল ছবি ও চূড়ান্ত স্থানাঙ্ক অক্ষত থাকে।"
    } else {
        "Only blank fields are filled on matching records; conflicting values prefer the newer record. Local photos and finalized coordinates stay untouched."
    }

val AppStrings.importModeAddOnly: String
    get() = if (isBangla) "শুধু যোগ (ডুপ্লিকেট বাদ)" else "Add only (skip duplicates)"

/** `X new · Y merged/updated · Z unchanged` preview/result summary. */
fun AppStrings.mergeSummary(inserted: Int, merged: Int, unchanged: Int): String =
    if (isBangla) {
        "$inserted নতুন · $merged মার্জ/আপডেট · $unchanged অপরিবর্তিত"
    } else {
        "$inserted new · $merged merged/updated · $unchanged unchanged"
    }

val AppStrings.importCsv: String
    get() = if (isBangla) "সিএসভি ইম্পোর্ট করুন (এক্সেল)" else "Import CSV (Excel)"

val AppStrings.importCsvDesc: String
    get() = if (isBangla) {
        "ISP স্প্রেডশিট (.csv) থেকে একসাথে অনেক কাস্টমার ইম্পোর্ট করুন। স্থানাঙ্ক যাচাই হয়; অবৈধ রো সৎভাবে বাদ পড়ে।"
    } else {
        "Bulk-import customers from an ISP spreadsheet (.csv). Coordinates are validated; invalid rows are skipped with an honest count."
    }

val AppStrings.csvPreviewTitle: String
    get() = if (isBangla) "সিএসভি ইম্পোর্ট প্রিভিউ" else "CSV Import Preview"

fun AppStrings.csvRowsFound(count: Int): String =
    if (isBangla) "$count কাস্টমার রো পাওয়া গেছে" else "$count customer rows found"

fun AppStrings.csvInvalidSkipped(count: Int): String =
    if (isBangla) "$count অবৈধ রো বাদ দেওয়া হয়েছে (সঠিক স্থানাঙ্ক নেই)"
    else "$count invalid rows skipped (no valid coordinates)"

/** Title of the applied-import result dialog (backup Smart Merge + CSV). */
val AppStrings.importCompleteTitle: String
    get() = if (isBangla) "ইম্পোর্ট সম্পন্ন" else "Import complete"

val AppStrings.csvTooLarge: String
    get() = if (isBangla) "এই সিএসভি ফাইলটি খুব বড় — সীমা 50 MB।"
    else "This CSV file is too large — the limit is 50 MB."

/** Dismiss button for import-result dialogs. */
val AppStrings.importDoneOk: String
    get() = if (isBangla) "ঠিক আছে" else "OK"