package io.github.hspthinking.abmusic.domain.model

import io.github.hspthinking.abmusic.data.local.Song
import io.github.hspthinking.abmusic.data.repository.SortField
import java.text.Collator
import java.util.Locale

fun browseSongs(
    songs: List<Song>,
    query: String,
    field: SortField,
    ascending: Boolean,
    locale: Locale = Locale.getDefault(),
): List<Song> {
    val search = query.trim()
    val collator = Collator.getInstance(locale)
    return songs.filter {
        search.isEmpty() || it.title.contains(search, true) || it.artist.contains(search, true) ||
            it.fileName.contains(search, true)
    }.sortedWith { left, right ->
        val primary = when (field) {
            SortField.TITLE -> collator.compare(left.title, right.title)
            SortField.ARTIST -> collator.compare(left.artist, right.artist)
            SortField.ADDED -> left.addedAt.compareTo(right.addedAt)
        }
        if (primary != 0) {
            if (ascending) primary else -primary
        } else {
            val title = collator.compare(left.title, right.title)
            if (title != 0) title else left.songId.compareTo(right.songId)
        }
    }
}
