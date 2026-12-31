package io.github.hspthinking.abmusic.domain.waveform

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WaveformTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun binsFollowPtsAndAverageChannelEnergyWithoutCancellation() {
        val accumulator = WaveformRms(4_000_000, 4)
        val samples = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        samples.putShort(8192).putShort(-8192).putShort(16384).putShort(0).flip()
        accumulator.add(samples, 1_000_000, 1, 2, PcmSample.PCM16)
        val wave = checkNotNull(accumulator.finish())
        assertEquals(2, wave.validBins)
        assertArrayEquals(floatArrayOf(0f, 0.25f, 0.353553f, 0f), wave.rms, 0.001f)
    }

    @Test fun supportsSilenceAndNonFinitePcmWithoutArtificialSpikes() {
        val accumulator = WaveformRms(3_000_000, 3)
        val floats = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        floats.putFloat(Float.NaN).putFloat(0f).putFloat(Float.POSITIVE_INFINITY).flip()
        accumulator.add(floats, 0, 1, 1, PcmSample.FLOAT)
        assertArrayEquals(FloatArray(3), accumulator.finish()?.rms, 0f)
        assertNull(WaveformRms(1, 2).finish())
    }

    @Test fun handlesPcmWidthsAndSparseShortSignals() {
        val payloads = mapOf(
            PcmSample.PCM8 to byteArrayOf(64),
            PcmSample.PCM16 to byteArrayOf(0, -64),
            PcmSample.PCM24 to byteArrayOf(0, 0, -64),
            PcmSample.PCM32 to byteArrayOf(0, 0, 0, -64),
            PcmSample.FLOAT to ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(-0.5f).array(),
        )
        for ((format, bytes) in payloads) {
            val rms = WaveformRms(100, 1024)
            rms.add(ByteBuffer.wrap(bytes), 10, 48_000, 1, format)
            val wave = checkNotNull(rms.finish())
            assertEquals(1, wave.validBins)
            assertEquals(0.5f, wave.rms[102], 0f)
            assertEquals(1, wave.rms.count { it != 0f })
        }
    }

    @Test fun aggregatesEnergyAndUsesOneSoftHeightReference() {
        val bins = floatArrayOf(0f, 0.12f, 0.12f, 0.48f, 0.48f, 1f)
        val reference = waveformReference(bins)
        assertEquals(0.48f, reference, 0f)
        assertEquals(0.12f, columnRms(bins, 1, 3), 0.001f)
        assertTrue(columnRms(bins, 0, 2) < 0.12f)
        assertTrue(waveformHeight(0.12f, reference) < waveformHeight(0.48f, reference))
        assertTrue(waveformHeight(1f, reference) < 1f)
        assertEquals(0f, waveformHeight(0f, waveformReference(FloatArray(1024))), 0f)
    }

    @Test fun cacheIsVersionedRebuildableAndEnforcesByteLimit() {
        val root = folder.newFolder()
        val cache = WaveformCache(root, 200)
        val half = WaveformSamples(FloatArray(32) { 0.5f }, 32)
        assertTrue(cache.write("track|revision-1", 4000, half))
        assertArrayEquals(half.rms, cache.read("track|revision-1", 4000, 32)?.rms, 0f)
        assertNull(cache.read("track|revision-2", 4000, 32))
        val original = root.listFiles()!!.single()
        original.setLastModified(1000)
        assertFalse(cache.write("track|revision-2", 4000, half, evict = false))
        assertTrue(cache.write("track|revision-2", 4000, WaveformSamples(FloatArray(32) { 1f }, 32)))
        assertEquals(1, root.listFiles()!!.size)
        val file = root.listFiles()!!.single()
        val bytes = file.readBytes()
        val index = bytes.lastIndex - 10
        bytes[index] = (bytes[index].toInt() xor 1).toByte()
        file.writeBytes(bytes)
        assertNull(cache.read("track|revision-2", 4000, 32))
        assertEquals(0, root.listFiles()!!.size)
    }
}
