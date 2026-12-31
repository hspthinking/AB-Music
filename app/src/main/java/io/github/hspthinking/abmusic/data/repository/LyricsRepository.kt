package io.github.hspthinking.abmusic.data.repository

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.core.net.toUri
import androidx.room.withTransaction
import io.github.hspthinking.abmusic.data.local.LyricPreference
import io.github.hspthinking.abmusic.data.local.MusicDatabase
import io.github.hspthinking.abmusic.data.local.SongSource
import io.github.hspthinking.abmusic.data.media.EmbeddedLyricTags
import io.github.hspthinking.abmusic.data.media.EmbeddedLyrics
import io.github.hspthinking.abmusic.data.media.SAF
import io.github.hspthinking.abmusic.data.media.localDocumentAuthorities
import io.github.hspthinking.abmusic.domain.lyrics.LrcDocument
import io.github.hspthinking.abmusic.domain.lyrics.LrcException
import io.github.hspthinking.abmusic.domain.lyrics.LrcParser
import io.github.hspthinking.abmusic.domain.lyrics.LrcProblem
import io.github.hspthinking.abmusic.domain.lyrics.MAX_LRC_BYTES
import io.github.hspthinking.abmusic.domain.lyrics.MAX_USER_OFFSET
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class LyricOrigin { MANUAL, SIDECAR, EMBEDDED }
internal enum class LyricIssue { MANUAL_UNAVAILABLE, AMBIGUOUS, UNREADABLE, DENIED, FORMAT, TOO_LARGE }
internal data class LyricLoad(
    val document: LrcDocument? = null,
    val origin: LyricOrigin? = null,
    val issue: LyricIssue? = null,
    val choice: LyricChoice? = null,
    val preferredUnavailable: Boolean = false,
)

internal data class LyricChoice(
    val id: String, val origin: LyricOrigin, val document: LrcDocument, val language: String? = null,
)

internal data class LyricChoices(val available: List<LyricChoice>, val issue: LyricIssue?) {
    fun select(preferred: String? = null): LyricLoad {
        val chosen = available.firstOrNull { it.id == preferred }
        val actual = chosen ?: available.firstOrNull()
        return LyricLoad(actual?.document, actual?.origin, issue, actual, preferred != null && chosen == null)
    }
}

internal class LyricsRepository(private val context: Context, private val database: MusicDatabase) {
    private val resolver = context.contentResolver
    private val dao = database.music()
    private val directory = File(context.filesDir, "lyrics")
    private val edits = Mutex()
    private data class EmbeddedVersion(val source: SongSource, val length: Long)
    private val embeddedCache = object : LinkedHashMap<EmbeddedVersion, EmbeddedLyricTags>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<EmbeddedVersion, EmbeddedLyricTags>?) = size > 8
    }

    fun preferences(songId: String) = dao.observeLyricPreference(songId)

    suspend fun load(songId: String, playbackUri: String?, privateId: String?, preferred: String? = null): LyricLoad =
        withContext(Dispatchers.IO) {
            val song = dao.song(songId) ?: return@withContext LyricLoad()
            val sources = dao.availableSources(listOf(songId))
            candidates(song.fileName, sources, playbackUri, privateId).select(preferred)
        }

    suspend fun candidates(
        fileName: String, sources: List<SongSource>, playbackUri: String?, privateId: String?,
    ): LyricChoices = withContext(Dispatchers.IO) {
        var issue: LyricIssue? = null
        val choices = ArrayList<LyricChoice>()
        if (privateId != null) {
            val manual = reading { privateFile(privateId).inputStream().use { LrcParser.parse(readLimited(it)) } }
            manual.getOrNull()?.let { choices += LyricChoice("manual", LyricOrigin.MANUAL, it) }
            if (manual.isFailure) issue = LyricIssue.MANUAL_UNAVAILABLE
        }
        for (source in sources.sortedBy { it.uri != playbackUri }) {
            currentCoroutineContext().ensureActive()
            val result = reading { embedded(source) }
            val tags = result.getOrNull()
            if (tags != null) {
                issue = issue ?: tags.problem?.toIssue()
                if (tags.candidates.isNotEmpty()) {
                    choices += tags.candidates.map { LyricChoice(it.id, LyricOrigin.EMBEDDED, it.document, it.language) }
                    break
                }
            } else {
                issue = issue ?: result.exceptionOrNull()?.toLyricIssue()
            }
        }
        val expectedName = fileName.substringBeforeLast('.') + ".lrc"
        val neighbors = ArrayList<Sidecar>()
        for (source in sources.filter { it.sourceType == SAF }) {
            currentCoroutineContext().ensureActive()
            val matches = reading { siblings(source, expectedName) }
            neighbors += matches.getOrDefault(emptyList())
            if (matches.isFailure) issue = issue ?: LyricIssue.UNREADABLE
        }
        val unique = neighbors.distinctBy { it.identity }
        val matches = unique.filter { it.name == expectedName }.ifEmpty { unique }
        if (matches.size > 1) issue = issue ?: LyricIssue.AMBIGUOUS
        matches.singleOrNull()?.let { sidecar ->
            val parsed = reading { readLrc(sidecar.uri) }
            parsed.getOrNull()?.let { choices += LyricChoice("sidecar", LyricOrigin.SIDECAR, it) }
            issue = issue ?: parsed.exceptionOrNull()?.toLyricIssue()
        }
        LyricChoices(choices, issue)
    }

    private suspend fun embedded(source: SongSource): EmbeddedLyricTags {
        val coroutine = currentCoroutineContext()
        // Validate the URI grant before returning a cached result.
        val asset = resolver.openAssetFileDescriptor(source.uri.toUri(), "r") ?: throw IOException()
        return asset.use {
            val key = EmbeddedVersion(source, asset.length)
            val reusable = source.lastModified > 0 && source.sizeBytes > 0
            if (reusable) synchronized(embeddedCache) { embeddedCache[key] }?.let { return@use it }
            val seekable = try {
                Os.lseek(asset.fileDescriptor, 0, OsConstants.SEEK_CUR)
                true
            } catch (_: ErrnoException) {
                false
            }
            val parsed = asset.createInputStream().use { input ->
                val checked = object : FilterInputStream(input) {
                    private var remaining = 8L * 1024 * 1024
                    private fun budget(requested: Long): Long {
                        coroutine.ensureActive()
                        if (seekable) return requested
                        if (remaining <= 0) throw LrcException(LrcProblem.TOO_LARGE)
                        return minOf(remaining, requested)
                    }
                    override fun read(): Int {
                        budget(1)
                        return super.read().also { if (it >= 0) remaining-- }
                    }
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        return super.read(b, off, budget(len.toLong()).toInt()).also { if (it > 0) remaining -= it }
                    }
                    override fun skip(n: Long): Long {
                        return super.skip(budget(n)).also { remaining -= it }
                    }
                }
                EmbeddedLyrics.readAll(checked, asset.length)
            }
            if (reusable) synchronized(embeddedCache) { embeddedCache[key] = parsed }
            parsed
        }
    }

    suspend fun setPreferred(songId: String, preferred: String?) = withContext(Dispatchers.IO) {
        edits.withLock {
            database.withTransaction {
                val old = dao.lyricPreference(songId) ?: LyricPreference(songId, null, 0, 0)
                dao.upsertLyricPreference(old.copy(preferredSource = preferred, updatedAtMs = System.currentTimeMillis()))
            }
        }
    }

    suspend fun importLrc(songId: String, uri: Uri) = withContext(Dispatchers.IO) {
        require(uri.scheme == "content" && uri.authority in localDocumentAuthorities)
        val name = resolver.query(uri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        val type = resolver.getType(uri)
        if (name?.endsWith(".lrc", true) != true && type?.startsWith("text/") != true) throw LrcException(LrcProblem.FORMAT)

        val bytes = (resolver.openInputStream(uri) ?: throw IOException()).use { readLimited(it) }
        LrcParser.parse(bytes)
        edits.withLock {
            if (!directory.isDirectory && !directory.mkdirs()) throw IOException()
            val id = UUID.randomUUID().toString()
            val next = privateFile(id)
            val temp = File.createTempFile("lyric-", ".tmp", directory)
            var committed = false
            try {
                temp.writeBytes(bytes)
                Files.move(temp.toPath(), next.toPath(), ATOMIC_MOVE)
                withContext(NonCancellable) {
                    val previous = database.withTransaction {
                        val old = dao.lyricPreference(songId)
                        val base = old ?: LyricPreference(songId, null, 0, 0)
                        dao.upsertLyricPreference(base.copy(manualFileId = id, preferredSource = null, updatedAtMs = System.currentTimeMillis()))
                        old?.manualFileId
                    }
                    committed = true
                    previous?.let { privateFile(it).delete() }
                }
            } finally {
                temp.delete()
                if (!committed) next.delete()
            }
        }
    }

    suspend fun clearManual(songId: String) = withContext(Dispatchers.IO) {
        edits.withLock {
            val previous = database.withTransaction {
                val old = dao.lyricPreference(songId) ?: return@withTransaction null
                dao.upsertLyricPreference(old.copy(
                    manualFileId = null, preferredSource = old.preferredSource?.takeUnless { it == "manual" },
                    updatedAtMs = System.currentTimeMillis(),
                ))
                old.manualFileId
            }
            previous?.let { privateFile(it).delete() }
            Unit
        }
    }

    suspend fun adjust(songId: String, deltaMs: Long?) = withContext(Dispatchers.IO) {
        edits.withLock {
            database.withTransaction {
                val old = dao.lyricPreference(songId)
                val next = if (deltaMs == null) 0L else {
                    ((old?.userOffsetMs ?: 0L) + deltaMs.coerceIn(-MAX_USER_OFFSET, MAX_USER_OFFSET))
                        .coerceIn(-MAX_USER_OFFSET, MAX_USER_OFFSET)
                }
                val base = old ?: LyricPreference(songId, null, 0, 0)
                dao.upsertLyricPreference(base.copy(userOffsetMs = next, updatedAtMs = System.currentTimeMillis()))
            }
        }
    }

    private suspend fun siblings(source: SongSource, wanted: String): List<Sidecar> {
        val document = source.uri.toUri()
        if (document.authority !in localDocumentAuthorities || !DocumentsContract.isTreeUri(document)) return emptyList()
        val path = DocumentsContract.findDocumentPath(resolver, document)?.path.orEmpty()
        val parent = path.getOrNull(path.lastIndex - 1) ?: return emptyList()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(document, parent)
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_FLAGS)
        return resolver.query(children, columns, null, null, null)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val name = cursor.getString(1) ?: continue
                    if (!name.equals(wanted, true) || cursor.getLong(2) and Document.FLAG_VIRTUAL_DOCUMENT.toLong() != 0L) continue
                    val id = cursor.getString(0) ?: continue
                    add(Sidecar("${document.authority}:$id", name, DocumentsContract.buildDocumentUriUsingTree(document, id)))
                }
            }
        } ?: throw IOException()
    }

    private suspend fun readLrc(uri: Uri): LrcDocument =
        (resolver.openInputStream(uri) ?: throw IOException()).use { LrcParser.parse(readLimited(it)) }

    private suspend fun readLimited(input: InputStream): ByteArray {
        val result = ByteArrayOutputStream()
        val data = ByteArray(16 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(data)
            if (count < 0) return result.toByteArray()
            if (result.size() + count > MAX_LRC_BYTES) throw LrcException(LrcProblem.TOO_LARGE)
            result.write(data, 0, count)
        }
    }

    private fun privateFile(id: String): File {
        require(UUID.fromString(id).toString() == id)
        return File(directory, "$id.lrc")
    }

    private data class Sidecar(val identity: String, val name: String, val uri: Uri)
}

private fun LrcProblem.toIssue() = when (this) {
    LrcProblem.TOO_LARGE -> LyricIssue.TOO_LARGE
    LrcProblem.FORMAT -> LyricIssue.FORMAT
}

private fun Throwable.toLyricIssue() = when (this) {
    is LrcException -> problem.toIssue()
    is SecurityException -> LyricIssue.DENIED
    else -> LyricIssue.UNREADABLE
}

private suspend fun <T> reading(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    Result.failure(error)
}
