package com.oneclick.locationfinder.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import com.oneclick.locationfinder.R
import com.oneclick.locationfinder.app.CaptureFailure
import com.oneclick.locationfinder.app.CaptureUiState
import com.oneclick.locationfinder.app.MainViewModel
import com.oneclick.locationfinder.core.location.AccuracyTierPolicy
import com.oneclick.locationfinder.core.location.WifiScanStatus
import com.oneclick.locationfinder.core.preferences.MapLayerMode
import com.oneclick.locationfinder.core.update.UpdateViewModel
import com.oneclick.locationfinder.feature.about.AboutScreen
import com.oneclick.locationfinder.feature.about.LicensesScreen
import com.oneclick.locationfinder.feature.capture.CaptureNameSheet
import com.oneclick.locationfinder.feature.customers.SavedScreen
import com.oneclick.locationfinder.feature.home.HomeScreen
import com.oneclick.locationfinder.feature.map.MapScreen
import com.oneclick.locationfinder.feature.reports.ExportScreen
import com.oneclick.locationfinder.feature.settings.SettingsScreen
import com.oneclick.locationfinder.feature.update.MandatoryUpdateScreen
import com.oneclick.locationfinder.feature.update.OptionalUpdateSheet
import com.oneclick.locationfinder.ui.components.Intents
import com.oneclick.locationfinder.ui.strings.AppStrings
import com.oneclick.locationfinder.ui.strings.stringsFor
import kotlinx.coroutines.launch

private object Routes {
    const val HOME = "home"
    const val MAP = "map"
    const val SAVED = "saved"
    const val EXPORT = "export"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
    const val LICENSES = "licenses"
}

private val DETAIL_ROUTES = setOf(Routes.SETTINGS, Routes.ABOUT, Routes.LICENSES)

/**
 * App shell: Material 3 scaffold with a lightweight top bar (brand mark +
 * app name, settings in the actions), native bottom navigation (Home / Map /
 * Saved / Export) and the global capture overlays — locating dialog, retry
 * failure and the customer-name bottom sheet with live refinement — so
 * capture works from the Home tab and the resulting draft appears everywhere
 * instantly via Room flows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(viewModel: MainViewModel, updateViewModel: UpdateViewModel) {
    val language by viewModel.language.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    // Resolved darkness shared by the Map basemap and the pin-adjust picker.
    val resolvedDarkMode = when (themeMode) {
        com.oneclick.locationfinder.core.preferences.ThemeMode.SYSTEM ->
            androidx.compose.foundation.isSystemInDarkTheme()
        com.oneclick.locationfinder.core.preferences.ThemeMode.LIGHT -> false
        com.oneclick.locationfinder.core.preferences.ThemeMode.DARK -> true
    }
    val pinAdjustScope = rememberCoroutineScope()
    val context = LocalContext.current
    var pinAdjustDraft by remember {
        mutableStateOf<com.oneclick.locationfinder.core.database.CustomerLocationEntity?>(null)
    }
    var pinAdjustLayer by remember { mutableStateOf<MapLayerMode?>(null) }
    // v3.3.13 paste-by-link sheet (Home action + Android share sheet).
    var showPasteSheet by remember { mutableStateOf(false) }
    var pasteSheetSeed by remember { mutableStateOf("") }
    val strings = stringsFor(language)
    val locale = Intents.localeFor(language.code)
    val stringsState by rememberUpdatedState(strings)

    val customers by viewModel.customersNewestFirst.collectAsStateWithLifecycle()
    val drafts by viewModel.drafts.collectAsStateWithLifecycle()
    val totalCount by viewModel.totalCount.collectAsStateWithLifecycle()
    val todayCount by viewModel.todayCount.collectAsStateWithLifecycle()
    val captureState by viewModel.captureState.collectAsStateWithLifecycle()
    val draftRefinement by viewModel.draftRefinement.collectAsStateWithLifecycle()
    val wifiScanStatus by viewModel.wifiScanStatus.collectAsStateWithLifecycle()
    // v3.3.5: the Wi-Fi tip appears ONLY when Wi-Fi is genuinely switched off.
    // Wi-Fi scan throttling is not reported — Android 10+ reports it as
    // enabled on virtually every normal phone even with Wi-Fi scanning on.
    val showWifiScanTip = wifiScanStatus == WifiScanStatus.WIFI_DISABLED
    val updateState by updateViewModel.state.collectAsStateWithLifecycle()

    // Update checks: fresh on startup, throttled recheck on foreground.
    // A verified mandatory manifest gates the whole UI below; a failed
    // check with no cached manifest never blocks offline local use.
    LaunchedEffect(Unit) { updateViewModel.checkOnStartup() }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, updateViewModel, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> updateViewModel.onForeground()
                // Warm burst (Home/Map) and capture streams live only between
                // these two events (v3.3.8): paused/minimized/screen-off ⇒ stopped.
                Lifecycle.Event.ON_RESUME -> viewModel.onAppResumed()
                Lifecycle.Event.ON_PAUSE -> viewModel.onAppPaused()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // v3.3.8: Play-Services-safe location settings resolution dialog. The
    // result is intentionally ignored — declining never blocks capture.
    val locationSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { }
    LaunchedEffect(Unit) {
        viewModel.locationSettingsResolutionRequests.collect { sender ->
            try {
                locationSettingsLauncher.launch(IntentSenderRequest.Builder(sender).build())
            } catch (e: Exception) {
                viewModel.notifyMessage(
                    com.oneclick.locationfinder.ui.strings.MessageKey.ERROR_INTENT_FAILED,
                )
            }
        }
    }

    if (updateState.isMandatoryGateVisible) {
        MandatoryUpdateScreen(
            strings = strings,
            state = updateState,
            installedVersionName = updateViewModel.installedVersionName,
            onDownload = { updateViewModel.startDownload() },
            onRetry = { updateViewModel.checkManually() },
            onError = { key -> viewModel.notifyMessage(key) },
        )
        return
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Routes.HOME
    val isDetailRoute = currentRoute in DETAIL_ROUTES
    LaunchedEffect(currentRoute) {
        // Map-tab-only low-power GPS dot (v3.3.3 thermal fix): Home/Saved/Export
        // run no continuous Map dot. v3.3.8: bounded 10 s warm burst is active
        // only on Home or Map and is cancelled immediately on Saved/Export.
        viewModel.setActiveTabs(
            homeActive = currentRoute == Routes.HOME,
            mapActive = currentRoute == Routes.MAP,
        )
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val haptics = LocalHapticFeedback.current

    // One-shot messages → snackbar in the active language.
    LaunchedEffect(Unit) {
        viewModel.messages.collect { key ->
            snackbarHostState.showSnackbar(stringsState.message(key))
        }
    }

    // v3.3.13: shared text (ACTION_SEND text/plain from WhatsApp / Google
    // Maps) opens the Paste sheet pre-filled + auto-parsed, consumed exactly
    // once so rotation never re-triggers it.
    LaunchedEffect(Unit) {
        viewModel.pendingSharedText.collect { text ->
            if (!text.isNullOrBlank()) {
                viewModel.consumePendingSharedText()
                pasteSheetSeed = text
                showPasteSheet = true
            }
        }
    }

    // Haptic confirmation the moment a fix is durably saved as a draft.
    LaunchedEffect(captureState) {
        if (captureState is CaptureUiState.AwaitingName) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!isDetailRoute) {
                            Image(
                                painter = painterResource(R.drawable.brand_logo),
                                contentDescription = null,
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(
                            text = when (currentRoute) {
                                Routes.SETTINGS -> strings.settingsTitle
                                Routes.ABOUT -> strings.aboutTitle
                                Routes.LICENSES -> strings.licensesTitle
                                else -> strings.appName
                            },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    if (isDetailRoute) {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = strings.cancel,
                            )
                        }
                    }
                },
                actions = {
                    if (!isDetailRoute) {
                        IconButton(onClick = {
                            navController.navigate(Routes.SETTINGS) {
                                launchSingleTop = true
                            }
                        }) {
                            Icon(Icons.Filled.Settings, contentDescription = strings.settingsTitle)
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (!isDetailRoute) {
                NavigationBar {
                    val items = listOf(
                        Triple(Routes.HOME, strings.tabHome, Icons.Filled.Home),
                        Triple(Routes.MAP, strings.tabMap, Icons.Filled.Place),
                        Triple(Routes.SAVED, strings.tabSaved, Icons.AutoMirrored.Filled.List),
                        Triple(Routes.EXPORT, strings.tabExport, Icons.Filled.Share),
                    )
                    items.forEach { (route, label, icon) ->
                        NavigationBarItem(
                            selected = currentRoute == route,
                            onClick = {
                                navController.navigate(route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(icon, contentDescription = label) },
                            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
    // "Show on map": switch to the Map tab and center/select the customer once
    // (MapScreen consumes the pending handoff so it does not stick).
    val showOnMap: (CustomerLocationEntity) -> Unit = { customer ->
        viewModel.setPendingMapCustomer(customer)
        navController.navigate(Routes.MAP) { launchSingleTop = true }
    }

    NavHost(
        navController = navController,
            startDestination = Routes.HOME,
            // NOTE: no Modifier.padding(padding) here — each destination
            // consumes the Scaffold padding itself (v3.2.1 clipping fix:
            // applying it both places double-counted the bottom-bar inset
            // and left a dead gap / squeezed content on small screens).
            enterTransition = { androidx.compose.animation.EnterTransition.None },
            exitTransition = { androidx.compose.animation.ExitTransition.None },
            popEnterTransition = { androidx.compose.animation.EnterTransition.None },
            popExitTransition = { androidx.compose.animation.ExitTransition.None },

        ) {
            composable(Routes.HOME) {
                HomeScreen(
                    strings = strings,
                    locale = locale,
                    viewModel = viewModel,
                    customers = customers,
                    drafts = drafts,
                    totalCount = totalCount,
                    todayCount = todayCount,
                    captureState = captureState,
                    contentPadding = padding,
                    onShowOnMap = showOnMap,
                    onAddByLink = {
                        pasteSheetSeed = ""
                        showPasteSheet = true
                    },
                )
            }
            composable(Routes.MAP) {
                // Street mode uses the Dark Matter basemap whenever resolvedDarkMode.
                val darkMode = resolvedDarkMode
                MapScreen(
                    strings = strings,
                    locale = locale,
                    viewModel = viewModel,
                    customers = customers,
                    contentPadding = padding,
                    onMessage = { key -> viewModel.notifyMessage(key) },
                    darkMode = darkMode,
                )
            }
            composable(Routes.SAVED) {
                SavedScreen(
                    strings = strings,
                    locale = locale,
                    viewModel = viewModel,
                    contentPadding = padding,
                    onShowOnMap = showOnMap,
                )
            }
            composable(Routes.EXPORT) {
                ExportScreen(
                    strings = strings,
                    locale = locale,
                    viewModel = viewModel,
                    contentPadding = padding,
                )
            }
            composable(Routes.SETTINGS) {
                val fastGpsPrewarm by viewModel.fastGpsPrewarm.collectAsStateWithLifecycle()
                SettingsScreen(
                    strings = strings,
                    locale = locale,
                    viewModel = viewModel,
                    language = language,
                    themeMode = themeMode,
                    fastGpsPrewarm = fastGpsPrewarm,
                    contentPadding = padding,
                    updateState = updateState,
                    onCheckForUpdates = { updateViewModel.checkManually() },
                    onOpenAbout = {
                        navController.navigate(Routes.ABOUT) { launchSingleTop = true }
                    },
                )
            }
            composable(Routes.ABOUT) {
                AboutScreen(
                    contentPadding = padding,
                    onOpenLicenses = {
                        navController.navigate(Routes.LICENSES) { launchSingleTop = true }
                    },
                )
            }
            composable(Routes.LICENSES) {
                LicensesScreen(
                    strings = strings,
                    contentPadding = padding,
                )
            }
        }
    }

    // ---- Optional update prompt (skippable; never blocks local use) ----
    if (updateState.isOptionalDialogVisible) {
        OptionalUpdateSheet(
            strings = strings,
            state = updateState,
            installedVersionName = updateViewModel.installedVersionName,
            onDownload = { updateViewModel.startDownload() },
            onSkip = { updateViewModel.skipOptionalUpdate() },
            onCancelDownload = { updateViewModel.cancelDownload() },
            onDismissSheet = { updateViewModel.dismissOptionalUpdate() },
            onError = { key -> viewModel.notifyMessage(key) },
        )
    }

    // ---- Global capture overlays ----

    when (val state = captureState) {
        is CaptureUiState.Locking -> {
            // v3.3.10 Path B: compact, calm, NON-ANIMATED locking card while
            // the foreground hot-lock engine tightens the pinpoint (max 5 s,
            // best-available fallback — never a map fly-in, never a dead-end
            // while a valid fix exists).
            com.oneclick.locationfinder.feature.capture.PinpointLockingCard(
                strings = strings,
                startAccuracyMeters = state.startAccuracyMeters,
                currentAccuracyMeters = state.currentAccuracyMeters,
                onCancel = { viewModel.cancelCapture() },
            )
        }

        is CaptureUiState.AwaitingName -> {
            val draft = customers.firstOrNull { it.id == state.draftId }
                ?: drafts.firstOrNull { it.id == state.draftId }
            if (draft != null && pinAdjustDraft?.id == draft.id) {
                // Satellite Pin-Adjust: full-screen picker over the naming
                // sheet; confirming moves ONLY this draft (DAO-guarded).
                val preferredLayer by viewModel.mapLayerMode.collectAsStateWithLifecycle()
                com.oneclick.locationfinder.feature.capture.PinAdjustMap(
                    strings = strings,
                    initialLatitude = draft.latitude,
                    initialLongitude = draft.longitude,
                    preferredLayer = pinAdjustLayer ?: preferredLayer,
                    darkMode = resolvedDarkMode,
                    onCancel = {
                        pinAdjustDraft = null
                        pinAdjustLayer = null
                    },
                    onConfirm = { lat, lng ->
                        pinAdjustScope.launch {
                            val moved = viewModel.adjustDraftPin(draft.id, lat, lng)
                            if (moved) {
                                pinAdjustDraft = null
                                pinAdjustLayer = null
                            } else {
                                viewModel.notifyMessage(
                                    com.oneclick.locationfinder.ui.strings.MessageKey.ERROR_GENERIC,
                                )
                            }
                        }
                    },
                    onError = { key -> viewModel.notifyMessage(key) },
                )
            } else if (draft != null) {
                val accuracyTier = draft.accuracyMeters?.let { AccuracyTierPolicy.tier(it) }
                // v3.3.13: one pure rule — manually placed drafts (pasted
                // link/coords, CSV import, manual pin/pin-adjust) are never
                // nagged to roof-snap their own placement.
                val needsRoofSnap =
                    !com.oneclick.locationfinder.core.location.ManualPlacementPolicy
                        .isManualSource(draft.gpsSource) &&
                        AccuracyTierPolicy.shouldHighlightRoofSnap(draft.accuracyMeters)
                CaptureNameSheet(
                    draft = draft,
                    strings = strings,
                    locale = locale,
                    onDismiss = { viewModel.dismissNameSheet() },
                    onAdjustPin = {
                        viewModel.beginManualPinAdjust(draft.id)
                        pinAdjustLayer = null
                        pinAdjustDraft = draft
                    },
                    highlightAdjustPin = needsRoofSnap,
                    showRoofSnapPrompt = needsRoofSnap,
                    onRoofSnap = {
                        viewModel.beginManualPinAdjust(draft.id)
                        pinAdjustLayer = MapLayerMode.SATELLITE
                        pinAdjustDraft = draft
                    },
                    refinement = draftRefinement?.takeIf { it.draftId == draft.id },
                    accuracyTier = accuracyTier,
                    onSaveRequested = { viewModel.stopRefinementOnSave() },
                    onSavePhoto = { uri -> viewModel.stageCustomerPhoto(uri) },
                    onDiscardPhoto = viewModel::discardStagedCustomerPhoto,
                    checkDuplicate = { name, customerCode ->
                        viewModel.findDuplicate(name, draft.latitude, draft.longitude, customerCode, draft.id) != null
                    },
                    onSave = {
                            name, notes, category, phone, customerCode, floorFlat, boxInfo, photoPath ->
                        viewModel.completeDraft(
                            draftId = draft.id,
                            name = name,
                            notes = notes,
                            category = category,
                            phone = phone,
                            customerCode = customerCode,
                            floorFlat = floorFlat,
                            boxInfo = boxInfo,
                            photoPath = photoPath,
                        ) == null
                    },
                )
            }
        }

        is CaptureUiState.Failed -> {
            // v3.3.10: with permission granted and Location ON the direct
            // capture never dead-ends while ANY valid fix exists (Path A is
            // instant, Path B locks at the 5 s best-available cap). This
            // prompt exists for a denied permission / Location OFF, plus the
            // honest NO_FIX last resort when the device produced ZERO fixes
            // for the whole bounded window (coordinates are never faked).
            val failedTitle = when (state.reason) {
                CaptureFailure.PERMISSION_DENIED -> strings.permissionTitle
                CaptureFailure.LOCATION_OFF -> strings.gpsOffTitle
                CaptureFailure.NO_FIX -> strings.noFixTitle
                CaptureFailure.UNKNOWN -> strings.errorGeneric
            }
            val failedMessage = when (state.reason) {
                CaptureFailure.PERMISSION_DENIED -> strings.permissionMessage
                CaptureFailure.LOCATION_OFF -> strings.gpsOffMessage
                CaptureFailure.NO_FIX -> strings.noFixMessage
                CaptureFailure.UNKNOWN -> strings.errorGeneric
            }
            AlertDialog(
                onDismissRequest = { viewModel.cancelCapture() },
                title = {
                    Text(failedTitle)
                },
                text = {
                    Column {
                        Text(
                            text = failedMessage,
                        )
                        if (showWifiScanTip) {
                            Spacer(Modifier.height(12.dp))
                            WifiScanTip(
                                strings = strings,
                                onOpenSettings = {
                                    Intents.openWifiScanSettings(context) { key ->
                                        viewModel.notifyMessage(key)
                                    }
                                },
                            )
                        }
                    }
                },
                confirmButton = {
                    when (state.reason) {
                        CaptureFailure.PERMISSION_DENIED -> Button(
                            onClick = {
                                Intents.openAppSettings(context) { key ->
                                    viewModel.notifyMessage(key)
                                }
                            },
                        ) {
                            Text(strings.openSettings)
                        }
                        CaptureFailure.LOCATION_OFF -> Button(
                            onClick = {
                                Intents.openLocationSettings(context) { key ->
                                    viewModel.notifyMessage(key)
                                }
                            },
                        ) {
                            Text(strings.openLocationSettings)
                        }
                        else -> Button(onClick = { viewModel.retryCapture() }) {
                            Text(strings.retry)
                        }
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = { viewModel.cancelCapture() }) {
                        Text(strings.cancel)
                    }
                },
            )
        }

        CaptureUiState.Idle -> Unit
    }

    // ---- v3.3.13 paste-by-link sheet (Home action + share sheet) ----
    if (showPasteSheet) {
        com.oneclick.locationfinder.feature.home.PasteLocationSheet(
            strings = strings,
            initialText = pasteSheetSeed,
            onDismiss = { showPasteSheet = false },
            onContinue = { latitude, longitude, fromLink ->
                showPasteSheet = false
                // Persist the manually placed draft, then the existing
                // CaptureUiState.AwaitingName overlay opens the PPPoE Naming
                // & Review Sheet (with Review/Adjust Pin on Map) above it.
                viewModel.savePastedLocation(latitude, longitude, fromLink)
            },
        )
    }
}

@Composable
private fun WifiScanTip(
    strings: AppStrings,
    onOpenSettings: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = strings.wifiScanLimitedTitle,
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = strings.wifiScanLimitedBody,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onOpenSettings,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    text = strings.openWifiScanSettings,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
