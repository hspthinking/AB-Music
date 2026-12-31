package io.github.hspthinking.abmusic

import android.app.Application
import androidx.room.Room
import io.github.hspthinking.abmusic.data.local.MusicDatabase
import io.github.hspthinking.abmusic.data.media.ArtworkRepository
import io.github.hspthinking.abmusic.data.repository.LibraryRepository
import io.github.hspthinking.abmusic.data.repository.FavoriteRepository
import io.github.hspthinking.abmusic.data.repository.LyricsRepository
import io.github.hspthinking.abmusic.data.repository.LyricsSession
import io.github.hspthinking.abmusic.data.repository.SettingsRepository
import io.github.hspthinking.abmusic.data.repository.WaveformRepository
import io.github.hspthinking.abmusic.data.repository.WaveformScheduler
import io.github.hspthinking.abmusic.playback.PlaybackStateSource
import io.github.hspthinking.abmusic.playback.SnapshotStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class ABMusicApplication : Application() {
    val database by lazy { Room.databaseBuilder(this, MusicDatabase::class.java, "ab-music.db").build() }
    val settings by lazy { SettingsRepository(this) }
    val library by lazy { LibraryRepository(this, database, settings) }
    val favorites by lazy { FavoriteRepository(database.music()) }
    internal val waveforms by lazy { WaveformRepository(this, database.music()) }
    internal val lyrics by lazy { LyricsRepository(this, database) }
    val playback = PlaybackStateSource()
    private val mediaScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    internal val lyricSession by lazy { LyricsSession(mediaScope, playback.state, database.music(), lyrics) }
    internal val waveformScheduler by lazy { WaveformScheduler(this, waveforms, database.music(), playback.state, settings, mediaScope) }
    internal val snapshots by lazy { SnapshotStore(database) }
    val artwork by lazy { ArtworkRepository(this, database) }

    override fun onCreate() {
        super.onCreate()
        lyricSession.recheck()
        waveformScheduler.recheck()
    }
}
