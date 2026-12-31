package io.github.hspthinking.abmusic.playback

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.core.net.toUri
import io.github.hspthinking.abmusic.ABMusicApplication
import io.github.hspthinking.abmusic.data.media.audioPermission
import io.github.hspthinking.abmusic.data.media.WaveformGenerator
import io.github.hspthinking.abmusic.data.repository.SeekbarStyle
import io.github.hspthinking.abmusic.domain.waveform.WAVEFORM_BINS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WaveformDeviceTest {
    @get:Rule val audioGrant: GrantPermissionRule = GrantPermissionRule.grant(audioPermission())
    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ABMusicApplication

    @Test fun realWavHasQuietStrongAndSilentBinsAndCacheIsReusable() = runBlocking<Unit> {
        val name = "wave-envelope-${System.nanoTime()}.wav"
        val uri = writeFixture(app, name, 4000, 400) { frame, length ->
            when (frame * 4 / length) {
                1 -> 1000
                2 -> 6000
                else -> 0
            }
        }
        try {
            app.library.scan {}
            val song = app.library.songs.first().first { it.fileName == name }
            val peaks = checkNotNull(app.waveforms.load(song.songId, uri.toString(), 4000L))
            assertEquals(WAVEFORM_BINS, peaks.size)
            assertTrue(peaks.sliceArray(8..220).all { it == 0f })
            assertTrue(peaks.sliceArray(280..480).all { it in 0.018f..0.026f })
            assertTrue(peaks.sliceArray(540..730).all { it in 0.11f..0.15f })
            assertTrue(peaks.sliceArray(800..1000).all { it == 0f })
            assertArrayEquals(peaks, app.waveforms.load(song.songId, uri.toString(), 4000L), 0f)
        } finally {
            app.contentResolver.delete(uri, null, null)
        }
    }

    @Test fun compressedSamplesCanBeAnalyzedOnDevice() = runBlocking<Unit> {
        val names = InstrumentationRegistry.getArguments().getString("waveformSamples")?.split(',').orEmpty()
        assumeTrue(names.isNotEmpty())
        app.library.scan {}
        val available = app.library.songs.first().associateBy { it.fileName }
        for (name in names) {
            val song = checkNotNull(available[name]) { "Missing waveform test fixture $name" }
            val source = app.database.music().availableSources(listOf(song.songId)).first()
            val start = android.os.SystemClock.elapsedRealtime()
            val peaks = app.waveforms.load(song.songId, source.uri, song.durationMs)
            if (peaks == null) {
                val diagnostic = withContext(Dispatchers.IO) {
                    WaveformGenerator(app).analyze(source.uri.toUri(), song.durationMs, WAVEFORM_BINS)
                }
                error("Waveform unavailable for $name through repository; direct decode bins=${diagnostic?.validBins}")
            }
            assertTrue(name, peaks.any { it > 0.015f })
            println("Waveform ${name.substringAfterLast('.')} ${peaks.size} bins in ${android.os.SystemClock.elapsedRealtime() - start} ms")
        }
    }

    @Test fun lowBatteryDefersNewTrackUntilResourcesRecover() = runBlocking<Unit> {
        val phase = InstrumentationRegistry.getArguments().getString("waveBattery")
        assumeTrue(phase == "low" || phase == "recover")
        val style = app.settings.settings.first().detailSeekbarStyle
        val name = "v021-battery-fixture.wav"
        app.settings.setDetailSeekbarStyle(SeekbarStyle.WAVEFORM)
        try {
            if (phase == "low") {
                withTimeout(6000) { app.waveformScheduler.status.first { it.limited } }
                writeFixture(app, name, 6000, 502)
            }
            app.library.scan {}
            val song = app.library.songs.first().first { it.fileName == name }
            val source = app.database.music().availableSources(listOf(song.songId)).first()
            if (phase == "low") {
                delay(500)
                assertEquals(null, app.waveforms.readCached(song, source))
            } else {
                try {
                    withTimeout(15000) {
                        while (app.waveforms.readCached(song, source) == null) delay(100)
                    }
                } finally {
                    app.contentResolver.delete(source.uri.toUri(), null, null)
                }
            }
        } finally {
            app.settings.setDetailSeekbarStyle(style)
        }
    }

    @Test fun rescanCachesReplacementAsNewAudioWithoutReusingOldWaveform() = runBlocking<Unit> {
        val name = "wave-replaced-${System.nanoTime()}.wav"
        val before = writeFixture(app, name, 4000, 360) { _, _ -> 0 }
        try {
            app.library.scan {}
            val song = app.library.songs.first().first { it.fileName == name }
            val old = checkNotNull(app.waveforms.load(song.songId, before.toString(), 4000L))
            assertTrue(old.all { it == 0f })
        } finally {
            app.contentResolver.delete(before, null, null)
        }
        val after = writeFixture(app, name, 7000, 460)
        val style = app.settings.settings.first().detailSeekbarStyle
        try {
            app.settings.setDetailSeekbarStyle(SeekbarStyle.WAVEFORM)
            app.library.scan {}
            val current = app.library.songs.first().first { it.fileName == name }
            assertEquals(7000L, current.durationMs)
            val source = app.database.music().availableSources(listOf(current.songId)).first { it.uri == after.toString() }
            val new = withTimeout(20_000) {
                var cached = app.waveforms.readCached(current, source)
                while (cached == null) {
                    delay(80)
                    cached = app.waveforms.readCached(current, source)
                }
                cached
            }
            assertTrue(new.any { it > 0.03f })
        } finally {
            app.contentResolver.delete(after, null, null)
            app.settings.setDetailSeekbarStyle(style)
        }
    }
}
