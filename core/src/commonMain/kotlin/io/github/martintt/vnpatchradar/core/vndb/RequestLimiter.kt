package io.github.martintt.vnpatchradar.core.vndb

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** Lets at most [maxRequests] through in any [window], and makes the others wait their turn. */
internal class RequestLimiter(
    private val maxRequests: Int,
    private val window: Duration,
    private val timeSource: TimeSource,
) {
    private val mutex = Mutex()
    private val recent = ArrayDeque<TimeMark>()

    suspend fun awaitTurn() =
        mutex.withLock {
            if (recent.size == maxRequests) {
                val wait = window - recent.removeFirst().elapsedNow()
                if (wait.isPositive()) delay(wait)
            }
            recent.addLast(timeSource.markNow())
        }
}
