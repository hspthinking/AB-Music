package io.github.hspthinking.abmusic.domain.model

import io.github.hspthinking.abmusic.data.local.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class LibraryGroupsTest {
    @Test fun artistsNormalizeUnicodeAndKeepCollaborationsAndUnknownDistinct() {
        val first = song("a", " Ｓｉｎｇｅｒ / Guest ")
        val sameArtist = song("b", "singer / guest")
        val unknown = song("c", "未知歌手").copy(artistUnknown = true)
        val named = song("d", "未知歌手")
        val groups = libraryGroups(listOf(first, first, sameArtist, unknown, named), LibraryTab.ARTISTS, "未知歌手", "未知专辑")
        assertEquals(3, groups.size)
        assertEquals(listOf(first, sameArtist), groups.first().songs)
        assertNotEquals(groups[1].key, groups[2].key)
    }

    @Test fun albumsDistinguishArtistsAndUseTrustedDiscAndTrack() {
        val first = song("a", "Track Voice", "Shared").copy(albumArtist = "Album Voice", discNumber = 2, trackNumber = 1)
        val earlier = song("b", "Guest", "shared").copy(albumArtist = "album voice", discNumber = 1, trackNumber = 3)
        val different = song("c", "Other", "Shared")
        val groups = libraryGroups(listOf(first, earlier, different), LibraryTab.ALBUMS, "未知歌手", "未知专辑")
        assertEquals(2, groups.size)
        assertEquals(listOf(earlier, first), orderedTracks(groups.first().songs, "", LibraryOrderScope.ALBUM_TRACKS.defaultOrder, emptyMap()))
        assertEquals(listOf(groups.first()), orderedGroups(groups, "album voice", LibraryOrder()))
    }

    @Test fun favoriteOrderUsesTimestampAndStableSongKey() {
        val songs = listOf(song("z", "A"), song("a", "A"), song("b", "B")).map { it.copy(title = "Title") }
        val sorted = orderedTracks(songs, "title", LibraryOrderScope.FAVORITES.defaultOrder, mapOf("z" to 2L, "a" to 2L, "b" to 7L))
        assertEquals(listOf("b", "a", "z"), sorted.map { it.songId })
    }

    private fun song(id: String, artist: String, album: String = "") =
        Song(id, id, artist, album, "$id.wav", "folder", "folder", 2000, 500, 1, 1, artistUnknown = false)
}
