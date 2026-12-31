package io.github.hspthinking.abmusic.data.media

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import io.github.hspthinking.abmusic.BuildConfig
import io.github.hspthinking.abmusic.domain.waveform.PcmSample
import io.github.hspthinking.abmusic.domain.waveform.WAVEFORM_ALGORITHM_VERSION
import io.github.hspthinking.abmusic.domain.waveform.WaveformRms
import io.github.hspthinking.abmusic.domain.waveform.WaveformSamples
import io.github.hspthinking.abmusic.domain.waveform.waveformHeight
import io.github.hspthinking.abmusic.domain.waveform.waveformReference
import java.io.IOException
import java.nio.ByteBuffer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class WaveformGenerator(private val context: Context) {
    suspend fun analyze(uri: Uri, durationMs: Long, bins: Int): WaveformSamples? {
        if (uri.scheme != "content" || durationMs !in 1..Long.MAX_VALUE / 1000L) return null
        val scope = currentCoroutineContext()
        val deadline = SystemClock.elapsedRealtime() + 45_000L
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { index ->
                extractor.getTrackFormat(index).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            val input = extractor.getTrackFormat(trackIndex)
            val mime = input.getString(MediaFormat.KEY_MIME) ?: return null
            extractor.selectTrack(trackIndex)
            val origin = extractor.sampleTime.coerceAtLeast(0)
            val rms = WaveformRms(durationMs * 1000L, bins)
            var measured: PcmLayout? = null
            fun checkDeadline() {
                scope.ensureActive()
                if (SystemClock.elapsedRealtime() >= deadline) throw IOException("PCM analysis timeout")
            }

            if (mime == MediaFormat.MIMETYPE_AUDIO_RAW) {
                val layout = input.pcmLayout()
                measured = layout
                val raw = ByteBuffer.allocateDirect(sampleCapacity(input))
                while (true) {
                    checkDeadline()
                    if (extractor.sampleTrackIndex < 0) break
                    val pts = extractor.sampleTime
                    raw.clear()
                    val length = extractor.readSampleData(raw, 0)
                    if (length < 0) break
                    raw.position(0)
                    raw.limit(length)
                    rms.add(raw, pts - origin, layout.rate, layout.channels, layout.sample)
                    extractor.advance()
                }
            } else {
                val decoder = MediaCodec.createDecoderByType(mime)
                codec = decoder
                decoder.configure(input, null, null, 0)
                decoder.start()
                val info = MediaCodec.BufferInfo()
                var outputLayout: PcmLayout? = null
                var inputEnded = false
                while (true) {
                    checkDeadline()
                    if (!inputEnded) {
                        val slot = decoder.dequeueInputBuffer(5_000L)
                        if (slot >= 0) {
                            val data = checkNotNull(decoder.getInputBuffer(slot))
                            val pts = extractor.sampleTime
                            // Encoded priming samples may have a negative PTS. The track index signals EOS.
                            val length = if (extractor.sampleTrackIndex < 0) -1 else extractor.readSampleData(data, 0)
                            if (length < 0) {
                                decoder.queueInputBuffer(slot, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputEnded = true
                            } else {
                                decoder.queueInputBuffer(slot, 0, length, pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val slot = decoder.dequeueOutputBuffer(info, 5_000L)
                    if (slot == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        outputLayout = decoder.outputFormat.pcmLayout()
                    } else if (slot >= 0) {
                        try {
                            if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                                val layout = outputLayout ?: decoder.getOutputFormat(slot).pcmLayout()
                                val samples = checkNotNull(decoder.getOutputBuffer(slot)).duplicate()
                                samples.limit(info.offset + info.size)
                                samples.position(info.offset)
                                measured = layout
                                rms.add(samples, info.presentationTimeUs - origin, layout.rate, layout.channels, layout.sample)
                            }
                        } finally {
                            decoder.releaseOutputBuffer(slot, false)
                        }
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    }
                }
            }
            scope.ensureActive()
            val result = rms.finish() ?: return null
            if (BuildConfig.DEBUG) logSummary(result, measured)
            return result
        } finally {
            try { codec?.release() } finally { extractor.release() }
        }
    }

    private fun logSummary(data: WaveformSamples, pcm: PcmLayout?) {
        val rms = data.rms.sorted()
        val reference = waveformReference(data.rms)
        val heights = rms.map { waveformHeight(it, reference) }
        fun summarize(values: List<Float>) = listOf(
            values.first(), values[values.lastIndex * 5 / 100], values[values.lastIndex / 2],
            values[values.lastIndex * 95 / 100], values.last(),
        ).joinToString("/")
        Log.d("ABWaveform", "algorithm=$WAVEFORM_ALGORITHM_VERSION bins=${data.validBins}/${rms.size} " +
            "pcm=${pcm?.sample}:${pcm?.rate}:${pcm?.channels} " +
            "rms(min/p5/p50/p95/max)=${summarize(rms)} height=${summarize(heights)} " +
            "saturated=${heights.count { it >= 0.99f }}/${rms.size}")
    }

    private fun sampleCapacity(format: MediaFormat): Int =
        (if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0)
            .coerceIn(262_144, 4 * 1024 * 1024)

    private fun MediaFormat.pcmLayout(): PcmLayout {
        val encoding = if (containsKey(MediaFormat.KEY_PCM_ENCODING)) getInteger(MediaFormat.KEY_PCM_ENCODING)
            else AudioFormat.ENCODING_PCM_16BIT
        val sample = when (encoding) {
            AudioFormat.ENCODING_PCM_8BIT -> PcmSample.PCM8
            AudioFormat.ENCODING_PCM_16BIT -> PcmSample.PCM16
            AudioFormat.ENCODING_PCM_24BIT_PACKED -> PcmSample.PCM24
            AudioFormat.ENCODING_PCM_32BIT -> PcmSample.PCM32
            AudioFormat.ENCODING_PCM_FLOAT -> PcmSample.FLOAT
            else -> throw IOException("Unsupported PCM format")
        }
        return PcmLayout(getInteger(MediaFormat.KEY_SAMPLE_RATE), getInteger(MediaFormat.KEY_CHANNEL_COUNT), sample)
    }

    private data class PcmLayout(val rate: Int, val channels: Int, val sample: PcmSample)
}
