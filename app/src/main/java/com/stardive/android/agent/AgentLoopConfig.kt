package com.stardive.android.agent

data class AgentLoopConfig(
    val maxActions: Int = 25,
    val maxModelCalls: Int = 12,
    val confirmationSeconds: Int = 3,
    val outcomePauseMs: Long = 650L,
    val correctionWindowMs: Long = 5000L,
    val glanceFreshnessMs: Long = 1200L,
    val settling: ScreenSettling = ElementListSettling(),
    val startsWhileSpeaking: Boolean = true,
    val maxEarlyModelCalls: Int = 8,
    val earlyLookLifetimeMs: Long = 2500L,
    val maxTapsTogether: Int = 8,
    val tapGatherPauseMs: Long = 20L,
)
