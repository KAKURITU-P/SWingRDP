// SPDX-License-Identifier: Apache-2.0
package dev.swingrdp.integration

import android.content.Context
import android.graphics.Rect
import android.view.View
import android.widget.FrameLayout
import dev.swingrdp.app.R
import kotlin.math.abs

/** Resolves local pane geometry without changing the remote desktop's dimensions. */
internal class WorkspacePanes(context: Context) : FrameLayout(context) {
    enum class Placement { AUTO, STACKED, SIDE_BY_SIDE }
    data class Fold(val bounds: Rect, val vertical: Boolean)
    data class Regions(val display: Rect, val input: Rect?, val sideBySide: Boolean, val hingeUsed: Boolean)

    var overlayRequested = false
        set(value) { if (field != value) { field = value; requestLayout() } }
    var overlayInsets: LandscapeOverlay.Insets? = null
        set(value) { if (field != value) { field = value; requestLayout() } }

    var placement = Placement.AUTO
        set(value) { if (field != value) { field = value; requestLayout() } }
    var splitPercent = 47
        set(value) { if (field != value) { field = value; requestLayout() } }
    var folding = emptyList<Fold>()
        set(value) { if (field != value) { field = value; requestLayout() } }
    var desktopAspect = 4f / 3
        set(value) { if (field != value) { field = value; requestLayout() } }

    var regions: Regions? = null
        private set

    val overlayActive: Boolean
        get() = overlayRequested && regions?.input?.let {
            it.width() == width && it.height() == height
        } == true

    val inHingeLayout: Boolean get() = regions?.hingeUsed == true
    private val origin = IntArray(2)

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        val h = MeasureSpec.getSize(heightSpec)
        setMeasuredDimension(w, h)
        measureChildren(geometry(w, h))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val next = geometry(right - left, bottom - top)
        regions = next
        measureChildren(next)
        getChildAt(0).layout(next.display.left, next.display.top, next.display.right, next.display.bottom)
        next.input?.let { getChildAt(1).layout(it.left, it.top, it.right, it.bottom) }
    }

    fun inputSelectorRegion(): Rect? {
        val split = geometry(width, height, showInput = true)
        val area = if (getChildAt(1).visibility == View.GONE && split.hingeUsed && split.input == regions?.display)
            split.display else split.input
        return area?.takeUnless(Rect::isEmpty)
    }

    private fun geometry(width: Int, height: Int, showInput: Boolean = getChildAt(1).visibility != View.GONE): Regions {
        getLocationInWindow(origin)
        val localFolds = folding.map { fold -> Fold(Rect(fold.bounds).apply { offset(-origin[0], -origin[1]) }, fold.vertical) }
        val split = resolve(width, height, context.dp(6), context.dp(32), placement, splitPercent,
            desktopAspect, regions?.sideBySide, showInput, localFolds)
        val landscape = resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val area = LandscapeOverlay.resolve(width, height, overlayRequested && showInput && landscape,
            split.hingeUsed, resources.displayMetrics.density, overlayInsets)
            ?: return split
        return Regions(Rect(area.left, area.top, area.right, area.bottom),
            Rect(0, 0, width, height), split.sideBySide, false)
    }

    private fun measureChildren(next: Regions) {
        getChildAt(0).measure(exact(next.display.width()), exact(next.display.height()))
        val input = next.input
        getChildAt(1).measure(exact(input?.width() ?: 0), exact(input?.height() ?: 0))
    }

    private fun exact(size: Int) = MeasureSpec.makeMeasureSpec(size.coerceAtLeast(0), MeasureSpec.EXACTLY)

    companion object {
        fun resolve(w: Int, h: Int, gap: Int, nearSquare: Int, placement: Placement, percent: Int,
            desktopAspect: Float, previous: Boolean?, showInput: Boolean, hinges: List<Fold>): Regions {
            val whole = Rect(0, 0, w, h)
            if (w == 0 || h == 0) return Regions(whole, null, false, false)
            val unobstructed = hinges.fold(listOf(whole)) { rectangles, hinge ->
                rectangles.flatMap { splitAt(it, hinge) }
            }
            if (unobstructed.size != 1 || unobstructed.first() != whole) {
                val widest = unobstructed.sortedByDescending { it.width().toLong() * it.height() }.take(2)
                // Coordinates remain in display order even where several folds leave small strips.
                val ordered = widest.sortedWith(compareBy<Rect> { it.top }.thenBy { it.left })
                val input = if (showInput) ordered.getOrNull(1) else null
                val display = (if (showInput) ordered.firstOrNull() else widest.firstOrNull()) ?: Rect()
                return Regions(display, input, input != null && input.left > display.left, true)
            }
            if (!showInput) return Regions(whole, null, false, false)

            val fraction = if (percent == 47) 27f / 58 else percent.coerceIn(25, 65) / 100f
            fun fit(horizontal: Boolean): Regions {
                val space = (if (horizontal) w else h) - gap
                val display = (space.coerceAtLeast(0) * (1 - fraction)).toInt()
                val inputStart = (display + gap).coerceAtMost(if (horizontal) w else h)
                return if (horizontal) Regions(Rect(0, 0, display, h), Rect(inputStart, 0, w, h), true, false)
                    else Regions(Rect(0, 0, w, display), Rect(0, inputStart, w, h), false, false)
            }
            if (placement != Placement.AUTO) return fit(placement == Placement.SIDE_BY_SIDE)
            if (abs(w - h) > nearSquare) return fit(w > h)
            val horizontal = fit(true)
            val stacked = fit(false)
            fun score(region: Regions): Double {
                val input = checkNotNull(region.input)
                val usable = minOf(region.display.width().toDouble(), region.display.height() * desktopAspect.toDouble())
                return usable * usable / desktopAspect + minOf(input.width(), input.height()).toDouble().let { it * it }
            }
            val horizontalScore = score(horizontal)
            val verticalScore = score(stacked)
            val possibleFlip = abs(horizontalScore - verticalScore) > maxOf(horizontalScore, verticalScore) * .08
            return if (if (possibleFlip) horizontalScore > verticalScore else previous == true) horizontal else stacked
        }

        private fun splitAt(area: Rect, hinge: Fold): List<Rect> {
            val hingeStart = if (hinge.vertical) hinge.bounds.left else hinge.bounds.top
            val hingeEnd = if (hinge.vertical) hinge.bounds.right else hinge.bounds.bottom
            val start = if (hinge.vertical) area.left else area.top
            val end = if (hinge.vertical) area.right else area.bottom
            if (hingeStart >= end || hingeEnd <= start) return listOf(area)
            val overlaps = if (hinge.vertical) hinge.bounds.bottom > area.top && hinge.bounds.top < area.bottom
                else hinge.bounds.right > area.left && hinge.bounds.left < area.right
            if (!overlaps) return listOf(area)
            val before = Rect(area).apply { if (hinge.vertical) right = hingeStart else bottom = hingeStart }
            val after = Rect(area).apply { if (hinge.vertical) left = hingeEnd else top = hingeEnd }
            return listOf(before, after).filterNot(Rect::isEmpty)
        }
    }
}

/** Localized name for the Input placement choices. */
internal fun WorkspacePanes.Placement.label(context: Context): String = context.getString(
    when (this) {
        WorkspacePanes.Placement.AUTO -> R.string.ux_placement_auto
        WorkspacePanes.Placement.STACKED -> R.string.ux_placement_stacked
        WorkspacePanes.Placement.SIDE_BY_SIDE -> R.string.ux_placement_side_by_side
    },
)
