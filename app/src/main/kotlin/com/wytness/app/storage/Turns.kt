package com.wytness.app.storage

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger

/** One upload at a time, with live recordings and contact links going ahead of older recordings. */
class Turns {
    private val lock = Mutex()
    private val waiting = AtomicInteger()
    /** True when something urgent is waiting. Long work checks this between files and gives way. */
    val wanted get() = waiting.get() > 0

    suspend fun <T> first(block: () -> T): T {
        waiting.incrementAndGet(); var started = false
        try { return lock.withLock { started = true; waiting.decrementAndGet(); block() } } finally { if (!started) waiting.decrementAndGet() }
    }
    suspend fun <T> later(block: () -> T): T = lock.withLock { block() }
}
