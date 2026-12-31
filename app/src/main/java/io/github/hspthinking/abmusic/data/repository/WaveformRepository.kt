package io.github.hspthinking.abmusic.data.repository

import android.content.Context
import android.os.Process
import androidx.core.net.toUri
import io.github.hspthinking.abmusic.data.local.MusicDao
import io.github.hspthinking.abmusic.data.local.Song
import io.github.hspthinking.abmusic.data.local.SongSource
import io.github.hspthinking.abmusic.data.media.WaveformGenerator
import io.github.hspthinking.abmusic.domain.waveform.WAVEFORM_ALGORITHM_VERSION
import io.github.hspthinking.abmusic.domain.waveform.WAVEFORM_BINS
import io.github.hspthinking.abmusic.domain.waveform.WAVEFORM_CACHE_FORMAT_VERSION
import io.github.hspthinking.abmusic.domain.waveform.WaveformCache
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val MIN_BACKGROUND_STORAGE_BYTES = 128L * 1024 * 1024

internal data class WaveformFrame(
    val source: SongSource, val fingerprint: String?, val durationMs: Long, val rms: FloatArray,
) {
    fun matches(song: Song, uri: String, duration: Long): Boolean =
        source.songId == song.songId && source.uri == uri &&
            (song.fingerprint == null || fingerprint == song.fingerprint) &&
            similarWaveDuration(durationMs, duration)
}

internal fun similarWaveDuration(first: Long, second: Long): Boolean =
    first > 0 && second > 0 && kotlin.math.abs(first - second) <= (second / 100).coerceIn(20L, 250L)

internal enum class WaveformFailure { ACCESS, DECODE, REVISION }

internal sealed interface WaveformResult {
    data class Ready(val frame: WaveformFrame, val persistent: Boolean) : WaveformResult
    data class Failed(val reason: WaveformFailure) : WaveformResult
    data object Deferred : WaveformResult
}

internal class WaveformRepository(context: Context, private val dao: MusicDao) {
    private val resolver = context.contentResolver
    private val cacheRoot = context.cacheDir
    private val cache = WaveformCache(File(cacheRoot, "waveforms-v2"))
    private val generator = WaveformGenerator(context)
    private val owner = Mutex()
    private val decoder = Executors.newSingleThreadExecutor { runnable ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            runnable.run()
        }, "AB Music waveform")
    }.asCoroutineDispatcher()

    suspend fun load(songId: String, sourceUri: String, durationMs: Long): FloatArray? {
        val source = dao.availableSources(listOf(songId)).firstOrNull { it.uri == sourceUri } ?: return null
        val song = dao.song(songId) ?: return null
        return (prepare(song, source, durationMs, background = false) as? WaveformResult.Ready)?.frame?.rms
    }

    suspend fun refreshBudget() = withContext(Dispatchers.IO) { owner.withLock { cache.refreshBudget() } }

    suspend fun readCached(song: Song, source: SongSource, durationMs: Long = song.durationMs): FloatArray? =
        withContext(Dispatchers.IO) {
            owner.withLock { cacheKey(song, source, durationMs)?.let { cache.read(it, durationMs, WAVEFORM_BINS)?.rms } }
        }

    suspend fun prepare(song: Song, source: SongSource, durationMs: Long, background: Boolean): WaveformResult =
        withContext(Dispatchers.IO) {
            owner.withLock {
                val uri = source.uri.toUri()
                if (uri.scheme != "content" || !canRead(source)) return@withLock WaveformResult.Failed(WaveformFailure.ACCESS)
                val key = cacheKey(song, source, durationMs)
                key?.let { cache.read(it, durationMs, WAVEFORM_BINS) }?.let {
                    return@withLock WaveformResult.Ready(WaveformFrame(source, song.fingerprint, durationMs, it.rms), true)
                }
                if (background && (key == null || cacheRoot.usableSpace < MIN_BACKGROUND_STORAGE_BYTES ||
                            !cache.hasRoom(WAVEFORM_BINS))
                ) return@withLock WaveformResult.Deferred

                val decoded = try {
                    withContext(decoder) { generator.analyze(uri, durationMs, WAVEFORM_BINS) }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                } ?: return@withLock WaveformResult.Failed(WaveformFailure.DECODE)

                val latest = dao.song(song.songId)
                if (latest?.available != true || latest.fingerprint != song.fingerprint ||
                    latest.durationMs != song.durationMs || latest.sizeBytes != song.sizeBytes ||
                    dao.availableSources(listOf(song.songId)).none { it == source } || !canRead(source)
                ) return@withLock WaveformResult.Failed(WaveformFailure.REVISION)
                currentCoroutineContext().ensureActive()
                val written = key != null && runCatching { cache.write(key, durationMs, decoded, evict = !background) }.getOrDefault(false)
                if (background && !written) return@withLock WaveformResult.Deferred
                WaveformResult.Ready(WaveformFrame(source, song.fingerprint, durationMs, decoded.rms), written)
            }
        }

    private fun cacheKey(song: Song, source: SongSource, durationMs: Long): String? =
        if (source.sizeBytes > 0 && (source.lastModified > 0 || song.fingerprint != null)) {
            listOf(WAVEFORM_ALGORITHM_VERSION, WAVEFORM_CACHE_FORMAT_VERSION, WAVEFORM_BINS,
                song.songId, source.identityKey, source.revision, source.sizeBytes, source.lastModified,
                song.fingerprint.orEmpty(), durationMs).joinToString("|")
        } else null

    private fun canRead(source: SongSource): Boolean = runCatching {
        resolver.openAssetFileDescriptor(source.uri.toUri(), "r")?.use { descriptor ->
            descriptor.length <= 0 || source.sizeBytes <= 0 || descriptor.length == source.sizeBytes
        } == true
    }.getOrDefault(false)
}
