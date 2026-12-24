package com.stardive.android.agent

import com.stardive.android.protocol.Observation
import com.stardive.android.protocol.PhoneControl
import com.stardive.android.protocol.ScreenElement

interface ScreenSettling {
    suspend fun waitUntilSettled(phone: PhoneControl, clock: AgentClock)

    suspend fun settledLook(phone: PhoneControl, clock: AgentClock): Observation {
        waitUntilSettled(phone, clock)
        return phone.observe(includeImage = true)
    }
}

/**
 * Waits for two consecutive element lists to match using cheap tree-only polls,
 * then captures a single screenshot once settled (saves 1-3 redundant screenshots per step).
 */
class ElementListSettling(
    private val timeoutMs: Long = 700L,
    private val pollIntervalMs: Long = 70L,
) : ScreenSettling {

    override suspend fun waitUntilSettled(phone: PhoneControl, clock: AgentClock) {
        val deadline = clock.nowMs() + timeoutMs
        var previous: List<ScreenElement>? = null
        while (clock.nowMs() + pollIntervalMs <= deadline) {
            clock.sleepMs(pollIntervalMs)
            val current = phone.observe(includeImage = false).elements
            if (current == previous) return
            previous = current
        }
    }

    override suspend fun settledLook(phone: PhoneControl, clock: AgentClock): Observation {
        waitUntilSettled(phone, clock)
        return phone.observe(includeImage = true)
    }
}
