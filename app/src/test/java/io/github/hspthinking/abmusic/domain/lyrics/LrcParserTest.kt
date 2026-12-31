package io.github.hspthinking.abmusic.domain.lyrics

import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserTest {
    @Test fun parsesMultipleStampsStableGroupsAndLastValidOffset() {
        val doc = LrcParser.parseText("""
            [ti:合成样本]
            [offset:-400]
            [00:10.00][00:05.1]测试甲
            [00:05.100]测试乙
            [00:05.100]测试甲
            [00:71.0]无效行
            [00:12.123]
            [offset:bad]
            [offset:+200]
        """.trimIndent())
        val timeline = doc.timeline(500)
        assertEquals(200L, doc.fileOffsetMs)
        assertEquals(listOf(5800L, 10700L, 12823L), timeline.map { it.timeMs })
        assertEquals(listOf("测试甲", "测试乙"), timeline.first().lines)
        assertEquals(listOf(""), timeline.last().lines)
        assertEquals(-1, activeLyric(timeline, 5799))
        assertEquals(0, activeLyric(timeline, 5800))
        assertEquals(1, activeLyric(timeline, 10700))
    }

    @Test fun simultaneousOffsetsHandleNegativeTimeAndLongMinutes() {
        val lines = LrcParser.parseText("[offset:-250]\n[00:00.10]开头\n[60:00.1]长音频").timeline(-500)
        assertEquals(-650L, lines.first().timeMs)
        assertEquals(3_599_350L, lines.last().timeMs)
        assertEquals(0, activeLyric(lines, 0))
    }

    @Test fun unicodeAndGb18030DecodeWithoutReplacingCharacters() {
        val content = "[00:01]中文样本"
        val forms = listOf(
            content.toByteArray(),
            byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte()) + content.toByteArray(),
            byteArrayOf(0xff.toByte(), 0xfe.toByte()) + content.toByteArray(Charsets.UTF_16LE),
            byteArrayOf(0xfe.toByte(), 0xff.toByte()) + content.toByteArray(Charsets.UTF_16BE),
            content.toByteArray(Charset.forName("GB18030")),
        )
        forms.forEach { assertEquals(LrcLine(1000, "中文样本"), LrcParser.parse(it).lines.single()) }
    }

    @Test fun staticTextAndMalformedAndOversizedFilesAreDistinct() {
        val static = LrcParser.parseText("[ar:练习]\n普通文本\n第二行")
        assertTrue(static.timeline(500).isEmpty())
        assertEquals(listOf("普通文本", "第二行"), static.plain)
        assertEquals(LrcProblem.FORMAT, assertThrows(LrcException::class.java) { LrcParser.parse(byteArrayOf(0, 1, 0)) }.problem)
        assertEquals(LrcProblem.TOO_LARGE, assertThrows(LrcException::class.java) { LrcParser.parse(ByteArray(MAX_LRC_BYTES + 1)) }.problem)
        assertEquals(LrcProblem.FORMAT, assertThrows(LrcException::class.java) { LrcParser.parseText("[00:99]bad") }.problem)
    }

    @Test fun enhancedLrcKeepsTimedTextRangesAndAppliesBothOffsetsOnce() {
        val groups = LrcParser.parseText(
            "[00:01.000][00:08.000]<00:01.10>合<00:01.275>成 🟢<00:01.60> signal<00:01.85>\n" +
                "[00:01.000]Translation\n[offset:+200]",
        ).timeline(-50)
        assertEquals(listOf(1150L, 8150L), groups.map { it.timeMs })
        assertEquals(listOf("合成 🟢 signal", "Translation"), groups.first().lines)
        val (line, translation) = groups.first().captions
        assertTrue(translation.words.isEmpty())
        assertEquals(listOf("合", "成 🟢", " signal"), line.words.map { line.text.substring(it.startIndex, it.endIndex) })
        assertEquals(listOf(1250L, 1425L, 1750L), line.words.map { it.timeMs })
        assertEquals(listOf(1425L, 1750L, 2000L), line.words.map { it.endMs })
        assertEquals(listOf(8250L, 8425L, 8750L), groups.last().captions.single().words.map { it.timeMs })
        assertEquals(listOf(-1, 0, 2, 0), listOf(1249L, 1250L, 1900L, 1300L).map { activeWord(line.words, it) })
    }

    @Test fun invalidWordOrderKeepsReadableLineAndOrdinaryTextGetsNoWordTimings() {
        val lines = LrcParser.parseText(
            "[00:01.000]<00:01.80>First <00:01.20>second\n[00:03.000]Literal <signal> <3",
        ).lines
        assertEquals(listOf("First second", "Literal <signal> <3"), lines.map { it.text })
        assertTrue(lines.all { it.words.isEmpty() })
    }

    @Test fun bracketWordEndMarkersRemainTimingAndNeverBecomeCaptionText() {
        val groups = LrcParser.parseText(
            "[offset:+70]\n[00:02.000][00:08.000]蓝[00:02.180]色[00:02.410]方块[00:02.900]\n" +
                "[00:03.500]演[00:03.800]示[00:04.250]",
        ).timeline(-20)
        assertEquals(listOf(2050L, 3550L, 8050L), groups.map { it.timeMs })
        val line = groups.first().captions.single()
        assertEquals("蓝色方块", line.text)
        assertEquals(listOf("蓝", "色", "方块"), line.words.map { line.text.substring(it.startIndex, it.endIndex) })
        assertEquals(listOf(2050L, 2230L, 2460L), line.words.map { it.timeMs })
        assertEquals(listOf(2230L, 2460L, 2950L), line.words.map { it.endMs })
        assertEquals(listOf(8050L, 8230L, 8460L), groups.last().captions.single().words.map { it.timeMs })
        assertEquals(listOf(-1, 0, 2, 0), listOf(2049L, 2050L, 2500L, 2100L).map { activeWord(line.words, it) })
    }

    @Test fun unusableWordMarkersCleanTextWithoutInventingTiming() {
        val lines = LrcParser.parseText(
            "[00:04.000]样[00:04.800]本[00:04.200]\n" +
                "[00:05.000]<00:05.100>合[00:05.200]成\n" +
                "[00:06.000]保[00:99.100]留 [旁白] 09:30",
        ).lines
        assertEquals(listOf("样本", "合成", "保留 [旁白] 09:30"), lines.map { it.text })
        assertTrue(lines.all { it.words.isEmpty() })
        assertEquals(listOf("无行标记"), LrcParser.parseText("无行[00:05.010]标记").plain)
    }
}
