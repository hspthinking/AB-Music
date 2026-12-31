package io.github.hspthinking.abmusic.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.hspthinking.abmusic.R
import io.github.hspthinking.abmusic.playback.PlayMode
import io.github.hspthinking.abmusic.playback.PlaybackController
import io.github.hspthinking.abmusic.playback.PlaybackState

@Composable
internal fun PlayerTransport(state: PlaybackState, controller: PlaybackController, openQueue: () -> Unit) {
    val (modeIcon, modeLabel) = when (state.mode) {
        PlayMode.ORDER -> ControlIcon.ORDER to R.string.mode_order
        PlayMode.LIST -> ControlIcon.REPEAT to R.string.mode_list
        PlayMode.ONE -> ControlIcon.REPEAT_ONE to R.string.mode_one
        PlayMode.SHUFFLE -> ControlIcon.SHUFFLE to R.string.mode_shuffle
    }
    val playIcon = when {
        state.error != null -> ControlIcon.RETRY
        state.playRequested -> ControlIcon.PAUSE
        else -> ControlIcon.PLAY
    }
    Row(
        Modifier.fillMaxWidth().testTag("player-transport"),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            IconButton(onClick = controller::cycleMode) { Glyph(modeIcon, modeLabel) }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            IconButton(onClick = controller::previous, enabled = state.canPrevious) { Glyph(ControlIcon.PREVIOUS, R.string.previous) }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            FilledIconButton(onClick = controller::toggle, modifier = Modifier.size(48.dp)) { Glyph(playIcon, playAction(state)) }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            IconButton(onClick = controller::next, enabled = state.canNext) { Glyph(ControlIcon.NEXT, R.string.next) }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            IconButton(onClick = openQueue, enabled = state.queue.isNotEmpty()) { Glyph(ControlIcon.QUEUE, R.string.queue) }
        }
    }
}

private enum class ControlIcon { PREVIOUS, PLAY, PAUSE, NEXT, ORDER, REPEAT, REPEAT_ONE, SHUFFLE, QUEUE, RETRY }

@Composable
private fun Glyph(icon: ControlIcon, label: Int) {
    val description = stringResource(label)
    val color = LocalContentColor.current
    Canvas(Modifier.size(24.dp).semantics { contentDescription = description }) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float = 1.8f) =
                drawLine(color, Offset(x1, y1), Offset(x2, y2), width, StrokeCap.Round)
            fun arrow(x: Float, y: Float, right: Boolean) {
                val stem = if (right) x - 3f else x + 3f
                line(stem, y - 3f, x, y)
                line(stem, y + 3f, x, y)
            }
            fun triangle(from: Float, to: Float) {
                drawPath(Path().apply {
                    moveTo(from, 5f); lineTo(to, 12f); lineTo(from, 19f); close()
                }, color)
            }
            fun repeatArrows() {
                val outline = Path().apply {
                    moveTo(4f, 10f); lineTo(4f, 6f); lineTo(20f, 6f)
                    moveTo(20f, 14f); lineTo(20f, 18f); lineTo(4f, 18f)
                }
                drawPath(outline, color, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                arrow(20f, 6f, true)
                arrow(4f, 18f, false)
            }
            when (icon) {
                ControlIcon.PREVIOUS -> { line(5f, 5f, 5f, 19f, 2.2f); triangle(19f, 7f) }
                ControlIcon.NEXT -> { line(19f, 5f, 19f, 19f, 2.2f); triangle(5f, 17f) }
                ControlIcon.PLAY -> triangle(8f, 19f)
                ControlIcon.PAUSE -> { line(9f, 6f, 9f, 18f, 3.2f); line(15f, 6f, 15f, 18f, 3.2f) }
                ControlIcon.ORDER -> {
                    line(4f, 6f, 13f, 6f); line(4f, 12f, 20f, 12f); arrow(20f, 12f, true); line(4f, 18f, 13f, 18f)
                }
                ControlIcon.REPEAT -> repeatArrows()
                ControlIcon.REPEAT_ONE -> {
                    repeatArrows()
                    line(10.5f, 11f, 12.5f, 9.5f, 1.4f); line(12.5f, 9.5f, 12.5f, 15f, 1.4f)
                }
                ControlIcon.SHUFFLE -> {
                    line(4f, 6f, 7f, 6f); line(7f, 6f, 17f, 18f); line(17f, 18f, 20f, 18f); arrow(20f, 18f, true)
                    line(4f, 18f, 7f, 18f); line(7f, 18f, 10f, 14.5f)
                    line(14f, 9.5f, 17f, 6f); line(17f, 6f, 20f, 6f); arrow(20f, 6f, true)
                }
                ControlIcon.QUEUE -> {
                    line(4f, 5f, 20f, 5f); line(4f, 11f, 20f, 11f); line(4f, 17f, 13f, 17f)
                    drawPath(Path().apply { moveTo(16f, 14f); lineTo(21f, 18f); lineTo(16f, 22f); close() }, color)
                }
                ControlIcon.RETRY -> {
                    drawArc(color, 36f, 276f, false, Offset(5f, 5f),
                        androidx.compose.ui.geometry.Size(14f, 14f), style = Stroke(1.8f, cap = StrokeCap.Round))
                    line(18.5f, 3f, 18.5f, 8.5f); line(18.5f, 8.5f, 13f, 8.5f)
                }
            }
        }
    }
}
