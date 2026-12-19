package com.oneclick.locationfinder.core.export

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.text.LineBreaker
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.oneclick.locationfinder.core.common.Format
import com.oneclick.locationfinder.core.database.CustomerLocationEntity
import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * Native Android PDF report (no third-party PDF library — keeps the APK
 * small). Landscape A4, print-friendly table:
 *
 * SL | Customer Name | Phone Number | Latitude | Longitude | GPS Accuracy |
 * Address | Notes | Date | Time
 *
 * Guarantees: header + footer on every page, "Page X of Y" (pagination is
 * computed in a layout pass first, so the total is known), automatic page
 * breaks, long names/notes wrap inside their cells with no overlap. A single
 * pathological cell taller than a page is ellipsised to fit — text never
 * draws outside its row. Bangla renders through Android's font fallback
 * (devices ship Noto Bengali); the layout code itself is script-agnostic.
 */
class PdfExporter {

    private data class Column(val header: String, val widthFraction: Float)

    private data class RowLayout(
        val layouts: List<StaticLayout>,
        val height: Float,
    )

    // v3.3.6 lint fix: `LineBreaker.BREAK_STRATEGY_HIGH_QUALITY` is a
    // `public static final int` compile-time constant, so kotlinc/JAVAC
    // inline the value (1) at build time — there is no runtime field
    // reference and no crash on API 24-28 devices. That is exactly the
    // classic InlinedApi case lint warns about; the suppression is the
    // documented, safe resolution (the same value also exists as
    // Layout.BREAK_STRATEGY_HIGH_QUALITY, but lint's WrongConstant check
    // only accepts the LineBreaker constants for setBreakStrategy).
    @SuppressLint("InlinedApi")
    fun export(
        records: List<CustomerLocationEntity>,
        headers: List<String>, // 13 localized column titles, CsvExporter.HEADERS order
        reportTitle: String,
        rangeLabel: String,
        generatedAtMillis: Long,
        locale: Locale,
    ): ByteArray {
        require(headers.size == 13) { "PDF needs exactly 13 column headers." }

        val pageWidth = 842f // A4 landscape (pt)
        val pageHeight = 595f
        val margin = 32f
        val contentWidth = pageWidth - margin * 2

        val fractions = listOf(
            0.025f, 0.105f, 0.075f, 0.075f, 0.075f, 0.075f,
            0.07f, 0.07f, 0.06f, 0.12f, 0.13f, 0.06f, 0.06f,
        )
        val columns = headers.zip(fractions).map { (header, frac) -> Column(header, frac * contentWidth) }

        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT
            textSize = BODY_TEXT_SIZE
            color = Color.rgb(0x1C, 0x2B, 0x24)
        }
        val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textSize = BODY_TEXT_SIZE
            color = Color.WHITE
        }
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textSize = 16f
            color = Color.rgb(0x0B, 0x3D, 0x2E)
        }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT
            textSize = 9.5f
            color = Color.rgb(0x5A, 0x6F, 0x65)
        }
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT
            textSize = 8.5f
            color = Color.rgb(0x5A, 0x6F, 0x65)
        }

        // ---------- Layout pass: measure every row, then paginate ----------
        val headerBlockHeight = 62f
        val tableHeaderHeight = 30f
        val footerHeight = 26f
        val firstPageContentTop = margin + headerBlockHeight
        val usableFirstPage = pageHeight - footerHeight - margin - firstPageContentTop - tableHeaderHeight
        val usableLaterPages = pageHeight - footerHeight - margin - (margin + tableHeaderHeight)

        val cellPadding = 5f
        fun layoutCell(text: String, width: Float, paint: TextPaint, maxHeight: Float): StaticLayout {
            val innerWidth = (width - cellPadding * 2).toInt().coerceAtLeast(20)
            val builder = StaticLayout.Builder.obtain(text.ifEmpty { " " }, 0, text.length.coerceAtLeast(1), paint, innerWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, 1.08f)
                .setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY)
                .setIncludePad(false)
            val measured = builder.build()
            val avgLineHeight = if (measured.lineCount > 0) {
                measured.height.toFloat() / measured.lineCount
            } else {
                measured.height.toFloat()
            }.coerceAtLeast(1f)
            val maxLines = (maxHeight / avgLineHeight).toInt().coerceAtLeast(1)
            return if (measured.lineCount > maxLines) {
                StaticLayout.Builder.obtain(text, 0, text.length, paint, innerWidth)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(0f, 1.08f)
                    .setBreakStrategy(LineBreaker.BREAK_STRATEGY_HIGH_QUALITY)
                    .setIncludePad(false)
                    .setMaxLines(maxLines)
                    .setEllipsize(android.text.TextUtils.TruncateAt.END)
                    .build()
            } else {
                measured
            }
        }

        val maxRowHeight = (usableLaterPages * 0.92f).coerceAtLeast(60f)
        val rowLayouts: List<RowLayout> = records.mapIndexed { index, record ->
            val texts = buildPdfExportRow(record, index + 1)
            val layouts = texts.mapIndexed { col, text ->
                layoutCell(text, columns[col].widthFraction, bodyPaint, maxRowHeight)
            }
            val height = layouts.maxOf { it.height }.toFloat() + cellPadding * 2
            RowLayout(layouts, height.coerceAtMost(maxRowHeight))
        }

        // Paginate.
        val pages = mutableListOf<List<RowLayout>>()
        var currentPageRows = mutableListOf<RowLayout>()
        var remaining = usableFirstPage
        for (row in rowLayouts) {
            if (row.height > remaining && currentPageRows.isNotEmpty()) {
                pages += currentPageRows
                currentPageRows = mutableListOf()
                remaining = usableLaterPages
            }
            currentPageRows += row
            remaining -= row.height
        }
        pages += currentPageRows
        val totalPages = pages.size.coerceAtLeast(1)

        // ---------- Render pass ----------
        val document = PdfDocument()
        val headerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0x00, 0x8A, 0x54) }
        val altRowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(0xEE, 0xF5, 0xF1) }
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0xC8, 0xD9, 0xCF)
            strokeWidth = 0.6f
            style = Paint.Style.STROKE
        }
        val headerRulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0x00, 0x8A, 0x54)
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }

        pages.forEachIndexed { pageIndex, rows ->
            val pageNumber = pageIndex + 1
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth.toInt(), pageHeight.toInt(), pageNumber).create()
            val page = document.startPage(pageInfo)
            val canvas: Canvas = page.canvas
            var y = margin

            if (pageNumber == 1) {
                canvas.drawText(reportTitle, margin, y + 16f, titlePaint)
                val generated = Format.dateTime(generatedAtMillis, locale)
                canvas.drawText("$rangeLabel · $generated", margin, y + 32f, subPaint)
                canvas.drawText(
                    "${records.size} " + if (locale.language == "bn") "টি রেকর্ড" else "records",
                    margin, y + 46f, subPaint,
                )
                y += headerBlockHeight
            }

            // Table header row.
            var x = margin
            canvas.drawRect(margin, y, margin + contentWidth, y + tableHeaderHeight, headerBgPaint)
            columns.forEach { column ->
                val headerLayout = layoutCell(
                    column.header, column.widthFraction, headerPaint, tableHeaderHeight,
                )
                canvas.save()
                canvas.translate(x + cellPadding, y + (tableHeaderHeight - headerLayout.height) / 2f)
                headerLayout.draw(canvas)
                canvas.restore()
                x += column.widthFraction
            }
            y += tableHeaderHeight

            // Body rows.
            rows.forEachIndexed { rowIndex, row ->
                if (rowIndex % 2 == 1) {
                    canvas.drawRect(margin, y, margin + contentWidth, y + row.height, altRowPaint)
                }
                canvas.drawRect(margin, y, margin + contentWidth, y + row.height, gridPaint)
                var cellX = margin
                row.layouts.forEachIndexed { colIndex, layout ->
                    if (colIndex > 0) {
                        canvas.drawLine(cellX, y, cellX, y + row.height, gridPaint)
                    }
                    canvas.save()
                    canvas.translate(cellX + cellPadding, y + cellPadding)
                    layout.draw(canvas)
                    canvas.restore()
                    cellX += columns[colIndex].widthFraction
                }
                y += row.height
            }

            // Footer: app label left, page number right.
            val footerY = pageHeight - margin + 4f
            canvas.drawLine(margin, footerY - 14f, margin + contentWidth, footerY - 14f, headerRulePaint)
            canvas.drawText("Plusweb Location · v${com.oneclick.locationfinder.BuildConfig.VERSION_NAME}", margin, footerY + 2f, footerPaint)
            val pageText = "Page $pageNumber / $totalPages"
            val pageTextWidth = footerPaint.measureText(pageText)
            canvas.drawText(pageText, margin + contentWidth - pageTextWidth, footerY + 2f, footerPaint)

            document.finishPage(page)
        }

        val out = ByteArrayOutputStream()
        document.writeTo(out)
        document.close()
        return out.toByteArray()
    }

    private companion object {
        const val BODY_TEXT_SIZE = 7.5f
    }
}
