package com.oneclick.locationfinder.feature.home

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.location.CoordinateParseSource
import com.oneclick.locationfinder.core.location.GoogleLinkResolveFailure
import com.oneclick.locationfinder.core.location.GoogleMapsLinkResolver
import com.oneclick.locationfinder.core.location.LocationInputParser
import com.oneclick.locationfinder.core.location.LocationParseResult
import com.oneclick.locationfinder.core.location.ResolvedGoogleLink
import com.oneclick.locationfinder.ui.strings.AppStrings
import com.oneclick.locationfinder.ui.strings.pasteButton
import com.oneclick.locationfinder.ui.strings.pasteContinue
import com.oneclick.locationfinder.ui.strings.pasteFieldHint
import com.oneclick.locationfinder.ui.strings.pasteFoundLocation
import com.oneclick.locationfinder.ui.strings.pasteNoCoords
import com.oneclick.locationfinder.ui.strings.pasteResolvingLink
import com.oneclick.locationfinder.ui.strings.pasteResolveError
import com.oneclick.locationfinder.ui.strings.pasteRetry
import com.oneclick.locationfinder.ui.strings.pasteSheetTitle
import kotlinx.coroutines.delay

/**
 * v3.3.13: the 1-click "Add by Link / Coordinates" bottom sheet. A
 * technician pastes ANY text containing a pinpoint — a Google Maps link
 * (`maps.app.goo.gl/…`, a full `google.com/maps/…` URL), a raw
 * `23.4670, 91.1657` pair, or a whole WhatsApp message — and gets an
 * instant live validation preview:
 *
 * - direct coordinate → green check + `23.467039, 91.165739` (offline,
 *   [LocationInputParser], no network);
 * - short Google Maps link → "Resolving Google Maps link…" spinner while
 *   [GoogleMapsLinkResolver] follows it safely (HTTPS-only, host
 *   allowlist, bounded hops/body) and the redirect URL yields the pin;
 * - junk / no coordinate → an honest "no valid coordinate" hint.
 *
 * **Continue to Save** persists the coordinate as a draft
 * (`gpsSource = pasted_link` / `pasted_coords`, `accuracyMeters = null`,
 * manually placed so GPS refinement NEVER overwrites it) and hands off to
 * the existing PPPoE Naming & Review Sheet — opened by the caller through
 * [onContinue]. Also pre-filled + auto-parsed when the app is launched from
 * the Android share sheet (`ACTION_SEND` text/plain).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PasteLocationSheet(
    strings: AppStrings,
    initialText: String = "",
    onDismiss: () -> Unit,
    onContinue: (latitude: Double, longitude: Double, fromLink: Boolean) -> Unit,
) {
    val context = LocalContext.current
    var rawText by rememberSaveable(initialText) { mutableStateOf(initialText) }

    // Pure, instant parse of everything typed/pasted/shared.
    val parseResult = remember(rawText) { LocationInputParser.parse(rawText) }

    // Short-link resolution state (network, IO — cancelled on any edit/close).
    val resolver = remember { GoogleMapsLinkResolver() }
    var resolved by remember { mutableStateOf<ResolvedGoogleLink.Resolved?>(null) }
    var resolveFailure by remember { mutableStateOf<GoogleLinkResolveFailure?>(null) }
    var resolveNonce by remember { mutableStateOf(0) }

    val needsResolution = parseResult as? LocationParseResult.NeedsResolution
    val awaitingResolution = needsResolution != null && resolved == null && resolveFailure == null

    LaunchedEffect(parseResult, resolveNonce) {
        resolved = null
        resolveFailure = null
        val pending = parseResult as? LocationParseResult.NeedsResolution ?: return@LaunchedEffect
        // Let typing settle before any network hop; a further edit cancels
        // this coroutine (and the in-flight resolve) immediately.
        delay(RESOLVE_DEBOUNCE_MS)
        when (val result = resolver.resolve(pending.url)) {
            is ResolvedGoogleLink.Resolved -> resolved = result
            is ResolvedGoogleLink.Failed -> resolveFailure = result.reason
        }
    }

    // Final coordinates: direct parse wins; a resolved link supplies them too.
    val coordinates: Pair<Double, Double>? = when {
        parseResult is LocationParseResult.Parsed -> parseResult.latitude to parseResult.longitude
        resolved != null -> resolved!!.latitude to resolved!!.longitude
        else -> null
    }
    val fromLink = resolved != null ||
        (parseResult is LocationParseResult.Parsed &&
            parseResult.source != CoordinateParseSource.DMS &&
            parseResult.source != CoordinateParseSource.RAW_PAIR)

    fun pasteFromClipboard() {
        runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val text = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
            if (!text.isNullOrBlank()) rawText = text.trim()
        }
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(strings.pasteSheetTitle, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(14.dp))

            OutlinedTextField(
                value = rawText,
                onValueChange = { rawText = it },
                placeholder = { Text(strings.pasteFieldHint) },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = ::pasteFromClipboard,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(strings.pasteButton, maxLines = 1, softWrap = false)
            }

            Spacer(Modifier.height(14.dp))

            // ---- Live validation preview ----
            val coords = coordinates
            if (coords != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            strings.pasteFoundLocation,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            Format.coordinatePair(coords.first, coords.second),
                            style = MaterialTheme.typography.bodyLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            } else if (awaitingResolution) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        strings.pasteResolvingLink,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (resolveFailure != null) {
                Text(
                    strings.pasteResolveError(resolveFailure!!),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = { resolveNonce++ }) {
                    Text(strings.pasteRetry, maxLines = 1, softWrap = false)
                }
            } else if (rawText.isNotBlank()) {
                Text(
                    strings.pasteNoCoords,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(18.dp))

            Button(
                onClick = {
                    val pair = coordinates ?: return@Button
                    onContinue(pair.first, pair.second, fromLink)
                },
                enabled = coordinates != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
            ) {
                Text(strings.pasteContinue, maxLines = 1, softWrap = false)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** Typing-settle delay before a short link hits the network. */
private const val RESOLVE_DEBOUNCE_MS = 600L