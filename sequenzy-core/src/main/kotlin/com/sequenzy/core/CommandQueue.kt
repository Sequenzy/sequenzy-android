package com.sequenzy.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Serializes fire-and-forget facade commands (`identify`, `track`, `reset`,
 * `report`) with awaited reads and fetches (`fetchCards`, `fetchMessages`,
 * `fetchPlacements`, ...) so calls execute one at a time in call order.
 */
class SequenzyCommandQueue(
    private val scope: CoroutineScope,
    private val onError: (Exception) -> Unit = {},
) {
    private val commands = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (command in commands) {
                try {
                    command()
                } catch (error: Exception) {
                    // Only the SDK's own shutdown ends the loop; a cancellation
                    // thrown by app code (e.g. the token provider) must not
                    // stop every later command.
                    if (error is CancellationException && !isActive) throw error
                    onError(error)
                }
            }
        }
    }

    fun enqueue(command: suspend () -> Unit) {
        commands.trySend(command)
    }

    suspend fun <T> enqueueAndAwait(operation: suspend () -> T): T {
        val result = CompletableDeferred<T>()
        commands.trySend {
            try {
                result.complete(operation())
            } catch (error: Throwable) {
                result.completeExceptionally(error)
                if (error is Error || (error is CancellationException && !scope.isActive)) throw error
            }
        }
        return result.await()
    }
}
