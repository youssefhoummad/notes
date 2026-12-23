package com.temzit.notes

import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * One serial background thread for every note write.
 *
 * Saves used to run on a fresh thread each: two quick saves could reach the
 * database out of order (the older snapshot winning), and a list reload could
 * read the table before the save it was waiting for had written. One thread
 * keeps writes in the order they were asked for, and a read that must see a
 * finished write queues behind it here too.
 */
object DbIo {
    private const val THREAD_NAME = "notes-db"

    private val exec = Executors.newSingleThreadExecutor { r ->
        Thread(r, THREAD_NAME).apply { isDaemon = true }
    }

    /** Queue [block]; returns at once. */
    fun submit(block: () -> Unit) {
        exec.execute(block)
    }

    /** Run [block] on the serial thread and wait for its result.
     *  Never call this from the serial thread itself (it would deadlock). */
    fun <T> await(block: () -> T): T = exec.submit(Callable { block() }).get()

    /** True when the caller already runs on the serial thread. */
    fun onSerialThread(): Boolean = Thread.currentThread().name == THREAD_NAME
}
