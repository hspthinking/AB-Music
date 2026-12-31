package io.github.hspthinking.abmusic.domain.waveform

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.zip.CRC32

internal const val WAVEFORM_CACHE_FORMAT_VERSION = 2
internal const val WAVEFORM_CACHE_BYTES = 64L * 1024 * 1024

/** Access is serialized by the repository. Only complete, verified RMS entries are exposed. */
internal class WaveformCache(private val directory: File, private val byteLimit: Long = WAVEFORM_CACHE_BYTES) {
    private var usedBytes: Long? = null

    fun read(key: String, durationMs: Long, bins: Int): WaveformSamples? {
        val file = entry(key)
        if (!file.isFile) return null
        return try {
            if (file.length() !in 28L..maximumBytes(bins)) throw IOException()
            val bytes = file.readBytes()
            val payloadLength = bytes.size - Long.SIZE_BYTES
            if (payloadLength < 0) throw IOException()
            val result = DataInputStream(ByteArrayInputStream(bytes)).use { stream ->
                if (stream.readInt() != MAGIC || stream.readInt() != WAVEFORM_CACHE_FORMAT_VERSION ||
                    stream.readInt() != WAVEFORM_ALGORITHM_VERSION || stream.readUTF() != key ||
                    stream.readLong() != durationMs || stream.readInt() != bins
                ) throw IOException()
                val valid = stream.readInt()
                if (valid !in 1..bins) throw IOException()
                val rms = FloatArray(bins) { stream.readFloat() }
                val crc = CRC32().apply { update(bytes, 0, payloadLength) }.value
                if (stream.readLong() != crc || stream.read() != -1 || rms.any { !it.isFinite() || it !in 0f..1f }) {
                    throw IOException()
                }
                WaveformSamples(rms, valid)
            }
            file.setLastModified(System.currentTimeMillis())
            result
        } catch (_: IOException) {
            delete(file)
            null
        }
    }

    fun write(key: String, durationMs: Long, samples: WaveformSamples, evict: Boolean = true): Boolean {
        val bins = samples.rms.size
        require(durationMs > 0 && samples.validBins in 1..bins && samples.rms.all { it.isFinite() && it in 0f..1f })
        if (!directory.isDirectory) {
            if (!directory.mkdirs()) throw IOException("Waveform cache unavailable")
            usedBytes = 0
        }
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { stream ->
            stream.writeInt(MAGIC)
            stream.writeInt(WAVEFORM_CACHE_FORMAT_VERSION)
            stream.writeInt(WAVEFORM_ALGORITHM_VERSION)
            stream.writeUTF(key)
            stream.writeLong(durationMs)
            stream.writeInt(bins)
            stream.writeInt(samples.validBins)
            samples.rms.forEach(stream::writeFloat)
        }
        val payload = buffer.toByteArray()
        val size = payload.size + Long.SIZE_BYTES
        val file = entry(key)
        val previousSize = file.length()
        val projected = bytesUsed() - previousSize + size
        if (size > byteLimit || !evict && projected > byteLimit) return false

        val temp = File.createTempFile("wave-", ".tmp", directory)
        try {
            DataOutputStream(temp.outputStream().buffered()).use { stream ->
                stream.write(payload)
                stream.writeLong(CRC32().apply { update(payload) }.value)
            }
            Files.move(temp.toPath(), file.toPath(), REPLACE_EXISTING, ATOMIC_MOVE)
            usedBytes = projected
            if (projected > byteLimit) {
                for (old in entries().filterNot { it == file }.sortedBy { it.lastModified() }) {
                    if (bytesUsed() <= byteLimit) break
                    delete(old)
                }
            }
            return true
        } finally {
            temp.delete()
        }
    }

    fun hasRoom(bins: Int): Boolean = bytesUsed() + maximumBytes(bins) <= byteLimit

    fun refreshBudget() { usedBytes = null }

    private fun maximumBytes(bins: Int): Long = 4096L + bins * Float.SIZE_BYTES
    private fun bytesUsed() = usedBytes ?: entries().sumOf { it.length() }.also { usedBytes = it }
    private fun entries() = directory.listFiles { file -> file.isFile && file.extension == "rms" }.orEmpty()

    private fun delete(file: File) {
        val length = file.length()
        if (file.delete()) usedBytes = usedBytes?.let { (it - length).coerceAtLeast(0) }
    }

    private fun entry(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        return File(directory, digest.joinToString("") { "%02x".format(it) } + ".rms")
    }

    private companion object { const val MAGIC = 0x41425702 }
}
