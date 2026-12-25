package app.porda

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Draws the player's controls to build/look-*.png, to be looked at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = App::class, qualifiers = "w880dp-h400dp-land-xhdpi")
class LookTest {
    private fun shot(v: View, name: String) { val b = Bitmap.createBitmap(1760, 800, Bitmap.Config.ARGB_8888); val c = Canvas(b); c.drawColor(0xFF31475E.toInt()); v.measure(View.MeasureSpec.makeMeasureSpec(1760, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1760, 800); v.draw(c); File("build/look-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    @Test fun opening() {
        val a = Robolectric.buildActivity(android.app.Activity::class.java).setup().get(); val i = Intro(a, 0xFF0C0F14.toInt(), false) {}; val ms = Intro::class.java.getDeclaredField("ms").apply { isAccessible = true }
        for ((name, w, h) in listOf(Triple("tall", 540, 1200), Triple("wide", 960, 540))) {
            val b = Bitmap.createBitmap(w * 6 / 2, h / 2 * 2, Bitmap.Config.ARGB_8888); val c = Canvas(b); i.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); i.layout(0, 0, w, h)
            listOf(100f, 300f, 620f, 900f, 1000f, 1300f, 1650f, 1900f, 2050f, 2200f, 2700f, 3300f).forEachIndexed { n, t -> ms.setFloat(i, t); c.save(); c.scale(0.5f, 0.5f); c.translate((n % 6 * w).toFloat(), (n / 6 * h).toFloat()); c.clipRect(0, 0, w - 4, h - 4); i.draw(c); c.restore() }
            File("build/look-opening-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    /** The row of buttons on many widths of screen: nothing on top of another, nothing outside, one line wherever there is room. */
    @Test fun bar() {
        val app = RuntimeEnvironment.getApplication() as App; val p = Robolectric.buildActivity(PlayerActivity::class.java, PlayerActivity.stream(app, "none", "none")).setup().get(); Thread.sleep(300); shadowOf(Looper.getMainLooper()).idle()
        fun view(n: String) = PlayerActivity::class.java.getDeclaredField(n).apply { isAccessible = true }.get(p) as View
        for (n in listOf("prevButton", "nextButton", "listButton")) view(n).visibility = View.VISIBLE
        view("trouble").visibility = View.GONE; view("spinner").visibility = View.GONE; val c = view("controls") as ViewGroup; (c.parent as ViewGroup).removeView(c); c.visibility = View.VISIBLE
        fun find(v: View): Tools? = v as? Tools ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
        val tools = find(c)!!
        for (dp in listOf(568, 640, 720, 780, 800, 842, 915, 1280)) {
            val w = dp * 2; val h = 720
            c.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); c.layout(0, 0, w, h)
            val pills = (0 until tools.childCount).map { tools.getChildAt(it) }.filter { it.visibility != View.GONE }
            val at = pills.map { android.graphics.RectF(it.left.toFloat(), it.top.toFloat(), it.left + it.width * it.scaleX, it.top + it.height * it.scaleY) }
            println("bar $dp dp: scale ${pills[0].scaleX} " + at.joinToString { "${it.left.toInt()},${it.top.toInt()}-${it.right.toInt()},${it.bottom.toInt()}" } + " of ${tools.width} x ${tools.height}")
            for (r in at) org.junit.Assert.assertTrue("$dp dp: outside", r.left >= -1 && r.right <= tools.width + 1 && r.top >= -1 && r.bottom <= tools.height + 1)
            for (i in at.indices) for (j in i + 1 until at.size) org.junit.Assert.assertFalse("$dp dp: one on another", android.graphics.RectF.intersects(at[i], at[j]))
            val oneLine = at.map { it.centerY() }.let { ys -> ys.max() - ys.min() < 3 }
            if (dp >= 640) org.junit.Assert.assertTrue("$dp dp: should be one line", oneLine)
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val cv = Canvas(b); cv.drawColor(0xFF31475E.toInt()); c.draw(cv); File("build/look-bar-$dp.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    @Test fun player() {
        val app = RuntimeEnvironment.getApplication() as App; val p = Robolectric.buildActivity(PlayerActivity::class.java, PlayerActivity.stream(app, "none", "none")).setup().get(); Thread.sleep(300); shadowOf(Looper.getMainLooper()).idle()
        fun f(n: String) = PlayerActivity::class.java.getDeclaredField(n).apply { isAccessible = true }
        fun view(n: String) = f(n).get(p) as View
        (view("heading") as android.widget.TextView).text = "Breaking Bad"; (view("subheading") as android.widget.TextView).apply { text = "Season 1, Breaking Bad S01E02  ·  1080p"; visibility = View.VISIBLE }
        f("length").setLong(p, 2_900_000); f("time").setLong(p, 1_000_000); PlayerActivity::class.java.getDeclaredMethod("paint").apply { isAccessible = true }.invoke(p)
        view("trouble").visibility = View.GONE; view("spinner").visibility = View.GONE; val c = view("controls"); (c.parent as ViewGroup).removeView(c); c.visibility = View.VISIBLE; shot(c, "player")
        val open = PlayerActivity::class.java.getDeclaredMethod("open", String::class.java).apply { isAccessible = true }; val clip = Class.forName("app.porda.PlayerActivity\$Clip").declaredConstructors.first { it.parameterCount == 8 }.apply { isAccessible = true }
        fun episode(n: Int, g: String, name: String) = clip.newInstance(*clip.parameterTypes.mapIndexed { k, t -> when { t == String::class.java -> listOf("id$g$n", "t", "Breaking Bad", name).getOrNull(k) ?: g; t == android.net.Uri::class.java -> android.net.Uri.parse("http://127.0.0.1:9/x"); List::class.java.isAssignableFrom(t) -> emptyList<Any>(); else -> 1080 } }.toTypedArray())
        f("clips").set(p, List(7) { episode(it + 1, "Season 1", "Season 1 Episode ${it + 1}") } + List(2) { episode(it + 1, "Specials", "Behind the scenes with the whole crew ${it + 1}") }); f("at").setInt(p, 3)
        val m = view("menuBox"); (m.parent as ViewGroup).removeView(m)
        app.settings["nightsound"] = "1"; for (what in listOf("more", "eps", "sleep")) { open.invoke(p, what); val b = Bitmap.createBitmap(672, 800, Bitmap.Config.ARGB_8888); val c2 = Canvas(b); c2.drawColor(0xFF31475E.toInt()); m.measure(View.MeasureSpec.makeMeasureSpec(672, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY)); m.layout(0, 0, 672, 800); m.draw(c2); File("build/look-menu-$what.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }
}
