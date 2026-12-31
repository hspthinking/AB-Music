package io.github.hspthinking.abmusic.domain.model

import io.github.hspthinking.abmusic.data.local.Song
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

enum class LibraryTab { SONGS, ARTISTS, ALBUMS, FOLDERS, FAVORITES }
enum class LibraryOrderField { TITLE, ARTIST, ADDED, COUNT, FAVORITED, TRACK }
enum class LibraryOrderScope(val fields: List<LibraryOrderField>, val defaultOrder: LibraryOrder) {
    ARTISTS(listOf(LibraryOrderField.TITLE, LibraryOrderField.COUNT), LibraryOrder()),
    ALBUMS(listOf(LibraryOrderField.TITLE, LibraryOrderField.COUNT), LibraryOrder()),
    FOLDERS(listOf(LibraryOrderField.TITLE, LibraryOrderField.COUNT), LibraryOrder()),
    FAVORITES(
        listOf(LibraryOrderField.FAVORITED, LibraryOrderField.TITLE, LibraryOrderField.ARTIST),
        LibraryOrder(LibraryOrderField.FAVORITED, false),
    ),
    FOLDER_TRACKS(listOf(LibraryOrderField.TITLE, LibraryOrderField.ARTIST, LibraryOrderField.ADDED), LibraryOrder()),
    ARTIST_TRACKS(listOf(LibraryOrderField.TITLE, LibraryOrderField.ARTIST, LibraryOrderField.ADDED), LibraryOrder()),
    ALBUM_TRACKS(listOf(LibraryOrderField.TRACK, LibraryOrderField.TITLE, LibraryOrderField.ARTIST), LibraryOrder(LibraryOrderField.TRACK)),
}

data class LibraryOrder(val field: LibraryOrderField = LibraryOrderField.TITLE, val ascending: Boolean = true)

data class LibraryGroup(val key: String, val name: String, val artist: String?, val songs: List<Song>)

fun libraryGroups(songs: List<Song>, tab: LibraryTab, unknownArtist: String, unknownAlbum: String): List<LibraryGroup> {
    val unique = songs.filter { it.available }.distinctBy { it.songId }
    fun artistMissing(song: Song) = song.artistUnknown ?: (song.artist.isBlank() || song.artist == unknownArtist)
    fun artistKey(song: Song) = if (artistMissing(song)) "unknown" else "artist:${normalized(song.artist)}"
    fun albumArtist(song: Song) = song.albumArtist?.takeUnless(::missingTag)?.trim()
    fun albumArtistKey(song: Song) = albumArtist(song)?.let { "artist:${normalized(it)}" } ?: artistKey(song)
    return when (tab) {
        LibraryTab.ARTISTS -> unique.groupBy(::artistKey).map { (key, tracks) ->
            val first = tracks.minBy { it.songId }
            LibraryGroup(key, if (artistMissing(first)) unknownArtist else first.artist.trim(), null, tracks)
        }
        LibraryTab.ALBUMS -> unique.groupBy { song ->
            val titleKey = if (missingTag(song.album)) "unknown" else "album:${normalized(song.album)}"
            "${titleKey.length}:$titleKey:${albumArtistKey(song)}"
        }.map { (key, tracks) ->
            val first = tracks.minBy { it.songId }
            LibraryGroup(
                key, first.album.takeUnless(::missingTag)?.trim() ?: unknownAlbum,
                albumArtist(first) ?: if (artistMissing(first)) unknownArtist else first.artist.trim(), tracks,
            )
        }
        LibraryTab.FOLDERS -> unique.groupBy { it.folderKey }.map { (key, tracks) ->
            LibraryGroup(key, tracks.first().folderName, null, tracks)
        }
        else -> emptyList()
    }
}

fun orderedGroups(groups: List<LibraryGroup>, query: String, order: LibraryOrder): List<LibraryGroup> {
    val text = query.trim()
    val collator = Collator.getInstance()
    return groups.filter { text.isBlank() || it.name.contains(text, true) || it.artist?.contains(text, true) == true }
        .sortedWith { left, right ->
            val name = collator.compare(left.name, right.name)
            val primary = if (order.field == LibraryOrderField.COUNT) left.songs.size.compareTo(right.songs.size) else name
            direction(primary, order.ascending).takeIf { it != 0 } ?: name.takeIf { it != 0 } ?: left.key.compareTo(right.key)
        }
}

fun orderedTracks(songs: List<Song>, query: String, order: LibraryOrder, favorites: Map<String, Long>): List<Song> {
    val search = query.trim()
    val collator = Collator.getInstance()
    return songs.filter { search.isEmpty() || it.title.contains(search, true) || it.artist.contains(search, true) ||
        it.fileName.contains(search, true) }.sortedWith { left, right ->
        val title = collator.compare(left.title, right.title)
        val primary = when (order.field) {
            LibraryOrderField.ARTIST -> collator.compare(left.artist, right.artist)
            LibraryOrderField.ADDED -> left.addedAt.compareTo(right.addedAt)
            LibraryOrderField.FAVORITED -> (favorites[left.songId] ?: 0L).compareTo(favorites[right.songId] ?: 0L)
            LibraryOrderField.TRACK -> compareValuesBy(left, right,
                { it.trackNumber == null }, { it.discNumber ?: 1 }, { it.trackNumber ?: 0 })
            else -> title
        }
        direction(primary, order.ascending).takeIf { it != 0 }
            ?: title.takeIf { it != 0 } ?: left.songId.compareTo(right.songId)
    }
}

private fun normalized(value: String) = Normalizer.normalize(value.trim(), Normalizer.Form.NFKC).lowercase(Locale.ROOT)
private fun missingTag(value: String) = value.isBlank() || value.trim().equals("<unknown>", true)
private fun direction(comparison: Int, ascending: Boolean) = if (ascending) comparison else -comparison
