package io.github.hspthinking.abmusic.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hspthinking.abmusic.R
import io.github.hspthinking.abmusic.data.repository.CurrentLyrics
import io.github.hspthinking.abmusic.playback.PlaybackController
import io.github.hspthinking.abmusic.playback.PlaybackState
import io.github.hspthinking.abmusic.ui.components.PlaybackSeekBar
import io.github.hspthinking.abmusic.ui.library.LibraryViewModel
import io.github.hspthinking.abmusic.ui.library.clockTime

@Composable
internal fun FullscreenLyrics(
    state: PlaybackState,
    lyrics: CurrentLyrics?,
    library: LibraryViewModel,
    controller: PlaybackController,
    pick: (String) -> Unit,
    back: () -> Unit,
    openQueue: () -> Unit,
    snack: SnackbarHostState,
) {
    Scaffold(
        modifier = Modifier.testTag("fullscreen-lyrics"),
        topBar = { PlayerBackBar(back) },
        snackbarHost = { SnackbarHost(snack) },
    ) { padding ->
        val song = state.song
        if (song == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.no_current_song))
            }
        } else {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(song.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                LyricsPanel(
                    state, lyrics, library, pick, controller,
                    Modifier.weight(1f).fillMaxWidth(), fullscreen = true,
                )
                FullscreenTransport(state, controller)
                PlayerTransport(state, controller, openQueue)
            }
        }
    }
}

@Composable
private fun FullscreenTransport(state: PlaybackState, controller: PlaybackController) {
    val id = state.song?.songId ?: return
    val duration = state.durationMs
    var preview by remember(id, duration) { mutableStateOf<Long?>(null) }
    val position = preview ?: state.positionMs
    val positionLabel = clockTime(position)
    val durationLabel = if (duration > 0) clockTime(duration) else stringResource(R.string.unknown_duration)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(positionLabel, style = MaterialTheme.typography.labelLarge)
        Text(
            stringResource(if (state.ab.enabled) R.string.lyric_ab_on else R.string.lyric_ab_off),
            style = MaterialTheme.typography.labelMedium,
            color = if (state.ab.enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(durationLabel, style = MaterialTheme.typography.labelLarge)
    }
    PlaybackSeekBar(
        id, duration, position, state.canSeek, stringResource(R.string.lyric_seek),
        stringResource(R.string.seek_status, positionLabel, durationLabel), { preview = it }, controller::seek,
        Modifier.fillMaxWidth(),
    )
}
