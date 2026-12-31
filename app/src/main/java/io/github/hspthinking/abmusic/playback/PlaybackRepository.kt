package io.github.hspthinking.abmusic.playback

import android.content.ContentResolver
import android.content.Context
import androidx.core.net.toUri
import androidx.room.withTransaction
import io.github.hspthinking.abmusic.data.local.MusicDatabase
import io.github.hspthinking.abmusic.data.local.SavedAb
import io.github.hspthinking.abmusic.data.media.fingerprint
import io.github.hspthinking.abmusic.domain.abloop.AbRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class PlaybackRepository(context: Context, private val database: MusicDatabase) {
    private val resolver = context.contentResolver
    private val dao = database.music()

    suspend fun tracks(ids: List<String>): Map<String, Track> = withContext(Dispatchers.IO) {
        val songs = ids.distinct().chunked(400).flatMap { dao.availableSongs(it) }
        val sources = songs.map { it.songId }.chunked(400).flatMap { dao.availableSources(it) }.filter {
            val uri = it.uri.toUri()
            uri.scheme == ContentResolver.SCHEME_CONTENT && !uri.authority.isNullOrBlank()
        }.groupBy { it.songId }
        songs.mapNotNull { song -> sources[song.songId]?.let { song.songId to Track(song, it) } }.toMap()
    }

    suspend fun readableSource(track: Track): String? = withContext(Dispatchers.IO) {
        track.sources.firstOrNull { source ->
            runCatching {
                resolver.openAssetFileDescriptor(source.uri.toUri(), "r")?.use { true } ?: false
            }.getOrDefault(false)
        }?.uri
    }

    suspend fun readableTracks(tracks: Collection<Track>): Map<String, String> = withContext(Dispatchers.IO) {
        tracks.mapNotNull { track -> readableSource(track)?.let { track.id to it } }.toMap()
    }

    suspend fun savedAb(songId: String): Pair<SavedAb, Boolean>? = withContext(Dispatchers.IO) {
        database.withTransaction {
            val saved = dao.loop(songId) ?: return@withTransaction null
            val song = dao.song(songId)
            saved to (saved.sourceFingerprint != null && saved.sourceFingerprint == song?.fingerprint)
        }
    }

    suspend fun saveAb(songId: String, uri: String, range: AbRange, duration: Long, rememberedEnabled: Boolean) =
        withContext(Dispatchers.IO) {
            if (range.aMs == null) {
                database.withTransaction { dao.deleteLoop(songId) }
                return@withContext
            }
            val saved = range.copy(enabled = rememberedEnabled)
            require(saved.validFor(duration))
            val source = dao.availableSources(listOf(songId)).firstOrNull { it.uri == uri } ?: error("Source unavailable")
            val existing = dao.song(songId) ?: error("Song unavailable")
            val hash = existing.fingerprint ?: fingerprint(resolver, uri.toUri())
            database.withTransaction {
                val latest = dao.song(songId) ?: error("Song unavailable")
                check(dao.availableSources(listOf(songId)).any { it == source })
                if (latest.fingerprint == null) dao.upsertSongs(listOf(latest.copy(fingerprint = hash)))
                check(latest.fingerprint == null || latest.fingerprint == hash)
                dao.upsertLoop(SavedAb(songId, range.aMs, range.bMs, rememberedEnabled, duration, hash, System.currentTimeMillis()))
            }
        }
}
