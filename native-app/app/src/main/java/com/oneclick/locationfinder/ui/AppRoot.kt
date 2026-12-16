package com.oneclick.locationfinder.ui

import android.provider.Settings
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import com.oneclick.locationfinder.R
import com.oneclick.locationfinder.app.CaptureFailure
import com.oneclick.locationfinder.app.CaptureUiState
import com.oneclick.locationfinder.app.MainViewModel
import com.oneclick.locationfinder.core.common.Format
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
 * Saved / Export) and the global capture overlays — locating dialog,
 * low-accuracy warning and the customer-name bottom sheet — so capture works
 * from the Home tab and the resulting draft appears everywhere instantly via
 * Room flows.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppRoot(viewModel: MainViewModel, updateViewModel: UpdateViewModel) {
    val context = LocalContext.current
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
    var pinAdjustDraft by remember {
        mutableStateOf<com.oneclick.locationfinder.core.database.CustomerLocationEntity?>(null)
    }
    val strings = stringsFor(language)
    val locale = Intents.localeFor(language.code)
    val stringsState by rememberUpdatedState(strings)

    val customers by viewModel.customersNewestFirst.collectAsStateWithLifecycle()
    val drafts by viewModel.drafts.collectAsStateWithLifecycle()
    val totalCount by viewModel.totalCount.collectAsStateWithLifecycle()
    val todayCount by viewModel.todayCount.collectAsStateWithLifecycle()
    val captureState by viewModel.captureState.collectAsStateWithLifecycle()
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
                // Foreground-only GNSS pre-warm lives exactly between these
                // two events (v3.2.5): paused/minimized/screen-off ⇒ stopped.
                Lifecycle.Event.ON_RESUME -> viewModel.onAppResumed()
                Lifecycle.Event.ON_PAUSE -> viewModel.onAppPaused()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (updateState.isMandatoryGateVisible) {
        MandatoryUpdateScreen(
            strings = strings,
            state = updateState,
            installedVersionName = updateViewModel.installedVersionName,
            onDownload = { updateViewModel.startDownload() },
            onRetry = { updateViewModel.checkManually() },
        )
        return
    }

    val navController = rememberNavController()
    // Respect Android's reduced-motion setting (animator duration scale 0):
    // navigation then cross-fades instantly instead of sliding.
    val reducedMotion = remember(context) {
        try {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        } catch (e: Exception) {
            false
        }
    }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Routes.HOME
    val isDetailRoute = currentRoute in DETAIL_ROUTES
    val snackbarHostState = remember { SnackbarHostState() }
    val haptics = LocalHapticFeedback.current

    // One-shot messages → snackbar in the active language.
    LaunchedEffect(Unit) {
        viewModel.messages.collect { key ->
            snackbarHostState.showSnackbar(stringsState.message(key))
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
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            // NOTE: no Modifier.padding(padding) here — each destination
            // consumes the Scaffold padding itself (v3.2.1 clipping fix:
            // applying it both places double-counted the bottom-bar inset
            // and left a dead gap / squeezed content on small screens).
            enterTransition = {
                if (reducedMotion) {
                    EnterTransition.None
                } else if (targetState.destination.route in DETAIL_ROUTES) {
                    fadeIn(animationSpec = tween(180)) +
                        slideInHorizontally(animationSpec = tween(220)) { it / 4 }
                } else {
                    // Fast, crisp 150–180 ms tab switch with minimal slide so
                    // bottom-nav navigation feels snappy on low-end devices.
                    fadeIn(animationSpec = tween(150)) +
                        slideInHorizontally(animationSpec = tween(180)) { it / 12 }
                }
            },
            exitTransition = {
                if (reducedMotion) {
                    ExitTransition.None
                } else {
                    fadeOut(animationSpec = tween(140)) +
                        slideOutHorizontally(animationSpec = tween(160)) { -it / 12 }
                }
            },
            popEnterTransition = {
                if (reducedMotion) {
                    EnterTransition.None
                } else {
                    fadeIn(animationSpec = tween(150)) +
                        slideInHorizontally(animationSpec = tween(180)) { -it / 12 }
                }
            },
            popExitTransition = {
                if (reducedMotion) {
                    ExitTransition.None
                } else if (initialState.destination.route in DETAIL_ROUTES) {
                    fadeOut(animationSpec = tween(160)) +
                        slideOutHorizontally(animationSpec = tween(220)) { it / 4 }
                } else {
                    fadeOut(animationSpec = tween(140)) +
                        slideOutHorizontally(animationSpec = tween(160)) { it / 12 }
                }
            },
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
                    strings = strings,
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
        )
    }

    // ---- Global capture overlays ----

    when (val state = captureState) {
        is CaptureUiState.Locating -> {
            // Live Precision Meter (v3.2.5): satellite counts, colour-coded
            // accuracy band, burst progress and the "use now" escape hatch.
            val acc = state.bestAccuracyMeters
            val bandContainer = when {
                acc == null -> MaterialTheme.colorScheme.surfaceVariant
                acc <= 8f -> MaterialTheme.colorScheme.primaryContainer
                acc <= 15f -> MaterialTheme.colorScheme.secondaryContainer
                else -> MaterialTheme.colorScheme.tertiaryContainer
            }
            val bandContent = when {
                acc == null -> MaterialTheme.colorScheme.onSurfaceVariant
                acc <= 8f -> MaterialTheme.colorScheme.onPrimaryContainer
                acc <= 15f -> MaterialTheme.colorScheme.onSecondaryContainer
                else -> MaterialTheme.colorScheme.onTertiaryContainer
            }
            val bandLabel = when {
                acc == null -> strings.gpsSearching
                acc <= 8f -> strings.accuracyExcellent
                acc <= 15f -> strings.accuracyGood
                else -> strings.accuracyWeak
            }
            AlertDialog(
                onDismissRequest = { viewModel.cancelCapture() },
                icon = {
                    CircularProgressIndicator()
                },
                title = { Text(strings.capturingLocation) },
                text = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(strings.locatingHint)
                        if (state.satellitesVisible != null) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = strings.satellitesLabel
                                    .replace("{used}", (state.satellitesUsed ?: 0).toString())
                                    .replace("{visible}", state.satellitesVisible.toString()),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(percent = 50),
                            color = bandContainer,
                            contentColor = bandContent,
                        ) {
                            Text(
                                text = bandLabel + acc?.let { " · ${Format.accuracyUi(it)}" }.orEmpty(),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                        if (state.acceptedSamples > 0) {
                            Spacer(Modifier.height(12.dp))
                            LinearProgressIndicator(
                                progress = {
                                    (state.acceptedSamples.toFloat() / state.targetSamples)
                                        .coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = strings.refiningPrecision
                                    .replace("{n}", state.acceptedSamples.toString())
                                    .replace("{m}", state.targetSamples.toString()),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { viewModel.useCurrentFixNow() },
                        enabled = state.canUseNow,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            strings.useCurrentFixNow,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                dismissButton = {
                    OutlinedButton(
                        onClick = { viewModel.cancelCapture() },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(strings.cancel)
                    }
                },
            )
        }

        is CaptureUiState.LowAccuracy -> {
            val accText = Format.accuracyUi(state.fix.accuracyMeters)
            val isNetworkFallback = state.fix.source == "network_fallback"
            AlertDialog(
                onDismissRequest = { viewModel.discardLowAccuracy() },
                title = { Text(strings.lowAccuracyTitle) },
                text = {
                    ColumnText(
                        text = (if (isNetworkFallback) {
                            strings.networkFallbackWarning
                        } else {
                            strings.lowAccuracyMessage
                        }) +
                            if (accText.isNotEmpty()) "\n${strings.accuracyLabel}: $accText" else "",
                    )
                },
                confirmButton = {
                    Button(onClick = { viewModel.saveLowAccuracyAnyway() }) {
                        Text(if (isNetworkFallback) strings.saveApproximateAnyway else strings.saveAnyway)
                    }
                },
                dismissButton = {
                    OutlinedButton(onClick = { viewModel.discardLowAccuracy() }) {
                        Text(strings.cancel)
                    }
                },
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
                    preferredLayer = preferredLayer,
                    darkMode = resolvedDarkMode,
                    onCancel = { pinAdjustDraft = null },
                    onConfirm = { lat, lng ->
                        pinAdjustScope.launch {
                            viewModel.adjustDraftPin(draft.id, lat, lng)
                            pinAdjustDraft = null
                        }
                    },
                )
            } else if (draft != null) {
                CaptureNameSheet(
                    draft = draft,
                    strings = strings,
                    locale = locale,
                    onDismiss = { viewModel.dismissNameSheet() },
                    onAdjustPin = { pinAdjustDraft = draft },
                    checkDuplicate = { name ->
                        viewModel.findDuplicate(name, draft.latitude, draft.longitude, draft.id) != null
                    },
                    onSave = { name, notes, category, phone ->
                        viewModel.completeDraft(draft.id, name, notes, category, phone) == null
                    },
                )
            }
        }

        is CaptureUiState.Failed -> {
            AlertDialog(
                onDismissRequest = { viewModel.cancelCapture() },
                title = {
                    Text(
                        if (state.reason == CaptureFailure.NO_FIX) {
                            strings.noFixTitle
                        } else {
                            strings.errorGeneric
                        },
                    )
                },
                text = {
                    ColumnText(
                        text = if (state.reason == CaptureFailure.NO_FIX) {
                            strings.noFixMessage
                        } else {
                            strings.errorGeneric
                        },
                    )
                },
                confirmButton = {
                    Button(onClick = { viewModel.retryCapture() }) {
                        Text(strings.retry)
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
}

@Composable
private fun ColumnText(text: String) {
    Text(text)
}
