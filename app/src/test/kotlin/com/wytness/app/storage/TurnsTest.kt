package com.wytness.app.storage

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class TurnsTest {
    /** An old backlog of 50 files, 10 ms each, that offers to give way between files. */
    private fun CoroutineScope.backlog(t: Turns, log: MutableList<String>) = launch(Dispatchers.IO) {
        var i = 0
        while (!t.later { while (i < 50) { Thread.sleep(10); synchronized(log) { log += "old" }; i++; if (t.wanted) return@later false }; true }) Unit
    }

    @Test fun `a new recording goes ahead of an old backlog, which still finishes`() = runBlocking {
        val t = Turns(); val log = mutableListOf<String>(); val old = backlog(t, log)
        delay(100); t.first { synchronized(log) { log += "new" } }; old.join()
        assertTrue("waited behind ${log.indexOf("new")} files", log.indexOf("new") < 40)
        assertEquals(50, log.count { it == "old" }); assertFalse(t.wanted)
    }
    @Test fun `giving up while waiting does not leave the backlog paused`() = runBlocking {
        val t = Turns(); val busy = launch(Dispatchers.IO) { t.later { Thread.sleep(300) } }
        delay(50); assertNull(withTimeoutOrNull(50) { t.first { "never" } })
        assertFalse(t.wanted); busy.join(); assertEquals("ok", t.first { "ok" })
    }
    @Test fun `a failure frees the turn`() = runBlocking {
        val t = Turns(); assertTrue(runCatching { t.first { error("x") } }.isFailure); assertFalse(t.wanted); assertEquals(1, t.later { 1 })
    }
    @Test fun `never two at once`() = runBlocking {
        val t = Turns(); var inside = 0; var most = 0
        (1..40).map { n -> launch(Dispatchers.IO) { val b = { inside++; most = maxOf(most, inside); Thread.sleep(2); inside-- }; if (n % 2 == 0) t.first(b) else t.later(b) } }.joinAll()
        assertEquals(1, most)
    }
}
