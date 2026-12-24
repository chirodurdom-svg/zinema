package app.porda

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.min
import kotlin.math.pow

/** The opening: an N is drawn, a quarter turn makes it a Z, and the rest of the name follows. Only lines and letters; the library loads behind it. */
@SuppressLint("ViewConstructor")
class Intro(context: Context, private val ground: Int, private val done: () -> Unit) : View(context) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); color = 0xFFFFFFFF.toInt() }
    private val path = Path()
    private var ms = 0f; private var over = false
    private val clock = ValueAnimator.ofFloat(0f, LENGTH).apply { duration = LENGTH.toLong(); interpolator = LinearInterpolator(); addUpdateListener { ms = it.animatedValue as Float; if (ms >= LENGTH) leave() else redraw() } }
    private companion object { const val LENGTH = 3200f; const val REST = "inema" }

    init { isClickable = true; contentDescription = context.getString(R.string.app_name) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); clock.start() }
    override fun onDetachedFromWindow() { clock.cancel(); super.onDetachedFromWindow() }
    @SuppressLint("ClickableViewAccessibility") override fun onTouchEvent(e: MotionEvent): Boolean { if (e.actionMasked == MotionEvent.ACTION_UP) leave(); return true }
    private fun redraw() = invalidate()
    /** Not called end(): inside the animator's block that name is the animator's own, which then calls itself until the app dies. */
    fun leave() { if (over) return; over = true; clock.cancel(); post(done) }

    private fun ease(v: Float) = 1 - (1 - v.coerceIn(0f, 1f)).pow(3)
    private fun both(x: Float): Float { val v = x.coerceIn(0f, 1f); return if (v < .5f) 4 * v * v * v else 1 - (-2 * v + 2).pow(3) / 2 }
    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

    override fun onDraw(c: Canvas) {
        val out = 1 - ((ms - 2850) / 350).coerceIn(0f, 1f)
        c.drawColor((ground and 0xFFFFFF) or ((out * 255).toInt() shl 24))
        val w = width.toFloat(); val s = min(w, height.toFloat()); val size = s * .19f; letters.textSize = size
        val cap = size * .711f; val gap = size * .07f; val word = cap * .8f + gap + letters.measureText(REST)
        val turn = both((ms - 650) / 650); val go = both((ms - 1400) / 550)
        val h = mix(s * .36f, cap, go); val a = mix(.8f, 1f, turn) * h; val b = mix(1f, .8f, turn) * h; val t = mix(.23f, .2f, go) * h
        val cx = mix(w / 2, (w - word) / 2 + cap * .4f, go); val cy = height / 2f
        c.save(); c.translate(cx, cy); c.rotate(turn * 90)
        val one = ease(ms / 350); val two = ease((ms - 180) / 350); val three = ease((ms - 360) / 300)
        fill.color = 0xFFF2303C.toInt(); fill.alpha = (out * 255).toInt()
        c.drawRect(-a / 2, b / 2 - b * one, -a / 2 + t, b / 2, fill); c.drawRect(a / 2 - t, b / 2 - b * three, a / 2, b / 2, fill)
        fill.color = 0xFFB8121E.toInt(); fill.alpha = (out * 255).toInt()
        val d = t * 1.15f; val ex = -a / 2 + (a - d) * two; val ey = -b / 2 + b * two
        path.rewind(); path.moveTo(-a / 2, -b / 2); path.lineTo(-a / 2 + d, -b / 2); path.lineTo(ex + d, ey); path.lineTo(ex, ey); path.close(); c.drawPath(path, fill)
        c.restore()
        var x = (w - word) / 2 + cap * .8f + gap
        for (i in REST.indices) {
            val l = REST.substring(i, i + 1); val p = ease((ms - 1880 - i * 80) / 320)
            letters.alpha = (p * out * 255).toInt(); c.drawText(l, x - (1 - p) * size * .12f, cy + cap / 2, letters); x += letters.measureText(l)
        }
    }
}
