package io.github.hspthinking.abmusic.playback

import io.github.hspthinking.abmusic.data.local.Song
import io.github.hspthinking.abmusic.data.local.SongSource
import io.github.hspthinking.abmusic.domain.abloop.AbRange
import io.github.hspthinking.abmusic.ui.library.Notice
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

enum class PlayMode { ORDER, LIST, ONE, SHUFFLE }
enum class AbSaveStatus { NONE, SAVING, SAVED, TEMPORARY, FAILED }

data class PlaybackState(
    val song: Song? = null,
    val sourceUri: String? = null,
    val queue: List<Song> = emptyList(),
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val canSeek: Boolean = false,
    val playing: Boolean = false,
    val playRequested: Boolean = false,
    val loading: Boolean = false,
    val canPrevious: Boolean = false,
    val canNext: Boolean = false,
    val mode: PlayMode = PlayMode.ORDER,
    val error: Int? = null,
    val ab: AbRange = AbRange(),
    val abSave: AbSaveStatus = AbSaveStatus.NONE,
    val abIssue: Int? = null,
)

class PlaybackStateSource {
    internal val mutableState = MutableStateFlow(PlaybackState())
    internal val mutableNotices = MutableSharedFlow<Notice>(extraBufferCapacity = 16)
    val state: kotlinx.coroutines.flow.StateFlow<PlaybackState> get() = mutableState
    val notices: kotlinx.coroutines.flow.SharedFlow<Notice> get() = mutableNotices
}

internal data class Track(val song: Song, val sources: List<SongSource>) {
    val id: String get() = song.songId
}

internal data class PlayQueue(
    val original: List<String> = emptyList(),
    val shuffled: List<String> = emptyList(),
) {
    fun order(mode: PlayMode) = if (mode == PlayMode.SHUFFLE) shuffled else original

    fun neighbor(current: String, offset: Int, mode: PlayMode): String? {
        val active = order(mode)
        val index = active.indexOf(current)
        if (index < 0) return null
        val target = index + offset
        return if (mode == PlayMode.LIST && active.size > 1) active[Math.floorMod(target, active.size)]
        else active.getOrNull(target)
    }

    fun reshuffle(current: String): PlayQueue =
        copy(shuffled = listOf(current).filter { it in original } + original.filterNot { it == current }.shuffled())
}
