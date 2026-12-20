package com.oneclick.locationfinder.feature.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.util.TypedValue
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.oneclick.locationfinder.R
import com.oneclick.locationfinder.ui.theme.MapLabelSlate
import com.oneclick.locationfinder.ui.theme.MapPinEmerald
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Cached marker artwork for the osmdroid map (v3.3.6; premium redesign
 * v3.3.11).
 *
 * The teardrop pins are clean Android Vector Drawables (layered emerald
 * `#047857` border → `#059669` body → gloss highlight, centered white badge
 * with a signal dot, soft ground shadow, ~2dp transparent safety padding
 * so strokes/shadows never clip; amber `#D97706`/`#F59E0B` drafts; the
 * 46×58dp selected pin carries a white double-ring + emerald halo).
 * They are rasterized to [BitmapDrawable] exactly once per composition and
 * every marker of that kind shares the instance — panning, zooming and
 * recomposition never allocate new bitmaps (the old hand-coded Canvas path
 * allocated a fresh, clipped bitmap per marker per rebuild).
 *
 * Cluster badges are layered emerald count badges (translucent halo →
 * solid `#059669` core → crisp white ring), cached per count. Zoomed-in
 * PPPoE micro-labels are compact white pills with a thin emerald border,
 * cached per label in a bounded LRU.
 */
internal class MapPinArt(private val context: Context) {

    /** Default finalized-customer pin (layered emerald, 36x46dp). */
    val normal: BitmapDrawable = rasterize(R.drawable.ic_map_pin)

    /** Selected pin (emerald, 46x58dp, white double-ring + halo). */
    val selected: BitmapDrawable = rasterize(R.drawable.ic_map_pin_selected)

    /** Incomplete-draft pin (layered amber, 36x46dp). */
    val draft: BitmapDrawable = rasterize(R.drawable.ic_map_pin_draft)

    // v3.3.11: zoomed-in PPPoE micro-labels, cached per label text in a
    // bounded access-ordered LRU (max 48) — technicians scanning a dense
    // street at zoom >= 16.5 can never grow this cache without bound.
    private val microLabels = object : LinkedHashMap<String, BitmapDrawable>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, BitmapDrawable>,
        ): Boolean = size > MICRO_LABEL_CACHE_LIMIT
    }

    /**
     * Compact white PPPoE pill for one marker (dark slate text, thin
     * emerald border); cached per [label] (LRU, max 48 entries).
     */
    fun microLabel(label: String): BitmapDrawable {
        val key = label.trim()
        return microLabels.getOrPut(key) { renderMicroLabel(key) }
    }

    // v3.3.7 audit L-1: access-ordered LRU capped at 32 entries. Zooming a
    // dense area can produce dozens of distinct cluster counts; without the
    // cap the cache (and its bitmaps) grew without bound for the lifetime
    // of the composition.
    private val clusterBadges = object : LinkedHashMap<Int, BitmapDrawable>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<Int, BitmapDrawable>,
        ): Boolean = size > CLUSTER_BADGE_CACHE_LIMIT
    }

    /** Emerald count badge for a cluster; cached per [count] (LRU, max 32). */
    fun clusterBadge(count: Int): BitmapDrawable =
        clusterBadges.getOrPut(count) { renderClusterBadge(count) }

    private fun rasterize(resId: Int): BitmapDrawable {
        val drawable = ContextCompat.getDrawable(context, resId)
            ?: error("Missing map pin drawable resource $resId")
        val bitmap = drawable.toBitmap()
        return BitmapDrawable(context.resources, bitmap)
    }

    private fun renderMicroLabel(label: String): BitmapDrawable {
        val metrics = context.resources.displayMetrics
        fun dp(value: Float) = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, metrics,
        )
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = MapLabelSlate
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
            textSize = dp(MICRO_LABEL_TEXT_DP)
        }
        val displayText = label.take(MICRO_LABEL_MAX_CHARS)
        val textWidth = textPaint.measureText(displayText)
        val horizontalPadding = dp(MICRO_LABEL_PADDING_X_DP)
        val verticalPadding = dp(MICRO_LABEL_PADDING_Y_DP)
        val widthPx = ceil(textWidth + horizontalPadding * 2f).toInt().coerceAtLeast(1)
        val heightPx = ceil(
            textPaint.descent() - textPaint.ascent() + verticalPadding * 2f,
        ).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // White pill with a thin emerald border and a soft drop shadow.
        val pill = RectF(1f, 1f, widthPx - 1f, heightPx - 1f)
        val cornerRadius = heightPx / 2f
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = MICRO_LABEL_SHADOW
        }
        canvas.drawRoundRect(pill, cornerRadius, cornerRadius, shadowPaint)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = MICRO_LABEL_FILL
        }
        canvas.drawRoundRect(pill, cornerRadius, cornerRadius, fillPaint)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(1f)
            color = MapPinEmerald
        }
        canvas.drawRoundRect(pill, cornerRadius, cornerRadius, borderPaint)

        val textY = heightPx / 2f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(displayText, horizontalPadding, textY, textPaint)
        return BitmapDrawable(context.resources, bitmap)
    }

    private fun renderClusterBadge(count: Int): BitmapDrawable {
        val metrics = context.resources.displayMetrics
        fun dp(value: Float) = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, metrics,
        )
        val sizePx = dp(CLUSTER_BADGE_SIZE_DP).roundToInt()
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = sizePx / 2f
        val cy = sizePx / 2f
        val ringWidth = dp(2f)
        val radius = sizePx / 2f - ringWidth

        // Soft ground shadow, slightly below the disc.
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = BADGE_SHADOW
        }
        canvas.drawCircle(cx, cy + dp(1.5f), radius * 0.94f, shadowPaint)

        // v3.3.11 layered badge: translucent outer emerald halo ring behind
        // the solid #059669 core (drawn first, extends past the core edge).
        val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BADGE_HALO }
        canvas.drawCircle(cx, cy, radius * 1.08f, haloPaint)

        // Emerald disc + crisp white ring.
        val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = BADGE_DISC }
        canvas.drawCircle(cx, cy, radius, discPaint)
        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = ringWidth
            color = BADGE_RING
        }
        canvas.drawCircle(cx, cy, radius - ringWidth / 2f, ringPaint)

        // Count text: bold white, shrinks to fit, caps at 99+ (v3.3.7
        // audit L-1: every count >= 100 renders the same "99+" badge).
        val label = if (count >= 100) "99+" else count.toString()
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = BADGE_TEXT
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
            textSize = dp(14f)
        }
        val maxWidth = radius * 1.36f
        while (textPaint.measureText(label) > maxWidth && textPaint.textSize > dp(8f)) {
            textPaint.textSize -= dp(0.5f)
        }
        val textY = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(label, cx, textY, textPaint)

        return BitmapDrawable(context.resources, bitmap)
    }

    private companion object {
        const val CLUSTER_BADGE_SIZE_DP = 40f
        const val CLUSTER_BADGE_CACHE_LIMIT = 32

        // v3.3.11 micro-label pill metrics (max 12 chars, LRU-bounded).
        const val MICRO_LABEL_CACHE_LIMIT = 48
        const val MICRO_LABEL_MAX_CHARS = 12
        const val MICRO_LABEL_TEXT_DP = 10f
        const val MICRO_LABEL_PADDING_X_DP = 7f
        const val MICRO_LABEL_PADDING_Y_DP = 4f
        const val MICRO_LABEL_FILL = 0xFFFFFFFF.toInt()
        const val MICRO_LABEL_SHADOW = 0x1F000000

        const val BADGE_DISC = MapPinEmerald
        const val BADGE_HALO = 0x24059669
        const val BADGE_RING = 0xFFFFFFFF.toInt()
        const val BADGE_TEXT = 0xFFFFFFFF.toInt()
        const val BADGE_SHADOW = 0x33000000
    }
}