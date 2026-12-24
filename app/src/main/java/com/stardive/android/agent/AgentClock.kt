package com.stardive.android.agent

import kotlinx.coroutines.delay

interface AgentClock {
    fun nowMs(): Long
    suspend fun sleepMs(millis: Long)
}

class SystemClock : AgentClock {
    override fun nowMs(): Long = System.currentTimeMillis()
    override suspend fun sleepMs(millis: Long) {
        if (millis > 0) delay(millis)
    }
}
