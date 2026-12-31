package io.github.hspthinking.abmusic.ui.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hspthinking.abmusic.ABMusicApplication
import io.github.hspthinking.abmusic.R
import io.github.hspthinking.abmusic.data.repository.SeekbarStyle
import io.github.hspthinking.abmusic.domain.waveform.columnRms
import io.github.hspthinking.abmusic.domain.waveform.waveformHeight
import io.github.hspthinking.abmusic.domain.waveform.waveformReference
import io.github.hspthinking.abmusic.playback.PlaybackState
import io.github.hspthinking.abmusic.ui.components.PlaybackSeekBar
import io.github.hspthinking.abmusic.ui.library.clockTime

@Composable
internal fun DetailSeek(state: PlaybackState, style: SeekbarStyle, seek: (String, Long) -> Unit, compact: Boolean = false) {
    val song = state.song ?: return
    val duration = state.durationMs
    val canSeek = duration > 0 && state.canSeek
    val uri = state.sourceUri
    val app = LocalContext.current.applicationContext as ABMusicApplication
    val frames by app.waveformScheduler.frames.collectAsStateWithLifecycle()
    val peaks = frames[song.songId]?.takeIf {
        style == SeekbarStyle.WAVEFORM && canSeek && uri != null && it.matches(song, uri, duration)
    }?.rms
    var preview by remember(song.songId, duration, canSeek) { mutableStateOf<Long?>(null) }
    val position = preview ?: state.positionMs
    val positionLabel = clockTime(position)
    val durationLabel = if (duration > 0) clockTime(duration) else stringResource(R.string.unknown_duration)

    fun fraction(ms: Long): Float = (ms.toDouble() / duration).toFloat().coerceIn(0f, 1f)
    val a = if (canSeek) state.ab.aMs?.let(::fraction) else null
    val b = if (canSeek) state.ab.bMs?.let(::fraction) else null
    Column(Modifier.fillMaxWidth()) {
        if (!compact && a != null) BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 6.dp).height(28.dp)) {
            val usable = (maxWidth - 12.dp).coerceAtLeast(0.dp)
            Text("A", Modifier.offset(x = usable * a), style = MaterialTheme.typography.labelSmall)
            if (b != null) Text(
                "B", Modifier.offset(x = usable * b, y = if (b - a < 0.055f) 13.dp else 0.dp),
                style = MaterialTheme.typography.labelSmall,
            )
        }
        PlaybackSeekBar(
            song.songId, duration, position, canSeek, stringResource(R.string.detail_seek),
            stringResource(R.string.seek_status, positionLabel, durationLabel), { preview = it }, seek,
            Modifier.fillMaxWidth(),
        ) { current ->
            key(song.songId, uri) {
                if (compact && a != null) {
                    BoxWithConstraints(Modifier.fillMaxWidth().height(46.dp)) {
                        val usable = (maxWidth - 12.dp).coerceAtLeast(0.dp)
                        DetailTrack(peaks, current, a, b, state.ab.enabled, canSeek, Modifier.align(Alignment.BottomCenter), 30.dp)
                        Text("A", Modifier.offset(x = usable * a), style = MaterialTheme.typography.labelSmall)
                        if (b != null) {
                            val bx = (usable * b).coerceAtLeast(usable * a + 10.dp).coerceAtMost(usable)
                            Text("B", Modifier.offset(x = bx), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                } else DetailTrack(peaks, current, a, b, state.ab.enabled, canSeek)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(positionLabel)
            Text(durationLabel)
        }
    }
}

@Composable
private fun DetailTrack(
    peaks: FloatArray?, progress: Float, a: Float?, b: Float?, abEnabled: Boolean, seekable: Boolean,
    modifier: Modifier = Modifier, height: Dp = 38.dp,
) {
    val inactive = MaterialTheme.colorScheme.outlineVariant
    val active = MaterialTheme.colorScheme.primary
    val abMark = if (abEnabled) active else MaterialTheme.colorScheme.onSurfaceVariant
    val abFill = active.copy(alpha = if (abEnabled) 0.22f else 0.09f)
    val tall = peaks != null
    val reference = remember(peaks) { peaks?.let(::waveformReference) ?: 1f }
    val waveformAlpha by animateFloatAsState(
        if (tall) 1f else 0f, animationSpec = tween(durationMillis = 180), label = "waveform opacity",
    )
    Canvas(modifier.fillMaxWidth().height(height).testTag(if (tall) "waveform-track" else "linear-track")) {
        val middle = size.height / 2f
        if (a != null && b != null) drawRect(
            abFill, topLeft = Offset(size.width * a, 0f), size = Size(size.width * (b - a), size.height),
        )
        val linearAlpha = if (peaks == null) 1f else 1f - waveformAlpha
        if (linearAlpha > 0f) {
            drawLine(inactive.copy(alpha = linearAlpha), Offset(0f, middle), Offset(size.width, middle), 5.dp.toPx(), StrokeCap.Round)
            if (progress > 0f) drawLine(
                active.copy(alpha = linearAlpha), Offset(0f, middle), Offset(size.width * progress, middle),
                4.dp.toPx(), StrokeCap.Round,
            )
        }
        if (peaks != null && waveformAlpha > 0f) {
            val count = (size.width / 4.dp.toPx()).toInt().coerceIn(1, peaks.size)
            val step = size.width / count
            val stroke = (step * 0.53f).coerceAtMost(2.5.dp.toPx())
            for (column in 0 until count) {
                val from = column * peaks.size / count
                val end = (column + 1) * peaks.size / count
                val height = waveformHeight(columnRms(peaks, from, end), reference)
                val x = (column + 0.5f) * step
                val extent = maxOf(0.7.dp.toPx(), height * (middle - 2.dp.toPx()))
                val color = if (x <= progress * size.width) active else inactive
                drawLine(color.copy(alpha = waveformAlpha), Offset(x, middle - extent), Offset(x, middle + extent), stroke, StrokeCap.Round)
            }
        }
        for (point in listOfNotNull(a, b)) {
            val x = (size.width * point).coerceIn(0.5.dp.toPx(), (size.width - 0.5.dp.toPx()).coerceAtLeast(0.5.dp.toPx()))
            drawLine(abMark, Offset(x, 0f), Offset(x, size.height), 1.5.dp.toPx(), StrokeCap.Round)
        }
        if (seekable) drawCircle(active, (4f + 1.5f * linearAlpha).dp.toPx(), Offset(size.width * progress, middle))
    }
}
