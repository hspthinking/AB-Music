package io.github.hspthinking.abmusic.data.repository

import io.github.hspthinking.abmusic.data.local.Favorite
import io.github.hspthinking.abmusic.data.local.MusicDao
import kotlinx.coroutines.flow.map

class FavoriteRepository(private val dao: MusicDao) {
    val favorites = dao.observeFavorites().map { rows -> rows.associate { it.songId to it.favoritedAtMs } }

    suspend fun set(songId: String, favorite: Boolean) {
        if (favorite) dao.addFavorite(Favorite(songId, System.currentTimeMillis()))
        else dao.removeFavorite(songId)
    }
}
