package io.github.hspthinking.abmusic.playback

import android.content.ComponentName
import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.os.bundleOf
import androidx.media3.session.MediaController
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.google.common.util.concurrent.ListenableFuture
import io.github.hspthinking.abmusic.ABMusicApplication
import io.github.hspthinking.abmusic.MainActivity
import io.github.hspthinking.abmusic.data.media.audioPermission
import io.github.hspthinking.abmusic.data.repository.SettingSwitch
import io.github.hspthinking.abmusic.domain.abloop.AbRange
import io.github.hspthinking.abmusic.domain.model.LibraryTab
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackDeviceTest {
    @get:Rule(order = 0) val audioGrant: GrantPermissionRule = GrantPermissionRule.grant(audioPermission())
    @get:Rule(order = 1) val compose = createEmptyComposeRule()

    @Test fun realWavLoopsAtInteriorAndEofAndKeepsEachSongsSettings() = runBlocking {
        val test = InstrumentationRegistry.getInstrumentation()
        val app = test.targetContext.applicationContext as ABMusicApplication
        val stamp = System.nanoTime()
        val xFile = "ab-x-$stamp.wav"
        val yFile = "ab-y-$stamp.wav"
        val uris = mutableListOf<Uri>()
        var client: MediaController? = null
        try {
            uris += writeFixture(app, xFile, 3200, 440)
            uris += writeFixture(app, yFile, 2600, 660)
            val captured = ActivityScenario.launch(MainActivity::class.java)
            captured.use {
                app.library.scan {}
                val songs = withTimeout(10_000) {
                    app.library.songs.first { rows -> rows.any { it.fileName == xFile } && rows.any { it.fileName == yFile } }
                }
                val x = songs.first { it.fileName == xFile }.songId
                val y = songs.first { it.fileName == yFile }.songId
                lateinit var connection: ListenableFuture<MediaController>
                test.runOnMainSync {
                    connection = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
                }
                val controller = connection.get(8, TimeUnit.SECONDS).also { client = it }
                fun action(command: MusicCommand, args: Bundle) {
                    lateinit var result: ListenableFuture<SessionResult>
                    test.runOnMainSync { result = controller.sendCustomCommand(command.command, args) }
                    assertEquals(SessionResult.RESULT_SUCCESS, result.get(5, TimeUnit.SECONDS).resultCode)
                }
                suspend fun state(condition: (PlaybackState) -> Boolean): PlaybackState =
                    withTimeout(8_000) { app.playback.state.first(condition) }
                fun choose(song: String) = action(MusicCommand.QUEUE_ITEM, bundleOf("song" to song))
                fun point(song: String, a: Boolean, ms: Long) = action(
                    if (a) MusicCommand.AB_A else MusicCommand.AB_B,
                    bundleOf("song" to song, "fine" to true, "ms" to ms),
                )
                fun toggle(song: String, enabled: Boolean) =
                    action(MusicCommand.AB_ENABLE, bundleOf("song" to song, "enabled" to enabled))

                action(MusicCommand.SELECT, bundleOf("song" to x, "ids" to arrayListOf(x, y)))
                val opened = state { it.song?.songId == x && it.canSeek && it.playing }
                point(x, true, 100)
                state { it.ab == AbRange(100) && it.abSave == AbSaveStatus.SAVED }
                point(x, false, 800)
                state { it.ab == AbRange(100, 800, true) && it.abSave == AbSaveStatus.SAVED }
                assertLoops(app, x, 100, 800, 20)

                val end = opened.durationMs
                point(x, false, end)
                state { it.ab == AbRange(100, end, true) && it.abSave == AbSaveStatus.SAVED }
                point(x, true, end - 700)
                state { it.ab == AbRange(end - 700, end, true) && it.abSave == AbSaveStatus.SAVED }
                assertLoops(app, x, end - 700, end, 4)

                choose(y)
                assertEquals(AbRange(), state { it.song?.songId == y && it.canSeek }.ab)
                point(y, true, 0)
                state { it.ab == AbRange(0) && it.abSave == AbSaveStatus.SAVED }
                point(y, false, 500)
                state { it.ab == AbRange(0, 500, true) && it.abSave == AbSaveStatus.SAVED }
                assertLoops(app, y, 0, 500, 3)
                toggle(y, false)
                state { it.ab == AbRange(0, 500) && it.abSave == AbSaveStatus.SAVED }

                repeat(20) { index ->
                    val id = if (index % 2 == 0) x else y
                    val expected = if (id == x) AbRange(end - 700, end, true) else AbRange(0, 500)
                    choose(id)
                    val loaded = state { it.song?.songId == id && it.canSeek }
                    assertEquals(expected, loaded.ab)
                }
                choose(x)
                state { it.song?.songId == x && it.canSeek && it.playing }
                test.runOnMainSync { controller.pause() }
                val paused = state { !it.playRequested && !it.playing }
                assertTrue(paused.ab.enabled)
                test.runOnMainSync { controller.seekTo(0) }
                assertEquals(end - 700, state { it.positionMs == end - 700 }.positionMs)
                test.runOnMainSync { controller.play() }
                assertLoops(app, x, end - 700, end, 2)

                toggle(x, false)
                state { it.ab == AbRange(end - 700, end) && it.abSave == AbSaveStatus.SAVED }
                choose(y)
                state { it.song?.songId == y && it.canSeek }
                choose(x)
                assertFalse(state { it.song?.songId == x && it.canSeek }.ab.enabled)
                point(x, false, end - 60)
                point(x, false, end - 40)
                point(x, false, end - 100)
                choose(y)
                state { it.song?.songId == y && it.canSeek }
                assertEquals(end - 100, app.database.music().loop(x)?.bMs)
                assertEquals(500L, app.database.music().loop(y)?.bMs)
                choose(x)
                state { it.song?.songId == x && it.canSeek }
                toggle(x, true)
                state { it.ab.enabled && it.abSave == AbSaveStatus.SAVED }
                app.settings.set(SettingSwitch.RESTORE_ENABLED, false)
                delay(120)
                choose(y)
                state { it.song?.songId == y && it.canSeek }
                choose(x)
                assertFalse(state { it.song?.songId == x && it.canSeek }.ab.enabled)
                point(x, false, end - 50)
                state { it.ab.bMs == end - 50 && it.abSave == AbSaveStatus.SAVED }
                assertTrue(checkNotNull(app.database.music().loop(x)).enabled)
                app.settings.set(SettingSwitch.RESTORE_ENABLED, true)
                app.settings.set(SettingSwitch.REMEMBER_AB, false)
                state { it.abSave == AbSaveStatus.TEMPORARY }
                action(MusicCommand.AB_CLEAR, bundleOf("song" to x))
                state { it.ab == AbRange() && it.abSave == AbSaveStatus.NONE }
                assertNotNull(app.database.music().loop(x))
                app.settings.set(SettingSwitch.REMEMBER_AB, true)
                state { it.ab == AbRange(end - 700, end - 50, true) && it.abSave == AbSaveStatus.SAVED }
                action(MusicCommand.AB_CLEAR, bundleOf("song" to x))
                state { it.ab == AbRange() && it.abSave == AbSaveStatus.NONE }
                assertNull(app.database.music().loop(x))
                assertNotNull(app.database.music().loop(y))
            }
        } finally {
            app.settings.set(SettingSwitch.RESTORE_ENABLED, true)
            app.settings.set(SettingSwitch.REMEMBER_AB, true)
            client?.let { controller -> test.runOnMainSync { controller.pause(); controller.release() } }
            uris.forEach { app.contentResolver.delete(it, null, null) }
        }
    }

    @Test fun composePreventsUnsetBAndCancelsFineAdjustment() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ABMusicApplication
        val previousTab = app.settings.settings.first().lastLibraryTab
        app.settings.selectLibraryTab(LibraryTab.SONGS)
        val file = "ab-ui-${System.nanoTime()}.wav"
        val uri = writeFixture(app, file, 15_000, 440)
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                app.library.scan {}
                val song = withTimeout(8_000) { app.library.songs.first { rows -> rows.any { it.fileName == file } } }
                    .first { it.fileName == file }
                compose.onNodeWithText("搜索").performClick()
                compose.onNodeWithText("歌曲名、歌手或文件名").performTextInput(song.title.dropLast(3))
                compose.waitUntil(8_000) { compose.onAllNodesWithText(song.title).fetchSemanticsNodes().isNotEmpty() }
                compose.onAllNodesWithText(song.title).onFirst().performScrollTo().performClick()
                withTimeout(8_000) { app.playback.state.first { it.song?.songId == song.songId && it.playing } }
                compose.onNodeWithContentDescription("暂停").assertIsDisplayed().performClick()
                compose.onNodeWithText("设为 B").assertIsNotEnabled()
                compose.onNodeWithText("设为 A").assertIsDisplayed().performClick()
                val a = withTimeout(8_000) {
                    app.playback.state.first { it.ab.aMs != null && it.abSave == AbSaveStatus.SAVED }
                }.ab.aMs
                compose.onNodeWithText("A ·", substring = true).assertIsDisplayed().performClick()
                compose.onNodeWithText("精调 A 点").assertIsDisplayed()
                compose.onNodeWithText("+0.1 s").performClick()
                compose.onNodeWithText("取消").performClick()
                assertEquals(a, app.playback.state.value.ab.aMs)
                assertEquals(a, app.database.music().loop(song.songId)?.aMs)
            }
        } finally {
            app.contentResolver.delete(uri, null, null)
            app.settings.selectLibraryTab(previousTab)
        }
    }

    private suspend fun assertLoops(app: ABMusicApplication, id: String, a: Long, b: Long, repetitions: Int) {
        var previous = -1L
        var count = 0
        withTimeout(repetitions * (b - a) + 8_000L) {
            app.playback.state.first { now ->
                assertEquals(id, now.song?.songId)
                if (now.playing) {
                    if (previous in a until b && previous - now.positionMs >= 160) count++
                    previous = now.positionMs
                }
                count >= repetitions
            }
        }
    }

}

internal fun writeFixture(
    app: ABMusicApplication,
    name: String,
    durationMs: Int,
    frequency: Int,
    amplitude: (frame: Int, length: Int) -> Int = { _, _ -> 2400 },
): Uri {
    val rate = 8000
    val length = rate * durationMs / 1000
    val wav = ByteBuffer.allocate(44 + length * 2).order(ByteOrder.LITTLE_ENDIAN)
    wav.put("RIFF".toByteArray()).putInt(36 + length * 2).put("WAVE".toByteArray())
    wav.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
    wav.putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
    wav.put("data".toByteArray()).putInt(length * 2)
    repeat(length) { frame ->
        val value = (amplitude(frame, length) * kotlin.math.sin(2 * Math.PI * frequency * frame / rate)).toInt()
        wav.putShort(value.toShort())
    }
    val resolver = app.contentResolver
    val uri = checkNotNull(resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, name)
        put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")
        put(MediaStore.MediaColumns.RELATIVE_PATH, "Music/ABDeviceTests")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }))
    try {
        checkNotNull(resolver.openOutputStream(uri)).use { it.write(wav.array()) }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    } catch (error: Throwable) {
        resolver.delete(uri, null, null)
        throw error
    }
    return uri
}
