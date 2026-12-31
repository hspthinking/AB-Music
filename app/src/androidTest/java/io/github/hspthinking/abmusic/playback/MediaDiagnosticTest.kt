package io.github.hspthinking.abmusic.playback

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import android.content.ContentValues
import android.provider.MediaStore
import io.github.hspthinking.abmusic.ABMusicApplication
import io.github.hspthinking.abmusic.data.media.audioPermission
import io.github.hspthinking.abmusic.data.repository.LyricOrigin
import io.github.hspthinking.abmusic.domain.waveform.PcmSample
import io.github.hspthinking.abmusic.domain.waveform.WaveformRms
import io.github.hspthinking.abmusic.domain.waveform.waveformHeight
import io.github.hspthinking.abmusic.domain.waveform.waveformReference
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MediaDiagnosticTest {
    @get:Rule val permission: GrantPermissionRule = GrantPermissionRule.grant(audioPermission())

    @Test fun readsRealContainerFixturesThroughMediaStore() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("tagFixtures") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as ABMusicApplication
        val resolver = app.contentResolver
        for ((extension, mime) in mapOf("mp3" to "audio/mpeg", "flac" to "audio/flac", "m4a" to "audio/mp4",
            "ogg" to "audio/ogg", "opus" to "audio/ogg")) {
            for (variant in listOf("", "-static")) {
                val name = "v021-tags$variant.$extension"
                val file = File(app.filesDir, name)
                val displayName = "test-${System.nanoTime()}-$name"
                val uri = checkNotNull(resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Audio.Media.MIME_TYPE, mime)
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/ABMusicFixtures")
                }))
                try {
                    checkNotNull(resolver.openOutputStream(uri)).use { out -> file.inputStream().use { it.copyTo(out) } }
                    app.library.scan {}
                    val song = app.library.songs.first().first { it.fileName == displayName }
                    val result = app.lyrics.load(song.songId, uri.toString(), null)
                    assertEquals(extension, LyricOrigin.EMBEDDED, result.origin)
                    if (variant.isEmpty()) assertEquals(extension, 900L, result.document?.lines?.single()?.timeMs)
                    else assertEquals(extension, "synthetic static", result.document?.plain?.firstOrNull())
                } finally {
                    resolver.delete(uri, null, null)
                }
            }
        }
    }

    @Test fun waveformStatistics() {
        val bins = 1024
        val sourceBins = 512
        val framesPerBin = 256
        for (kind in listOf("transients", "alternating-silence", "constant", "antiphase")) {
            val samples = ByteBuffer.allocate(sourceBins * framesPerBin * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (bin in 0 until sourceBins) repeat(framesPerBin) { frame ->
                val sample = when (kind) {
                    "transients" -> if (frame == 0) 24_000 else if (bin < sourceBins / 2) 2_000 else 16_000
                    "alternating-silence" -> if (bin / 64 % 2 == 0) 0 else 12_000
                    else -> 12_000
                }
                samples.putShort(sample.toShort())
                samples.putShort((if (kind == "antiphase") -sample else sample).toShort())
            }
            samples.flip()
            val rms = WaveformRms(sourceBins * framesPerBin * 125L, bins)
            rms.add(samples, 0, 8_000, 2, PcmSample.PCM16)
            val data = checkNotNull(rms.finish())
            val values = data.rms.sorted()
            val reference = waveformReference(data.rms)
            val heights = values.map { waveformHeight(it, reference) }
            println("V021 RMS $kind min=${values.first()} p5=${values[51]} p50=${values[511]} p95=${values[971]} max=${values.last()} valid=${data.validBins} height range=${heights.first()}..${heights.last()} saturated=${heights.count { it >= .99f }}/$bins")
            assertTrue(values.all { it in 0f..1f })
            assertTrue(heights.none { it >= .99f })
            when (kind) {
                "transients" -> assertTrue(values.first() * 5 < values.last())
                "alternating-silence" -> assertEquals(bins / 2, values.count { it == 0f })
                else -> assertEquals(values.first(), values.last(), 0f)
            }
        }
    }
}
