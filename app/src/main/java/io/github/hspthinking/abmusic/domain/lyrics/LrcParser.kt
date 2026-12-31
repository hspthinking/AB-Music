package io.github.hspthinking.abmusic.domain.lyrics

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

internal const val MAX_LRC_BYTES = 2 * 1024 * 1024
internal const val MAX_LRC_EVENTS = 10_000
internal const val MAX_USER_OFFSET = 30_000L
private const val MAX_LRC_TIME = 7 * 24 * 60 * 60 * 1000L

internal data class LyricWord(val timeMs: Long, val endMs: Long?, val startIndex: Int, val endIndex: Int)
internal data class LrcLine(val timeMs: Long, val text: String, val words: List<LyricWord> = emptyList()) {
    fun shifted(deltaMs: Long) = copy(
        timeMs = timeMs + deltaMs,
        words = words.map { it.copy(timeMs = it.timeMs + deltaMs, endMs = it.endMs?.plus(deltaMs)) },
    )
}

internal data class LyricGroup(val timeMs: Long, val captions: List<LrcLine>) {
    val lines: List<String> get() = captions.map { it.text }
}
internal data class LrcDocument(
    val lines: List<LrcLine>,
    val plain: List<String> = emptyList(),
    val fileOffsetMs: Long = 0,
) {
    fun timeline(userOffsetMs: Long): List<LyricGroup> {
        val offset = fileOffsetMs + userOffsetMs.coerceIn(-MAX_USER_OFFSET, MAX_USER_OFFSET)
        return lines.sortedBy { it.timeMs }.groupBy { it.timeMs + offset }.map { (time, group) ->
            LyricGroup(time, group.groupBy { it.text }.values.map { sameText ->
                (sameText.firstOrNull { it.words.isNotEmpty() } ?: sameText.first()).shifted(offset)
            })
        }
    }
}

internal enum class LrcProblem { TOO_LARGE, FORMAT }
internal class LrcException(val problem: LrcProblem) : IllegalArgumentException()

internal object LrcParser {
    private val time = Regex("([0-9]{1,8}):([0-5][0-9])(?:[.:]([0-9]{1,3}))?")
    private val tag = Regex("([A-Za-z]+):(.*)")
    private const val TIMESTAMP_SHAPE = "[0-9]{1,8}:[0-9]{2}(?:[.:][0-9]{1,3})?"
    private val wordTag = Regex("<$TIMESTAMP_SHAPE>|\\[$TIMESTAMP_SHAPE]")

    fun parse(bytes: ByteArray): LrcDocument {
        if (bytes.size > MAX_LRC_BYTES) throw LrcException(LrcProblem.TOO_LARGE)
        return parseText(decode(bytes))
    }

    fun parseText(text: String): LrcDocument {
        if (text.length > MAX_LRC_BYTES) throw LrcException(LrcProblem.TOO_LARGE)
        if (text.any { it.isISOControl() && it !in "\r\n\t" }) throw LrcException(LrcProblem.FORMAT)
        val timed = ArrayList<LrcLine>()
        val plain = ArrayList<String>()
        var fileOffset = 0L
        var wordCount = 0
        for ((index, raw) in text.removePrefix("\uFEFF").lineSequence().withIndex()) {
            if (index >= 12_000 || raw.length > 8192) throw LrcException(LrcProblem.TOO_LARGE)
            val line = raw.trim()
            var cursor = 0
            val times = ArrayList<Long>()
            var sawTag = false
            while (line.getOrNull(cursor) == '[') {
                val close = line.indexOf(']', startIndex = cursor + 1)
                if (close < 0) break
                val value = line.substring(cursor + 1, close)
                val stamp = parseTime(value)
                val metadata = tag.matchEntire(value)
                if (stamp == null && metadata == null && !value.firstOrNull().let { it?.isDigit() == true }) break
                if (stamp != null) times += stamp
                if (metadata?.groupValues?.get(1)?.equals("offset", true) == true) {
                    metadata.groupValues[2].trim().toLongOrNull()?.takeIf { it in -MAX_LRC_TIME..MAX_LRC_TIME }?.let { fileOffset = it }
                }
                sawTag = true
                cursor = close + 1
                while (line.getOrNull(cursor)?.isWhitespace() == true) cursor++
            }
            if (times.isNotEmpty()) {
                if (timed.size + times.size > MAX_LRC_EVENTS) throw LrcException(LrcProblem.TOO_LARGE)
                val caption = parseCaption(times.first(), line.substring(cursor))
                wordCount += caption.words.size * times.size
                if (wordCount > 100_000) throw LrcException(LrcProblem.TOO_LARGE)
                times.forEach { timed += if (it == caption.timeMs) caption else caption.shifted(it - caption.timeMs) }
            } else if (!sawTag && line.isNotEmpty()) {
                if (plain.size >= MAX_LRC_EVENTS) throw LrcException(LrcProblem.TOO_LARGE)
                val caption = stripWordTags(line).trim()
                if (caption.isNotEmpty()) plain += caption
            }
        }
        if (timed.isEmpty() && plain.isEmpty()) throw LrcException(LrcProblem.FORMAT)
        return LrcDocument(timed.distinct(), if (timed.isEmpty()) plain else emptyList(), fileOffset)
    }

    fun stripWordTags(caption: String): String = wordTag.replace(caption, "")

    fun parseCaption(lineTime: Long, caption: String): LrcLine {
        val markers = wordTag.findAll(caption).toList()
        if (markers.isEmpty()) return LrcLine(lineTime, caption)
        val delimiter = markers.first().value.first()
        val times = markers.map { parseTime(it.value.substring(1, it.value.lastIndex)) }
        if (markers.any { it.value.first() != delimiter } || times.any { it == null || it < lineTime } ||
            times.filterNotNull().zipWithNext().any { (start, end) -> end < start }
        ) return LrcLine(lineTime, stripWordTags(caption))

        val text = StringBuilder(caption.length)
        val words = buildList {
            fun appendWord(segment: String, startMs: Long, endMs: Long?) {
                val startIndex = text.length
                text.append(segment)
                if (segment.isNotBlank()) add(LyricWord(startMs, endMs, startIndex, text.length))
            }

            // Square brackets close the prior word. The line time starts the first word.
            val prefix = caption.substring(0, markers.first().range.first)
            if (delimiter == '[') appendWord(prefix, lineTime, times.first()) else text.append(prefix)
            for ((index, marker) in markers.withIndex()) {
                val end = markers.getOrNull(index + 1)?.range?.first ?: caption.length
                val segment = caption.substring(marker.range.last + 1, end)
                appendWord(segment, checkNotNull(times[index]), times.getOrNull(index + 1))
            }
        }
        return LrcLine(lineTime, text.toString(), words)
    }

    private fun parseTime(tag: String): Long? {
        val match = time.matchEntire(tag) ?: return null
        val minutes = match.groupValues[1].toLong()
        val seconds = match.groupValues[2].toLong()
        val millis = match.groupValues[3].padEnd(3, '0').toLong()
        return ((minutes * 60 + seconds) * 1000 + millis).takeIf { it <= MAX_LRC_TIME }
    }

    private fun decode(bytes: ByteArray): String {
        fun starts(vararg prefix: Int) = bytes.size >= prefix.size && prefix.indices.all { (bytes[it].toInt() and 255) == prefix[it] }
        return try {
            when {
                starts(0xef, 0xbb, 0xbf) -> strict(bytes, Charsets.UTF_8, 3)
                starts(0xff, 0xfe) -> strict(bytes, Charsets.UTF_16LE, 2)
                starts(0xfe, 0xff) -> strict(bytes, Charsets.UTF_16BE, 2)
                else -> try {
                    strict(bytes, Charsets.UTF_8, 0)
                } catch (_: CharacterCodingException) {
                    strict(bytes, Charset.forName("GB18030"), 0)
                }
            }
        } catch (_: CharacterCodingException) {
            throw LrcException(LrcProblem.FORMAT)
        }
    }

    private fun strict(bytes: ByteArray, charset: Charset, start: Int): String =
        charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, start, bytes.size - start)).toString()
}

internal fun activeLyric(groups: List<LyricGroup>, positionMs: Long): Int {
    var start = 0
    var end = groups.size
    while (start < end) {
        val middle = start + (end - start) / 2
        if (groups[middle].timeMs <= positionMs) start = middle + 1 else end = middle
    }
    return start - 1
}

internal fun activeWord(words: List<LyricWord>, positionMs: Long): Int {
    var start = 0
    var end = words.size
    while (start < end) {
        val middle = (start + end) / 2
        if (words[middle].timeMs <= positionMs) start = middle + 1 else end = middle
    }
    return start - 1
}
