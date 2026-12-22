package io.github.martintt.vnpatchradar.core.vndb

sealed class VndbException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    /** No answer, usually because the device is offline. */
    class Unreachable(
        cause: Throwable,
    ) : VndbException("VNDB could not be reached", cause)

    /** VNDB kept refusing requests because there were too many. */
    class Throttled : VndbException("VNDB is refusing requests for now")

    /** VNDB answered with an error or something this version cannot read. */
    class BadResponse(
        message: String,
        cause: Throwable? = null,
    ) : VndbException(message, cause)
}
