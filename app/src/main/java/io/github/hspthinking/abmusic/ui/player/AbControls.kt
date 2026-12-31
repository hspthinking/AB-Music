package io.github.hspthinking.abmusic.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hspthinking.abmusic.R
import io.github.hspthinking.abmusic.domain.abloop.parseAbTime
import io.github.hspthinking.abmusic.playback.AbSaveStatus
import io.github.hspthinking.abmusic.playback.PlaybackController
import io.github.hspthinking.abmusic.playback.PlaybackState
import io.github.hspthinking.abmusic.ui.library.clockTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AbControls(
    state: PlaybackState, controller: PlaybackController, compact: Boolean = false, separateActions: Boolean = false,
) {
    val songId = state.song?.songId ?: return
    val range = state.ab
    var editPoint by rememberSaveable(songId) { mutableStateOf<String?>(null) }
    val switchLabel = stringResource(if (range.enabled) R.string.ab_badge_on else R.string.ab_badge_off)
    val canClear = range.aMs != null || state.abIssue == R.string.ab_range_changed
    val markA: @Composable () -> Unit = { AbActionIcon("A+", R.string.ab_set_a, state.canSeek) { controller.mark(songId, true) } }
    val markB: @Composable () -> Unit = {
        AbActionIcon("B+", R.string.ab_set_b, state.canSeek && range.aMs != null) { controller.mark(songId, false) }
    }
    val clear: @Composable () -> Unit = { AbActionIcon("×", R.string.ab_clear, canClear) { controller.clearAb(songId) } }
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
            Row(
                Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.ab_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    if (range.enabled) stringResource(R.string.ab_priority) else "",
                    Modifier.weight(1f).padding(horizontal = 4.dp),
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Switch(
                    checked = range.enabled,
                    enabled = state.canSeek && range.bMs != null,
                    onCheckedChange = { controller.enableAb(songId, it) },
                    modifier = Modifier.semantics { contentDescription = switchLabel },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                AbTimeButton("A", pointTime(range.aMs), state.canSeek, compact, Modifier.weight(1f)) { editPoint = "A" }
                if (compact && !separateActions) markA()
                AbTimeButton("B", pointTime(range.bMs), state.canSeek && range.aMs != null, compact, Modifier.weight(1f)) {
                    editPoint = "B"
                }
                if (compact && !separateActions) {
                    markB()
                    clear()
                }
            }
            if (compact && separateActions) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                markA()
                markB()
                clear()
            }
            if (!compact) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FilledTonalButton(onClick = { controller.mark(songId, true) }, enabled = state.canSeek,
                    modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)) {
                    Text(stringResource(R.string.ab_set_a), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                FilledTonalButton(onClick = { controller.mark(songId, false) }, enabled = state.canSeek && range.aMs != null,
                    modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)) {
                    Text(stringResource(R.string.ab_set_b), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = { controller.clearAb(songId) }, enabled = canClear,
                    contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text(stringResource(R.string.ab_clear), maxLines = 1)
                }
            }
            val a = range.aMs
            val b = range.bMs
            val explanation = state.abIssue ?: when {
                !state.canSeek -> R.string.ab_unseekable
                a == null -> R.string.ab_set_a_first
                b == null -> R.string.ab_need_range
                else -> null
            }
            val saveLabel = when (state.abSave) {
                AbSaveStatus.NONE -> null
                AbSaveStatus.SAVING -> R.string.ab_saving
                AbSaveStatus.SAVED -> R.string.ab_saved
                AbSaveStatus.TEMPORARY -> R.string.ab_temporary
                AbSaveStatus.FAILED -> R.string.ab_save_failed
            }
            val interval = if (a != null && b != null) stringResource(R.string.ab_interval, fineTime(b - a)) else null
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val status = explanation?.let { stringResource(it) } ?: interval
                status?.let { Text(it, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall) }
                saveLabel?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
                if (state.abSave == AbSaveStatus.FAILED) {
                    TextButton(onClick = { controller.retryAbSave(songId) }) { Text(stringResource(R.string.retry_save)) }
                }
            }
        }
    }

    val point = editPoint
    if (point != null) {
        val pointA = point == "A"
        val original = (if (pointA) range.aMs else range.bMs) ?: state.positionMs
        var input by rememberSaveable(songId, point) { mutableStateOf(fineTime(original, 3)) }
        var invalid by remember { mutableStateOf(false) }
        ModalBottomSheet(onDismissRequest = { editPoint = null }) {
            Column(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(stringResource(R.string.ab_fine_title, point), style = MaterialTheme.typography.headlineSmall)
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; invalid = false },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.ab_time_format)) },
                    singleLine = true,
                    isError = invalid,
                    supportingText = if (invalid) ({ Text(stringResource(R.string.ab_invalid_time)) }) else null,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(-1000L to "−1 s", -100L to "−0.1 s", 100L to "+0.1 s", 1000L to "+1 s").forEach { (delta, label) ->
                        FilledTonalButton(onClick = {
                            val parsed = parseAbTime(input)
                            if (parsed == null) invalid = true else {
                                input = fineTime((parsed.coerceAtMost(Long.MAX_VALUE - 1000) + delta).coerceAtLeast(0), 3)
                                invalid = false
                            }
                        }) { Text(label) }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val parsed = parseAbTime(input)
                        if (parsed == null) invalid = true else {
                            controller.mark(songId, pointA, parsed)
                            editPoint = null
                        }
                    }) { Text(stringResource(R.string.confirm)) }
                    TextButton(onClick = { editPoint = null }) { Text(stringResource(R.string.cancel)) }
                }
            }
        }
    }
}

@Composable
private fun AbTimeButton(point: String, time: String, enabled: Boolean, compact: Boolean, modifier: Modifier, action: () -> Unit) {
    val label = stringResource(if (point == "A") R.string.ab_a_time else R.string.ab_b_time, time)
    val target = if (compact) modifier.semantics { contentDescription = label } else modifier
    TextButton(action, target, enabled, contentPadding = PaddingValues(horizontal = 2.dp)) {
        if (compact) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(point, style = MaterialTheme.typography.labelSmall)
                Text(time, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun AbActionIcon(text: String, label: Int, enabled: Boolean, action: () -> Unit) {
    val description = stringResource(label)
    IconButton(action, Modifier.size(48.dp).semantics { contentDescription = description }, enabled) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun pointTime(ms: Long?) = ms?.let { fineTime(it) } ?: stringResource(R.string.ab_unset)

internal fun fineTime(ms: Long, places: Int = 1): String =
    if (places == 3) "%s.%03d".format(java.util.Locale.ROOT, clockTime(ms), ms % 1000)
    else "%s.%d".format(java.util.Locale.ROOT, clockTime(ms), ms % 1000 / 100)
