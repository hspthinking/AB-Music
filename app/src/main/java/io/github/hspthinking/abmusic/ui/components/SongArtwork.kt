package io.github.hspthinking.abmusic.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import io.github.hspthinking.abmusic.ABMusicApplication
import io.github.hspthinking.abmusic.data.local.Song

@Composable
fun SongArtwork(song: Song, modifier: Modifier, large: Boolean = false, playing: Boolean = false, uri: String? = null) {
    val app = LocalContext.current.applicationContext as ABMusicApplication
    val bitmap by produceState<Bitmap?>(null, song.songId, song.lastModified, uri, large) {
        value = app.artwork.cover(song, uri, if (large) 480 else 96)
    }
    Surface(
        modifier = modifier,
        shape = if (large) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        val image = bitmap
        if (image != null) Image(image.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Box(contentAlignment = Alignment.Center) {
            Text(
                if (playing && !large) "▶" else "♪",
                style = if (large) MaterialTheme.typography.displayLarge else MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}
