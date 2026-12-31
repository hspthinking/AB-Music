package io.github.hspthinking.abmusic.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hspthinking.abmusic.R
import io.github.hspthinking.abmusic.playback.PlaybackController
import io.github.hspthinking.abmusic.playback.PlaybackState
import io.github.hspthinking.abmusic.ui.components.PlaybackSeekBar
import io.github.hspthinking.abmusic.ui.components.SongArtwork
import io.github.hspthinking.abmusic.ui.library.clockTime

@Composable
fun MiniPlayer(state: PlaybackState, controller: PlaybackController, open: () -> Unit) {
    val song = state.song ?: return
    val seekable = state.canSeek && state.durationMs > 0
    var preview by remember(song.songId, seekable, state.durationMs) { mutableStateOf<Long?>(null) }
    val position = preview ?: state.positionMs
    val start = if (state.durationMs > 0) clockTime(position) else stringResource(R.string.unknown_time_short)
    val end = if (state.durationMs > 0) clockTime(state.durationMs) else stringResource(R.string.unknown_time_short)
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val detailLabel = stringResource(R.string.open_player_detail)
                Row(
                    Modifier.weight(1f).clickable(onClickLabel = detailLabel, onClick = open)
                        .semantics { contentDescription = detailLabel },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SongArtwork(song, Modifier.size(48.dp), uri = state.sourceUri)
                    Column(Modifier.weight(1f)) {
                        Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (state.ab.bMs != null) {
                    val abLabel = stringResource(if (state.ab.enabled) R.string.ab_badge_on else R.string.ab_badge_off)
                    Text(
                        stringResource(if (state.ab.enabled) R.string.ab_compact_on else R.string.ab_compact_off),
                        Modifier.padding(start = 4.dp).semantics { stateDescription = abLabel },
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                val playLabel = stringResource(playAction(state))
                IconButton(onClick = controller::toggle, modifier = Modifier.semantics { contentDescription = playLabel }) {
                    Text(if (state.playRequested) "Ⅱ" else "▶", style = MaterialTheme.typography.titleMedium)
                }
                val nextLabel = stringResource(R.string.next)
                IconButton(onClick = controller::next, enabled = state.canNext, modifier = Modifier.semantics { contentDescription = nextLabel }) {
                    Text("⏭", style = MaterialTheme.typography.titleMedium)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(start, style = MaterialTheme.typography.labelSmall)
                PlaybackSeekBar(
                    song.songId, state.durationMs, position, seekable,
                    stringResource(R.string.mini_seek), stringResource(R.string.seek_status, start, end),
                    { preview = it }, controller::seek, Modifier.weight(1f),
                )
                Text(end, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
