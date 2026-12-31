package io.github.hspthinking.abmusic

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hspthinking.abmusic.playback.PlaybackController
import io.github.hspthinking.abmusic.ui.library.LibraryViewModel
import io.github.hspthinking.abmusic.ui.library.MusicLibrary
import io.github.hspthinking.abmusic.ui.player.MiniPlayer
import io.github.hspthinking.abmusic.ui.player.PlayerScreen

class MainActivity : ComponentActivity() {
    private var playerNavigation by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null && intent.getBooleanExtra(OPEN_PLAYER, false)) playerNavigation++
        val library = ViewModelProvider(this)[LibraryViewModel::class.java]
        val controller = ViewModelProvider(this)[PlaybackController::class.java]
        setContent {
            AbMusicTheme {
                val playback by controller.state.collectAsStateWithLifecycle()
                var playingPage by rememberSaveable { mutableStateOf(false) }
                val libraryState = rememberSaveableStateHolder()
                LaunchedEffect(playerNavigation) {
                    if (playerNavigation > 0) playingPage = true
                }
                if (playingPage) {
                    PlayerScreen(controller, library) { playingPage = false }
                } else {
                    libraryState.SaveableStateProvider("library") {
                        MusicLibrary(
                            library,
                            onSong = { songs, song ->
                                if (song.songId != playback.song?.songId || playback.error != null) controller.select(songs, song)
                                playingPage = true
                            },
                            currentSong = playback.song?.songId,
                            miniPlayer = { MiniPlayer(playback, controller) { playingPage = true } },
                            playbackNotices = controller.notices,
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val app = application as ABMusicApplication
        app.lyricSession.recheck()
        app.waveformScheduler.recheck()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(OPEN_PLAYER, false)) playerNavigation++
    }

    companion object {
        const val OPEN_PLAYER = "open_player"
    }
}

@Composable
fun AbMusicTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) {
        darkColorScheme(primary = Color(0xFF92D5C8), secondary = Color(0xFFACCCC5))
    } else {
        lightColorScheme(primary = Color(0xFF125E54), secondary = Color(0xFF496560))
    }
    MaterialTheme(colorScheme = colors, content = content)
}
