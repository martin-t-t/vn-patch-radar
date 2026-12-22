package io.github.martintt.vnpatchradar.core

import kotlin.time.Duration
import kotlin.time.Instant

/** False also when this is after [now], which means the device clock was changed. */
internal fun Instant.isFresh(
    now: Instant,
    maxAge: Duration,
): Boolean = now - this in Duration.ZERO..<maxAge
