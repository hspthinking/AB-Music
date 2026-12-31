package io.github.hspthinking.abmusic.playback

import android.provider.DocumentsContract
import androidx.core.net.toUri
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.hspthinking.abmusic.ABMusicApplication
import io.github.hspthinking.abmusic.MainActivity
import io.github.hspthinking.abmusic.data.media.audioPermission
import io.github.hspthinking.abmusic.data.repository.DetailContentMode
import io.github.hspthinking.abmusic.data.repository.LyricOrigin
import io.github.hspthinking.abmusic.data.repository.SeekbarStyle
import io.github.hspthinking.abmusic.domain.abloop.AbRange
import io.github.hspthinking.abmusic.domain.model.LibraryTab
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Run seed against the archived 0.2.0 APK, then verify after adb install -r. */
@RunWith(AndroidJUnit4::class)
class UpgradeV021Test {
    @get:Rule val audioGrant: GrantPermissionRule = GrantPermissionRule.grant(audioPermission())
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as ABMusicApplication
    private val dao get() = app.database.music()

    @Test fun keepsVersion2RowsAndPrivateLyricsAcrossInstall() = runBlocking {
        val action = InstrumentationRegistry.getArguments().getString("v021Upgrade")
        assumeTrue(action in listOf("seed", "verify", "restart", "cache"))
        val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName
        val baseline = JSONObject(File(app.filesDir, "v010-upgrade-fixture.json").readText())
        val ids = baseline.getJSONArray("ids").let { array -> List(array.length(), array::getString) }
        val comparison = File(app.filesDir, "v021-upgrade-fixture.json")
        ActivityScenario.launch(MainActivity::class.java).use { screen ->
            val restored = withTimeout(15_000) { app.playback.state.first { it.song?.songId == ids.first() && it.canSeek } }
            assertFalse(restored.playRequested)
            assertEquals(AbRange(321L, 3608L, true), restored.ab)
            if (action == "verify" || action == "restart") assertEquals(1337L, restored.positionMs)
            when (action) {
                "seed" -> {
                    assertEquals("0.2.0", version)
                    screen.onActivity { ViewModelProvider(it)[PlaybackController::class.java].seek(ids[0], 1337L) }
                    withTimeout(8000) { app.playback.state.first { it.positionMs == 1337L } }
                    withTimeout(8000) { while (dao.snapshot()?.positionMs != 1337L) delay(40) }
                    val folder = dao.folders().first { it.treeUri.toUri().let(DocumentsContract::getTreeDocumentId).endsWith("/ABFixtures") }
                    val tree = folder.treeUri.toUri()
                    val manual = DocumentsContract.buildDocumentUriUsingTree(tree,
                        DocumentsContract.getTreeDocumentId(tree) + "/v021-upgrade-test.lrc")
                    app.favorites.set(ids[0], true)
                    app.favorites.set(ids[1], true)
                    app.lyrics.importLrc(ids[0], manual)
                    app.lyrics.adjust(ids[0], null)
                    app.lyrics.adjust(ids[0], 500L)
                    app.lyrics.adjust(ids[1], null)
                    app.lyrics.adjust(ids[1], -300L)
                    app.settings.setDetailSeekbarStyle(SeekbarStyle.LINEAR)
                    app.settings.setDetailContentMode(DetailContentMode.LYRICS)
                    app.settings.selectLibraryTab(LibraryTab.FAVORITES)
                    assertTrue(File(app.cacheDir, "waveforms").listFiles().orEmpty().any { it.extension == "peaks" })
                    comparison.writeText(capture(ids).toString())
                }
                "verify" -> {
                    assertEquals("0.2.1", version)
                    val saved = JSONObject(comparison.readText())
                    val actual = capture(ids)
                    for (key in saved.keys()) assertEquals(key, saved.get(key).toString(), actual.get(key).toString())
                    val lyric = checkNotNull(dao.lyricPreference(ids[0]))
                    assertNull(lyric.preferredSource)
                    val result = app.lyrics.load(ids[0], restored.sourceUri, lyric.manualFileId)
                    assertEquals(LyricOrigin.MANUAL, result.origin)
                    assertEquals(10_700L, result.document?.timeline(lyric.userOffsetMs)?.single()?.timeMs)
                    val frames = withTimeout(15_000) { app.waveformScheduler.frames.first { ids[0] in it } }
                    assertEquals(1024, frames.getValue(ids[0]).rms.size)
                    assertTrue(File(app.cacheDir, "waveforms-v2").listFiles().orEmpty().any { it.extension == "rms" })
                    assertTrue(File(app.cacheDir, "waveforms").listFiles().orEmpty().any { it.extension == "peaks" })
                    app.lyrics.setPreferred(ids[0], "manual")
                }
                "restart", "cache" -> {
                    assertEquals("0.2.1", version)
                    val session = withTimeout(15_000) {
                        app.lyricSession.current.first { it?.songId == ids[0] && it.result?.origin == LyricOrigin.MANUAL }
                    }
                    assertEquals("manual", session?.preference?.preferredSource)
                    assertEquals(500L, session?.preference?.userOffsetMs)
                    assertEquals(10_700L, session?.timeline?.single()?.timeMs)
                    if (action == "cache") {
                        val expected = JSONObject(comparison.readText())
                        val actual = capture(ids)
                        for (key in listOf("loops", "source", "folders", "queue", "favorites")) {
                            assertEquals(key, expected.get(key).toString(), actual.get(key).toString())
                        }
                        val frames = withTimeout(15_000) { app.waveformScheduler.frames.first { ids[0] in it } }
                        assertEquals(1024, frames.getValue(ids[0]).rms.size)
                        assertTrue(File(app.cacheDir, "waveforms-v2").listFiles().orEmpty().any { it.extension == "rms" })
                    }
                }
            }
        }
    }

    private suspend fun capture(ids: List<String>): JSONObject {
        val files = File(app.filesDir, "lyrics")
        return JSONObject()
            .put("loops", JSONArray(ids.map { dao.loop(it)?.toString() ?: "" }))
            .put("source", JSONArray(dao.availableSources(ids).map { listOf(it.songId, it.sourceKey, it.uri).joinToString("|") }))
            .put("folders", JSONArray(dao.folders().sortedBy { it.folderId }.map { listOf(it.folderId, it.treeUri, it.enabled).joinToString("|") }))
            .put("queue", JSONArray(dao.queue().map { it.toString() }))
            .put("snapshot", dao.snapshot()?.let { listOf(it.currentSongId, it.positionMs, it.ordinaryRepeatMode, it.shuffleEnabled).joinToString("|") })
            .put("favorites", JSONArray(app.favorites.favorites.first().toSortedMap().map { (id, timestamp) -> "$id|$timestamp" }))
            .put("lyrics", JSONArray(ids.map { id ->
                dao.lyricPreference(id)?.let { pref ->
                    val copy = pref.manualFileId?.let { File(files, "$it.lrc").readText() }
                    listOf(pref.songId, pref.manualFileId, pref.userOffsetMs, pref.updatedAtMs, copy).joinToString("|")
                } ?: ""
            }))
            .put("settings", app.settings.settings.first().toString())
    }
}
