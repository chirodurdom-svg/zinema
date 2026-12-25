package app.porda

import android.content.Context
import android.view.View
import android.view.ViewGroup

/**
 * The player's row of buttons: the film on the left, ten seconds and the lock in the middle, the tools on the right.
 * Phones differ (size, "display size" setting, cut-outs), so the room is measured: one line with the middle group in the
 * very middle; else one line with it between the others; else one line drawn a little smaller; else the tools on a line above.
 */
class Tools(c: Context, private val left: View, private val mid: View, private val right: View, private val lifted: (Int) -> Unit) : ViewGroup(c) {
    private var scale = 1f
    private var two = false

    init { clipChildren = false; for (v in listOf(left, mid, right)) addView(v) }

    private fun wide(v: View) = if (v.visibility == GONE) 0 else v.measuredWidth
    private fun gap() = (8 * resources.displayMetrics.density + 0.5f).toInt()

    override fun onMeasure(ws: Int, hs: Int) {
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        for (v in listOf(left, mid, right)) v.measure(free, free)
        val w = MeasureSpec.getSize(ws); val all = wide(left) + wide(mid) + wide(right); val spare = 2 * gap()
        val fits = if (all + spare <= w) 1f else (w - spare).toFloat() / all
        two = fits < SMALLEST
        scale = if (two) minOf(1f, w.toFloat() / maxOf(1, wide(right)), (w - gap()).toFloat() / maxOf(1, wide(left) + wide(mid))) else fits
        val line = listOf(left, mid, right).maxOf { if (it.visibility == GONE) 0 else it.measuredHeight }
        val above = if (two) (right.measuredHeight * scale).toInt() + gap() else 0
        setMeasuredDimension(w, above + (line * scale).toInt())
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l; val h = b - t
        val lw = (wide(left) * scale).toInt(); val mw = (wide(mid) * scale).toInt(); val rw = (wide(right) * scale).toInt()
        fun put(v: View, x: Int, bottom: Int) {
            v.pivotX = 0f; v.pivotY = 0f; v.scaleX = scale; v.scaleY = scale
            val y = bottom - (v.measuredHeight * scale).toInt()
            v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
        }
        // A shorter group stands in the middle of the line's height.
        val line = listOf(left, mid, right).maxOf { if (it.visibility == GONE) 0f else it.measuredHeight * scale }
        fun low(v: View) = h - ((line - v.measuredHeight * scale) / 2).toInt()
        put(left, 0, low(left))
        var x = (w - mw) / 2
        val end = if (two) w else w - rw - gap()
        if (x < lw + gap() || x + mw > end) x = if (two) w - mw else lw + (end - lw - mw) / 2
        put(mid, x, low(mid))
        put(right, w - rw, if (two) h - line.toInt() - gap() else low(right))
        val up = if (two) (right.measuredHeight * scale).toInt() + gap() else 0
        lifted(up)
    }

    private companion object { const val SMALLEST = 0.76f }
}
