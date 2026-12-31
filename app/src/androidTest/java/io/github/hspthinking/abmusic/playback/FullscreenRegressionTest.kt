package io.github.hspthinking.abmusic.playback

import android.provider.DocumentsContract
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.core.net.toUri
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.hspthinking.abmusic.ABMusicApplication
import io.github.hspthinking.abmusic.MainActivity
import io.github.hspthinking.abmusic.data.media.SAF
import io.github.hspthinking.abmusic.data.media.audioPermission
import io.github.hspthinking.abmusic.data.repository.DetailContentMode
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FullscreenRegressionTest {
    @get:Rule(order = 0) val audioGrant: GrantPermissionRule = GrantPermissionRule.grant(audioPermission())
    @get:Rule(order = 1) val compose = createEmptyComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ABMusicApplication

    @Test fun scrollFollowAndTwentyCyclesSurviveFullscreenNavigation() = runBlocking<Unit> {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue(arguments.getString("tagFixtures") == "true")
        val bracketFixture = arguments.getString("bracketFixture") == "true"
        val detail = app.settings.settings.first().detailContentMode
        app.settings.setDetailContentMode(DetailContentMode.LYRICS)
        app.library.scan {}
        val song = app.library.songs.first().first { it.fileName == "v021-saf-static.flac" }
        val source = app.database.music().availableSources(listOf(song.songId)).first { it.sourceType == SAF }
        val parent = checkNotNull(DocumentsContract.findDocumentPath(app.contentResolver, source.uri.toUri())).path.dropLast(1).last()
        val fixtureName = if (bracketFixture) "v023-square-test.lrc" else "v021-scroll-test.lrc"
        val lyric = DocumentsContract.buildDocumentUriUsingTree(source.uri.toUri(), "$parent/$fixtureName")
        try {
            app.lyrics.importLrc(song.songId, lyric)
            ActivityScenario.launch(MainActivity::class.java).use { screen ->
                fun control(action: (PlaybackController) -> Unit) {
                    screen.onActivity { action(ViewModelProvider(it)[PlaybackController::class.java]) }
                }
                suspend fun await(predicate: (PlaybackState) -> Boolean) =
                    withTimeout(10_000) { app.playback.state.first(predicate) }
                control { it.select(listOf(song), song) }
                await { it.song?.songId == song.songId && it.canSeek }
                if (app.playback.state.value.playRequested) control { it.toggle() }
                await { !it.playRequested }
                control { it.mark(song.songId, true, 800) }
                await { it.ab.aMs == 800L }
                control { it.mark(song.songId, false, 1550) }
                await { it.ab.bMs == 1550L && it.ab.enabled }
                compose.onNodeWithContentDescription("打开播放详情").performClick()
                if (bracketFixture) {
                    compose.waitUntil(8000) { compose.onNodeWithText("Loop start").isDisplayed() }
                    compose.onNodeWithText("[00:", substring = true).assertDoesNotExist()
                }
                compose.onNodeWithContentDescription("全屏歌词").performClick()
                compose.waitUntil(8000) { compose.onNodeWithText("Loop start").isDisplayed() }
                if (bracketFixture || arguments.getString("wordFixture") == "true") {
                    compose.onNodeWithText("[00:", substring = true).assertDoesNotExist()
                    fun highlightStartsAt(index: Int) = compose.onNodeWithText("Loop start").fetchSemanticsNode()
                        .config.getOrNull(SemanticsProperties.Text).orEmpty().any { text ->
                            text.spanStyles.any { it.start == index && it.item.color.alpha == 1f }
                        }
                    control { it.seek(song.songId, 1200) }
                    await { it.positionMs == 1200L }
                    compose.waitUntil(8000) { highlightStartsAt(5) }
                    control { it.seek(song.songId, 800) }
                    await { it.positionMs == 800L }
                    compose.waitUntil(8000) { highlightStartsAt(0) }
                }
                compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy)).performTouchInput { swipeUp() }
                compose.onNodeWithText("回到当前歌词").assertIsDisplayed().performClick()

                val loops = async(start = CoroutineStart.UNDISPATCHED) {
                    var previous = 800L
                    var count = 0
                    withTimeout(38_000) {
                        app.playback.state.map { state ->
                            check(state.song?.songId == song.songId && state.ab.enabled)
                            state.positionMs
                        }.transform<Long, Int> { position ->
                            if (previous - position >= 320 && position < 1100) emit(++count)
                            previous = position
                        }.first { it >= 20 }
                    }
                }
                compose.onNodeWithContentDescription("播放").performClick()
                await { it.playing }
                compose.onNodeWithText("返回").performClick()
                compose.onNodeWithContentDescription("全屏歌词").performClick()
                compose.onNodeWithTag("fullscreen-lyrics").assertIsDisplayed()
                assertEquals(20, loops.await())
                assertTrue(app.playback.state.value.ab.enabled)
                compose.onNodeWithContentDescription("暂停").performClick()
                await { !it.playRequested }
                compose.onNodeWithContentDescription("播放队列").performClick()
                compose.onNodeWithText("播放队列").assertIsDisplayed()
            }
        } finally {
            app.lyrics.clearManual(song.songId)
            app.settings.setDetailContentMode(detail)
        }
    }
}
