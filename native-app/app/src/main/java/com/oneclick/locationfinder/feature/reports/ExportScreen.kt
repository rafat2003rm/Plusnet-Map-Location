package com.oneclick.locationfinder.feature.reports

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.oneclick.locationfinder.app.MainViewModel
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.export.CsvExporter
import com.oneclick.locationfinder.core.export.KmlExporter
import com.oneclick.locationfinder.core.export.PdfExporter
import com.oneclick.locationfinder.core.export.toKmlCustomer
import com.oneclick.locationfinder.ui.components.AppCard
import com.oneclick.locationfinder.ui.components.Intents
import com.oneclick.locationfinder.ui.components.StatCard
import com.oneclick.locationfinder.ui.strings.AppStrings
import com.oneclick.locationfinder.ui.strings.MessageKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

private enum class ExportRange { ALL, TODAY, WEEK, CUSTOM }
private enum class ExportKind { PDF, CSV, KML }

/** v3.3.12 audit STB-6: rows shown in the range preview (bounded SQL slice). */
private const val EXPORT_PREVIEW_ROWS = 4

private data class PendingExport(
    val kind: ExportKind,
    val range: Pair<Long, Long>,
)

/**
 * End-of-day export: pick a range (all / today / 7 days / custom dates),
 * preview the exact record count, then save (Storage Access Framework) or
 * share a professional PDF / Excel-ready CSV / Google Earth KML — all generated locally.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportScreen(
    strings: AppStrings,
    locale: Locale,
    viewModel: MainViewModel,
    contentPadding: PaddingValues,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var rangeOrdinal by rememberSaveable { mutableIntStateOf(ExportRange.ALL.ordinal) }
    val range = ExportRange.values()[rangeOrdinal.coerceIn(ExportRange.values().indices)]
    var customFrom by rememberSaveable { mutableStateOf(Format.startOfDay(System.currentTimeMillis())) }
    var customTo by rememberSaveable { mutableStateOf(Format.endOfDay(System.currentTimeMillis())) }
    var showFromPicker by remember { mutableStateOf(false) }
    var showToPicker by remember { mutableStateOf(false) }
    var recordCount by remember { mutableIntStateOf(0) }
    var previewNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    val totalCount by viewModel.totalCount.collectAsStateWithLifecycle()
    val todayCount by viewModel.todayCount.collectAsStateWithLifecycle()

    // v3.3.7 audit L-5: process-death-safe pending export. The system file
    // picker can outlive the process (low-RAM phones kill it constantly);
    // the picked kind + exact range survive recreation through
    // rememberSaveable, so a completed pick is never silently dropped.
    // Stored as Bundle-safe primitives (-1 ordinal = "no pending export").
    var pendingExportKindOrdinal by rememberSaveable { mutableIntStateOf(-1) }
    var pendingExportFrom by rememberSaveable { mutableStateOf(0L) }
    var pendingExportTo by rememberSaveable { mutableStateOf(0L) }
    fun pendingExportSnapshot(): PendingExport? {
        val kind = ExportKind.values().firstOrNull { it.ordinal == pendingExportKindOrdinal }
            ?: return null
        return PendingExport(kind, pendingExportFrom to pendingExportTo)
    }
    fun setPendingExport(export: PendingExport?) {
        pendingExportKindOrdinal = export?.kind?.ordinal ?: -1
        pendingExportFrom = export?.range?.first ?: 0L
        pendingExportTo = export?.range?.second ?: 0L
    }

    val (fromMillis, toMillis) = remember(range, customFrom, customTo) {
        val now = System.currentTimeMillis()
        when (range) {
            ExportRange.ALL -> 0L to Long.MAX_VALUE
            ExportRange.TODAY -> Format.startOfDay(now) to Format.endOfDay(now)
            ExportRange.WEEK -> Format.startOfDay(now - 6 * 86_400_000L) to Format.endOfDay(now)
            ExportRange.CUSTOM -> customFrom to customTo
        }
    }
    val rangeLabel = remember(range, customFrom, customTo, locale, strings) {
        when (range) {
            ExportRange.ALL -> strings.rangeAllLabel
            ExportRange.TODAY -> strings.rangeTodayLabel
            ExportRange.WEEK -> strings.rangeWeekLabel
            ExportRange.CUSTOM -> "${strings.fromLabel} ${Format.date(customFrom, locale)} ${strings.toLabel} ${Format.date(customTo, locale)}"
        }
    }

    LaunchedEffect(fromMillis, toMillis, locale, strings) {
        recordCount = viewModel.countInRange(fromMillis, toMillis)
        // v3.3.12 audit STB-6: bounded SQL slice (LIMIT) instead of loading
        // the whole range just to render the few preview lines.
        previewNames = viewModel
            .recordsInRangePreview(fromMillis, toMillis, EXPORT_PREVIEW_ROWS)
            .map { record ->
                val displayName = record.primaryLabel.ifBlank { strings.unnamedLocation }
                "$displayName · ${Format.dateTime(record.createdAt, locale)}"
            }
    }

    suspend fun generateBytes(kind: ExportKind, from: Long, to: Long): ByteArray {
        val records = viewModel.recordsInRange(from, to)
        return when (kind) {
            ExportKind.PDF -> PdfExporter().export(
                records = records,
                headers = strings.pdfHeaders,
                reportTitle = strings.pdfReportTitle,
                rangeLabel = rangeLabel,
                generatedAtMillis = System.currentTimeMillis(),
                locale = locale,
            )
            ExportKind.CSV -> CsvExporter.buildCsvBytes(records)
            ExportKind.KML -> KmlExporter.buildKmlBytes(records.map { it.toKmlCustomer() })
        }
    }

    fun fileNameFor(kind: ExportKind): String {
        val stamp = Format.fileStamp(System.currentTimeMillis())
        val extension = when (kind) {
            ExportKind.PDF -> "pdf"
            ExportKind.CSV -> "csv"
            ExportKind.KML -> "kml"
        }
        return "plusweb-location-$stamp.$extension"
    }

    fun mimeFor(kind: ExportKind): String = when (kind) {
        ExportKind.PDF -> "application/pdf"
        ExportKind.CSV -> "text/csv"
        ExportKind.KML -> "application/vnd.google-earth.kml+xml"
    }

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        val snapshot = pendingExportSnapshot()
        setPendingExport(null)
        if (uri != null && snapshot != null) {
            busy = true
            scope.launch {
                try {
                    val bytes = withContext(Dispatchers.IO) {
                        generateBytes(snapshot.kind, snapshot.range.first, snapshot.range.second)
                    }
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    }
                    viewModel.emitMessage(MessageKey.EXPORT_DONE)
                } catch (e: Exception) {
                    viewModel.emitMessage(MessageKey.ERROR_GENERIC)
                } finally {
                    busy = false
                }
            }
        }
    }

    fun onSaveClicked(kind: ExportKind) {
        setPendingExport(PendingExport(kind, fromMillis to toMillis))
        saveLauncher.launch(fileNameFor(kind))
    }

    fun onShareClicked(kind: ExportKind) {
        busy = true
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    generateBytes(kind, fromMillis, toMillis)
                }
                val intent = Intents.shareFile(
                    context,
                    fileNameFor(kind),
                    bytes,
                    mimeFor(kind),
                    viewModel::notifyMessage,
                ) ?: return@launch
                context.startActivity(Intent.createChooser(intent, strings.shareFile))
            } catch (e: Exception) {
                viewModel.emitMessage(MessageKey.ERROR_GENERIC)
            } finally {
                busy = false
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = contentPadding.calculateTopPadding() + 12.dp,
                bottom = contentPadding.calculateBottomPadding() + 24.dp,
            ),
    ) {
        Text(strings.exportTitle, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(4.dp))
        Text(
            strings.exportSubtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))

        Row(Modifier.fillMaxWidth()) {
            StatCard(
                value = totalCount.toString(),
                label = strings.totalSaved,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            StatCard(
                value = todayCount.toString(),
                label = strings.todaysCaptures,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(16.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            FilterChip(
                selected = range == ExportRange.ALL,
                onClick = { rangeOrdinal = ExportRange.ALL.ordinal },
                label = { Text(strings.rangeAll, maxLines = 1) },
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = range == ExportRange.TODAY,
                onClick = { rangeOrdinal = ExportRange.TODAY.ordinal },
                label = { Text(strings.rangeToday, maxLines = 1) },
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = range == ExportRange.WEEK,
                onClick = { rangeOrdinal = ExportRange.WEEK.ordinal },
                label = { Text(strings.rangeWeek, maxLines = 1) },
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = range == ExportRange.CUSTOM,
                onClick = { rangeOrdinal = ExportRange.CUSTOM.ordinal },
                label = { Text(strings.rangeCustom, maxLines = 1) },
            )
        }

        if (range == ExportRange.CUSTOM) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
            ) {
                OutlinedButton(
                    onClick = { showFromPicker = true },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Filled.DateRange, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${strings.fromLabel}: ${Format.date(customFrom, locale)}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(10.dp))
                OutlinedButton(
                    onClick = { showToPicker = true },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Filled.DateRange, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${strings.toLabel}: ${Format.date(customTo, locale)}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Card(
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = if (recordCount == 0) {
                    strings.exportEmpty
                } else {
                    strings.recordsSelected.replace("{n}", recordCount.toString())
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(16.dp),
            )
        }

        if (previewNames.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            AppCard {
                Text(
                    strings.exportPreviewTitle,
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(8.dp))
                previewNames.forEach { line ->
                    Text(
                        text = "•  $line",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
            }
        }

        if (busy) {
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            Text(strings.exportGenerating, style = MaterialTheme.typography.bodyMedium)
        }

        Spacer(Modifier.height(16.dp))
        ExportKindCard(
            title = strings.pdfTitle,
            description = strings.pdfDesc,
            icon = { Icon(Icons.Filled.Create, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            saveLabel = strings.saveFile,
            shareLabel = strings.shareFile,
            enabled = recordCount > 0 && !busy,
            onSave = { onSaveClicked(ExportKind.PDF) },
            onShare = { onShareClicked(ExportKind.PDF) },
        )
        Spacer(Modifier.height(14.dp))
        ExportKindCard(
            title = strings.csvTitle,
            description = strings.csvDesc,
            icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            saveLabel = strings.saveFile,
            shareLabel = strings.shareFile,
            enabled = recordCount > 0 && !busy,
            onSave = { onSaveClicked(ExportKind.CSV) },
            onShare = { onShareClicked(ExportKind.CSV) },
        )
        Spacer(Modifier.height(14.dp))
        ExportKindCard(
            title = strings.kmlTitle,
            description = strings.kmlDesc,
            icon = { Icon(Icons.Filled.Place, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            saveLabel = strings.saveFile,
            shareLabel = strings.shareFile,
            enabled = recordCount > 0 && !busy,
            onSave = { onSaveClicked(ExportKind.KML) },
            onShare = { onShareClicked(ExportKind.KML) },
        )
    }

    if (showFromPicker) {
        DatePickerDialogWithConfirm(
            strings = strings,
            initialMillis = customFrom,
            onDismiss = { showFromPicker = false },
            onConfirm = { picked ->
                customFrom = picked
                if (customTo < customFrom) customTo = Format.endOfDay(customFrom)
                showFromPicker = false
            },
        )
    }
    if (showToPicker) {
        DatePickerDialogWithConfirm(
            strings = strings,
            initialMillis = customTo,
            onDismiss = { showToPicker = false },
            onConfirm = { picked ->
                customTo = picked
                if (customFrom > customTo) customFrom = Format.startOfDay(customTo)
                showToPicker = false
            },
        )
    }
}

@Composable
private fun ExportKindCard(
    title: String,
    description: String,
    icon: @Composable () -> Unit,
    saveLabel: String,
    shareLabel: String,
    enabled: Boolean,
    onSave: () -> Unit,
    onShare: () -> Unit,
) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(
                        MaterialTheme.colorScheme.primaryContainer,
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                icon()
            }
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            Button(
                onClick = onSave,
                enabled = enabled,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(saveLabel, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(10.dp))
            OutlinedButton(
                onClick = onShare,
                enabled = enabled,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(shareLabel, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Material3 date picker bridged to local start-of-day millis. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePickerDialogWithConfirm(
    strings: AppStrings,
    initialMillis: Long,
    onDismiss: () -> Unit,
    onConfirm: (Long) -> Unit,
) {
    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = utcMidnightMillis(initialMillis),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val pickedUtc = pickerState.selectedDateMillis
                if (pickedUtc != null) {
                    onConfirm(localStartOfDayFromUtcMillis(pickedUtc))
                } else {
                    onDismiss()
                }
            }) { Text(strings.save) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancel) }
        },
    ) {
        DatePicker(state = pickerState)
    }
}

private fun utcMidnightMillis(localMillis: Long): Long {
    val local = Calendar.getInstance().apply { timeInMillis = localMillis }
    return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        set(Calendar.YEAR, local.get(Calendar.YEAR))
        set(Calendar.MONTH, local.get(Calendar.MONTH))
        set(Calendar.DAY_OF_MONTH, local.get(Calendar.DAY_OF_MONTH))
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

private fun localStartOfDayFromUtcMillis(utcMillis: Long): Long {
    val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMillis }
    return Calendar.getInstance().apply {
        set(Calendar.YEAR, utc.get(Calendar.YEAR))
        set(Calendar.MONTH, utc.get(Calendar.MONTH))
        set(Calendar.DAY_OF_MONTH, utc.get(Calendar.DAY_OF_MONTH))
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}
