package io.github.hspthinking.abmusic.data.media

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import androidx.core.net.toUri
import io.github.hspthinking.abmusic.R
import io.github.hspthinking.abmusic.data.local.ScanFolder
import io.github.hspthinking.abmusic.data.local.SongSource
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal const val MEDIA_STORE = "MEDIA_STORE"
internal const val SAF = "SAF"

internal val localDocumentAuthorities = setOf(
    "com.android.externalstorage.documents",
    "com.android.providers.downloads.documents",
    "com.android.providers.media.documents",
)

fun audioPermission() = if (Build.VERSION.SDK_INT >= 33) {
    Manifest.permission.READ_MEDIA_AUDIO
} else {
    Manifest.permission.READ_EXTERNAL_STORAGE
}

fun Context.hasAudioPermission() = checkSelfPermission(audioPermission()) == PackageManager.PERMISSION_GRANTED

internal data class FoundAudio(
    val source: SongSource,
    val fileName: String,
    val folderKey: String,
    val folderName: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val addedAt: Long,
    val equivalentMediaKey: String? = null,
    val albumArtist: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val artistUnknown: Boolean = true,
)

internal class AudioSources(private val context: Context) {
    private val resolver = context.contentResolver
    val volumes: Set<String> get() = MediaStore.getExternalVolumeNames(context)

    suspend fun mediaStore(volume: String): List<FoundAudio> {
        val media = MediaStore.Audio.Media.getContentUri(volume)
        val columns = arrayOf(
            "_id", "_display_name", "title", "artist", "album", "duration", "_size",
            "date_added", "date_modified", "relative_path", "track",
        ) + if (Build.VERSION.SDK_INT >= 30) arrayOf("generation_modified") else emptyArray()
        val version = if (Build.VERSION.SDK_INT >= 30) MediaStore.getVersion(context, volume) else ""
        val cursor = (try {
            resolver.query(media, columns + arrayOf("album_artist", "disc_number", "cd_track_number"), null, null, null)
        } catch (_: IllegalArgumentException) {
            resolver.query(media, columns, null, null, null)
        }) ?: throw IOException()
        return cursor.use {
            buildList {
                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val id = cursor.number("_id")
                    val key = mediaKey(volume, id)
                    val path = cursor.text("relative_path").trimEnd('/')
                    val file = cursor.text("_display_name").ifBlank { cursor.text("title") }
                    val modified = cursor.number("date_modified") * 1000
                    val rawArtist = cursor.text("artist")
                    val packedTrack = cursor.number("track").toInt()
                    add(FoundAudio(
                        source = SongSource(
                            key, "", MEDIA_STORE, ContentUris.withAppendedId(media, id).toString(), key,
                            volumeName = volume,
                            sizeBytes = cursor.number("_size"),
                            lastModified = modified,
                            revision = "$version:${cursor.number("generation_modified")}",
                        ),
                        fileName = file,
                        folderKey = "$volume/$path",
                        folderName = path.ifBlank { volume },
                        title = cursor.text("title").ifBlank { file.substringBeforeLast('.') },
                        artist = artistOrUnknown(rawArtist),
                        album = cursor.text("album"),
                        durationMs = cursor.number("duration"),
                        addedAt = cursor.number("date_added") * 1000,
                        albumArtist = cursor.text("album_artist").takeUnless(::unknown),
                        trackNumber = numberTag(cursor.text("cd_track_number")) ?: (packedTrack % 1000).takeIf { it > 0 },
                        discNumber = numberTag(cursor.text("disc_number")) ?: (packedTrack / 1000).takeIf { it > 0 },
                        artistUnknown = unknown(rawArtist),
                    ))
                }
            }
        }
    }

    fun directoryName(tree: Uri): String {
        val id = DocumentsContract.getTreeDocumentId(tree)
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, id)
        return resolver.query(doc, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) throw IOException()
            cursor.text(Document.COLUMN_DISPLAY_NAME)
        }?.ifBlank { id.substringAfterLast(':').substringAfterLast('/') } ?: throw IOException()
    }

    suspend fun directory(
        folder: ScanFolder,
        onProgress: (Int) -> Unit,
    ): List<FoundAudio> {
        val tree = folder.treeUri.toUri()
        require(tree.authority in localDocumentAuthorities)
        if (resolver.persistedUriPermissions.none { it.uri == tree && it.isReadPermission }) {
            throw SecurityException()
        }
        val root = DocumentsContract.getTreeDocumentId(tree)
        directoryName(tree)
        val pending = ArrayDeque<Pair<String, String>>()
        pending.add(root to folder.displayName)
        val visited = mutableSetOf<String>()
        val results = mutableListOf<FoundAudio>()
        while (pending.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (parent, path) = pending.removeFirst()
            if (!visited.add(parent)) continue
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
            val cursor = resolver.query(children, documentFields, null, null, null) ?: throw IOException()
            cursor.use {
                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val id = cursor.text(Document.COLUMN_DOCUMENT_ID)
                    if (id.isEmpty()) continue
                    val name = cursor.text(Document.COLUMN_DISPLAY_NAME)
                    val mime = cursor.text(Document.COLUMN_MIME_TYPE)
                    if (mime == Document.MIME_TYPE_DIR) {
                        pending.add(id to "$path/$name")
                        continue
                    }
                    if (!mime.startsWith("audio/") && name.substringAfterLast('.', "").lowercase() !in audioExtensions) continue
                    if (cursor.number(Document.COLUMN_FLAGS) and Document.FLAG_VIRTUAL_DOCUMENT.toLong() != 0L) continue
                    val doc = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                    val identity = "saf:${tree.authority}:$id"
                    val source = SongSource(
                        sourceKey = "${folder.folderId}:$identity",
                        songId = "",
                        sourceType = SAF,
                        uri = doc.toString(),
                        identityKey = identity,
                        documentId = id,
                        folderId = folder.folderId,
                        sizeBytes = cursor.number(Document.COLUMN_SIZE),
                        lastModified = cursor.number(Document.COLUMN_LAST_MODIFIED),
                        revision = "",
                    )
                    val mediaKey = mappedMediaKey(doc)
                    results += FoundAudio(
                        source = source,
                        fileName = name,
                        folderKey = "dir:${tree.authority}:$parent",
                        folderName = path,
                        title = name.substringBeforeLast('.'),
                        artist = artistOrUnknown(""),
                        album = "",
                        durationMs = 0,
                        addedAt = source.lastModified,
                        equivalentMediaKey = mediaKey,
                    )
                    if (results.size % 32 == 0) onProgress(results.size)
                }
            }
        }
        return results
    }

    fun withMetadata(audio: FoundAudio): FoundAudio {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, audio.source.uri.toUri())
            fun value(key: Int) = retriever.extractMetadata(key).orEmpty()
            val artist = value(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            audio.copy(
                title = value(MediaMetadataRetriever.METADATA_KEY_TITLE).ifBlank { audio.title },
                artist = artistOrUnknown(artist),
                album = value(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                durationMs = value(MediaMetadataRetriever.METADATA_KEY_DURATION).toLongOrNull()?.coerceAtLeast(0) ?: 0,
                albumArtist = value(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST).takeUnless(::unknown),
                trackNumber = numberTag(value(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)),
                discNumber = numberTag(value(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)),
                artistUnknown = unknown(artist),
            )
        } catch (_: RuntimeException) {
            audio
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun mappedMediaKey(doc: Uri): String? {
        val mapped = runCatching { MediaStore.getMediaUri(context, doc) }.getOrNull() ?: return null
        if (mapped.scheme != ContentResolver.SCHEME_CONTENT || mapped.authority != MediaStore.AUTHORITY) return null
        val parts = mapped.pathSegments
        val collection = parts.drop(1).dropLast(1)
        // ExternalStorageProvider may map to the Files URI for the same MediaStore row.
        if (collection != listOf("audio", "media") && collection != listOf("file")) return null
        val volume = parts[0]
        val id = parts.last().toLongOrNull() ?: return null
        if (volume != MediaStore.VOLUME_EXTERNAL) return mediaKey(volume, id)
        return runCatching {
            resolver.query(mapped, arrayOf("volume_name"), null, null, null)?.use {
                if (it.moveToFirst()) mediaKey(it.getString(0), id) else null
            }
        }.getOrNull()
    }

    private fun unknown(value: String) = value.isBlank() || value.trim().equals("<unknown>", true)

    private fun artistOrUnknown(artist: String) = artist.takeUnless(::unknown)
        ?: context.getString(R.string.unknown_artist)

    private fun numberTag(value: String) = value.substringBefore('/').trim().toIntOrNull()?.takeIf { it > 0 }

    private fun Cursor.text(column: String): String =
        getColumnIndex(column).takeIf { it >= 0 }?.let { getString(it) }.orEmpty()

    private fun Cursor.number(column: String): Long =
        getColumnIndex(column).takeIf { it >= 0 && !isNull(it) }?.let { getLong(it) } ?: 0L

    private fun mediaKey(volume: String, id: Long) = "media:$volume:$id"

    private companion object {
        val audioExtensions = setOf("mp3", "flac", "m4a", "aac", "wav", "ogg", "opus", "oga", "wma", "aiff")
        val documentFields = arrayOf(
            Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS,
        )
    }
}

suspend fun fingerprint(resolver: ContentResolver, uri: Uri): String {
    require(uri.scheme == ContentResolver.SCHEME_CONTENT)
    val digest = MessageDigest.getInstance("SHA-256")
    val input = resolver.openInputStream(uri) ?: throw IOException()
    input.use {
        val buffer = ByteArray(128 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = it.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
