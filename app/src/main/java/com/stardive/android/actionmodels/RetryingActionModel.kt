package com.stardive.android.actionmodels

import com.stardive.android.protocol.ActionModel
import com.stardive.android.protocol.ModelEvent
import com.stardive.android.protocol.ModelRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Retries transient errors before the first action has been emitted.
 */
class RetryingActionModel(
    private val wrapped: ActionModel,
    private val maxAttempts: Int = 2,
    private val initialDelayMs: Long = 350L,
) : ActionModel {
    override val name: String get() = wrapped.name

    override fun actions(forRequest: ModelRequest): Flow<ModelEvent> = flow {
        var attempt = 0
        var lastError: Throwable? = null
        while (attempt < maxAttempts) {
            attempt++
            var emittedAction = false
            try {
                wrapped.actions(forRequest).collect { event ->
                    if (event is ModelEvent.ActionEvent) emittedAction = true
                    emit(event)
                }
                return@flow
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                lastError = e
                if (emittedAction || !isRetryable(e) || attempt >= maxAttempts) {
                    throw e
                }
                val delayMs = when (e) {
                    is ActionModelError.RateLimited -> ((e.retryAfterSeconds ?: 1.0) * 1000.0).toLong().coerceIn(200L, 4000L)
                    else -> initialDelayMs * attempt
                }
                delay(delayMs)
            }
        }
        throw lastError ?: ActionModelError.Network("Unknown error")
    }

    private fun isRetryable(e: Throwable): Boolean = when (e) {
        is ActionModelError.RateLimited -> true
        is ActionModelError.Http -> e.status in 500..599 || e.status == 408
        is ActionModelError.Network -> true
        is ActionModelError.TimedOut -> true
        else -> false
    }
}

/**
 * Tries [primary] first; if it fails before emitting any action, switches to [fallback].
 */
class FallbackActionModel(
    private val primary: ActionModel,
    private val fallback: ActionModel,
) : ActionModel {
    override val name: String get() = "${primary.name} → ${fallback.name}"

    override fun actions(forRequest: ModelRequest): Flow<ModelEvent> = flow {
        var emittedAction = false
        try {
            primary.actions(forRequest).collect { event ->
                if (event is ModelEvent.ActionEvent) emittedAction = true
                emit(event)
            }
            return@flow
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            if (emittedAction) throw e
            fallback.actions(forRequest).collect { emit(it) }
        }
    }
}
