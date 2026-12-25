package app.porda

import android.content.Intent
import com.sun.net.httpserver.HttpServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Several downloads at the same time, the others in line behind them; and the PIN. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 34], application = App::class)
class QueueTest {
    private fun run(most: Int): Pair<Int, List<String>> {
        val app = RuntimeEnvironment.getApplication() as App; assertTrue(app.ready.await(60, TimeUnit.SECONDS)); Thread.getAllStackTraces().keys.filter { it.name == "tidy" }.forEach { it.join(10_000) }
        val now = AtomicInteger(); val peak = AtomicInteger(); val order = Collections.synchronizedList(ArrayList<String>()); val data = ByteArray(200_000) { (it % 251).toByte() }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0); server.executor = Executors.newCachedThreadPool()
        server.createContext("/") { x ->
            val n = now.incrementAndGet(); peak.accumulateAndGet(n, ::maxOf); order.add(x.requestURI.path.drop(1)); val from = x.requestHeaders.getFirst("Range")?.substringAfter('=')?.substringBefore('-')?.toInt() ?: 0
            x.responseHeaders.add("Content-Range", "bytes $from-${data.size - 1}/${data.size}"); x.sendResponseHeaders(206, (data.size - from).toLong()); Thread.sleep(350); now.decrementAndGet(); x.responseBody.use { it.write(data, from, data.size - from) }
        }
        server.start()
        try {
            val d = app.downloads; d.wifiOnly = false; app.settings["parallel"] = most.toString(); val field = Downloads::class.java.getDeclaredField("all").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST") val all = field.get(d) as ArrayList<Download>
            for (i in 1..7) all.add(Download("f$i", "t", "Film $i", "", "http://127.0.0.1:${server.address.port}/f$i", File(d.places.phone, "f$i.mkv").path, data.size.toLong(), "queued"))
            val s = Robolectric.buildService(DownloadService::class.java, Intent()).create().startCommand(0, 1)
            val until = System.currentTimeMillis() + 25_000; while (JSONArray(d.list()).let { l -> (0 until l.length()).any { l.getJSONObject(it).getString("state") != "done" } } && System.currentTimeMillis() < until) Thread.sleep(50)
            val l = JSONArray(d.list()); assertEquals("all came", 7, (0 until l.length()).count { l.getJSONObject(it).getString("state") == "done" }); for (i in 1..7) assertArrayEquals(data, File(d.places.phone, "f$i.mkv").readBytes())
            s.destroy(); return Pair(peak.get(), order.toList())
        } finally { server.stop(0) }
    }
    @Test fun oneAfterTheOther() { val (peak, order) = run(1); assertEquals(1, peak); assertEquals((1..7).map { "f$it" }, order) }
    @Test fun fiveAndTheRestWaits() { val (peak, order) = run(5); assertEquals(5, peak); assertEquals((1..5).map { "f$it" }.toSet(), order.take(5).toSet()); assertEquals(setOf("f6", "f7"), order.drop(5).toSet()) }

    @Test fun pin() {
        val app = RuntimeEnvironment.getApplication() as App; val p = app.profiles
        for (x in listOf("123", "12345", "12a4", "")) assertNotEquals(x, "", p.setPin("", x)); assertFalse(p.hasPin); assertEquals("", p.setPin("", "1234")); assertTrue(p.right("1234"))
        val kid = p.add(true); assertTrue(p.switch(kid, "")); assertNotEquals("not from a kids profile", "", p.dropPin()); assertTrue(p.hasPin); assertTrue(p.switch(Profiles.MAIN, "1234")); assertEquals("", p.dropPin()); assertFalse(p.hasPin); assertFalse(JSONObject(p.json()).getBoolean("pin"))
        assertTrue(p.switch(kid, "")); assertTrue("without a PIN the way out is open", p.switch(Profiles.MAIN, "")); assertEquals("", p.setPin("", "9876"))
    }
}
