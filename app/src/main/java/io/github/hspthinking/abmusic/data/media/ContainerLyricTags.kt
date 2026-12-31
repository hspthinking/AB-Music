package io.github.hspthinking.abmusic.data.media

import io.github.hspthinking.abmusic.domain.lyrics.LrcException
import io.github.hspthinking.abmusic.domain.lyrics.LrcProblem
import io.github.hspthinking.abmusic.domain.lyrics.MAX_LRC_BYTES
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal fun flacLyrics(stream: DataInputStream, tags: LyricTags) {
    stream.skipFully(4)
    repeat(256) {
        val kind = stream.readUnsignedByte()
        val length = (stream.readUnsignedByte() shl 16) or stream.readUnsignedShort()
        if (kind and 127 == 4) {
            if (length > MAX_LRC_BYTES) throw LrcException(LrcProblem.TOO_LARGE)
            vorbisLyrics(stream.bytes(length), 0, tags)
            return
        } else {
            stream.skipFully(length.toLong())
        }
        if (kind and 128 != 0) return
    }
    throw LrcException(LrcProblem.FORMAT)
}

internal fun oggLyrics(stream: DataInputStream, tags: LyricTags) {
    val packet = ByteArrayOutputStream()
    var serial: Int? = null
    var packets = 0
    var totalBytes = 0
    repeat(256) {
        val header = stream.bytes(27)
        require(header.starts("OggS") && header[4].toInt() == 0)
        val pageSerial = ByteBuffer.wrap(header, 14, 4).int
        if (serial == null) serial = pageSerial
        val lengths = stream.bytes(header[26].toInt() and 255)
        for (lengthByte in lengths) {
            val length = lengthByte.toInt() and 255
            totalBytes += length
            if (totalBytes > MAX_LRC_BYTES + 65_536) throw LrcException(LrcProblem.TOO_LARGE)
            if (pageSerial != serial) {
                stream.skipFully(length.toLong())
                continue
            }
            packet.write(stream.bytes(length))
            if (length == 255) continue
            val bytes = packet.toByteArray()
            when {
                bytes.starts("\u0003vorbis") -> { vorbisLyrics(bytes, 7, tags); return }
                bytes.starts("OpusTags") -> { vorbisLyrics(bytes, 8, tags); return }
            }
            if (packets++ > 0 || !(bytes.starts("\u0001vorbis") || bytes.starts("OpusHead"))) return
            packet.reset()
        }
    }
}

private fun vorbisLyrics(data: ByteArray, start: Int, tags: LyricTags) {
    val buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
    buffer.position(start)
    fun takeLength(): Int {
        require(buffer.remaining() >= 4)
        return buffer.int.also { require(it in 0..buffer.remaining()) }
    }
    val vendorSize = takeLength()
    buffer.position(buffer.position() + vendorSize)
    require(buffer.remaining() >= 4)
    val count = buffer.int
    require(count in 0..minOf(65_536, buffer.remaining() / 4))
    repeat(count) {
        val length = takeLength()
        val offset = buffer.position()
        val end = offset + length
        var separator = offset
        while (separator < minOf(end, offset + 80) && data[separator].toInt() != '='.code) separator++
        if (separator in offset until end && data[separator].toInt() == '='.code) {
            val key = String(data, offset, separator - offset, Charsets.US_ASCII)
            if (isLyricKey(key)) tags.add(key.uppercase()) {
                parseEmbeddedText(strictText(data, Charsets.UTF_8, separator + 1, end - separator - 1))
            }
        }
        buffer.position(end)
    }
}

private fun parseEmbeddedText(text: String) =
    io.github.hspthinking.abmusic.domain.lyrics.LrcParser.parseText(text.trimEnd('\u0000'))

internal fun mp4Lyrics(stream: DataInputStream, length: Long, tags: LyricTags) {
    Mp4Lyrics(stream, tags).walk(length.takeIf { it >= 0 } ?: Long.MAX_VALUE, "", 0)
}

private class Mp4Lyrics(private val stream: DataInputStream, private val tags: LyricTags) {
    private var remainingAtoms = 5000
    private var parsedBytes = 0

    fun walk(size: Long, parent: String, depth: Int) {
        var available = size
        if (depth > 6) throw LrcException(LrcProblem.FORMAT)
        while (available > 0) {
            val box = next(available) ?: return
            when (box.type) {
                "moov", "udta", "ilst" -> walk(box.payload, box.type, depth + 1)
                "meta" -> {
                    require(box.payload >= 4)
                    stream.skipFully(4)
                    walk(box.payload - 4, box.type, depth + 1)
                }
                "\u00a9lyr" -> if (parent == "ilst") values(box.payload, false) else stream.skipFully(box.payload)
                "----" -> if (parent == "ilst") values(box.payload, true) else stream.skipFully(box.payload)
                else -> {
                    // An unbounded box extends to EOF. There can be no following metadata.
                    if (box.payload == Long.MAX_VALUE - 8) return
                    stream.skipFully(box.payload)
                }
            }
            available -= box.total
        }
    }

    private fun values(size: Long, custom: Boolean) {
        var available = size
        var name: String? = null
        val texts = ArrayList<Pair<Int, ByteArray>>()
        while (available > 0) {
            val box = next(available) ?: throw EOFException()
            when {
                custom && box.type == "name" && box.payload in 5..256 -> {
                    stream.skipFully(4)
                    name = strictText(stream.bytes((box.payload - 4).toInt()), Charsets.UTF_8)
                }
                box.type == "data" && box.payload >= 8 -> {
                    val type = stream.readInt() and 0x00ffffff
                    stream.readInt() // locale
                    val bytes = box.payload - 8
                    if (bytes > MAX_LRC_BYTES - parsedBytes) {
                        if (!custom || name?.let(::isLyricKey) == true) tags.problem = LrcProblem.TOO_LARGE
                        stream.skipFully(bytes)
                    } else {
                        parsedBytes += bytes.toInt()
                        texts += type to stream.bytes(bytes.toInt())
                    }
                }
                else -> stream.skipFully(box.payload)
            }
            available -= box.total
        }
        if (!custom || name?.let(::isLyricKey) == true) {
            for ((type, bytes) in texts) tags.add(name?.lowercase() ?: "mp4-lyr") {
                val charset = when (type) {
                    0, 1 -> Charsets.UTF_8
                    2 -> Charsets.UTF_16
                    else -> throw LrcException(LrcProblem.FORMAT)
                }
                parseEmbeddedText(strictText(bytes, charset))
            }
        }
    }

    private fun next(available: Long): Box? {
        if (--remainingAtoms <= 0) throw LrcException(LrcProblem.FORMAT)
        val header = stream.readNBytesCompat(8)
        if (header.isEmpty() && available >= Long.MAX_VALUE / 2) return null
        require(header.size == 8 && available >= 8)
        val size = ByteBuffer.wrap(header).int.toLong() and 0xffffffffL
        val type = String(header, 4, 4, Charsets.ISO_8859_1)
        val headerSize = if (size == 1L) 16 else 8
        val total = when (size) {
            0L -> available
            1L -> stream.readLong()
            else -> size
        }
        require(total in headerSize.toLong()..available)
        return Box(type, total, total - headerSize)
    }

    private data class Box(val type: String, val total: Long, val payload: Long)
}

private fun DataInputStream.skipFully(count: Long) {
    var remaining = count
    while (remaining > 0) {
        val skipped = skip(remaining)
        if (skipped > 0) remaining -= skipped
        else {
            if (read() < 0) throw EOFException()
            remaining--
        }
    }
}
