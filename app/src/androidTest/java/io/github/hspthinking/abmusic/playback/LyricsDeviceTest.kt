package io.github.hspthinking.abmusic.playback

import android.provider.DocumentsContract
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.core.net.toUri
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.hspthinking.abmusic.ABMusicApplication
import io.github.hspthinking.abmusic.MainActivity
import io.github.hspthinking.abmusic.data.local.Song
import io.github.hspthinking.abmusic.data.local.SongSource
import io.github.hspthinking.abmusic.data.media.EmbeddedLyrics
import io.github.hspthinking.abmusic.data.media.SAF
import io.github.hspthinking.abmusic.data.media.audioPermission
import io.github.hspthinking.abmusic.data.repository.DetailContentMode
import io.github.hspthinking.abmusic.data.repository.LyricOrigin
import io.github.hspthinking.abmusic.domain.lyrics.LrcProblem
import java.nio.ByteBuffer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LyricsDeviceTest {
    @get:Rule(order = 0) val audioGrant: GrantPermissionRule = GrantPermissionRule.grant(audioPermission())
    @get:Rule(order = 1) val compose = createEmptyComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ABMusicApplication

    @Test fun localSidecarManualPriorityOffsetAndAutomaticRestore(): Unit = runBlocking {
        val (fixtures, pair) = fixtures()
        val (song, source) = pair
        val automatic = app.lyrics.load(song.songId, source.uri, null)
        assertEquals(LyricOrigin.SIDECAR, automatic.origin)
        assertEquals(listOf(800L, 10_000L), automatic.document?.timeline(0)?.map { it.timeMs })
        val duplicate = fixtures.first { it.songId != song.songId }
        assertNull(app.lyrics.load(duplicate.songId, null, null).document)
        val otherPreference = app.database.music().lyricPreference(duplicate.songId)

        val folder = app.database.music().folders().first { it.folderId == source.folderId }
        val tree = folder.treeUri.toUri()
        val parent = checkNotNull(DocumentsContract.findDocumentPath(app.contentResolver, source.uri.toUri()))
            .path.dropLast(1).last()
        val manual = DocumentsContract.buildDocumentUriUsingTree(tree, "$parent/v020-manual-test.lrc")
        try {
            app.lyrics.importLrc(song.songId, manual)
            app.lyrics.adjust(song.songId, 500)
            val preference = checkNotNull(app.database.music().lyricPreference(song.songId))
            assertNotNull(preference.manualFileId)
            val imported = app.lyrics.load(song.songId, source.uri, preference.manualFileId)
            assertEquals(LyricOrigin.MANUAL, imported.origin)
            assertEquals(10_700L, imported.document?.timeline(preference.userOffsetMs)?.single()?.timeMs)
            app.lyrics.setPreferred(song.songId, "sidecar")
            val saved = checkNotNull(app.database.music().lyricPreference(song.songId))
            assertEquals(preference.manualFileId, saved.manualFileId)
            assertEquals(500L, saved.userOffsetMs)
            assertEquals(LyricOrigin.SIDECAR, app.lyrics.load(song.songId, source.uri, saved.manualFileId, saved.preferredSource).origin)
            val fallback = app.lyrics.load(song.songId, source.uri, saved.manualFileId, "embedded:missing:0")
            assertEquals(LyricOrigin.MANUAL, fallback.origin)
            assertTrue(fallback.preferredUnavailable)
            app.lyrics.setPreferred(song.songId, null)
            assertEquals(saved.manualFileId, app.database.music().lyricPreference(song.songId)?.manualFileId)
            assertEquals(otherPreference, app.database.music().lyricPreference(duplicate.songId))
            app.lyrics.clearManual(song.songId)
            assertEquals(500L, app.database.music().lyricPreference(song.songId)?.userOffsetMs)
            assertEquals(LyricOrigin.SIDECAR, app.lyrics.load(song.songId, source.uri, null).origin)
            assertNotNull(app.contentResolver.openInputStream(manual)?.use { it.readBytes() })
        } finally {
            app.lyrics.setPreferred(song.songId, null)
            app.lyrics.clearManual(song.songId)
            app.lyrics.adjust(song.songId, null)
        }
    }

    @Test fun lyricClickUsesTheSameAbClampAndCoverSwitchPreservesPause(): Unit = runBlocking {
        val (_, pair) = fixtures()
        val (song, _) = pair
        val previous = app.settings.settings.first().detailContentMode
        app.settings.setDetailContentMode(DetailContentMode.COVER)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                fun control(action: (PlaybackController) -> Unit) {
                    screen.onActivity { action(ViewModelProvider(it)[PlaybackController::class.java]) }
                }
                suspend fun await(predicate: (PlaybackState) -> Boolean) = withTimeout(8000) { app.playback.state.first(predicate) }
                control { it.select(listOf(song), song) }
                await { it.song?.songId == song.songId && it.canSeek }
                if (app.playback.state.value.playRequested) control { it.toggle() }
                await { !it.playRequested }
                control { it.mark(song.songId, true, 800) }
                await { it.ab.aMs == 800L }
                control { it.mark(song.songId, false, 2800) }
                control { it.enableAb(song.songId, true) }
                await { it.ab.bMs == 2800L && it.ab.enabled }
                compose.onNodeWithContentDescription("打开播放详情").performClick()
                compose.onNodeWithContentDescription("显示歌词").performClick()
                compose.waitUntil(8000) { compose.onAllNodesWithText("区间外测试").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("区间外测试").assertIsDisplayed().performClick()
                val clamped = await { it.positionMs == 2799L }
                assertFalse(clamped.playRequested)
                assertTrue(clamped.ab.enabled)
                compose.onNodeWithContentDescription("歌词选项").performClick()
                compose.onNodeWithText("歌词来源").assertDoesNotExist()
                compose.onNodeWithText("歌词时间偏移").performClick()
                compose.onNodeWithText("确认").performClick()
                compose.onNodeWithContentDescription("显示封面").performClick()
                withTimeout(8000) { app.settings.settings.first { it.detailContentMode == DetailContentMode.COVER } }
                compose.waitUntil(8000) { compose.onNodeWithContentDescription("显示歌词").isDisplayed() }
                compose.onNodeWithContentDescription("显示歌词").assertIsDisplayed()
                assertEquals(2799L, app.playback.state.value.positionMs)
                assertFalse(app.playback.state.value.playRequested)
            }
        } finally {
            app.settings.setDetailContentMode(previous)
        }
    }

    @Test fun readsSyntheticEmbeddedUsltAndSyltMilliseconds() {
        val uslt = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(0) + "[00:10.200]自制文本".toByteArray()
        assertEquals(10_200L, EmbeddedLyrics.read(id3("USLT", uslt).inputStream())?.lines?.single()?.timeMs)
        val square = "[00:01.000]合[00:01.200]成[00:01.500]"
        val usltSquare = byteArrayOf(3) + "zho".toByteArray() + byteArrayOf(0) + square.toByteArray()
        val squareLine = checkNotNull(EmbeddedLyrics.read(id3("USLT", usltSquare).inputStream())).lines.single()
        assertEquals("合成", squareLine.text)
        assertEquals(listOf(1000L, 1200L), squareLine.words.map { it.timeMs })
        val sylt = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(2, 1, 0) +
            "自制文本".toByteArray() + byteArrayOf(0) + ByteBuffer.allocate(4).putInt(864).array()
        assertEquals(864L, EmbeddedLyrics.read(id3("SYLT", sylt).inputStream())?.lines?.single()?.timeMs)
        fun stamp(word: String, ms: Int) = word.toByteArray() + byteArrayOf(0) + ByteBuffer.allocate(4).putInt(ms).array()
        val grouped = byteArrayOf(3) + "eng".toByteArray() + byteArrayOf(2, 1, 0) +
            stamp("Test ", 1000) + stamp("piece", 1150) + stamp("\nNew", 1500)
        val syltLines = checkNotNull(EmbeddedLyrics.read(id3("SYLT", grouped).inputStream())).lines
        assertEquals(listOf("Test piece", "New"), syltLines.map { it.text })
        assertEquals(listOf(1000L, 1150L), syltLines.first().words.map { it.timeMs })
        val syltSquare = byteArrayOf(3) + "zho".toByteArray() + byteArrayOf(2, 1, 0) +
            stamp("合[00:01:200]成[00:01:500]", 1000)
        val squareSyltLine = checkNotNull(EmbeddedLyrics.read(id3("SYLT", syltSquare).inputStream())).lines.single()
        assertEquals("合成", squareSyltLine.text)
        assertEquals(listOf(1200L, 1500L), squareSyltLine.words.map { it.endMs })
        val utf16 = byteArrayOf(1) + "zho".toByteArray() + byteArrayOf(0, 0) +
            byteArrayOf(0xff.toByte(), 0xfe.toByte()) + "合成静态文本".toByteArray(Charsets.UTF_16LE)
        assertEquals(listOf("合成静态文本"), EmbeddedLyrics.read(id3("USLT", utf16, 4).inputStream())?.plain)
        sylt[4] = 1
        val legacyFrames = checkNotNull(EmbeddedLyrics.read(id3("SYLT", sylt).inputStream()))
        assertEquals(listOf("自制文本"), legacyFrames.plain)
        assertTrue(legacyFrames.lines.isEmpty())
        assertEquals(LrcProblem.FORMAT, EmbeddedLyrics.readAll(id3("USLT", uslt.copyOf(4)).inputStream()).problem)
        val tooLarge = "ID3".toByteArray() + byteArrayOf(4, 0, 0, 2, 0, 0, 1)
        assertEquals(LrcProblem.TOO_LARGE, EmbeddedLyrics.readAll(tooLarge.inputStream()).problem)
        assertNull(EmbeddedLyrics.readAll("RIFF test plain audio".byteInputStream()).problem)
    }

    @Test fun fullscreenSharesLyricOffsetQueueAndAbSeekAfterRecreation() = runBlocking {
        val (items, match) = fixtures()
        val (song, _) = match
        val next = items.first { it.songId != song.songId }
        val previousMode = app.settings.settings.first().detailContentMode
        app.lyrics.adjust(song.songId, null)
        app.settings.setDetailContentMode(DetailContentMode.LYRICS)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                fun control(action: (PlaybackController) -> Unit) {
                    screen.onActivity { action(ViewModelProvider(it)[PlaybackController::class.java]) }
                }
                suspend fun await(step: String, predicate: (PlaybackState) -> Boolean) {
                    checkNotNull(withTimeoutOrNull(8000) { app.playback.state.first(predicate) }) {
                        val state = app.playback.state.value
                        "$step: position=${state.positionMs}, selected=${state.song?.songId == song.songId}, AB=${state.ab}, previous=${state.canPrevious}, next=${state.canNext}"
                    }
                }
                control { it.select(listOf(song, next), next) }
                await("prepare two-song queue") { it.song?.songId == next.songId && it.canSeek }
                control { it.select(listOf(song, next), song) }
                await("select song") { it.song?.songId == song.songId && it.canSeek && it.canNext }
                if (app.playback.state.value.playRequested) control { it.toggle() }
                await("pause") { !it.playRequested }
                control { it.mark(song.songId, true, 800) }
                await("mark A") { it.ab.aMs == 800L }
                control { it.mark(song.songId, false, 2800) }
                control { it.enableAb(song.songId, true) }
                await("enable AB") { it.ab.bMs == 2800L && it.ab.enabled }
                compose.onNodeWithContentDescription("打开播放详情").performClick()
                compose.onNodeWithContentDescription("全屏歌词").performClick()
                compose.onNodeWithTag("fullscreen-lyrics").assertIsDisplayed()
                compose.onNodeWithText("歌词").assertDoesNotExist()
                compose.onNodeWithTag("player-transport").assertIsDisplayed()
                compose.onNodeWithText("AB 循环已开启").assertIsDisplayed()
                compose.waitUntil(8000) { compose.onAllNodesWithText("区间外测试").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("区间外测试").performScrollTo().performClick()
                await("tap outside B") { it.positionMs == 2799L && it.ab.enabled }
                compose.onNodeWithContentDescription("全屏歌词播放进度").performSemanticsAction(SemanticsActions.SetProgress) { set ->
                    assertTrue(set(0f))
                }
                await("seek outside A") { it.positionMs == 800L && it.ab.enabled }
                control { it.seek(song.songId, 1800L) }
                await("seek inside interval") { it.positionMs == 1800L }
                compose.onNodeWithContentDescription("全屏歌词播放进度").performTouchInput {
                    down(center)
                    moveTo(Offset(1f, center.y))
                    up()
                }
                await("drag outside A") { it.positionMs == 800L && it.ab.enabled }
                compose.onNodeWithContentDescription("歌词选项").performClick()
                compose.onNodeWithText("歌词来源").assertDoesNotExist()
                compose.onNodeWithText("歌词时间偏移").performClick()
                compose.onNodeWithText("+0.5 秒").performClick()
                compose.onNodeWithText("确认").performClick()
                checkNotNull(withTimeoutOrNull(8000) { app.lyricSession.current.first { it?.timeline?.firstOrNull()?.timeMs == 1300L } }) {
                    val view = app.lyricSession.current.value
                    "offset=${view?.preference?.userOffsetMs}, first line=${view?.timeline?.firstOrNull()?.timeMs}"
                }
                screen.recreate()
                compose.onNodeWithTag("fullscreen-lyrics").assertIsDisplayed()
                compose.onNodeWithText("返回").performClick()
                compose.onNodeWithContentDescription("全屏歌词").assertIsDisplayed()
                compose.onNodeWithContentDescription("全屏歌词").performClick()
                compose.onNodeWithContentDescription("下一首").performClick()
                await("next song") { it.song?.songId == next.songId && it.canSeek }
                compose.onNodeWithContentDescription("上一首").performClick()
                await("previous song") { it.song?.songId == song.songId && it.ab.enabled }
                compose.onNodeWithText("返回").performClick()
                assertEquals(500L, app.database.music().lyricPreference(song.songId)?.userOffsetMs)
            }
        } finally {
            app.lyrics.adjust(song.songId, null)
            app.settings.setDetailContentMode(previousMode)
        }
    }

    @Test fun authorizedSafAudioPrefersEmbeddedStaticOverTimedSidecar() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("tagFixtures") == "true")
        app.library.scan {}
        val song = app.library.songs.first().first { it.fileName == "v021-saf-static.flac" }
        val source = app.database.music().availableSources(listOf(song.songId)).first { it.sourceType == SAF }
        try {
            val sidecar = app.lyrics.load(song.songId, source.uri, null, "sidecar")
            assertEquals(LyricOrigin.SIDECAR, sidecar.origin)
            assertEquals(800L, sidecar.document?.timeline(0)?.first()?.timeMs)
            val automatic = app.lyrics.load(song.songId, source.uri, null)
            assertEquals(LyricOrigin.EMBEDDED, automatic.origin)
            assertEquals(listOf("synthetic static", "second line"), automatic.document?.plain)
            val parent = checkNotNull(DocumentsContract.findDocumentPath(app.contentResolver, source.uri.toUri()))
                .path.dropLast(1).last()
            val manual = DocumentsContract.buildDocumentUriUsingTree(source.uri.toUri(), "$parent/v020-manual-test.lrc")
            app.lyrics.importLrc(song.songId, manual)
            val saved = checkNotNull(app.database.music().lyricPreference(song.songId))
            assertEquals(LyricOrigin.MANUAL, app.lyrics.load(song.songId, source.uri, saved.manualFileId).origin)
        } finally {
            app.lyrics.clearManual(song.songId)
        }
    }

    private suspend fun fixtures(): Pair<List<Song>, Pair<Song, SongSource>> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("lyricsFixture") == "true")
        app.library.scan {}
        val fixtures = app.library.songs.first().filter { it.fileName == "folder-only.wav" }
        assertEquals(2, fixtures.size)
        val rows = app.database.music().availableSources(fixtures.map { it.songId })
        val source = rows.first { it.sourceType == SAF }
        return fixtures to (fixtures.first { it.songId == source.songId } to source)
    }

    private fun id3(id: String, payload: ByteArray, version: Byte = 3): ByteArray {
        val frame = id.toByteArray(Charsets.US_ASCII) + ByteBuffer.allocate(4).putInt(payload.size).array() +
            byteArrayOf(0, 0) + payload
        require(frame.size < 128)
        return "ID3".toByteArray(Charsets.US_ASCII) + byteArrayOf(version, 0, 0, 0, 0, 0, frame.size.toByte()) + frame
    }
}
