package io.github.hspthinking.abmusic.playback

import androidx.core.net.toUri
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import io.github.hspthinking.abmusic.R
import io.github.hspthinking.abmusic.data.local.PlaybackSnapshot
import io.github.hspthinking.abmusic.data.repository.MusicSettings
import io.github.hspthinking.abmusic.data.repository.SettingsRepository
import io.github.hspthinking.abmusic.domain.abloop.AbEdit
import io.github.hspthinking.abmusic.domain.abloop.AbProblem
import io.github.hspthinking.abmusic.domain.abloop.AbRange
import io.github.hspthinking.abmusic.domain.abloop.AbResult
import io.github.hspthinking.abmusic.domain.abloop.editAb
import io.github.hspthinking.abmusic.ui.library.Notice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
internal class PlaybackCoordinator(
    private val player: ExoPlayer,
    private val repository: PlaybackRepository,
    private val snapshots: SnapshotStore,
    settingsRepository: SettingsRepository,
    private val state: PlaybackStateSource,
    private val scope: CoroutineScope,
) : Player.Listener {
    private val operations = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private var tracks = emptyMap<String, Track>()
    private var queue = PlayQueue()
    private var current: Track? = null
    private var uri: String? = null
    private var mode = PlayMode.ORDER
    private var error: Int? = null
    private var generation = 0L
    private var ticker: Job? = null
    private var closed = false
    private val loopEngine = AbLoopEngine(player)
    private var settings = MusicSettings()
    private var ab = AbRange()
    private var rememberedEnabled = false
    private var abSave = AbSaveStatus.NONE
    private var abIssue: Int? = null
    private var pendingEntry: Entry? = null

    private var lastCheckpoint = 0L
    private var checkpointErrorReported = false

    private data class Entry(val play: Boolean, val position: Long?)

    var onStateChanged: () -> Unit = {}

    init {
        player.addListener(this)
        scope.launch {
            try {
                settings = settingsRepository.settings.first()
                restore()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                notice(R.string.snapshot_read_failed)
            }
            for (operation in operations) {
                try {
                    operation()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    notice(R.string.playback_operation_failed)
                    publish()
                }
            }
        }
        scope.launch {
            settingsRepository.settings.collect { preferences ->
                enqueue {
                    val rememberChanged = settings.rememberAb != preferences.rememberAb
                    settings = preferences
                    if (rememberChanged) current?.let { track ->
                        val hadTemporary = ab.aMs != null && abSave == AbSaveStatus.TEMPORARY
                        if (preferences.rememberAb) {
                            readAb(track)
                            if (pendingEntry == null) {
                                validateAb()
                                applyAbPosition(if (ab.enabled && !ab.contains(player.currentPosition)) ab.aMs else null)
                            }
                            if (hadTemporary) notice(R.string.ab_temporary_discarded)
                        } else {
                            abSave = if (ab.aMs != null) AbSaveStatus.TEMPORARY else AbSaveStatus.NONE
                        }
                        publish()
                    }
                }
            }
        }
    }

    fun select(ids: List<String>, songId: String) = enqueue {
        if (current?.id == songId && error == null) return@enqueue
        val ordered = ids.distinct()
        val available = repository.tracks(ordered)
        val selected = available[songId]
        if (selected == null) {
            notice(R.string.song_unavailable)
            return@enqueue
        }
        tracks = available
        queue = PlayQueue(ordered.filter { it in tracks }).reshuffle(songId)
        open(selected, start = true)
    }

    fun jumpTo(songId: String) = enqueue {
        val track = tracks[songId] ?: return@enqueue
        if (current?.id != songId || error != null) open(track, start = true)
    }

    fun skip(offset: Int) = enqueue { move(offset) }

    fun cycleMode() = enqueue {
        mode = PlayMode.entries[(mode.ordinal + 1) % PlayMode.entries.size]
        if (mode == PlayMode.SHUFFLE) current?.id?.let { queue = queue.reshuffle(it) }
        publish()
        saveSnapshot()
    }

    fun playWhenReady(play: Boolean) = enqueue {
        val track = current ?: return@enqueue
        val entry = pendingEntry
        when {
            entry != null -> pendingEntry = entry.copy(play = play)
            !play -> player.pause()
            error != null || player.playbackState == Player.STATE_IDLE -> open(
                repository.tracks(listOf(track.id))[track.id] ?: track,
                start = true,
                restoredPosition = if (error == null) player.currentPosition else null,
            )
            else -> {
                val position = player.currentPosition
                if (ab.enabled && !ab.contains(position)) applyAbPosition(ab.aMs)
                else if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                player.play()
            }
        }
        publish()
    }

    fun stop() = enqueue {
        saveSnapshot()
        pendingEntry = null
        loopEngine.replace(null, AbRange())
        player.pause()
        player.stop()
        publish()
    }

    fun seek(positionMs: Long, songId: String? = current?.id) {
        val token = generation
        enqueue {
            if (songId == current?.id && token == generation && pendingEntry == null &&
                player.isCurrentMediaItemSeekable && player.duration > 0
            ) {
                val position = positionMs.coerceIn(0, player.duration)
                val target = ab.clamp(position)
                player.seekTo(target)
                if (target != position) notice(R.string.ab_seek_clamped)
                publish()
                saveSnapshot()
            }
        }
    }

    fun edit(songId: String, edit: AbEdit) {
        val token = generation
        enqueue {
            if (token != generation || current?.id != songId) return@enqueue
            val position = player.currentPosition
            val result = editAb(ab, edit, player.duration, pendingEntry == null && player.isCurrentMediaItemSeekable, position, settings.jumpToA)
            when (result) {
                is AbResult.Rejected -> notice(result.problem.message())
                is AbResult.Changed -> {
                    ab = result.range
                    abIssue = null
                    if (result.writesEnabled) rememberedEnabled = ab.enabled
                    applyAbPosition(result.jumpTo)
                    if (settings.rememberAb) persistAb(songId)
                    else {
                        abSave = if (ab.aMs != null) AbSaveStatus.TEMPORARY else AbSaveStatus.NONE
                        publish()
                    }
                }
            }
        }
    }

    fun retryAbSave(songId: String) {
        val token = generation
        enqueue {
            if (token == generation && current?.id == songId && settings.rememberAb && abSave == AbSaveStatus.FAILED) persistAb(songId)
        }
    }

    private suspend fun persistAb(songId: String) {
        val source = uri
        if (source == null && ab.aMs != null) return
        abSave = AbSaveStatus.SAVING
        publish()
        abSave = try {
            repository.saveAb(songId, source.orEmpty(), ab, player.duration, rememberedEnabled)
            if (ab.aMs == null) AbSaveStatus.NONE else AbSaveStatus.SAVED
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            notice(R.string.ab_save_failed)
            AbSaveStatus.FAILED
        }
        publish()
    }

    private suspend fun readAb(track: Track) {
        ab = AbRange()
        rememberedEnabled = false
        abSave = AbSaveStatus.NONE
        abIssue = null
        if (!settings.rememberAb) return
        val stored = try {
            repository.savedAb(track.id)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            abIssue = R.string.ab_read_failed
            return
        } ?: return
        val (saved, matches) = stored
        if (!matches) {
            abIssue = R.string.ab_range_changed
            return
        }
        ab = AbRange(saved.aMs, saved.bMs, saved.enabled && settings.restoreEnabled)
        rememberedEnabled = saved.enabled
        abSave = AbSaveStatus.SAVED
    }

    private fun validateAb() {
        if (ab.aMs != null && (!player.isCurrentMediaItemSeekable || !ab.validFor(player.duration))) {
            ab = AbRange()
            rememberedEnabled = false
            abSave = AbSaveStatus.NONE
            abIssue = R.string.ab_range_changed
            loopEngine.replace(null, AbRange())
        }
    }

    private fun applyAbPosition(position: Long?) {
        loopEngine.replace(null, AbRange())
        if (position != null) player.seekTo(position)
        loopEngine.replace(current?.id, ab)
    }

    private suspend fun move(offset: Int) {
        val track = current ?: return
        val next = queue.neighbor(track.id, offset, mode)?.let(tracks::get) ?: return
        open(next, start = player.playWhenReady || player.playbackState == Player.STATE_ENDED)
    }

    private suspend fun restore() {
        val stored = snapshots.load()
        val snapshot = stored.snapshot ?: return
        val original = stored.queue.map { it.songId }
        val candidates = repository.tracks(original)
        val readable = repository.readableTracks(candidates.values)
        tracks = candidates.filterKeys { it in readable }
        val available = original.filter { it in tracks }
        if (available.size != original.size) notice(R.string.snapshot_missing)
        val previous = snapshot.currentSongId
        val selected = (previous?.let(tracks::get) ?: available.firstOrNull()?.let(tracks::get)) ?: return
        mode = PlayMode.entries.firstOrNull { it.name == snapshot.ordinaryRepeatMode }
            ?: if (snapshot.shuffleEnabled) PlayMode.SHUFFLE else PlayMode.ORDER
        val shuffled = stored.queue.sortedBy { it.shuffleIndex }.map { it.songId }.filter { it in tracks }
        queue = PlayQueue(available, shuffled)
        open(selected, start = false, restoredPosition = snapshot.positionMs.takeIf { previous == selected.id }, knownUri = readable[selected.id])
    }

    private suspend fun open(track: Track, start: Boolean, restoredPosition: Long? = null, knownUri: String? = null) {
        generation++
        pendingEntry = null
        loopEngine.replace(null, AbRange())
        player.pause()
        val source = knownUri ?: repository.readableSource(track)
        readAb(track)
        current = track
        uri = source
        error = null
        if (source == null) {
            player.clearMediaItems()
            error = R.string.song_unavailable
            notice(R.string.song_unavailable)
            publish()
            return
        }
        val song = track.song
        pendingEntry = Entry(start, restoredPosition)
        player.setMediaItem(MediaItem.Builder()
            .setMediaId(song.songId)
            .setUri(source.toUri())
            .setMediaMetadata(MediaMetadata.Builder().setTitle(song.title).setArtist(song.artist).setAlbumTitle(song.album).build())
            .build())
        player.prepare()
        publish()
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (closed) return
        val entry = pendingEntry
        if (entry != null && player.playbackState == Player.STATE_READY) {
            pendingEntry = null
            validateAb()
            val startPosition = ab.initialPosition(entry.position, player.duration)
            applyAbPosition(startPosition.takeIf { it != 0L })
            if (entry.play) this.player.play()
            saveSnapshot()
        } else if (entry == null &&
            (events.contains(Player.EVENT_TIMELINE_CHANGED) || events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)) &&
            player.playbackState == Player.STATE_READY
        ) {
            validateAb()
        }
        if (events.contains(Player.EVENT_POSITION_DISCONTINUITY)) loopEngine.afterSeek()
        else loopEngine.sync()
        if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED) && player.playbackState == Player.STATE_ENDED) {
            val token = generation
            enqueue {
                val track = current
                if (track != null && token == generation && player.playWhenReady && player.playbackState == Player.STATE_ENDED) {
                    when {
                        loopEngine.atEnd() -> Unit
                        mode == PlayMode.ONE -> player.seekTo(0)
                        queue.neighbor(track.id, 1, mode) != null -> move(1)
                        mode == PlayMode.LIST -> player.seekTo(0)
                        else -> player.pause()
                    }
                    publish()
                }
            }
        }
        if (player.isPlaying && ticker == null) {
            ticker = scope.launch {
                while (true) {
                    delay(200)
                    publish(refreshSession = false)
                    if (SystemClock.elapsedRealtime() - lastCheckpoint >= 5_000) saveSnapshot()
                }
            }
        } else if (!player.isPlaying) {
            ticker?.cancel()
            ticker = null
        }
        publish()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (!playWhenReady) saveSnapshot()
    }

    override fun onPlayerError(error: PlaybackException) {
        pendingEntry = null
        loopEngine.replace(null, AbRange())
        this.error = R.string.playback_failed
        player.pause()
        notice(R.string.playback_failed)
        publish()
    }

    private fun publish(refreshSession: Boolean = true) {
        if (closed) return
        val track = current
        val matches = track != null && player.currentMediaItem?.mediaId == track.id
        state.mutableState.value = PlaybackState(
            song = track?.song,
            sourceUri = uri,
            queue = queue.order(mode).mapNotNull { tracks[it]?.song },
            positionMs = if (matches) player.currentPosition.coerceAtLeast(0) else 0,
            durationMs = if (matches) player.duration.coerceAtLeast(0) else 0,
            canSeek = matches && pendingEntry == null && player.duration > 0 && player.isCurrentMediaItemSeekable,
            playing = matches && player.isPlaying,
            playRequested = pendingEntry?.play ?: (matches && player.playWhenReady),
            loading = pendingEntry != null || (matches && player.playbackState == Player.STATE_BUFFERING),
            canPrevious = track != null && queue.neighbor(track.id, -1, mode) != null,
            canNext = track != null && queue.neighbor(track.id, 1, mode) != null,
            mode = mode,
            error = error,
            ab = ab,
            abSave = abSave,
            abIssue = abIssue,
        )
        if (refreshSession) onStateChanged()
    }

    private fun notice(message: Int) { state.mutableNotices.tryEmit(Notice(message)) }

    private fun saveSnapshot() {
        val track = current ?: return
        if (closed || pendingEntry != null || track.id != player.currentMediaItem?.mediaId) return
        lastCheckpoint = SystemClock.elapsedRealtime()
        snapshots.save(
            PlaybackSnapshot(
                currentSongId = track.id,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                ordinaryRepeatMode = mode.name,
                shuffleEnabled = mode == PlayMode.SHUFFLE,
                updatedAt = System.currentTimeMillis(),
            ),
            queue,
        ) { saved ->
            scope.launch {
                if (!saved && !checkpointErrorReported) notice(R.string.snapshot_save_failed)
                checkpointErrorReported = !saved
            }
        }
    }

    private fun enqueue(operation: suspend () -> Unit) {
        if (!closed) operations.trySend(operation)
    }

    fun close() {
        saveSnapshot()
        closed = true
        player.removeListener(this)
        ticker?.cancel()
        loopEngine.close()
        operations.close()
        state.mutableState.value = PlaybackState()
    }
}

private fun AbProblem.message() = when (this) {
    AbProblem.UNAVAILABLE -> R.string.ab_unseekable
    AbProblem.SET_A_FIRST -> R.string.ab_set_a_first
    AbProblem.A_OUT_OF_RANGE -> R.string.ab_a_out_of_range
    AbProblem.B_BEFORE_A -> R.string.ab_b_before_a
    AbProblem.TOO_SHORT -> R.string.ab_too_short
    AbProblem.B_AFTER_END -> R.string.ab_b_after_end
    AbProblem.NEED_RANGE -> R.string.ab_need_range
}
