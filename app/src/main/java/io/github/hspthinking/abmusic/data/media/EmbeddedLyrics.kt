package io.github.hspthinking.abmusic.data.media

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.Id3Decoder
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import io.github.hspthinking.abmusic.domain.lyrics.LrcDocument
import io.github.hspthinking.abmusic.domain.lyrics.LrcException
import io.github.hspthinking.abmusic.domain.lyrics.LrcLine
import io.github.hspthinking.abmusic.domain.lyrics.LyricWord
import io.github.hspthinking.abmusic.domain.lyrics.LrcParser
import io.github.hspthinking.abmusic.domain.lyrics.LrcProblem
import io.github.hspthinking.abmusic.domain.lyrics.MAX_LRC_BYTES
import io.github.hspthinking.abmusic.domain.lyrics.MAX_LRC_EVENTS
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

internal data class EmbeddedLyric(val id: String, val language: String?, val document: LrcDocument)
internal data class EmbeddedLyricTags(val candidates: List<EmbeddedLyric>, val problem: LrcProblem?)

@OptIn(UnstableApi::class)
internal object EmbeddedLyrics {
    fun read(audio: InputStream): LrcDocument? = readAll(audio).candidates.firstOrNull()?.document

    fun readAll(audio: InputStream, length: Long = -1L): EmbeddedLyricTags {
        val stream = DataInputStream(BufferedInputStream(audio, 16 * 1024))
        val result = LyricTags()
        try {
            stream.mark(16)
            val header = stream.readNBytesCompat(12)
            stream.reset()
            when {
                header.starts("ID3") -> {
                    id3(stream, result)
                    stream.mark(4)
                    val marker = stream.readNBytesCompat(4)
                    stream.reset()
                    if (marker.starts("fLaC")) flacLyrics(stream, result)
                }
                header.starts("fLaC") -> flacLyrics(stream, result)
                header.starts("OggS") -> oggLyrics(stream, result)
                header.starts("ftyp", 4) || header.starts("moov", 4) || header.starts("free", 4) ||
                    header.starts("mdat", 4) || header.starts("wide", 4) -> mp4Lyrics(stream, length, result)
            }
        } catch (error: LrcException) {
            result.problem = error.problem
        } catch (_: EOFException) {
            result.problem = LrcProblem.FORMAT
        } catch (_: IllegalArgumentException) {
            result.problem = LrcProblem.FORMAT
        } catch (_: CharacterCodingException) {
            result.problem = LrcProblem.FORMAT
        }
        return EmbeddedLyricTags(result.candidates.sortedByDescending { it.document.lines.isNotEmpty() }, result.problem)
    }

    private fun id3(stream: DataInputStream, result: LyricTags) {
        val header = stream.bytes(10)
        if (header[3].toInt() !in 2..4 || (6..9).any { header[it] < 0 }) {
            throw LrcException(LrcProblem.FORMAT)
        }
        var size = 0
        for (index in 6..9) size = (size shl 7) or header[index].toInt()
        if (size > MAX_LRC_BYTES) throw LrcException(LrcProblem.TOO_LARGE)
        if (size == 0) return
        val tag = header.copyOf(10 + size)
        stream.readFully(tag, 10, size)
        val metadata = Id3Decoder().decode(tag, tag.size) ?: throw LrcException(LrcProblem.FORMAT)
        for (index in 0 until metadata.length()) {
            when (val frame = metadata[index]) {
                is BinaryFrame -> if (frame.id in setOf("USLT", "ULT", "SYLT", "SLT")) {
                    val language = frame.data.takeIf { it.size >= 4 }?.let { String(it, 1, 3, Charsets.US_ASCII) }
                        ?.takeIf { it.length == 3 && it.all { c -> c in 'a'..'z' } && it != "und" }
                    result.add(frame.id, language) {
                        if (frame.id == "SYLT" || frame.id == "SLT") synchronised(frame.data)
                        else unsynchronised(frame.data)
                    }
                }
                is TextInformationFrame -> if (frame.id in setOf("TXXX", "TXX") && isLyricKey(frame.description.orEmpty())) {
                    for (value in frame.values) result.text("TXXX", value)
                }
            }
        }
    }

    private fun unsynchronised(data: ByteArray): LrcDocument {
        require(data.size >= 5)
        val strings = FrameStrings(data)
        val start = strings.end(4) + strings.terminator
        require(start < data.size)
        return LrcParser.parseText(strings.text(start, strings.end(start)))
    }

    private fun synchronised(data: ByteArray): LrcDocument {
        require(data.size >= 8)
        val timestampFormat = data[4].toInt()
        require(timestampFormat == 1 || timestampFormat == 2)
        val strings = FrameStrings(data)
        var cursor = strings.end(6) + strings.terminator
        val lines = ArrayList<LrcLine>()
        while (cursor < data.size) {
            if (lines.size >= MAX_LRC_EVENTS) throw LrcException(LrcProblem.TOO_LARGE)
            val end = strings.end(cursor)
            val stamp = end + strings.terminator
            require(stamp + 4 <= data.size && end - cursor <= 8192)
            val millis = ByteBuffer.wrap(data, stamp, 4).int.toLong() and 0xffffffffL
            val text = strings.text(cursor, end)
            require(text.none { it.isISOControl() && it !in "\r\n\t" })
            lines += LrcLine(millis, text)
            cursor = stamp + 4
        }
        require(lines.any { it.text.isNotBlank() })
        return if (timestampFormat == 2) LrcDocument(groupSyltWords(lines).map { line ->
            val cleaned = LrcParser.parseCaption(line.timeMs, line.text)
            if (cleaned.text == line.text) line else cleaned
        }) else LrcDocument(emptyList(), lines.flatMap { it.text.lines().map(LrcParser::stripWordTags) })
    }

    private fun groupSyltWords(events: List<LrcLine>): List<LrcLine> {
        if (events.none { '\r' in it.text || '\n' in it.text } ||
            events.zipWithNext().any { (first, next) -> first.timeMs > next.timeMs }
        ) return events

        return buildList {
            val text = StringBuilder()
            val words = ArrayList<LyricWord>()
            fun finish() {
                if (words.isNotEmpty()) add(LrcLine(words.first().timeMs, text.toString(), words.toList()))
                text.clear()
                words.clear()
            }
            for (event in events) {
                for ((index, segment) in event.text.lineSequence().withIndex()) {
                    if (index > 0 || text.length + segment.length > 8192) finish()
                    val start = text.length
                    text.append(segment)
                    if (segment.isNotBlank()) {
                        val last = words.lastIndex
                        if (last >= 0) words[last] = words[last].copy(endMs = event.timeMs)
                        words += LyricWord(event.timeMs, null, start, text.length)
                    }
                }
            }
            finish()
        }.ifEmpty { events }
    }

    private class FrameStrings(private val data: ByteArray) {
        private val encoding = data[0].toInt()
        val terminator = if (encoding == 1 || encoding == 2) 2 else 1
        private var endian: Charset = Charsets.UTF_16BE

        fun end(start: Int): Int {
            if (encoding == 1 && start + 2 <= data.size) {
                if (data.starts("\u00ff\u00fe", start)) endian = Charsets.UTF_16LE
                if (data.starts("\u00fe\u00ff", start)) endian = Charsets.UTF_16BE
            }
            var i = start
            while (i + terminator <= data.size) {
                if (data[i].toInt() == 0 && (terminator == 1 || data[i + 1].toInt() == 0)) return i
                i += terminator
            }
            return data.size
        }

        fun text(start: Int, end: Int) = strictText(data, when (encoding) {
            0 -> Charsets.ISO_8859_1
            1 -> endian
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> throw LrcException(LrcProblem.FORMAT)
        }, start, end - start)
    }
}

internal class LyricTags {
    val candidates = ArrayList<EmbeddedLyric>()
    var problem: LrcProblem? = null
    private val indices = mutableMapOf<String, Int>()

    fun add(tag: String, language: String? = null, read: () -> LrcDocument) {
        val key = listOfNotNull(tag, language).joinToString("-")
        val index = indices.getOrDefault(key, 0)
        indices[key] = index + 1
        if (candidates.size >= 24) return
        try {
            candidates += EmbeddedLyric("embedded:$key:$index", language, read())
        } catch (error: LrcException) {
            problem = error.problem
        } catch (_: IllegalArgumentException) {
            problem = LrcProblem.FORMAT
        } catch (_: CharacterCodingException) {
            problem = LrcProblem.FORMAT
        }
    }

    fun text(tag: String, text: String) = add(tag) { LrcParser.parseText(text.trimEnd('\u0000')) }
}

internal fun isLyricKey(key: String): Boolean {
    val compact = key.lowercase().filterNot { it == ' ' || it == '_' }
    return compact in setOf("lyrics", "unsyncedlyrics", "unsynchronisedlyrics", "unsynchronizedlyrics",
        "syncedlyrics", "synchronisedlyrics", "synchronizedlyrics") ||
        compact.matches(Regex("lyrics-[a-z]{2,3}"))
}

internal fun strictText(data: ByteArray, charset: Charset, offset: Int = 0, size: Int = data.size) =
    charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(data, offset, size)).toString().removePrefix("\uFEFF")

internal fun ByteArray.starts(marker: String, at: Int = 0): Boolean =
    at >= 0 && at + marker.length <= size && marker.indices.all { this[at + it].toInt() and 255 == marker[it].code }

internal fun DataInputStream.bytes(count: Int) = ByteArray(count).also(::readFully)

internal fun DataInputStream.readNBytesCompat(count: Int): ByteArray {
    val buffer = ByteArray(count)
    var offset = 0
    while (offset < count) {
        val read = read(buffer, offset, count - offset)
        if (read < 0) return buffer.copyOf(offset)
        offset += read
    }
    return buffer
}
