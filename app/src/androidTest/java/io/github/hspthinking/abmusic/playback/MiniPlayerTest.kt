package io.github.hspthinking.abmusic.playback

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.hspthinking.abmusic.ABMusicApplication
import io.github.hspthinking.abmusic.MainActivity
import io.github.hspthinking.abmusic.data.media.audioPermission
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MiniPlayerTest {
    @get:Rule(order = 0) val audioGrant: GrantPermissionRule = GrantPermissionRule.grant(audioPermission())
    @get:Rule(order = 1) val compose = createEmptyComposeRule()

    @Test fun miniSeekClampsWhilePausedCancelsPreviewAndAllowsManualNext(): Unit = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ABMusicApplication
        val names = List(2) { "mini-v020-${System.nanoTime()}-$it.wav" }
        val uris = names.mapIndexed { i, name -> writeFixture(app, name, 16_000, 400 + 50 * i) }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                app.library.scan {}
                val songsByName = app.library.songs.first().associateBy { it.fileName }
                val queue = names.map { checkNotNull(songsByName[it]) }
                val (x, y) = queue
                fun controls(action: (PlaybackController) -> Unit) {
                    screen.onActivity { activity -> action(ViewModelProvider(activity)[PlaybackController::class.java]) }
                }
                suspend fun await(predicate: (PlaybackState) -> Boolean) =
                    withTimeout(8000) { app.playback.state.first(predicate) }
                controls { it.select(queue, x) }
                await { it.song?.songId == x.songId && it.canSeek }
                controls { it.toggle() }
                await { !it.playRequested }
                controls { it.mark(x.songId, true, 1_000L) }
                await { it.ab.aMs == 1_000L }
                controls { it.mark(x.songId, false, 2_200L) }
                await { it.ab.enabled && it.abSave == AbSaveStatus.SAVED }

                val slider = compose.onNodeWithContentDescription("迷你播放器进度")
                slider.performSemanticsAction(SemanticsActions.SetProgress) { it(0.9f) }
                val clamped = await { it.positionMs == 2_199L }
                assertTrue(clamped.ab.enabled && !clamped.playRequested)
                slider.performTouchInput {
                    down(center)
                    moveTo(Offset(width * 0.1f, center.y))
                    cancel()
                }
                compose.waitForIdle()
                assertEquals(2_199L, app.playback.state.value.positionMs)

                compose.onNodeWithContentDescription("打开播放详情").performClick()
                compose.onNodeWithTag("player-detail").assertIsDisplayed()
                compose.onNodeWithText("正在播放").assertDoesNotExist()
                assertEquals(2_199L, app.playback.state.value.positionMs)
                compose.onNodeWithText("返回").performClick()
                compose.onNodeWithContentDescription("下一首").performClick()
                await { it.song?.songId == y.songId && it.canSeek }
                compose.onNodeWithContentDescription("下一首").assertIsNotEnabled()
            }
        } finally {
            uris.forEach { app.contentResolver.delete(it, null, null) }
        }
    }
}
