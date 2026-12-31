package io.github.hspthinking.abmusic.ui.player

import android.content.Context
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.unit.dp
import io.github.hspthinking.abmusic.R
import io.github.hspthinking.abmusic.data.repository.CurrentLyrics
import io.github.hspthinking.abmusic.data.repository.LyricIssue
import io.github.hspthinking.abmusic.domain.lyrics.LyricGroup
import io.github.hspthinking.abmusic.domain.lyrics.activeLyric
import io.github.hspthinking.abmusic.domain.lyrics.activeWord
import io.github.hspthinking.abmusic.playback.PlaybackController
import io.github.hspthinking.abmusic.playback.PlaybackState
import io.github.hspthinking.abmusic.ui.library.LibraryViewModel
import kotlinx.coroutines.delay

internal class LocalLyricPicker : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input)
            .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}

@Composable
internal fun LyricsPanel(
    state: PlaybackState,
    current: CurrentLyrics?,
    library: LibraryViewModel,
    pick: (String) -> Unit,
    controller: PlaybackController,
    modifier: Modifier = Modifier,
    fullscreen: Boolean = false,
    expand: (() -> Unit)? = null,
) {
    val song = state.song ?: return
    val songId = song.songId
    val lyrics = current?.takeIf { it.songId == songId }
    val preference = lyrics?.preference
    val privateId = preference?.manualFileId
    val result = lyrics?.result
    val offset = preference?.userOffsetMs ?: 0L
    val timeline = lyrics?.timeline.orEmpty()
    var menu by remember(songId) { mutableStateOf(false) }
    var offsetOpen by rememberSaveable(songId) { mutableStateOf(false) }
    val more = stringResource(R.string.lyric_options)
    val expandLabel = stringResource(R.string.lyric_fullscreen)

    Surface(
        modifier,
        color = if (fullscreen) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                if (expand != null) {
                    IconButton(onClick = expand, modifier = Modifier.semantics { contentDescription = expandLabel }) {
                        Text("⤢", style = MaterialTheme.typography.titleLarge)
                    }
                }
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.semantics { contentDescription = more }) { Text("⋮") }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.choose_lrc)) },
                            onClick = { menu = false; pick(songId) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.lyric_clear_manual)) }, enabled = privateId != null,
                            onClick = { menu = false; library.clearManualLyrics(songId) },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.lyric_offset)) },
                            onClick = { menu = false; offsetOpen = true },
                        )
                    }
                }
            }
            val loaded = result
            val issue = loaded?.issue?.label()
            if (loaded == null) {
                Text(stringResource(R.string.lyric_loading), Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall)
            } else if (loaded.document == null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(issue ?: R.string.lyric_empty), Modifier.weight(1f).padding(start = 6.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = { pick(songId) }) { Text(stringResource(R.string.choose_lrc)) }
                }
            } else {
                if (timeline.isEmpty()) {
                    LazyColumn(Modifier.fillMaxSize(), userScrollEnabled = fullscreen) {
                        items(loaded.document.plain) { line ->
                            Text(
                                line, Modifier.fillMaxWidth().padding(vertical = if (fullscreen) 8.dp else 4.dp),
                                textAlign = TextAlign.Center,
                                style = if (fullscreen) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                } else {
                    key(songId) {
                        val position = lyricProgress(timeline, state, songId, controller)
                        TimedLyrics(timeline, position, state.durationMs, state.canSeek, fullscreen) {
                            controller.seek(songId, it)
                        }
                    }
                }
            }
        }
    }
    if (offsetOpen) LyricOffsetDialog(offset, { library.offsetLyrics(songId, it) }, { offsetOpen = false })
}

@Composable
private fun lyricProgress(
    timeline: List<LyricGroup>, state: PlaybackState, songId: String, controller: PlaybackController,
): Long {
    val hasWords = remember(timeline) { timeline.any { group -> group.captions.any { it.words.isNotEmpty() } } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val live by key(songId) {
        produceState<Long?>(null, state.playing, hasWords, lifecycle, controller) {
            value = null
            if (state.playing && hasWords) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                try {
                    while (true) {
                        value = controller.lyricPosition(songId)
                        delay(32)
                    }
                } finally {
                    value = null
                }
            }
        }
    }
    return if (state.playing && hasWords) live ?: state.positionMs else state.positionMs
}

@Composable
private fun TimedLyrics(
    groups: List<LyricGroup>, position: Long, duration: Long, canSeek: Boolean,
    fullscreen: Boolean, seek: (Long) -> Unit,
) {
    val active = activeLyric(groups, position)
    val scroll = rememberLazyListState()
    var following by remember { mutableStateOf(true) }
    LaunchedEffect(scroll, fullscreen) {
        if (fullscreen) scroll.interactionSource.interactions.collect {
            if (it is DragInteraction.Start) following = false
        }
    }
    LaunchedEffect(active, groups, following) {
        if (following) {
            if (active < 0) scroll.scrollToItem(0)
            else scroll.animateScrollToItem(active, -(scroll.layoutInfo.viewportSize.height / if (fullscreen) 3 else 4))
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (!following) TextButton(onClick = { following = true }) { Text(stringResource(R.string.lyric_follow)) }
        LazyColumn(
            Modifier.weight(1f), state = scroll, userScrollEnabled = fullscreen,
            contentPadding = PaddingValues(bottom = if (fullscreen) 72.dp else 0.dp),
        ) {
            itemsIndexed(groups, key = { _, group -> group.timeMs }) { index, group ->
                val hasText = group.captions.any { it.text.isNotBlank() }
                val highlighted = index == active && hasText
                val target = group.timeMs.coerceAtLeast(0)
                val actionable = canSeek && target <= duration && hasText
                Box(
                    Modifier.fillMaxWidth().heightIn(min = if (fullscreen) 48.dp else 36.dp)
                        .clickable(enabled = actionable) { following = true; seek(target) }
                        .semantics { if (highlighted) selected = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        lyricCaption(group, highlighted, position),
                        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = if (fullscreen) 8.dp else 4.dp),
                        textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = when {
                            highlighted && fullscreen -> MaterialTheme.typography.headlineSmall
                            highlighted -> MaterialTheme.typography.titleMedium
                            fullscreen -> MaterialTheme.typography.bodyLarge
                            else -> MaterialTheme.typography.bodyMedium
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun lyricCaption(group: LyricGroup, highlighted: Boolean, position: Long) = buildAnnotatedString {
    val color = MaterialTheme.colorScheme.primary
    for ((index, line) in group.captions.withIndex()) {
        if (index != 0) append('\n')
        val start = length
        append(line.text.ifBlank { " " })
        if (!highlighted || line.text.isBlank()) continue
        if (line.words.isEmpty()) {
            addStyle(SpanStyle(color = color), start, length)
        } else {
            val word = line.words.getOrNull(activeWord(line.words, position)) ?: continue
            addStyle(SpanStyle(color = color.copy(alpha = 0.77f)), start, start + word.endIndex)
            if (word.endMs == null || position < word.endMs) {
                addStyle(SpanStyle(color = color), start + word.startIndex, start + word.endIndex)
            }
        }
    }
}

@Composable
private fun LyricOffsetDialog(offset: Long, change: (Long?) -> Unit, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.lyric_offset)) },
        text = {
            Column {
                Text(stringResource(R.string.lyric_offset_value, offset / 1000.0), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.lyric_offset_help), style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(-500L, -100L, 100L, 500L).forEach { step ->
                        TextButton(onClick = { change(step) }) {
                            Text(stringResource(R.string.lyric_offset_value, step / 1000.0))
                        }
                    }
                    TextButton(onClick = { change(null) }) { Text(stringResource(R.string.lyric_reset_offset)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.confirm)) } },
    )
}

private fun LyricIssue.label() = when (this) {
    LyricIssue.MANUAL_UNAVAILABLE -> R.string.lyric_manual_unavailable
    LyricIssue.AMBIGUOUS -> R.string.lyric_ambiguous
    LyricIssue.UNREADABLE -> R.string.lyric_unreadable
    LyricIssue.DENIED -> R.string.lyric_denied
    LyricIssue.FORMAT -> R.string.lyric_format_error
    LyricIssue.TOO_LARGE -> R.string.lyric_too_large
}
