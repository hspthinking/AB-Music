package io.github.hspthinking.abmusic.playback

import android.content.ComponentName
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
import io.github.hspthinking.abmusic.data.repository.SortField
import io.github.hspthinking.abmusic.domain.abloop.AbRange
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Opt in on a dedicated AVD, first with an archived v0.1 APK, then after adb install -r. */
@RunWith(AndroidJUnit4::class)
class UpgradeFixtureTest {
    @get:Rule val audioGrant: GrantPermissionRule = GrantPermissionRule.grant(audioPermission())

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as ABMusicApplication
    private val dao get() = app.database.music()

    @Test fun preservesV010DataAcrossPackageUpdate() = runBlocking {
        val action = InstrumentationRegistry.getArguments().getString("upgradeFixture")
        assumeTrue(action == "seed" || action == "verify")
        val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName
        val manifest = File(app.filesDir, "v010-upgrade-fixture.json")
        ActivityScenario.launch(MainActivity::class.java).use {
            if (action == "seed") {
                assertEquals("0.1.0", version)
                check(!manifest.exists()) { "Use a dedicated AVD without an existing fixture" }
                seed(manifest)
            } else {
                assertEquals("0.2.0", version)
                verify(JSONObject(manifest.readText()))
            }
        }
    }

    private suspend fun seed(manifest: File) {
        app.settings.set(SettingSwitch.REMEMBER_AB, true)
        app.settings.set(SettingSwitch.RESTORE_ENABLED, true)
        app.settings.set(SettingSwitch.MEDIA_STORE, true)
        app.settings.set(SettingSwitch.SHOW_AB_BADGE, false)
        app.settings.set(SettingSwitch.JUMP_TO_A, false)
        app.settings.sort(SortField.ADDED, false)
        val label = System.nanoTime()
        val names = List(4) { "v010-upgrade-$label-$it.wav" }
        names.forEachIndexed { index, name -> writeFixture(app, name, 9000, 440 + index * 33) }
        app.library.scan {}
        val byName = app.library.songs.first().associateBy { it.fileName }
        val ids = names.map { checkNotNull(byName[it]).songId }
        val pending = onMain {
            MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java))).buildAsync()
        }
        val client = pending.get(10, TimeUnit.SECONDS)
        try {
            fun action(command: MusicCommand, vararg args: Pair<String, Any>) {
                val future = onMain { client.sendCustomCommand(command.command, bundleOf(*args)) }
                assertEquals(SessionResult.RESULT_SUCCESS, future.get(5, TimeUnit.SECONDS).resultCode)
            }
            action(MusicCommand.SELECT, "song" to ids[0], "ids" to ArrayList(ids))
            for ((index, id) in ids.withIndex()) {
                if (index > 0) action(MusicCommand.QUEUE_ITEM, "song" to id)
                await { it.song?.songId == id && it.canSeek }
                val a = 321L + 100L * index
                if (index < 3) {
                    action(MusicCommand.AB_A, "song" to id, "fine" to true, "ms" to a)
                    await { it.ab == AbRange(a) && it.abSave == AbSaveStatus.SAVED }
                }
                if (index < 2) {
                    val b = a + 3287L
                    action(MusicCommand.AB_B, "song" to id, "fine" to true, "ms" to b)
                    await { it.ab == AbRange(a, b, true) && it.abSave == AbSaveStatus.SAVED }
                    if (index == 1) {
                        action(MusicCommand.AB_ENABLE, "song" to id, "enabled" to false)
                        await { it.ab == AbRange(a, b, false) && it.abSave == AbSaveStatus.SAVED }
                    }
                }
            }
            action(MusicCommand.QUEUE_ITEM, "song" to ids[0])
            await { it.song?.songId == ids[0] && it.canSeek }
            onMain { client.pause() }
            await { !it.playRequested }
            action(MusicCommand.SEEK, "song" to ids[0], "ms" to 1337L)
            await { it.positionMs == 1337L }
            withTimeout(8000) {
                while (dao.snapshot()?.positionMs != 1337L) delay(50)
            }
            manifest.writeText(capture(ids).toString())
        } finally {
            onMain { client.release() }
        }
    }

    private suspend fun verify(expected: JSONObject) {
        val ids = expected.getJSONArray("ids").let { array -> List(array.length(), array::getString) }
        val restored = await { it.song?.songId == ids.first() && it.canSeek }
        assertFalse(restored.playRequested)
        assertEquals(1337L, restored.positionMs)
        assertEquals(AbRange(321L, 3608L, true), restored.ab)
        val actual = capture(ids)
        for (key in listOf("ids", "loops", "sources", "folders", "queue", "snapshot", "settings")) {
            assertEquals(key, expected.get(key).toString(), actual.get(key).toString())
        }
    }

    private suspend fun capture(ids: List<String>): JSONObject {
        val settings = app.settings.settings.first()
        return JSONObject()
            .put("ids", JSONArray(ids))
            .put("loops", JSONArray(ids.map { id -> dao.loop(id)?.toString() ?: "" }))
            .put("sources", JSONArray(dao.availableSources(ids).map { "${it.songId}|${it.sourceKey}|${it.uri}" }))
            .put("folders", JSONArray(dao.folders().sortedBy { it.folderId }.map { "${it.folderId}|${it.treeUri}|${it.enabled}" }))
            .put("queue", JSONArray(dao.queue().map { it.toString() }))
            .put("snapshot", dao.snapshot()?.let { "${it.currentSongId}|${it.positionMs}|${it.ordinaryRepeatMode}|${it.shuffleEnabled}" })
            .put("settings", listOf(settings.rememberAb, settings.restoreEnabled, settings.jumpToA,
                settings.showAbBadge, settings.mediaStoreEnabled, settings.sortField, settings.sortAscending, settings.theme).joinToString())
    }

    private suspend fun await(predicate: (PlaybackState) -> Boolean): PlaybackState =
        withTimeout(10_000) { app.playback.state.first(predicate) }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return checkNotNull(result).getOrThrow()
    }
}
