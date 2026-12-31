package io.github.hspthinking.abmusic.playback

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.hspthinking.abmusic.ABMusicApplication
import io.github.hspthinking.abmusic.MainActivity
import io.github.hspthinking.abmusic.data.media.audioPermission
import io.github.hspthinking.abmusic.data.repository.SortField
import io.github.hspthinking.abmusic.domain.model.LibraryTab
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryV020Test {
    @get:Rule(order = 0) val audioGrant: GrantPermissionRule = GrantPermissionRule.grant(audioPermission())
    @get:Rule(order = 1) val compose = createEmptyComposeRule()

    @Test fun favoriteControlsSynchronizeAndUnfavoriteLeavesPlaybackQueueIntact() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ABMusicApplication
        val initial = app.settings.settings.first()
        val previousFavorites = app.favorites.favorites.first()
        val name = "favorite-test-${System.nanoTime()}.wav"
        val uri = writeFixture(app, name, 20_000, 520)
        try {
            app.settings.selectLibraryTab(LibraryTab.SONGS)
            app.settings.sort(SortField.ADDED, false)
            ActivityScenario.launch(MainActivity::class.java).use { activity ->
                app.library.scan {}
                val song = app.library.songs.first().first { it.fileName == name }
                compose.onNodeWithText("搜索").performClick()
                compose.onNodeWithText("歌曲名、歌手或文件名").performTextInput(song.title.dropLast(3))
                compose.waitUntil(8000) { compose.onAllNodesWithText(song.title).fetchSemanticsNodes().isNotEmpty() }
                compose.onAllNodesWithText(song.title).onFirst().performScrollTo().performClick()
                checkNotNull(withTimeoutOrNull(8000) { app.playback.state.first { it.song?.songId == song.songId && it.canSeek } }) {
                    "Selected fixture did not become seekable"
                }
                compose.onNodeWithContentDescription("收藏歌曲").performClick()
                val addedAt = checkNotNull(withTimeoutOrNull(8000) { app.favorites.favorites.first { song.songId in it } }) {
                    "Detail favorite did not save"
                }.getValue(song.songId)
                app.favorites.set(song.songId, true)
                assertEquals(addedAt, app.favorites.favorites.first()[song.songId])

                compose.onNodeWithText("返回").performClick()
                val libraryTab = compose.onNodeWithTag("nav-library")
                val favoritesTab = compose.onNodeWithTag("nav-favorites")
                assertTrue(favoritesTab.fetchSemanticsNode().boundsInRoot.center.x > libraryTab.fetchSemanticsNode().boundsInRoot.center.x)
                favoritesTab.performClick()
                favoritesTab.assertIsSelected()
                compose.onNodeWithText("歌曲").assertDoesNotExist()
                compose.waitForIdle()
                checkNotNull(withTimeoutOrNull(8000) { app.settings.settings.first { it.lastLibraryTab == LibraryTab.FAVORITES } }) {
                    "Favorites tab was not persisted"
                }
                activity.recreate()
                val before = app.playback.state.value.queue.map { it.songId }
                compose.onNodeWithContentDescription("${song.title} 的更多操作").performScrollTo().performClick()
                compose.onNodeWithText("取消收藏").performClick()
                checkNotNull(withTimeoutOrNull(8000) { app.favorites.favorites.first { song.songId !in it } }) {
                    "Row unfavorite did not save"
                }
                if (previousFavorites.isEmpty()) compose.onNodeWithText("暂无收藏歌曲").assertIsDisplayed()
                else compose.onNodeWithContentDescription("${song.title} 的更多操作").assertDoesNotExist()
                assertEquals(song.songId, app.playback.state.value.song?.songId)
                assertEquals(before, app.playback.state.value.queue.map { it.songId })
            }
        } finally {
            app.settings.selectLibraryTab(initial.lastLibraryTab)
            app.settings.sort(initial.sortField, initial.sortAscending)
            app.contentResolver.delete(uri, null, null)
        }
    }
}
