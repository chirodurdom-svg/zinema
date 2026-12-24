package app.porda

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.widget.FrameLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** The opening has to end once, by itself, on old and new Androids. In 1.4 to 1.9 its end called itself and closed the app. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34], application = android.app.Application::class)
class IntroTest {
    private var ended = 0
    private fun open(): Intro { val a = Robolectric.buildActivity(Activity::class.java).setup().get(); val f = FrameLayout(a); a.setContentView(f); return Intro(a, 0x0C0F14, true) { ended++ }.also { it.waiting = false }.also { f.addView(it, FrameLayout.LayoutParams(400, 800)) } }

    @Test fun endsByItself() {
        val i = open(); val c = Canvas(Bitmap.createBitmap(400, 800, Bitmap.Config.ARGB_8888))
        repeat(50) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(80)); i.draw(c) }
        assertEquals(1, ended)
    }
    @Test fun aTapSkipsIt() {
        val i = open(); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500)); val t = SystemClock.uptimeMillis()
        i.onTouchEvent(MotionEvent.obtain(t, t, MotionEvent.ACTION_UP, 5f, 5f, 0)); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(5)); assertEquals(1, ended)
    }
}
