package com.oneclick.locationfinder.feature.reports

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.oneclick.locationfinder.app.MainViewModel
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.export.CsvExporter
import com.oneclick.locationfinder.core.export.PdfExporter
import com.oneclick.locationfinder.ui.components.Intents
import com.oneclick.locationfinder.ui.strings.AppStrings
import com.oneclick.locationfinder.ui.strings.MessageKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

private enum class ExportRange { ALL, TODAY, WEEK, CUSTOM }
private enum class ExportKind { PDF, CSV }

/**
 * End-of-day export: pick a range (all / today / 7 days / custom dates),
 * preview the exact record count, then save (Storage Access Framework) or
 * share a professional PDF / Excel-ready CSV — all generated locally.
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
    var range by remember { mutableStateOf(ExportRange.ALL) }
    var customFrom by remember { mutableStateOf(Format.startOfDay(System.currentTimeMillis())) }
    var customTo by remember { mutableStateOf(Format.endOfDay(System.currentTimeMillis())) }
    var showFromPicker by remember { mutableStateOf(false) }
    var showToPicker by remember { mutableStateOf(false) }
    var recordCount by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var pendingRange by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    var pendingKind by remember { mutableStateOf(ExportKind.PDF) }

    val now = System.currentTimeMillis()
    val (fromMillis, toMillis) = when (range) {
        ExportRange.ALL -> 0L to Long.MAX_VALUE
        ExportRange.TODAY -> Format.startOfDay(now) to Format.endOfDay(now)
        ExportRange.WEEK -> Format.startOfDay(now - 6 * 86_400_000L) to Format.endOfDay(now)
        ExportRange.CUSTOM -> customFrom to customTo
    }
    val rangeLabel = when (range) {
        ExportRange.ALL -> strings.rangeAllLabel
        ExportRange.TODAY -> strings.rangeTodayLabel
        ExportRange.WEEK -> strings.rangeWeekLabel
        ExportRange.CUSTOM -> "${strings.fromLabel} ${Format.date(customFrom, locale)} ${strings.toLabel} ${Format.date(customTo, locale)}"
    }

    LaunchedEffect(fromMillis, toMillis) {
        recordCount = viewModel.countInRange(fromMillis, toMillis)
    }

    suspend fun generateBytes(kind: ExportKind, from: Long, to: Long): ByteArray {
        val records = viewModel.recordsInRange(from, to)
        return if (kind == ExportKind.PDF) {
            PdfExporter().export(
                records = records,
                headers = strings.pdfHeaders,
                reportTitle = strings.pdfReportTitle,
                rangeLabel = rangeLabel,
                generatedAtMillis = System.currentTimeMillis(),
                locale = locale,
            )
        } else {
            CsvExporter.buildCsvBytes(records)
        }
    }

    fun fileNameFor(kind: ExportKind): String {
        val stamp = Format.fileStamp(System.currentTimeMillis())
        return if (kind == ExportKind.PDF) "plusnet-map-location-$stamp.pdf" else "plusnet-map-location-$stamp.csv"
    }

    fun mimeFor(kind: ExportKind): String =
        if (kind == ExportKind.PDF) "application/pdf" else "text/csv"

    val saveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*"),
    ) { uri ->
        val snapshot = pendingRange
        if (uri != null && snapshot != null) {
            busy = true
            scope.launch {
                try {
                    val bytes = withContext(Dispatchers.IO) {
                        generateBytes(pendingKind, snapshot.first, snapshot.second)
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
        pendingKind = kind
        pendingRange = fromMillis to toMillis
        saveLauncher.launch(fileNameFor(kind))
    }

    fun onShareClicked(kind: ExportKind) {
        busy = true
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    generateBytes(kind, fromMillis, toMillis)
                }
                val intent = Intents.shareFile(context, fileNameFor(kind), bytes, mimeFor(kind))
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
                top = 12.dp,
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            FilterChip(
                selected = range == ExportRange.ALL,
                onClick = { range = ExportRange.ALL },
                label = { Text(strings.rangeAll) },
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = range == ExportRange.TODAY,
                onClick = { range = ExportRange.TODAY },
                label = { Text(strings.rangeToday) },
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = range == ExportRange.WEEK,
                onClick = { range = ExportRange.WEEK },
                label = { Text(strings.rangeWeek) },
            )
            Spacer(Modifier.width(8.dp))
            FilterChip(
                selected = range == ExportRange.CUSTOM,
                onClick = { range = ExportRange.CUSTOM },
                label = { Text(strings.rangeCustom) },
            )
        }

        if (range == ExportRange.CUSTOM) {
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = { showFromPicker = true },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.DateRange, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("${strings.fromLabel}: ${Format.date(customFrom, locale)}")
                }
                Spacer(Modifier.width(10.dp))
                OutlinedButton(
                    onClick = { showToPicker = true },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.DateRange, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("${strings.toLabel}: ${Format.date(customTo, locale)}")
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Card(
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

        Spacer(Modifier.height(16.dp))
        ExportKindCard(
            title = strings.pdfTitle,
            description = strings.pdfDesc,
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
            saveLabel = strings.saveFile,
            shareLabel = strings.shareFile,
            enabled = recordCount > 0 && !busy,
            onSave = { onSaveClicked(ExportKind.CSV) },
            onShare = { onShareClicked(ExportKind.CSV) },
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
    saveLabel: String,
    shareLabel: String,
    enabled: Boolean,
    onSave: () -> Unit,
    onShare: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth()) {
                Button(
                    onClick = onSave,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(saveLabel)
                }
                Spacer(Modifier.width(10.dp))
                OutlinedButton(
                    onClick = onShare,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(shareLabel)
                }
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
