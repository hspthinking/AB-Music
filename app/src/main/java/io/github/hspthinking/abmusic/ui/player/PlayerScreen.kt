package io.github.hspthinking.abmusic.ui.player

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hspthinking.abmusic.ABMusicApplication
import io.github.hspthinking.abmusic.R
import io.github.hspthinking.abmusic.data.local.Song
import io.github.hspthinking.abmusic.data.repository.CurrentLyrics
import io.github.hspthinking.abmusic.data.repository.DetailContentMode
import io.github.hspthinking.abmusic.data.repository.MusicSettings
import io.github.hspthinking.abmusic.playback.PlaybackController
import io.github.hspthinking.abmusic.playback.PlaybackState
import io.github.hspthinking.abmusic.ui.components.SongArtwork
import io.github.hspthinking.abmusic.ui.library.LibraryViewModel
import kotlinx.coroutines.flow.merge

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(controller: PlaybackController, library: LibraryViewModel, back: () -> Unit) {
    val state by controller.state.collectAsStateWithLifecycle()
    val favorites by library.favorites.collectAsStateWithLifecycle()
    val settings by library.settings.collectAsStateWithLifecycle()
    val app = LocalContext.current.applicationContext as ABMusicApplication
    val lyrics by app.lyricSession.current.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val snack = remember { SnackbarHostState() }
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    var fullscreenLyrics by rememberSaveable { mutableStateOf(false) }
    var lyricTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val lyricPicker = rememberLauncherForActivityResult(LocalLyricPicker()) { uri ->
        val id = lyricTarget
        lyricTarget = null
        if (id != null && uri != null) library.importLyrics(id, uri)
    }
    val pickLyrics: (String) -> Unit = { id ->
        lyricTarget = id
        lyricPicker.launch(arrayOf("*/*"))
    }
    val navigateBack: () -> Unit = { if (fullscreenLyrics) fullscreenLyrics = false else back() }
    val openQueue: () -> Unit = { queueOpen = true }

    LaunchedEffect(controller, library, resources) {
        merge(controller.notices, library.notices).collect { notice ->
            snack.currentSnackbarData?.dismiss()
            snack.showSnackbar(resources.getString(notice.message, *notice.args.toTypedArray()))
        }
    }
    BackHandler(!queueOpen, onBack = navigateBack)
    if (fullscreenLyrics) {
        FullscreenLyrics(state, lyrics, library, controller, pickLyrics, navigateBack, openQueue, snack)
    } else {
        Scaffold(snackbarHost = { SnackbarHost(snack) }, topBar = { PlayerBackBar(navigateBack) }) { padding ->
            val song = state.song
            if (song == null) {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.no_current_song))
                }
            } else {
                PlayerDetails(
                    song, state, settings, lyrics, song.songId in favorites, library, controller, pickLyrics, openQueue,
                    { fullscreenLyrics = true }, Modifier.fillMaxSize().padding(padding),
                )
            }
        }
    }
    if (queueOpen) ModalBottomSheet(onDismissRequest = { queueOpen = false }) {
        Text(stringResource(R.string.queue), Modifier.padding(horizontal = 20.dp, vertical = 10.dp), style = MaterialTheme.typography.titleLarge)
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(state.queue, key = { it.songId }) { song ->
                ListItem(
                    modifier = Modifier.clickable { controller.queueItem(song); queueOpen = false },
                    headlineContent = { Text(song.title) },
                    supportingContent = { Text(song.artist) },
                    trailingContent = if (song.songId == state.song?.songId) ({ Text(stringResource(R.string.now_playing)) }) else null,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerBackBar(back: () -> Unit) {
    TopAppBar(
        title = {},
        navigationIcon = { TextButton(onClick = back) { Text(stringResource(R.string.back)) } },
        expandedHeight = 48.dp,
    )
}

@Composable
private fun PlayerDetails(
    song: Song, state: PlaybackState, settings: MusicSettings, lyrics: CurrentLyrics?, favorite: Boolean,
    library: LibraryViewModel, controller: PlaybackController, pickLyrics: (String) -> Unit, openQueue: () -> Unit,
    expandLyrics: () -> Unit, modifier: Modifier,
) {
    val showLyrics = settings.detailContentMode == DetailContentMode.LYRICS
    val artwork: @Composable (Modifier) -> Unit = { space ->
        BoxWithConstraints(space.clipToBounds(), contentAlignment = Alignment.Center) {
            if (showLyrics) {
                LyricsPanel(state, lyrics, library, pickLyrics, controller, Modifier.fillMaxSize(), expand = expandLyrics)
            } else {
                SongArtwork(song, Modifier.size(minOf(maxWidth, maxHeight, 240.dp)), uri = state.sourceUri, large = true)
            }
        }
    }
    val header: @Composable () -> Unit = {
        SongHeader(song, favorite, showLyrics, { library.favorite(song.songId, !favorite) }) {
            library.detailContent(if (showLyrics) DetailContentMode.COVER else DetailContentMode.LYRICS)
        }
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall) }
    }
    val transport: @Composable (Boolean) -> Unit = { compact ->
        DetailSeek(state, settings.detailSeekbarStyle, controller::seek, compact)
        PlayerTransport(state, controller, openQueue)
    }
    BoxWithConstraints(modifier.padding(horizontal = 12.dp, vertical = 4.dp).testTag("player-detail")) {
        if (maxWidth > maxHeight && maxHeight < 460.dp) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        artwork(Modifier.weight(1f).fillMaxWidth())
                        DetailSeek(state, settings.detailSeekbarStyle, controller::seek, compact = true)
                    }
                    Column(Modifier.weight(1f).align(Alignment.CenterVertically)) {
                        header()
                        AbControls(state, controller, compact = true, separateActions = true)
                    }
                }
                PlayerTransport(state, controller, openQueue)
            }
        } else {
            val compact = maxHeight < 460.dp
            Column(Modifier.fillMaxSize()) {
                artwork(Modifier.weight(1f).fillMaxWidth())
                header()
                transport(compact)
                AbControls(state, controller, compact)
            }
        }
    }
}

@Composable
private fun SongHeader(song: Song, favorite: Boolean, showLyrics: Boolean, toggleFavorite: () -> Unit, toggleLyrics: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val favoriteLabel = stringResource(if (favorite) R.string.unfavorite_song else R.string.favorite_song)
        IconButton(onClick = toggleFavorite, modifier = Modifier.semantics { contentDescription = favoriteLabel }) {
            val red = if (isSystemInDarkTheme()) Color(0xFFFF657A) else Color(0xFFC6223E)
            val outline = MaterialTheme.colorScheme.onSurface
            Canvas(Modifier.size(24.dp)) {
                val w = size.width
                val h = size.height
                val heart = Path().apply {
                    moveTo(w * 0.5f, h * 0.88f)
                    cubicTo(w * 0.43f, h * 0.81f, w * 0.08f, h * 0.55f, w * 0.08f, h * 0.32f)
                    cubicTo(w * 0.08f, h * 0.08f, w * 0.37f, h * 0.04f, w * 0.5f, h * 0.24f)
                    cubicTo(w * 0.63f, h * 0.04f, w * 0.92f, h * 0.08f, w * 0.92f, h * 0.32f)
                    cubicTo(w * 0.92f, h * 0.55f, w * 0.57f, h * 0.81f, w * 0.5f, h * 0.88f)
                    close()
                }
                if (favorite) drawPath(heart, red) else drawPath(heart, outline, style = Stroke(1.8.dp.toPx()))
            }
        }
        val contentLabel = stringResource(if (showLyrics) R.string.show_cover else R.string.show_lyrics)
        IconButton(onClick = toggleLyrics, modifier = Modifier.semantics { contentDescription = contentLabel }) {
            Text(if (showLyrics) "▣" else "≡", style = MaterialTheme.typography.titleLarge)
        }
    }
}

internal fun playAction(state: PlaybackState) = when {
    state.error != null -> R.string.retry_playback
    state.playRequested -> R.string.pause
    else -> R.string.play
}
