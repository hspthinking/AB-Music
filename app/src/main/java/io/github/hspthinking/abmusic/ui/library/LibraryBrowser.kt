package io.github.hspthinking.abmusic.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hspthinking.abmusic.R
import io.github.hspthinking.abmusic.data.local.SavedAb
import io.github.hspthinking.abmusic.data.local.Song
import io.github.hspthinking.abmusic.data.repository.MusicSettings
import io.github.hspthinking.abmusic.data.repository.SortField
import io.github.hspthinking.abmusic.domain.model.LibraryGroup
import io.github.hspthinking.abmusic.domain.model.LibraryOrder
import io.github.hspthinking.abmusic.domain.model.LibraryOrderField
import io.github.hspthinking.abmusic.domain.model.LibraryOrderScope
import io.github.hspthinking.abmusic.domain.model.LibraryTab
import io.github.hspthinking.abmusic.domain.model.browseSongs
import io.github.hspthinking.abmusic.domain.model.libraryGroups
import io.github.hspthinking.abmusic.domain.model.orderedGroups
import io.github.hspthinking.abmusic.domain.model.orderedTracks
import io.github.hspthinking.abmusic.ui.components.SongArtwork
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun LibraryTab.orderScope(detail: Boolean, searchingFolders: Boolean = false): LibraryOrderScope? = when (this) {
    LibraryTab.SONGS -> null
    LibraryTab.ARTISTS -> if (detail) LibraryOrderScope.ARTIST_TRACKS else LibraryOrderScope.ARTISTS
    LibraryTab.ALBUMS -> if (detail) LibraryOrderScope.ALBUM_TRACKS else LibraryOrderScope.ALBUMS
    LibraryTab.FOLDERS -> if (detail || searchingFolders) LibraryOrderScope.FOLDER_TRACKS else LibraryOrderScope.FOLDERS
    LibraryTab.FAVORITES -> LibraryOrderScope.FAVORITES
}

internal fun MusicSettings.order(scope: LibraryOrderScope?): LibraryOrder {
    val original = LibraryOrder(LibraryOrderField.valueOf(sortField.name), sortAscending)
    return when (scope) {
        null -> original
        LibraryOrderScope.FOLDER_TRACKS -> libraryOrders[scope] ?: original
        else -> libraryOrders[scope] ?: scope.defaultOrder
    }
}

internal fun LibraryTab.label() = when (this) {
    LibraryTab.SONGS -> R.string.songs
    LibraryTab.ARTISTS -> R.string.artists
    LibraryTab.ALBUMS -> R.string.albums
    LibraryTab.FOLDERS -> R.string.folders
    LibraryTab.FAVORITES -> R.string.favorites
}

internal fun LibraryOrderField.label(scope: LibraryOrderScope?) = when (this) {
    LibraryOrderField.TITLE -> if (scope in listOf(LibraryOrderScope.ARTISTS, LibraryOrderScope.ALBUMS, LibraryOrderScope.FOLDERS))
        R.string.sort_name else R.string.sort_title
    LibraryOrderField.ARTIST -> R.string.sort_artist
    LibraryOrderField.ADDED -> R.string.sort_added
    LibraryOrderField.COUNT -> R.string.sort_count
    LibraryOrderField.FAVORITED -> R.string.sort_favorited
    LibraryOrderField.TRACK -> R.string.sort_track
}

@Composable
internal fun LibraryBrowser(
    tab: LibraryTab,
    detailKey: String?,
    songs: List<Song>,
    favorites: Map<String, Long>,
    badges: Map<String, SavedAb>,
    settings: MusicSettings,
    query: String,
    currentSong: String?,
    select: ((List<Song>, Song) -> Unit)?,
    toggleFavorite: (String, Boolean) -> Unit,
    openGroup: (LibraryGroup) -> Unit,
    sourceActions: @Composable () -> Unit,
) {
    val unknownArtist = stringResource(R.string.unknown_artist)
    val unknownAlbum = stringResource(R.string.unknown_album)
    val groupMode = detailKey == null && when (tab) {
        LibraryTab.ARTISTS, LibraryTab.ALBUMS -> true
        LibraryTab.FOLDERS -> query.isBlank()
        else -> false
    }
    val scope = tab.orderScope(detailKey != null, query.isNotBlank())
    val order = settings.order(scope)
    val groups by produceState(emptyList<LibraryGroup>(), songs, tab, unknownArtist, unknownAlbum) {
        value = withContext(Dispatchers.Default) { libraryGroups(songs, tab, unknownArtist, unknownAlbum) }
    }
    val group = groups.firstOrNull { it.key == detailKey }

    if (groupMode) {
        val entries = produceState(emptyList<LibraryGroup>(), groups, query, order) {
            value = withContext(Dispatchers.Default) { orderedGroups(groups, query, order) }
        }.value
        if (tab == LibraryTab.ALBUMS && entries.isNotEmpty()) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(148.dp),
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(entries, key = { it.key }) { album ->
                    Column(Modifier.clickable { openGroup(album) }.padding(vertical = 8.dp)) {
                        SongArtwork(album.songs.first(), Modifier.fillMaxWidth().aspectRatio(1f), large = true)
                        Text(album.name, Modifier.padding(top = 6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(
                            stringResource(R.string.album_subtitle, album.artist.orEmpty(), album.songs.size),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            return
        }
        LazyColumn(Modifier.fillMaxSize()) {
            if (tab == LibraryTab.FOLDERS) item { sourceActions() }
            if (entries.isEmpty()) item {
                EmptyMessage(when {
                    query.isNotBlank() -> R.string.empty_search
                    tab == LibraryTab.ARTISTS -> R.string.empty_artists
                    tab == LibraryTab.ALBUMS -> R.string.empty_albums
                    else -> R.string.empty_folders
                })
            }
            items(entries, key = { it.key }) { entry ->
                ListItem(
                    headlineContent = { Text(entry.name) },
                    supportingContent = {
                        val duplicate = tab == LibraryTab.FOLDERS && entries.count { it.name == entry.name } > 1
                        Text(if (duplicate) stringResource(R.string.folder_with_source, entry.songs.size, entry.key)
                            else stringResource(R.string.song_count, entry.songs.size))
                    },
                    leadingContent = if (tab == LibraryTab.ARTISTS) {
                        { SongArtwork(entry.songs.first(), Modifier.size(48.dp)) }
                    } else null,
                    modifier = Modifier.clickable { openGroup(entry) },
                )
            }
        }
        return
    }

    val results = produceState(emptyList<Song>(), songs, group, detailKey, favorites, query, order, tab) {
        value = withContext(Dispatchers.Default) {
            val selected = when {
                detailKey != null -> group?.songs.orEmpty()
                tab == LibraryTab.FAVORITES -> songs.filter { it.songId in favorites }
                else -> songs
            }
            if (scope == null) browseSongs(selected, query, SortField.valueOf(order.field.name), order.ascending)
            else orderedTracks(selected, query, order, favorites)
        }
    }.value
    LazyColumn(Modifier.fillMaxSize()) {
        if (group != null) item {
            ListItem(
                headlineContent = { Text(group.name, style = MaterialTheme.typography.titleLarge) },
                supportingContent = {
                    Text(group.artist?.let { stringResource(R.string.album_subtitle, it, group.songs.size) }
                        ?: stringResource(R.string.song_count, group.songs.size))
                },
                leadingContent = if (tab == LibraryTab.FOLDERS) null else {
                    { SongArtwork(group.songs.first(), Modifier.size(76.dp)) }
                },
            )
        }
        if (results.isEmpty()) item {
            EmptyMessage(when {
                query.isNotBlank() -> R.string.empty_search
                tab == LibraryTab.FAVORITES -> R.string.empty_favorites
                else -> R.string.empty_music
            })
            if (detailKey == null && tab == LibraryTab.SONGS && query.isBlank()) sourceActions()
        }
        items(results, key = { it.songId }) { song ->
            SongRow(song, currentSong, badges[song.songId], song.songId in favorites, { toggleFavorite(song.songId, it) }) {
                select?.invoke(results, song)
            }
        }
    }
}

@Composable
private fun SongRow(song: Song, currentSong: String?, badge: SavedAb?, favorite: Boolean, setFavorite: (Boolean) -> Unit, play: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.clickable(onClick = play),
        leadingContent = {
            val current = song.songId == currentSong
            val label = stringResource(R.string.current_song)
            SongArtwork(song, Modifier.size(48.dp).semantics { if (current) contentDescription = label }, playing = current)
        },
        headlineContent = { Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(stringResource(R.string.song_subtitle, song.artist, clockTime(song.durationMs)), maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                badge?.let {
                    Text(stringResource(if (it.enabled) R.string.ab_badge_on else R.string.ab_badge_off),
                        style = MaterialTheme.typography.labelSmall)
                }
                val more = stringResource(R.string.song_more, song.title)
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.semantics { contentDescription = more }) { Text("⋮") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(if (favorite) R.string.unfavorite_song else R.string.favorite_song)) },
                            onClick = { menu = false; setFavorite(!favorite) },
                        )
                    }
                }
            }
        },
    )
}
