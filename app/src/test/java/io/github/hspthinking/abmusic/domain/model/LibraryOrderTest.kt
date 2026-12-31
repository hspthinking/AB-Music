package io.github.hspthinking.abmusic.domain.model

import io.github.hspthinking.abmusic.data.local.Song
import io.github.hspthinking.abmusic.data.repository.SortField
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryOrderTest {
    private val first = song("id1", "同名", "歌手 A", "recording-x.FLAC", 1)
    private val second = song("id2", "同名", "歌手 B", "recording-y.FLAC", 2)

    @Test fun titleTiesKeepSeparateSongsInDeterministicOrder() {
        assertEquals(listOf(first, second), browseSongs(listOf(second, first), "", SortField.TITLE, true, Locale.CHINA))
    }

    @Test fun filterMatchesFileNameAndArtistIgnoringCase() {
        assertEquals(listOf(second), browseSongs(listOf(first, second), " Y.flac ", SortField.TITLE, true))
        assertEquals(listOf(first), browseSongs(listOf(first, second), "歌手 a", SortField.ARTIST, true))
    }

    @Test fun addedSortUsesSelectedDirection() {
        assertEquals(listOf(second, first), browseSongs(listOf(first, second), "", SortField.ADDED, false))
    }

    private fun song(id: String, title: String, artist: String, file: String, added: Long) =
        Song(id, title, artist, "", file, id, id, 1000, 500, added, 0)
}
