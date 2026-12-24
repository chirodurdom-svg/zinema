package app.porda

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.concurrent.thread

/** A phone gives an app 256 MB or less: reading everything again, next to a loaded list, has to fit. */
class MemoryTest {
    @Test fun fullSyncFitsAPhone() {
        val from = File("src/main/assets/library"); val d = File("build/tmp-mem"); d.deleteRecursively(); from.copyRecursively(d)
        val lib = Library(d); lib.load(); val r = Runtime.getRuntime(); var top = 0L; var on = true
        val broken = java.util.Collections.synchronizedList(ArrayList<String>()); Thread.setDefaultUncaughtExceptionHandler { t, e -> broken.add("${t.name}: $e") }
        System.gc(); println("limit ${r.maxMemory() / 1000000} MB, list alone ${(r.totalMemory() - r.freeMemory()) / 1000000} MB")
        val w = thread { while (on) { top = maxOf(top, r.totalMemory() - r.freeMemory()); Thread.sleep(20) } }
        val t = System.currentTimeMillis(); try { lib.sync(true) } catch (e: Throwable) { broken.add("sync: $e") }
        on = false; w.join(); println("sync ${System.currentTimeMillis() - t} ms, highest ${top / 1000000} MB, titles ${lib.state.titles.size}, error '${lib.error}', broken $broken")
        assertTrue(broken.toString(), broken.isEmpty()); assertEquals("", lib.error); d.deleteRecursively()
    }
}
