package io.github.hspthinking.abmusic.data.repository

import io.github.hspthinking.abmusic.data.local.LyricPreference
import io.github.hspthinking.abmusic.data.local.MusicDao
import io.github.hspthinking.abmusic.data.local.SongSource
import io.github.hspthinking.abmusic.domain.lyrics.LyricGroup
import io.github.hspthinking.abmusic.playback.PlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

internal data class CurrentLyrics(
    val songId: String,
    val preference: LyricPreference?,
    val choices: LyricChoices?,
    val result: LyricLoad? = choices?.select(preference?.preferredSource),
    val timeline: List<LyricGroup> = result?.document?.timeline(preference?.userOffsetMs ?: 0L).orEmpty(),
)

@OptIn(ExperimentalCoroutinesApi::class)
internal class LyricsSession(
    scope: CoroutineScope, playback: StateFlow<PlaybackState>, dao: MusicDao, repository: LyricsRepository,
) {
    private val refresh = MutableStateFlow(0)
    val current = playback.map { state ->
        state.song?.let { Target(it.songId, it.fileName, state.sourceUri) }
    }.distinctUntilChanged().flatMapLatest { target ->
        if (target == null) return@flatMapLatest flowOf(null)
        val preferences = repository.preferences(target.id).distinctUntilChanged()
        val sources = dao.observeAvailableSources(target.id).distinctUntilChanged()
        val requests = combine(sources, preferences.map { it?.manualFileId }.distinctUntilChanged(), refresh, ::Request)
        val reads = requests.flatMapLatest { request ->
            flow {
                emit(Read(request.manualId, null))
                emit(Read(request.manualId, repository.candidates(target.fileName, request.sources, target.uri, request.manualId)))
            }
        }
        combine(preferences, reads) { preference, read ->
            CurrentLyrics(target.id, preference, read.choices.takeIf { read.manualId == preference?.manualFileId })
        }
    }.stateIn(scope, SharingStarted.Eagerly, null)

    fun recheck() = refresh.update { it + 1 }

    private data class Target(val id: String, val fileName: String, val uri: String?)
    private data class Request(val sources: List<SongSource>, val manualId: String?, val refresh: Int)
    private data class Read(val manualId: String?, val choices: LyricChoices?)
}
