package io.github.hspthinking.abmusic.data.repository

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.room.withTransaction
import io.github.hspthinking.abmusic.data.local.MusicDatabase
import io.github.hspthinking.abmusic.data.local.ScanFolder
import io.github.hspthinking.abmusic.data.local.Song
import io.github.hspthinking.abmusic.data.local.SongSource
import io.github.hspthinking.abmusic.data.media.AudioSources
import io.github.hspthinking.abmusic.data.media.FoundAudio
import io.github.hspthinking.abmusic.data.media.MEDIA_STORE
import io.github.hspthinking.abmusic.data.media.SAF
import io.github.hspthinking.abmusic.data.media.fingerprint
import io.github.hspthinking.abmusic.data.media.hasAudioPermission
import io.github.hspthinking.abmusic.data.media.localDocumentAuthorities
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class ScanResult(val available: Int, val failures: Int, val changedFiles: Int)

class LibraryRepository(
    private val context: Context,
    private val database: MusicDatabase,
    private val settings: SettingsRepository,
) {
    private val dao = database.music()
    private val resolver = context.contentResolver
    private val audio = AudioSources(context)
    private val scanMutex = Mutex()

    val songs = dao.observeSongs()
    val folders = dao.observeFolders()
    val folderCounts = dao.observeFolderCounts()
    val loops = dao.observeLoops()

    val mediaChanges = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { trySend(Unit) }
        }
        try {
            resolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        } catch (_: SecurityException) {
            close()
        }
        awaitClose { resolver.unregisterContentObserver(observer) }
    }

    suspend fun addFolder(tree: Uri) = withContext(Dispatchers.IO) {
        require(tree.scheme == "content" && tree.authority in localDocumentAuthorities && DocumentsContract.isTreeUri(tree))
        scanMutex.withLock {
            resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val existing = dao.folders().firstOrNull { it.treeUri == tree.toString() }
            val name = audio.directoryName(tree)
            dao.upsertFolder(ScanFolder(existing?.folderId ?: UUID.randomUUID().toString(), tree.toString(), name))
        }
    }

    suspend fun removeFolder(folder: ScanFolder) = withContext(Dispatchers.IO) {
        scanMutex.withLock {
            database.withTransaction {
                dao.removeFolder(folder.folderId)
                dao.upsertSources(dao.allSources().filter { it.folderId == folder.folderId && it.available }
                    .map { it.copy(available = false) })
                dao.refreshAvailability()
            }
            runCatching { resolver.releasePersistableUriPermission(folder.treeUri.toUri(), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            Unit
        }
    }

    suspend fun scan(onProgress: (Int) -> Unit): ScanResult = withContext(Dispatchers.IO) {
        scanMutex.withLock {
            val found = mutableListOf<FoundAudio>()
            val scannedFolders = mutableListOf<ScanFolder>()
            var failures = 0
            if (settings.settings.first().mediaStoreEnabled && context.hasAudioPermission()) {
                val volumes = bestEffort { audio.volumes }
                if (volumes == null) failures++
                for (volume in volumes.orEmpty().sorted()) {
                    val files = bestEffort { audio.mediaStore(volume) }
                    if (files == null) failures++ else found += files
                }
            }
            onProgress(found.size)
            for (folder in dao.folders().filter { it.enabled }) {
                val files = bestEffort { audio.directory(folder) { onProgress(found.size + it) } }
                if (files == null) failures++ else found += files
                scannedFolders += folder.copy(available = files != null, lastScanAt = System.currentTimeMillis())
                onProgress(found.size)
            }
            index(found, scannedFolders, failures)
        }
    }

    private suspend fun index(files: List<FoundAudio>, folders: List<ScanFolder>, failures: Int): ScanResult {
        val old = dao.allSources()
        val byKey = old.associateBy { it.sourceKey }
        val byIdentity = old.groupBy { it.identityKey }
        val aliases = files.filter { it.equivalentMediaKey != null }.groupBy { it.equivalentMediaKey }
        val savedAt = dao.loops().associate { it.songId to it.updatedAt }
        val confirmed = mutableMapOf<String, String>()
        val songs = linkedMapOf<String, Song>()
        val sources = linkedMapOf<String, SongSource>()
        val previous = mutableMapOf<String, Song?>()
        val fingerprints = mutableMapOf<String, String?>()
        var changed = 0
        for (item in files) {
            val input = item.source
            val mapped = item.equivalentMediaKey?.let { confirmed[it] }
            val observations = listOf(input) + aliases[input.sourceKey].orEmpty().map { it.source }
            val candidates = observations.flatMap { observed ->
                val known = listOfNotNull(byKey[observed.sourceKey]) + byIdentity[observed.identityKey].orEmpty()
                known.distinctBy { it.sourceKey }.map { it to observed }
            }.sortedByDescending { (candidate, _) -> savedAt[candidate.songId] ?: Long.MIN_VALUE }
            var id = mapped ?: confirmed[input.identityKey]
            if (id == null) {
                for ((candidate, observed) in candidates) {
                    val song = if (candidate.songId in previous) previous[candidate.songId] else {
                        dao.song(candidate.songId).also { previous[candidate.songId] = it }
                    } ?: continue
                    val metadataMatches = !candidate.sourceKey.startsWith("history:") &&
                        candidate.sizeBytes == observed.sizeBytes && candidate.lastModified == observed.lastModified &&
                        candidate.revision == observed.revision && observed.lastModified > 0 && observed.sizeBytes > 0
                    val comparable = if (candidate.identityKey == input.identityKey) observed else input
                    val fingerprintMatches = if (!metadataMatches && song.fingerprint != null) {
                        if (comparable.uri !in fingerprints) {
                            fingerprints[comparable.uri] = bestEffort { fingerprint(resolver, comparable.uri.toUri()) }
                        }
                        fingerprints[comparable.uri] == song.fingerprint
                    } else false
                    if (metadataMatches || fingerprintMatches) {
                        id = candidate.songId
                        break
                    }
                }
                if (id == null && candidates.any { (candidate, _) -> previous[candidate.songId]?.fingerprint != null }) changed++
            }
            val songId = id ?: UUID.randomUUID().toString()
            val existing = previous[songId] ?: if (id != null && songId !in songs) dao.song(songId) else null
            if (songId !in songs) {
                val scanned = when {
                    input.sourceType != SAF -> item
                    existing != null && existing.artistUnknown != null && existing.fileName == item.fileName -> item.copy(
                        title = existing.title, artist = existing.artist, album = existing.album, durationMs = existing.durationMs,
                        albumArtist = existing.albumArtist, trackNumber = existing.trackNumber, discNumber = existing.discNumber,
                        artistUnknown = existing.artistUnknown,
                    )
                    else -> audio.withMetadata(item)
                }
                songs[songId] = Song(
                    songId, scanned.title, scanned.artist, scanned.album, scanned.fileName,
                    scanned.folderKey, scanned.folderName, scanned.durationMs,
                    input.sizeBytes, existing?.addedAt ?: scanned.addedAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
                    input.lastModified, existing?.fingerprint,
                    albumArtist = scanned.albumArtist, trackNumber = scanned.trackNumber,
                    discNumber = scanned.discNumber, artistUnknown = scanned.artistUnknown,
                )
            }
            confirmed[input.identityKey] = songId
            sources[input.sourceKey] = input.copy(songId = songId)
        }
        val unavailable = old.filter { it.available && it.sourceKey !in sources }.map { it.copy(available = false) }
        val replaced = sources.values.mapNotNull { source ->
            byKey[source.sourceKey]?.takeIf { it.songId != source.songId }?.let {
                it.copy(sourceKey = "history:${it.songId}:${it.sourceKey}", available = false)
            }
        }
        database.withTransaction {
            // AB edits may commit during filesystem reads. Keep the latest fingerprint on a reused ID.
            dao.upsertSongs(songs.values.map { song ->
                song.copy(fingerprint = dao.song(song.songId)?.fingerprint ?: song.fingerprint)
            })
            dao.upsertSources(sources.values.toList() + unavailable + replaced)
            folders.forEach { dao.upsertFolder(it) }
            dao.refreshAvailability()
        }
        return ScanResult(songs.size, failures, changed)
    }

    private suspend fun <T> bestEffort(block: suspend () -> T): T? = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }
}
