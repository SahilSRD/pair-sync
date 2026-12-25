package com.pairsync.app.service

import android.content.Context
import android.util.Log
import com.pairsync.app.data.local.OfflineActivityQueue
import com.pairsync.app.data.remote.ActivityInsertRow
import com.pairsync.app.data.remote.NonRetryableHttpException
import com.pairsync.app.data.remote.SupabaseProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Drains durable SQLite queues ([OfflineActivityQueue]) to Supabase in FIFO order.
 *
 * Uses a single [flushMutex] so concurrent callers (foreground service loop, live receivers,
 * connectivity callback, manual refresh) never upload the same queued item twice.
 */
object ActivityQueueFlusher {

    private const val TAG = "ActivityQueueFlusher"
    private val flushMutex = Mutex()
    private val letterDeleteMutex = Mutex()

    /** Uploads pending activity entries. Returns count uploaded. */
    suspend fun flushActivities(context: Context): Int = withContext(Dispatchers.IO) {
        val api = SupabaseProvider.restOrNull() ?: return@withContext 0
        val queue = OfflineActivityQueue.get(context)

        flushMutex.withLock {
            var uploaded = 0
            while (true) {
                val batch = queue.peekActivities(limit = 30)
                if (batch.isEmpty()) break

                var stoppedOnTransientError = false
                for (item in batch) {
                    try {
                        api.insertActivity(
                            ActivityInsertRow(
                                user_id = item.userId,
                                pair_code = item.pairCode,
                                type = item.type,
                                title = item.title,
                                body = item.body
                            )
                        )
                        queue.removeActivity(item.localId)
                        uploaded++
                    } catch (error: NonRetryableHttpException) {
                        Log.w(TAG, "Dropping rejected activity ${item.localId}: ${error.statusCode}", error)
                        queue.removeActivity(item.localId)
                    } catch (error: Exception) {
                        Log.w(TAG, "Transient failure flushing activity ${item.localId}; will retry", error)
                        queue.recordActivityFailure(item.localId)
                        stoppedOnTransientError = true
                        break
                    }
                }
                if (stoppedOnTransientError) break
            }
            uploaded
        }
    }

    /** Retries pending permanent deletions of secret letters dismissed while offline. */
    suspend fun flushLetterDeletes(context: Context): Int = withContext(Dispatchers.IO) {
        val api = SupabaseProvider.restOrNull() ?: return@withContext 0
        val queue = OfflineActivityQueue.get(context)

        letterDeleteMutex.withLock {
            val pending = queue.peekPendingLetterDeletes()
            var deleted = 0
            for ((letterId, pairCode) in pending) {
                try {
                    api.deleteSecretLetter(letterId, pairCode)
                    queue.removePendingLetterDelete(letterId)
                    deleted++
                } catch (error: NonRetryableHttpException) {
                    // 404/4xx means the row is already gone or rejected permanently.
                    Log.w(TAG, "Dropping letter delete $letterId: ${error.statusCode}", error)
                    queue.removePendingLetterDelete(letterId)
                } catch (error: Exception) {
                    Log.w(TAG, "Retrying letter delete $letterId later", error)
                    break
                }
            }
            deleted
        }
    }
}
