package com.oneclick.locationfinder.feature.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.util.TypedValue
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.oneclick.locationfinder.R
import kotlin.math.roundToInt

/**
 * Cached marker artwork for the osmdroid map (v3.3.6 Google-Maps polish).
 *
 * The teardrop pins are clean Android Vector Drawables (crisp white outer
 * outline, emerald/amber/dark-emerald fill, centered white dot, soft ground
 * shadow, ~2dp transparent safety padding so strokes/shadows never clip).
 * They are rasterized to [BitmapDrawable] exactly once per composition and
 * every marker of that kind shares the instance — panning, zooming and
 * recomposition never allocate new bitmaps (the old hand-coded Canvas path
 * allocated a fresh, clipped bitmap per marker per rebuild).
 *
 * Cluster badges are circular emerald count badges, cached per count.
 */
internal class MapPinArt(private val context: Context) {

    /** Default finalized-customer pin (emerald #009444, 36x46dp). */
    val normal: BitmapDrawable = rasterize(R.drawable.ic_map_pin)

    /** Selected pin (darker emerald #006B3D, 44x56dp, crisp ring + halo). */
    val selected: BitmapDrawable = rasterize(R.drawable.ic_map_pin_selected)

    /** Incomplete-draft pin (amber #D97706, 36x46dp). */
    val draft: BitmapDrawable = rasterize(R.drawable.ic_map_pin_draft)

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
        const val BADGE_DISC = 0xFF009444.toInt()
        const val BADGE_RING = 0xFFFFFFFF.toInt()
        const val BADGE_TEXT = 0xFFFFFFFF.toInt()
        const val BADGE_SHADOW = 0x33000000
    }
}