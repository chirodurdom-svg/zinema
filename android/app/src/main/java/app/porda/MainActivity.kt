package app.porda

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

/** Shows the pages. They ask for /api and /img like on the website; the answers are made here, on the phone. */
class MainActivity : Activity() {
    private companion object { var shownReport = false; const val HOME = "https://appassets.androidplatform.net" }
    private lateinit var frame: FrameLayout
    private var web: WebView? = null
    private val images by lazy { Images(File(cacheDir, "pictures")) }
    private var wasAway = false
    private var intro: Intro? = null
    private var keyboardUp = false
    private var told: Boolean
        get() = shownReport
        set(v) { shownReport = v }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        frame = FrameLayout(this)
        setContentView(frame); paint()
        if (Build.VERSION.SDK_INT >= 30) frame.setOnApplyWindowInsetsListener { v, i ->
            val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime()); v.setPadding(b.left, b.top, b.right, b.bottom)
            val up = i.isVisible(WindowInsets.Type.ime()); if (up != keyboardUp) { keyboardUp = up; web?.evaluateJavascript("dispatchEvent(new CustomEvent('keyboard',{detail:$up}))", null) }
            WindowInsets.CONSUMED
        }
        val report = app.health.report
        if (saved == null && report.isNotEmpty() && !told) { told = true; showReport(report) { begin(null) } } else begin(saved)
    }

    private fun begin(saved: Bundle?) {
        openPages(if (intent?.getStringExtra("page") == "downloads") "/downloads" else "/")
        app.refresh()
        app.updates.found = { runOnUiThread { web?.postDelayed({ web?.evaluateJavascript("dispatchEvent(new Event('updateready'))", null) }, 4000) } }; app.updates.auto()
        if (saved == null && intent?.getStringExtra("page") == null && (Build.VERSION.SDK_INT < 26 || android.animation.ValueAnimator.areAnimatorsEnabled()))
            intro = Intro(this, ground()) { intro?.let { frame.removeView(it) }; intro = null; web?.requestFocus(); app.health.mark("intro done") }.also { frame.addView(it, FrameLayout.LayoutParams(-1, -1)) }
    }

    /** Before anything that could break again is started: what went wrong last time, ready to send. */
    private fun showReport(text: String, go: () -> Unit) {
        val d = resources.displayMetrics.density; fun px(v: Int) = (v * d).toInt()
        val page = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(px(20), px(24), px(20), px(16)); setBackgroundColor(ground()); isClickable = true }
        fun line(s: String, size: Float, c: Int) = android.widget.TextView(this).apply { this.text = s; textSize = size; setTextColor(c) }
        page.addView(line("The app closed by itself last time", 22f, Color.WHITE)); page.addView(line("Please send this report, it says why. Then open the app." + if (app.health.safe) " It now starts in safe mode." else "", 15f, 0xFFB4B9C3.toInt()).apply { setPadding(0, px(8), 0, px(12)) })
        page.addView(android.widget.ScrollView(this).apply { addView(line(text, 11.5f, 0xFFB4B9C3.toInt()).apply { typeface = android.graphics.Typeface.MONOSPACE; setTextIsSelectable(true) }) }, android.widget.LinearLayout.LayoutParams(-1, 0, 1f))
        fun button(s: String, act: () -> Unit) = page.addView(android.widget.Button(this).apply { this.text = s; isAllCaps = false; textSize = 16f; setOnClickListener { act() } }, android.widget.LinearLayout.LayoutParams(-1, -2))
        button("Send the report") { try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) } catch (e: Exception) { } }
        button("Copy") { (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("report", text)) }
        button("Open the app") { frame.removeView(page); go() }
        frame.addView(page, FrameLayout.LayoutParams(-1, -1)); page.getChildAt(page.childCount - 1).requestFocus()
    }

    /** The dark ground of the chosen theme, also behind the system bars. The pages have the same five in app.js. */
    private fun ground() = Color.parseColor(when (app.settings["theme"]) { "red" -> "#140C0E"; "blue" -> "#0B0F1B"; "green" -> "#0A1310"; "graphite" -> "#0F1012"; else -> "#0C0F14" })
    private fun paint() {
        val c = ground()
        frame.setBackgroundColor(c); web?.setBackgroundColor(c)
        @Suppress("DEPRECATION") if (Build.VERSION.SDK_INT < 35) { window.statusBarColor = c; window.navigationBarColor = c }
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); if (i.getStringExtra("page") == "downloads") web?.loadUrl("$HOME/downloads") }

    @SuppressLint("SetJavaScriptEnabled")
    private fun openPages(path: String) {
        val w = try { WebView(this) } catch (e: Exception) {
            AlertDialog.Builder(this).setMessage("This app needs \"Android System WebView\". Install or update it from the Play Store, then open the app again.").setPositiveButton("Close") { _, _ -> finish() }.show(); return
        }
        web = w; app.health.mark("pages $path")
        if (app.health.safe) w.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
         w.overScrollMode = View.OVER_SCROLL_NEVER; w.isVerticalScrollBarEnabled = false; w.isHorizontalScrollBarEnabled = false
        w.settings.apply { javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false; allowContentAccess = false; textZoom = 100; setSupportZoom(false) }
        w.addJavascriptInterface(Bridge(), "Native")
        w.webViewClient = Pages()
        frame.addView(w, FrameLayout.LayoutParams(-1, -1)); paint(); w.requestFocus()
        w.loadUrl(HOME + path)
    }

    private inner class Pages : WebViewClient() {
        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = !r.url.toString().startsWith(HOME)
        override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
            if (!r.url.toString().startsWith(HOME)) return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            return answer(r.url)
        }
        // Android may stop the page engine to free memory: start it again instead of closing the app.
        override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
            app.health.mark("page engine gone, crashed ${if (Build.VERSION.SDK_INT >= 26) d.didCrash() else null}")
            (v.parent as? ViewGroup)?.removeView(v); v.destroy(); web = null
            if (!isFinishing && !isDestroyed) openPages("/")
            return true
        }
    }

    private fun answer(u: android.net.Uri): WebResourceResponse {
        val p = u.pathSegments; val q = { k: String -> u.getQueryParameter(k) ?: "" }
        return when (p.firstOrNull()) {
            "api" -> later("application/json") { ByteArrayInputStream(api(p.getOrElse(1) { "" }, q).toByteArray()) }
            "avatar" -> later("image/jpeg") { avatar.inputStream() }
            "pick" -> later("image/jpeg") { picked.inputStream() }
            "img", "frame" -> later("image/jpeg") {
                app.ready.await(60, TimeUnit.SECONDS)
                val t = app.library.state.byId[p.getOrElse(1) { "" }] ?: throw IOException("unknown title")
                images.get(t, if (q("soft") == "1") Images.SOFT else if (p[0] == "frame") Images.FULL else if ((q("w").toIntOrNull() ?: 320) > 320) 480 else 320).inputStream()
            }
            else -> {
                val name = p.joinToString("/"); val type = when (name.substringAfterLast('.', "")) { "js" -> "text/javascript"; "css" -> "text/css"; "svg" -> "image/svg+xml"; else -> "text/html" }
                val file = if (type == "text/html") "index.html" else name
                try { WebResourceResponse(type, "utf-8", 200, "OK", mapOf("Cache-Control" to "no-cache"), assets.open("www/$file")) } catch (e: IOException) { WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0))) }
            }
        }
    }

    /** The work happens when the page starts reading, so one slow picture never holds up the others. */
    private fun later(type: String, make: () -> InputStream) = WebResourceResponse(type, if (type.startsWith("image")) null else "utf-8", 200, "OK", mapOf("Cache-Control" to if (type.startsWith("image")) "max-age=86400" else "no-store"), object : InputStream() {
        private var s: InputStream? = null
        private fun get(): InputStream = s ?: try { make() } catch (e: IOException) { throw e } catch (e: Throwable) { throw IOException(e.toString()) }.also { s = it }
        override fun read(): Int = try { get().read() } catch (e: IOException) { throw e } catch (e: Throwable) { throw IOException(e.toString()) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = try { get().read(b, off, len) } catch (e: IOException) { throw e } catch (e: Throwable) { throw IOException(e.toString()) }
        override fun available(): Int = 0
        override fun close() { try { s?.close() } catch (e: Throwable) { } }
    })

    private fun api(name: String, q: (String) -> String): String {
        app.ready.await(60, TimeUnit.SECONDS)
        val l = app.library
        return try {
            when (name) {
                "status" -> { app.refresh(); l.status() }
                "home" -> l.home()
                "list" -> l.list(q("cat"), q("sub"), q("sort"), q("page").toIntOrNull() ?: 0)
                "search" -> l.search(q("q"), q("cat"), (q("limit").toIntOrNull() ?: 60).coerceIn(1, 300))
                "cards" -> l.cards(q("ids").split(','))
                "item" -> { PlayerActivity.warm(); l.item(q("id")) ?: throw IOException("This title is no longer on the server.") }
                else -> "{}"
            }
        } catch (e: IOException) {
            val b = StringBuilder()
            Json.obj(b, "error", if (e.message?.startsWith("This title") == true) e.message else "The media server did not answer. Is the phone on your home Wi-Fi?"); b.toString()
        }
    }

    private val avatar get() = File(filesDir, "avatar.jpg")
    private fun tell() { web?.evaluateJavascript("dispatchEvent(new Event('settingschange'))", null) }
    private fun pick(i: Intent, code: Int) { try { @Suppress("DEPRECATION") startActivityForResult(i, code) } catch (e: Exception) { android.widget.Toast.makeText(this, "This device has no app for that.", android.widget.Toast.LENGTH_LONG).show() } }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(code, result, data)
        val u = data?.data
        if (code == 12) { tell(); return }
        if (result != RESULT_OK || u == null) return
        if (code == 10) { if (!app.downloads.places.useFolder(u)) android.widget.Toast.makeText(this, "Android does not allow this folder. Pick or make another one.", android.widget.Toast.LENGTH_LONG).show(); tell() }
        if (code == 11) kotlin.concurrent.thread {
            val ok = try { prepare(u); true } catch (e: Throwable) { false }
            runOnUiThread { if (ok) web?.evaluateJavascript("dispatchEvent(new Event('photopicked'))", null) else android.widget.Toast.makeText(this, "This picture could not be opened.", android.widget.Toast.LENGTH_LONG).show() }
        }
    }

    private val picked get() = File(cacheDir, "pick.jpg")
    /** Turns the photo upright and makes it small enough to move around smoothly; the page then asks which part to use. */
    private fun prepare(u: android.net.Uri) {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; contentResolver.openInputStream(u)!!.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1; while (maxOf(o.outWidth, o.outHeight) / s > 2200) s *= 2
        val b = contentResolver.openInputStream(u)!!.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }!!
        val turn = try { contentResolver.openInputStream(u)!!.use { android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) } } catch (e: Exception) { 1 }
        val angle = when (turn) { 3 -> 180f; 6 -> 90f; 8 -> 270f; else -> 0f }
        val out = if (angle == 0f) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(angle) }, true)
        picked.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    }
    /** @param x,y corner as a share of width and height @param part side of the square as a share of the shorter side */
    private fun cut(x: Double, y: Double, part: Double) {
        val b = BitmapFactory.decodeFile(picked.path) ?: return
        val side = (minOf(b.width, b.height) * part).toInt().coerceIn(1, minOf(b.width, b.height)); val l = (x * b.width).toInt().coerceIn(0, b.width - side); val t = (y * b.height).toInt().coerceIn(0, b.height - side)
        val out = Bitmap.createBitmap(b, l, t, side, side, Matrix().apply { postScale(320f / side, 320f / side) }, true)
        avatar.outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }; picked.delete()
        app.settings["avatar"] = "photo" + System.currentTimeMillis()
    }

    private fun screenOff() = (getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)

    inner class Bridge {
        @JavascriptInterface fun settings(): String {
            val d = app.downloads; val p = d.places; val places = org.json.JSONArray(); p.list().forEach { places.put(org.json.JSONObject().put("id", it.id).put("name", it.name).put("free", it.free)) }
            return app.settings.json().put("place", p.current).put("places", places).put("free", p.free()).put("wifi", d.wifiOnly).put("screenoff", screenOff()).put("version", app.version).put("safe", app.health.safe).put("pictures", File(cacheDir, "pictures").listFiles()?.sumOf { it.length() } ?: 0L).toString()
        }
        @JavascriptInterface fun crop(x: Double, y: Double, part: Double) { kotlin.concurrent.thread { try { cut(x, y, part) } catch (e: Throwable) { }; runOnUiThread { tell() } } }
        @JavascriptInterface fun update(): String = app.updates.json()
        @JavascriptInterface fun set(key: String, value: String) { app.settings[key] = value; if (key == "theme") runOnUiThread { paint() } }
        @JavascriptInterface fun act(what: String) { when (what) {
            "resetplayer" -> app.settings.resetPlayer()
            "sync" -> app.refresh(true)
            "safe" -> { app.health.drawNormally(); runOnUiThread { recreate() } }
            "update" -> app.updates.next()
            "clearpictures" -> File(cacheDir, "pictures").listFiles()?.forEach { it.delete() }
            "clearhistory" -> app.store.clear()
            "photo" -> runOnUiThread { pick(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), 11) }
            "folder" -> runOnUiThread { pick(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 10) }
            "screenoff" -> runOnUiThread { @SuppressLint("BatteryLife") val i = if (screenOff()) Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) else Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:$packageName")); pick(i, 12) }
        } }
        @JavascriptInterface fun state(): String = app.store.state()
        @JavascriptInterface fun forget(id: String) = app.store.forget(id)
        @JavascriptInterface fun tv(): Boolean = app.isTv
        @JavascriptInterface fun wifiOnly(): Boolean = app.downloads.wifiOnly
        @JavascriptInterface fun setWifiOnly(on: Boolean) { app.downloads.wifiOnly = on }
        @JavascriptInterface fun downloads(): String = app.downloads.list()
        @JavascriptInterface fun play(title: String, file: String) = runOnUiThread { app.health.mark("play"); startActivity(PlayerActivity.stream(this@MainActivity, title, file)) }
        /** @return a message when it could not be done */
        @JavascriptInterface fun download(what: String, file: String, title: String?): String {
            val d = app.downloads
            when (what) {
                "add" -> { askNotifications(); return d.add(title ?: "", file) }
                "pause" -> d.pause(file)
                "resume" -> d.resume(file)
                "delete" -> d.delete(file)
                "play" -> runOnUiThread { startActivity(PlayerActivity.saved(this@MainActivity, file)) }
            }
            return ""
        }
        @JavascriptInterface fun download(what: String, file: String): String = download(what, file, null)
    }

    private fun askNotifications() { if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) runOnUiThread { requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1) } }

    override fun onPause() { super.onPause(); wasAway = true; web?.onPause() }
    override fun onResume() {
        super.onResume(); web?.onResume()
        if (wasAway) { wasAway = false; app.library.played(); app.refresh(); web?.evaluateJavascript("dispatchEvent(new Event('pordaback'))", null) }
    }
    override fun onDestroy() { app.updates.found = null; web?.let { frame.removeView(it); it.destroy() }; web = null; super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { intro?.let { it.leave(); return }; val w = web; if (w != null && w.canGoBack()) w.goBack() else @Suppress("DEPRECATION") super.onBackPressed() }
}
