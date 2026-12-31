package io.github.hspthinking.abmusic.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.core.net.toUri
import io.github.hspthinking.abmusic.data.local.MusicDatabase
import io.github.hspthinking.abmusic.data.local.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

class ArtworkRepository(private val context: Context, database: MusicDatabase) {
    private val dao = database.music()
    private val decoders = Semaphore(3)
    private val cache = object : LruCache<Key, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: Key, value: Bitmap) = value.allocationByteCount
    }
    private val noCover = LruCache<Key, Boolean>(512)

    suspend fun cover(song: Song, playbackUri: String?, size: Int): Bitmap? = withContext(Dispatchers.IO) {
        val key = Key(song.songId, song.lastModified, size)
        cache.get(key)?.let { return@withContext it }
        if (noCover.get(key) == true) return@withContext null

        decoders.withPermit {
            cache.get(key)?.let { return@withPermit it }
            val uri = playbackUri ?: dao.availableSources(listOf(song.songId)).firstOrNull()?.uri
            val result = uri?.let { decode(it.toUri(), size) }
            if (result == null) noCover.put(key, true) else cache.put(key, result)
            result
        }
    }

    private fun decode(uri: Uri, size: Int): Bitmap? {
        if (uri.scheme != "content") return null
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val bytes = retriever.embeddedPicture ?: return null
            if (bytes.size > 8 * 1024 * 1024) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth < 1 || bounds.outHeight < 1) return null
            val decode = BitmapFactory.Options().apply {
                inSampleSize = 1
                val longest = maxOf(bounds.outWidth, bounds.outHeight)
                while (longest / inSampleSize > size * 2) inSampleSize *= 2
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decode)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private data class Key(val id: String, val modified: Long, val size: Int)
}
