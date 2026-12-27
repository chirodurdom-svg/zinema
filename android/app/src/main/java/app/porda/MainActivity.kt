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
        openPages(wanted(intent) ?: "/"); app.downloads.wake()
        app.refresh()
        app.updates.found = { runOnUiThread { web?.postDelayed({ web?.evaluateJavascript("dispatchEvent(new Event('updateready'))", null) }, 4000) } }; app.updates.auto()
        if (saved == null && intent?.getStringExtra("page") == null && (Build.VERSION.SDK_INT < 26 || android.animation.ValueAnimator.areAnimatorsEnabled()))
            intro = Intro(this, ground(), app.settings.on("introsound")) { intro?.let { frame.removeView(it) }; intro = null; web?.visibility = View.VISIBLE; web?.requestFocus(); app.health.mark("intro done") }.also { frame.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        // The page is made behind the opening but not drawn there, so that drawing it cannot make the opening stutter.
        intro?.let { web?.visibility = View.INVISIBLE; it.reveal = { web?.visibility = View.VISIBLE } }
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

    /** The page a notification leads to. */
    private fun wanted(i: Intent?): String? = i?.getStringExtra("page")?.let { if (it == "downloads") "/downloads" else it }?.takeIf { it.matches(Regex("/downloads|/t/[A-Za-z0-9_-]{11}")) }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); wanted(i)?.let { web?.loadUrl(HOME + it) } }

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
        override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
            val to = r.url.toString(); if (to.startsWith(HOME)) return false
            // Only the app's own download page leaves the app, for the phone's browser.
            if (to.startsWith("https://github.com/" + getString(R.string.repo) + "/releases")) try { startActivity(Intent(Intent.ACTION_VIEW, r.url)) } catch (e: Exception) { toast("This device has no browser") }
            return true
        }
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
            "avatar" -> later("image/jpeg") { app.profiles.photo(app.profiles.all().firstOrNull { it.id == q("who") }?.id ?: app.profiles.current.id).inputStream() }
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

    private fun filter(q: (String) -> String) = Library.Filter(q("y"), q("r").toIntOrNull() ?: 0, q("d") == "1", q("nc") == "1", q("h") == "1", q("g").toIntOrNull() ?: 0, q("k"))
    private fun api(name: String, q: (String) -> String): String {
        app.ready.await(60, TimeUnit.SECONDS)
        val l = app.library
        return try {
            when (name) {
                "status" -> { app.refresh(); l.status() }
                "home" -> l.home()
                "genres" -> l.genres()
                "servers" -> app.servers.json()
                "list" -> l.list(q("cat"), q("sub"), q("sort"), q("page").toIntOrNull() ?: 0, filter(q))
                "random" -> l.random(q("cat"), filter(q), app.store.recent()) { app.about.similar(it) }
                "about" -> l.shown.byId[q("id")]?.let { app.about.of(it) } ?: "{}"
                "search" -> l.search(q("q"), q("cat"), (q("limit").toIntOrNull() ?: 60).coerceIn(1, 300), filter(q))
                "cards" -> l.cards(q("ids").split(','))
                "item" -> { PlayerActivity.warm(app); l.item(q("id")) ?: throw IOException("This title is no longer on the server.") }
                else -> "{}"
            }
        } catch (e: IOException) {
            val b = StringBuilder()
            Json.obj(b, "error", if (e.message?.startsWith("This title") == true) e.message else "The media server did not answer. Is the phone on your home Wi-Fi?"); b.toString()
        }
    }

    private val avatar get() = app.profiles.photo()
    private fun tell() { web?.evaluateJavascript("dispatchEvent(new Event('settingschange'))", null) }
    private fun pick(i: Intent, code: Int) { try { @Suppress("DEPRECATION") startActivityForResult(i, code) } catch (e: Exception) { android.widget.Toast.makeText(this, "This device has no app for that.", android.widget.Toast.LENGTH_LONG).show() } }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(code, result, data)
        val u = data?.data
        if (code == Gate.ASK) { app.gate.result(result == RESULT_OK); return }
        if (code == 12) { tell(); return }
        if (code == 13) { val t = data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull(); if (result == RESULT_OK && !t.isNullOrBlank()) web?.evaluateJavascript("dispatchEvent(new CustomEvent('voice',{detail:${org.json.JSONObject.quote(t)}}))", null); return }
        if (result != RESULT_OK || u == null) return
        if (code == 10) { if (!app.downloads.places.useFolder(u)) android.widget.Toast.makeText(this, "Android does not allow this folder. Pick or make another one.", android.widget.Toast.LENGTH_LONG).show(); tell() }
        if (code == 14) kotlin.concurrent.thread { val ok = try { contentResolver.openOutputStream(u, "wt")!!.use { it.write(Backup(app).write().toByteArray()) }; true } catch (e: Exception) { false }; runOnUiThread { toast(if (ok) "Backup saved" else "The backup could not be saved") } }
        if (code == 15) kotlin.concurrent.thread { val n = try { contentResolver.openInputStream(u)!!.use { val b = it.readBytes(); if (b.size > 40_000_000) 0 else Backup(app).read(String(b)) } } catch (e: Throwable) { 0 }; runOnUiThread { if (n > 0) { toast("Restored"); paint(); web?.loadUrl("$HOME/") } else toast("This is not a backup of this app") } }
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

    private fun toast(s: String) = android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show()
    private fun screenOff() = (getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)

    @Volatile private var tried: Source? = null
    inner class Bridge {
        @JavascriptInterface fun settings(): String {
            val d = app.downloads; val p = d.places; val places = org.json.JSONArray(); p.list().forEach { places.put(org.json.JSONObject().put("id", it.id).put("name", it.name).put("free", it.free)) }
            return app.settings.json().put("smart", if (app.store.anySmart()) "1" else "0").put("old", app.old).put("place", p.current).put("places", places).put("free", p.free()).put("wifi", d.wifiOnly).put("screenoff", screenOff()).put("version", app.version).put("safe", app.health.safe).put("tmdbready", getString(R.string.tmdb).isNotEmpty()).put("pictures", File(cacheDir, "pictures").listFiles()?.sumOf { it.length() } ?: 0L).toString()
        }
        @JavascriptInterface fun crop(x: Double, y: Double, part: Double) { kotlin.concurrent.thread { try { cut(x, y, part) } catch (e: Throwable) { }; runOnUiThread { tell() } } }
        @JavascriptInterface fun update(): String = app.updates.json()
        @JavascriptInterface fun set(key: String, value: String) {
            if (app.profiles.current.kids && key !in setOf("theme", "avatar", "name")) return
            if (key == "lock" && value == "1" && !app.gate.possible) { runOnUiThread { toast("Set a screen lock on this phone first") }; return }
            if (key == "lock" && value == "0" && app.settings.on("lock")) { runOnUiThread { app.gate.ask(this@MainActivity) { app.settings["lock"] = "0"; tell() } }; return }
            // Turned on only in the player, for one series at a time; off here is off for all of them.
            if (key == "smart") { if (value == "0") app.store.smartOff(); return }
            app.settings[key] = value
            when (key) { "theme" -> runOnUiThread { paint() }; "hidewatched" -> app.library.played(); "kidsanime" -> app.library.only = app.profiles.sections(); "alerts", "autoget" -> { Episodes.plan(app); if (value == "1") askNotifications() }; "night" -> app.downloads.wake(); "autodelete", "deleteafter" -> kotlin.concurrent.thread { app.downloads.expire() } }
        }
        /** Watchlist, watched marks and searches of this person. */
        @JavascriptInterface fun put(key: String, value: String) { val old = app.store.list("list").size; app.store.put(key, value); app.library.played(); if (key == "list" && app.store.list("list").size > old && app.settings.on("alerts")) askNotifications() }
        @JavascriptInterface fun profiles(): String = app.profiles.json()
        /** @return what went wrong, or empty */
        @JavascriptInterface fun person(what: String, a: String, b: String): String = when (what) {
            "add" -> app.profiles.add(a == "1").let { if (it.isEmpty()) "Set a PIN first, or remove a profile: eight is the most." else { app.settings.forPerson(it, "name", b); "" } }
            "remove" -> if (app.profiles.remove(a)) "" else "This profile is in use."
            "switch" -> if (app.profiles.switch(a, b)) { runOnUiThread { paint(); web?.loadUrl("$HOME/") }; "" } else "That is not the PIN."
            "pin" -> app.profiles.setPin(a, b)
            "unpin" -> app.profiles.dropPin()
            else -> ""
        }
        /** Servers: "use" and "remove" with an id, "save" for the one that was just tried. */
        @JavascriptInterface fun server(what: String, id: String): String {
            if (app.profiles.current.kids) return "Not in a kids profile."
            when (what) {
                "use" -> if (app.useServer(id)) runOnUiThread { web?.loadUrl("$HOME/") } else return "This server is in use already."
                "remove" -> { val was = app.servers.current.id == id; if (!app.removeServer(id)) return "This server cannot be removed."; if (was) runOnUiThread { web?.loadUrl("$HOME/") } }
                "save" -> { val s = tried ?: return "Check the server first."; tried = null; app.servers.put(s); app.useServer(s.id); runOnUiThread { web?.loadUrl("$HOME/") } }
            }
            return ""
        }
        /** Looks at a server and signs in. The answer comes as the event "servertry". */
        @JavascriptInterface fun serverTry(address: String, user: String, pass: String) {
            if (app.profiles.current.kids) return; tried = null
            kotlin.concurrent.thread(name = "servertry") {
                val o = org.json.JSONObject()
                try { val s = Emby.signIn(Emby.look(address), user, pass, app.servers.device); val n = Emby(s).count(); if (n == 0) throw Emby.Problem("${s.name} answers, but this user sees no films there."); tried = s; o.put("name", s.name).put("user", s.user).put("count", n).put("downloads", s.save).put("known", app.servers.all.any { it.id == s.id }) }
                catch (e: Emby.Problem) { o.put("error", e.message) } catch (e: Throwable) { o.put("error", "The server gave an answer that could not be read.") }
                runOnUiThread { web?.evaluateJavascript("dispatchEvent(new CustomEvent('servertry',{detail:${org.json.JSONObject.quote(o.toString())}}))", null) }
            }
        }
        /** The key goes one way: the pages can set it, never read it. */
        @JavascriptInterface fun tmdb(key: String): String { if (app.profiles.current.kids) return ""; val k = key.trim(); if (k.isNotEmpty() && !k.matches(Regex("[A-Za-z0-9._-]{20,600}"))) return "This does not look like a TMDB key."; app.settings["tmdb"] = k; File(cacheDir, "about2").listFiles()?.forEach { it.delete() }; return if (k.isEmpty()) "" else app.about.test() }
        /** @return "+" and how many were added, or what went wrong */
        @JavascriptInterface fun season(title: String, files: String): String { askNotifications(); return app.downloads.addAll(title, files.split(',')) }
        @JavascriptInterface fun act(what: String) { if (app.profiles.current.kids && what !in setOf("photo", "voice", "forgotpin")) return; when (what) {
            "voice" -> runOnUiThread { pick(Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH).putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Say the name of a film or series"), 13) }
            "backup" -> runOnUiThread { pick(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, "zinema-backup.json"), 14) }
            "restore" -> runOnUiThread { pick(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 15) }
            "forgotpin" -> runOnUiThread { if (!app.gate.possible) toast("This phone has no screen lock to prove it is you") else app.gate.ask(this@MainActivity) { app.profiles.forgetPin(); toast("The PIN is removed"); tell() } }
            "resetplayer" -> app.settings.resetPlayer()
            "sync" -> app.refresh(true)
            "safe" -> { app.health.drawNormally(); runOnUiThread { recreate() } }
            "update" -> app.updates.next()
            "skipupdate" -> app.updates.skip()
            "clearpictures" -> File(cacheDir, "pictures").listFiles()?.forEach { it.delete() }
            "clearhistory" -> { app.store.clear(); app.library.played() }
            "photo" -> runOnUiThread { pick(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), 11) }
            "folder" -> runOnUiThread { pick(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), 10) }
            "screenoff" -> runOnUiThread { @SuppressLint("BatteryLife") val i = if (screenOff()) Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS) else Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:$packageName")); pick(i, 12) }
        } }
        @JavascriptInterface fun state(): String = app.store.state()
        @JavascriptInterface fun forget(id: String) = app.store.forget(id)
        /** The first page stands: the opening may leave. */
        @JavascriptInterface fun ready() { runOnUiThread { intro?.let { it.waiting = false } } }
        @JavascriptInterface fun tv(): Boolean = app.isTv
        @JavascriptInterface fun wifiOnly(): Boolean = app.downloads.wifiOnly
        @JavascriptInterface fun setWifiOnly(on: Boolean) { app.downloads.wifiOnly = on }
        @JavascriptInterface fun downloads(): String { val v = app.library.shown; val all = app.library.only == null; return app.downloads.list { all || v.byId.containsKey(it) } }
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
        super.onResume(); web?.onResume(); if (web != null) app.updates.auto()
        if (wasAway) { wasAway = false; app.library.played(); app.refresh(); web?.evaluateJavascript("dispatchEvent(new Event('pordaback'))", null) }
    }
    override fun onDestroy() { app.updates.found = null; web?.let { frame.removeView(it); it.destroy() }; web = null; super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        intro?.let { it.leave(); return }; val w = web ?: return leaveApp()
        // The pages know the way: from a section of the bar it goes Home, not through every section seen before.
        w.evaluateJavascript("window.zback?zback():null") { r -> if (r == "null" && w.canGoBack()) w.goBack() else if (r != "true") askToLeave() }
    }
    private var backAt = 0L; private var backHint: android.widget.Toast? = null
    /** At Home one press is easily an accident: the app closes on a second one within two seconds. */
    private fun askToLeave() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (backAt != 0L && now - backAt < 2000) { backHint?.cancel(); leaveApp(); return }
        backAt = now; backHint = android.widget.Toast.makeText(this, "Press back again to exit", android.widget.Toast.LENGTH_SHORT).also { it.show() }
    }
    @Suppress("DEPRECATION") private fun leaveApp() { if (!isFinishing) super.onBackPressed() }
}
