package io.github.hspthinking.abmusic.playback

import android.app.Application
import android.content.ComponentName
import androidx.core.os.bundleOf
import androidx.lifecycle.AndroidViewModel
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import io.github.hspthinking.abmusic.ABMusicApplication
import io.github.hspthinking.abmusic.R
import io.github.hspthinking.abmusic.data.local.Song
import io.github.hspthinking.abmusic.ui.library.Notice

class PlaybackController(application: Application) : AndroidViewModel(application) {
    private val source = (application as ABMusicApplication).playback
    private val connection = MediaController.Builder(
        application,
        SessionToken(application, ComponentName(application, PlaybackService::class.java)),
    ).buildAsync()
    private var controller: MediaController? = null
    private val pending = ArrayDeque<(MediaController) -> Unit>()
    private var failed = false

    val state = source.state
    val notices = source.notices

    init {
        connection.addListener({
            controller = runCatching { connection.get() }.getOrNull()
            val client = controller
            if (client == null) {
                failed = true
                if (pending.isNotEmpty()) notifyDisconnected()
                pending.clear()
            } else {
                while (pending.isNotEmpty()) pending.removeFirst()(client)
            }
        }, application.mainExecutor)
    }

    fun select(songs: List<Song>, song: Song) = withController {
        it.sendCustomCommand(MusicCommand.SELECT.command, bundleOf(
            "song" to song.songId,
            "ids" to ArrayList(songs.map { row -> row.songId }),
        ))
    }

    fun queueItem(song: Song) = withController {
        it.sendCustomCommand(MusicCommand.QUEUE_ITEM.command, bundleOf("song" to song.songId))
    }

    fun cycleMode() = withController { it.sendCustomCommand(MusicCommand.CYCLE_MODE.command, android.os.Bundle.EMPTY) }

    fun toggle() = withController {
        if (state.value.playRequested) it.pause() else it.play()
    }

    fun previous() = withController { it.seekToPreviousMediaItem() }
    fun next() = withController { it.seekToNextMediaItem() }

    internal fun lyricPosition(songId: String): Long? {
        val client = controller ?: return null
        return if (client.isConnected && client.currentMediaItem?.mediaId == songId) client.currentPosition else null
    }

    fun seek(songId: String, time: Long) = withController {
        it.sendCustomCommand(MusicCommand.SEEK.command, bundleOf("song" to songId, "ms" to time))
    }

    fun mark(songId: String, pointA: Boolean, fineTime: Long? = null) = withController {
        val action = if (pointA) MusicCommand.AB_A else MusicCommand.AB_B
        it.sendCustomCommand(action.command, bundleOf("song" to songId, "fine" to (fineTime != null), "ms" to (fineTime ?: 0L)))
    }

    fun enableAb(songId: String, enabled: Boolean) = withController {
        it.sendCustomCommand(MusicCommand.AB_ENABLE.command, bundleOf("song" to songId, "enabled" to enabled))
    }

    fun clearAb(songId: String) = withController { it.sendCustomCommand(MusicCommand.AB_CLEAR.command, bundleOf("song" to songId)) }

    fun retryAbSave(songId: String) = withController { it.sendCustomCommand(MusicCommand.AB_RETRY.command, bundleOf("song" to songId)) }

    private fun withController(action: (MediaController) -> Unit) {
        val client = controller
        when {
            client?.isConnected == true -> action(client)
            failed || client != null -> notifyDisconnected()
            else -> pending.addLast(action)
        }
    }

    private fun notifyDisconnected() { source.mutableNotices.tryEmit(Notice(R.string.playback_disconnected)) }

    override fun onCleared() {
        pending.clear()
        MediaController.releaseFuture(connection)
    }
}
