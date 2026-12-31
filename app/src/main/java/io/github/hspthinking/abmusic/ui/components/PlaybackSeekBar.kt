package io.github.hspthinking.abmusic.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToLong

@Composable
internal fun PlaybackSeekBar(
    songId: String,
    duration: Long,
    position: Long,
    enabled: Boolean,
    label: String,
    description: String,
    onPreview: (Long?) -> Unit,
    onSeek: (String, Long) -> Unit,
    modifier: Modifier = Modifier,
    track: @Composable (Float) -> Unit = { LinearSeekTrack(it, enabled) },
) {
    val usable = enabled && duration > 0
    val fraction = if (duration > 0) (position.toDouble() / duration).toFloat().coerceIn(0f, 1f) else 0f
    val seek by rememberUpdatedState(onSeek)
    val preview by rememberUpdatedState(onPreview)
    fun toTime(value: Float) = (value.coerceIn(0f, 1f).toDouble() * duration).roundToLong()

    Box(
        modifier.height(48.dp)
            .semantics {
                contentDescription = label
                stateDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                if (!usable) disabled()
                else setProgress { requested ->
                    if (!requested.isFinite()) false
                    else { seek(songId, toTime(requested)); true }
                }
            }
            .onKeyEvent {
                if (!usable || it.type != KeyEventType.KeyDown) false
                else when (it.key) {
                    Key.DirectionLeft, Key.DirectionRight -> {
                        val delta = if (it.key == Key.DirectionLeft) -5_000L else 5_000L
                        seek(songId, (position + delta).coerceIn(0, duration))
                        true
                    }
                    else -> false
                }
            }
            .focusable(enabled = usable)
            .pointerInput(songId, usable, duration) {
                if (!usable) return@pointerInput
                val inset = 8.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val width = (size.width - 2 * inset).coerceAtLeast(1f)
                    fun time(x: Float) = toTime((x - inset) / width)
                    var dragging = false
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed || event.changes.count { it.pressed } > 1) break
                            if (!change.pressed) {
                                change.consume()
                                seek(songId, time(change.position.x))
                                break
                            }
                            val delta = change.position - down.position
                            if (!dragging && abs(delta.y) > viewConfiguration.touchSlop && abs(delta.y) > abs(delta.x)) break
                            if (dragging || abs(delta.x) > viewConfiguration.touchSlop) {
                                dragging = true
                                change.consume()
                                preview(time(change.position.x))
                            }
                        }
                    } finally {
                        preview(null)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) { track(fraction) }
    }
}

@Composable
private fun LinearSeekTrack(fraction: Float, enabled: Boolean) {
    val primary = MaterialTheme.colorScheme.primary
    val neutral = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(14.dp)) {
        val y = size.height / 2f
        val x = size.width * fraction
        drawLine(neutral, Offset(0f, y), Offset(size.width, y), 4.dp.toPx(), StrokeCap.Round)
        if (enabled) {
            drawLine(primary, Offset(0f, y), Offset(x, y), 4.dp.toPx(), StrokeCap.Round)
            drawCircle(primary, 6.dp.toPx(), Offset(x, y))
        }
    }
}
