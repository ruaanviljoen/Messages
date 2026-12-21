package org.fossify.messages.helpers

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Conversations the user just deleted or archived. A load of the message store that started before the change can
 * still hold them, so the inbox leaves them off, and the load does not save them, until a load that started after the
 * change has finished.
 */
object RemovedConversations {
    private val clock = AtomicLong()
    private val removed = ConcurrentHashMap<Long, Long>()

    /** Call before and after the change is saved, so that a load started in between does not count as after it. */
    fun mark(threadId: Long) {
        removed[threadId] = clock.incrementAndGet()
    }

    fun unmark(threadId: Long) {
        removed.remove(threadId)
    }

    operator fun contains(threadId: Long) = removed.containsKey(threadId)

    /** The time a load starts, to pass to [forgetBefore] once it has finished. */
    fun now(): Long = clock.incrementAndGet()

    fun forgetBefore(time: Long) {
        removed.values.removeIf { it < time }
    }
}
