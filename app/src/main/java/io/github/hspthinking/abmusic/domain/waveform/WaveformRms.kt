package io.github.hspthinking.abmusic.domain.waveform

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow
import kotlin.math.sqrt

internal const val WAVEFORM_ALGORITHM_VERSION = 2
internal const val WAVEFORM_BINS = 1024
private const val SILENCE_RMS = 0.00001f

internal enum class PcmSample(val bytes: Int) {
    PCM8(1), PCM16(2), PCM24(3), PCM32(4), FLOAT(4);

    fun read(buffer: ByteBuffer): Float {
        val sample = when (this) {
            PCM8 -> ((buffer.get().toInt() and 0xff) - 128) / 128f
            PCM16 -> buffer.short / 32768f
            PCM24 -> {
                val bits = (buffer.get().toInt() and 0xff) or ((buffer.get().toInt() and 0xff) shl 8) or
                    (buffer.get().toInt() shl 16)
                bits / 8388608f
            }
            PCM32 -> buffer.int / 2147483648f
            FLOAT -> buffer.float
        }
        return if (sample.isFinite()) sample.coerceIn(-1f, 1f) else 0f
    }
}

internal data class WaveformSamples(val rms: FloatArray, val validBins: Int)

internal class WaveformRms(private val durationUs: Long, bins: Int) {
    init { require(durationUs > 0 && bins > 0) }

    private val energy = DoubleArray(bins)
    private val counts = LongArray(bins)

    fun add(samples: ByteBuffer, startUs: Long, rate: Int, channels: Int, format: PcmSample) {
        require(rate in 1..768_000 && channels in 1..64)
        val input = samples.slice().order(ByteOrder.LITTLE_ENDIAN)
        val frames = input.remaining() / (format.bytes * channels)
        val sampleUs = 1_000_000.0 / rate
        for (frame in 0 until frames) {
            val time = startUs + frame * sampleUs
            var squared = 0.0
            repeat(channels) {
                val sample = format.read(input).toDouble()
                squared += sample * sample
            }
            if (time >= 0.0 && time < durationUs) {
                val bin = (time * counts.size / durationUs).toInt().coerceAtMost(counts.lastIndex)
                energy[bin] += squared
                counts[bin] += channels.toLong()
            }
        }
    }

    fun finish(): WaveformSamples? {
        val valid = counts.count { it > 0 }
        if (valid == 0) return null
        return WaveformSamples(
            FloatArray(counts.size) { if (counts[it] == 0L) 0f else sqrt(energy[it] / counts[it]).toFloat() },
            valid,
        )
    }
}

internal fun waveformReference(rms: FloatArray): Float {
    val audible = rms.filter { it > SILENCE_RMS }.sorted()
    return if (audible.isEmpty()) 1f else audible[(audible.lastIndex * 95) / 100]
}

internal fun columnRms(rms: FloatArray, from: Int, endExclusive: Int): Float {
    var energy = 0.0
    for (index in from until endExclusive) {
        val bin = rms[index].toDouble()
        energy += bin * bin
    }
    return sqrt(energy / (endExclusive - from)).toFloat()
}

internal fun waveformHeight(rms: Float, reference: Float): Float {
    if (rms <= SILENCE_RMS) return 0f
    val ratio = rms / reference
    return if (ratio <= 1f) 0.88f * ratio.pow(0.67f) else 0.88f + 0.12f * (1f - 1f / ratio)
}
