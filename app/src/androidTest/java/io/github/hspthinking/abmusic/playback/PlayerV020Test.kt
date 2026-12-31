package io.github.hspthinking.abmusic.playback

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.hspthinking.abmusic.ABMusicApplication
import io.github.hspthinking.abmusic.MainActivity
import io.github.hspthinking.abmusic.data.media.audioPermission
import io.github.hspthinking.abmusic.data.repository.DetailContentMode
import io.github.hspthinking.abmusic.data.repository.SeekbarStyle
import kotlinx.coroutines.delay
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerV020Test {
    @get:Rule(order = 0) val audioGrant: GrantPermissionRule = GrantPermissionRule.grant(audioPermission())
    @get:Rule(order = 1) val compose = createEmptyComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ABMusicApplication

    @Test fun bothDetailStylesUseTheSameAbSeekAndLinearPreferenceSurvivesRecreation(): Unit = runBlocking {
        val prior = app.settings.settings.first()
        app.settings.setDetailContentMode(DetailContentMode.COVER)
        app.settings.setDetailSeekbarStyle(SeekbarStyle.WAVEFORM)
        val name = "detail-wave-${System.nanoTime()}.wav"
        val uri = writeFixture(app, name, 16_000, 414)
        try {
            ActivityScenario.launch(MainActivity::class.java).use { activity ->
                app.library.scan {}
                val song = app.library.songs.first().first { it.fileName == name }
                fun control(action: (PlaybackController) -> Unit) {
                    activity.onActivity { action(ViewModelProvider(it)[PlaybackController::class.java]) }
                }
                suspend fun await(predicate: (PlaybackState) -> Boolean) =
                    withTimeout(8000) { app.playback.state.first(predicate) }
                control { it.select(listOf(song), song) }
                await { it.song?.songId == song.songId && it.canSeek }
                if (app.playback.state.value.playRequested) control { it.toggle() }
                await { !it.playRequested }
                control { it.mark(song.songId, true, 1_000) }
                await { it.ab.aMs == 1_000L }
                control { it.mark(song.songId, false, 2_200) }
                await { it.ab.enabled && it.abSave == AbSaveStatus.SAVED }

                compose.onNodeWithContentDescription("打开播放详情").performClick()
                compose.waitUntil(8000) { compose.onNodeWithTag("waveform-track").isExisting() }
                val seek = compose.onNodeWithContentDescription("播放进度")
                seek.performSemanticsAction(SemanticsActions.SetProgress) { it(0.9f) }
                assertEquals(2199L, await { it.positionMs == 2199L }.positionMs)

                compose.onNodeWithText("返回").performClick()
                compose.onNodeWithText("设置").performClick()
                compose.onNodeWithText("播放详情页进度条样式").performScrollTo().performClick()
                compose.onNodeWithText("普通").performClick()
                withTimeout(8000) { app.settings.settings.first { it.detailSeekbarStyle == SeekbarStyle.LINEAR } }
                activity.recreate()
                compose.onNodeWithContentDescription("打开播放详情").performClick()
                compose.onNodeWithTag("linear-track").assertIsDisplayed()
                seek.performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
                val snapped = await { it.positionMs == 1000L }
                assertTrue(snapped.ab.enabled)
                assertFalse(snapped.playRequested)
            }
        } finally {
            app.settings.setDetailContentMode(prior.detailContentMode)
            app.settings.setDetailSeekbarStyle(prior.detailSeekbarStyle)
            app.contentResolver.delete(uri, null, null)
        }
    }

    @Test fun failedFavoriteForeignKeyWriteDoesNotPublishAFavorite(): Unit = runBlocking {
        val unknown = UUID.randomUUID().toString()
        assertTrue(runCatching { app.favorites.set(unknown, true) }.isFailure)
        assertFalse(unknown in app.favorites.favorites.first())
    }

    @Test fun prefetchesCurrentAndNextTwoBeforeDetailThenResumesWholeLibrary() = runBlocking {
        val old = app.settings.settings.first().detailSeekbarStyle
        val name = "schedule-${System.nanoTime()}"
        app.settings.setDetailSeekbarStyle(SeekbarStyle.LINEAR)
        withTimeout(5000) { app.waveformScheduler.status.first { it.limited } }
        val uris = List(4) { writeFixture(app, "$name-$it.wav", 6000, 470 + it * 10) }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { activity ->
                app.library.scan {}
                val songs = app.library.songs.first().filter { it.fileName.startsWith(name) }.sortedBy { it.fileName }
                assertEquals(4, songs.size)
                val tail = songs.last()
                val source = app.database.music().availableSources(listOf(tail.songId)).first()
                activity.onActivity { ViewModelProvider(it)[PlaybackController::class.java].select(songs.take(3), songs.first()) }
                val priority = songs.take(3).map { it.songId }
                withTimeout(10_000) { app.waveformScheduler.frames.first { frames -> priority.all { it in frames } } }
                assertEquals(null, app.waveforms.readCached(tail, source))
                app.settings.setDetailSeekbarStyle(SeekbarStyle.WAVEFORM)
                withTimeout(20_000) {
                    while (app.waveforms.readCached(tail, source) == null) delay(80)
                }
                compose.onNodeWithContentDescription("打开播放详情").performClick()
                compose.onNodeWithTag("waveform-track").assertIsDisplayed()
                compose.onNodeWithText("正在生成波形").assertDoesNotExist()
                app.library.scan {}
                assertTrue(checkNotNull(app.waveforms.readCached(tail, source)).any { it > 0.03f })
            }
        } finally {
            app.settings.setDetailSeekbarStyle(old)
            uris.forEach { app.contentResolver.delete(it, null, null) }
        }
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.isExisting(): Boolean =
        runCatching { fetchSemanticsNode() }.isSuccess
}
