package io.github.hspthinking.abmusic.playback

import io.github.hspthinking.abmusic.data.local.MusicDatabase
import io.github.hspthinking.abmusic.data.local.PlaybackSnapshot
import io.github.hspthinking.abmusic.data.local.QueueItem
import androidx.room.withTransaction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

internal data class SavedPlayback(val snapshot: PlaybackSnapshot?, val queue: List<QueueItem>)

internal class SnapshotStore(private val database: MusicDatabase) {
    private val dao = database.music()
    private val operations = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private var lastQueue: List<QueueItem>? = null

    init {
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            for (operation in operations) operation()
        }
    }

    suspend fun load(): SavedPlayback {
        val result = CompletableDeferred<SavedPlayback>()
        operations.send {
            try {
                result.complete(database.withTransaction { SavedPlayback(dao.snapshot(), dao.queue()) })
            } catch (error: Exception) {
                result.completeExceptionally(error)
            }
        }
        return result.await()
    }

    fun save(snapshot: PlaybackSnapshot, queue: PlayQueue, report: (Boolean) -> Unit) {
        operations.trySend {
            val shuffledIndices = queue.shuffled.withIndex().associate { it.value to it.index }
            val items = queue.original.mapIndexed { index, song ->
                QueueItem(index, song, shuffledIndices[song] ?: index)
            }
            try {
                database.withTransaction {
                    if (items != lastQueue) {
                        dao.clearQueue()
                        dao.upsertQueue(items)
                    }
                    dao.upsertSnapshot(snapshot)
                }
                lastQueue = items
                report(true)
            } catch (_: Exception) {
                report(false)
            }
        }
    }
}
