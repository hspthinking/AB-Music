package io.github.hspthinking.abmusic.data.local

import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "songs")
data class Song(
    @PrimaryKey val songId: String,
    val title: String,
    val artist: String,
    val album: String,
    val fileName: String,
    val folderKey: String,
    val folderName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val addedAt: Long,
    val lastModified: Long,
    val fingerprint: String? = null,
    val available: Boolean = true,
    val albumArtist: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    val artistUnknown: Boolean? = null,
)

@Entity(
    tableName = "song_sources",
    foreignKeys = [ForeignKey(entity = Song::class, parentColumns = ["songId"], childColumns = ["songId"])],
    indices = [Index("songId"), Index("sourceType", "folderId"), Index("identityKey")],
)
data class SongSource(
    @PrimaryKey val sourceKey: String,
    val songId: String,
    val sourceType: String,
    val uri: String,
    val identityKey: String,
    val volumeName: String? = null,
    val documentId: String? = null,
    val folderId: String? = null,
    val sizeBytes: Long,
    val lastModified: Long,
    val revision: String,
    val available: Boolean = true,
)

@Entity(
    tableName = "ab_loops",
    foreignKeys = [ForeignKey(entity = Song::class, parentColumns = ["songId"], childColumns = ["songId"])],
)
data class SavedAb(
    @PrimaryKey val songId: String,
    val aMs: Long?,
    val bMs: Long?,
    val enabled: Boolean,
    val savedDurationMs: Long,
    val sourceFingerprint: String?,
    val updatedAt: Long,
)

@Entity(tableName = "scan_folders", indices = [Index("treeUri", unique = true)])
data class ScanFolder(
    @PrimaryKey val folderId: String,
    val treeUri: String,
    val displayName: String,
    val enabled: Boolean = true,
    val available: Boolean = true,
    val lastScanAt: Long? = null,
)

@Entity(tableName = "playback_snapshot")
data class PlaybackSnapshot(
    @PrimaryKey val id: Int = 1,
    val currentSongId: String?,
    val positionMs: Long,
    val ordinaryRepeatMode: String,
    val shuffleEnabled: Boolean,
    val updatedAt: Long,
)

@Entity(
    tableName = "playback_queue",
    foreignKeys = [ForeignKey(entity = Song::class, parentColumns = ["songId"], childColumns = ["songId"])],
    indices = [Index("songId")],
)
data class QueueItem(
    @PrimaryKey val queueIndex: Int,
    val songId: String,
    val shuffleIndex: Int,
)

data class FolderCount(val folderId: String, val songCount: Int)

@Entity(
    tableName = "favorites",
    foreignKeys = [ForeignKey(entity = Song::class, parentColumns = ["songId"], childColumns = ["songId"])],
    indices = [Index("favoritedAtMs")],
)
data class Favorite(@PrimaryKey val songId: String, val favoritedAtMs: Long)

@Entity(
    tableName = "lyric_preferences",
    foreignKeys = [ForeignKey(entity = Song::class, parentColumns = ["songId"], childColumns = ["songId"])],
)
data class LyricPreference(
    @PrimaryKey val songId: String,
    val manualFileId: String?,
    @ColumnInfo(defaultValue = "0") val userOffsetMs: Long,
    val updatedAtMs: Long,
    val preferredSource: String? = null,
)

@Dao
interface MusicDao {
    @Query("SELECT * FROM songs WHERE available")
    fun observeSongs(): Flow<List<Song>>

    @Query("SELECT * FROM songs WHERE songId IN (:ids) AND available")
    suspend fun availableSongs(ids: List<String>): List<Song>

    @Query("SELECT * FROM song_sources")
    suspend fun allSources(): List<SongSource>

    @Query("SELECT * FROM songs WHERE songId = :id")
    suspend fun song(id: String): Song?

    @Query("SELECT * FROM song_sources WHERE songId IN (:ids) AND available ORDER BY sourceType, sourceKey")
    suspend fun availableSources(ids: List<String>): List<SongSource>

    @Query("SELECT * FROM song_sources WHERE songId = :id AND available ORDER BY sourceType, sourceKey")
    fun observeAvailableSources(id: String): Flow<List<SongSource>>

    @Query("SELECT * FROM song_sources WHERE available ORDER BY sourceType, sourceKey")
    fun observeAvailableSources(): Flow<List<SongSource>>

    @Upsert suspend fun upsertSongs(songs: List<Song>)
    @Upsert suspend fun upsertSources(sources: List<SongSource>)

    @Query("""
        UPDATE songs SET available = EXISTS(
            SELECT 1 FROM song_sources WHERE song_sources.songId = songs.songId AND song_sources.available
        ) WHERE available != EXISTS(
            SELECT 1 FROM song_sources WHERE song_sources.songId = songs.songId AND song_sources.available
        )
    """)
    suspend fun refreshAvailability()

    @Query("SELECT * FROM scan_folders ORDER BY displayName, folderId")
    fun observeFolders(): Flow<List<ScanFolder>>

    @Query("SELECT * FROM scan_folders")
    suspend fun folders(): List<ScanFolder>

    @Query("SELECT folderId, COUNT(DISTINCT songId) AS songCount FROM song_sources WHERE available AND folderId IS NOT NULL GROUP BY folderId")
    fun observeFolderCounts(): Flow<List<FolderCount>>

    @Upsert suspend fun upsertFolder(folder: ScanFolder)

    @Query("DELETE FROM scan_folders WHERE folderId = :id")
    suspend fun removeFolder(id: String)

    @Query("SELECT * FROM ab_loops")
    fun observeLoops(): Flow<List<SavedAb>>

    @Query("SELECT * FROM ab_loops")
    suspend fun loops(): List<SavedAb>

    @Query("SELECT * FROM ab_loops WHERE songId = :id")
    suspend fun loop(id: String): SavedAb?

    @Upsert suspend fun upsertLoop(loop: SavedAb)

    @Query("DELETE FROM ab_loops WHERE songId = :id")
    suspend fun deleteLoop(id: String)

    @Query("SELECT * FROM playback_snapshot WHERE id = 1")
    suspend fun snapshot(): PlaybackSnapshot?

    @Query("SELECT * FROM playback_queue ORDER BY queueIndex")
    suspend fun queue(): List<QueueItem>

    @Upsert suspend fun upsertSnapshot(snapshot: PlaybackSnapshot)
    @Upsert suspend fun upsertQueue(queue: List<QueueItem>)

    @Query("DELETE FROM playback_queue")
    suspend fun clearQueue()

    @Query("SELECT * FROM favorites")
    fun observeFavorites(): Flow<List<Favorite>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addFavorite(favorite: Favorite)

    @Query("DELETE FROM favorites WHERE songId = :id")
    suspend fun removeFavorite(id: String)

    @Query("SELECT * FROM lyric_preferences WHERE songId = :id")
    fun observeLyricPreference(id: String): Flow<LyricPreference?>

    @Query("SELECT * FROM lyric_preferences WHERE songId = :id")
    suspend fun lyricPreference(id: String): LyricPreference?

    @Upsert
    suspend fun upsertLyricPreference(preference: LyricPreference)
}

@Database(
    entities = [
        Song::class, SongSource::class, SavedAb::class, ScanFolder::class,
        PlaybackSnapshot::class, QueueItem::class, Favorite::class, LyricPreference::class,
    ],
    version = 3,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
    exportSchema = true,
)
abstract class MusicDatabase : RoomDatabase() {
    abstract fun music(): MusicDao
}
