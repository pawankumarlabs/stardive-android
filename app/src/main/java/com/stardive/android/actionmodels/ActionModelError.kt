package com.stardive.android.actionmodels

sealed class ActionModelError(override val message: String) : Exception(message) {
    data class RateLimited(val retryAfterSeconds: Double?, val reason: String) :
        ActionModelError("Rate limited: $reason")

    data class Http(val status: Int, val reason: String) :
        ActionModelError("HTTP $status: $reason")

    data class Network(val reason: String) :
        ActionModelError("Network error: $reason")

    data class BadReply(val reason: String) :
        ActionModelError("Bad reply: $reason")

    data class TimedOut(val seconds: Long) :
        ActionModelError("Timed out after ${seconds}s")
}
