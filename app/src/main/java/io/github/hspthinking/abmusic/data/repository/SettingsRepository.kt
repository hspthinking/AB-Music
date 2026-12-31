package io.github.hspthinking.abmusic.data.repository

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.hspthinking.abmusic.domain.model.LibraryOrder
import io.github.hspthinking.abmusic.domain.model.LibraryOrderScope
import io.github.hspthinking.abmusic.domain.model.LibraryTab
import java.io.IOException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.settingsStore by preferencesDataStore("ab_music_settings")

enum class SortField { TITLE, ARTIST, ADDED }
enum class ThemeMode { SYSTEM }
enum class SeekbarStyle { WAVEFORM, LINEAR }
enum class DetailContentMode { COVER, LYRICS }
enum class SettingSwitch(val key: String) {
    REMEMBER_AB("rememberAb"),
    RESTORE_ENABLED("restoreEnabled"),
    JUMP_TO_A("jumpToAWhenEnabling"),
    SHOW_AB_BADGE("showAbBadge"),
    MEDIA_STORE("mediaStoreEnabled"),
}

data class MusicSettings(
    val rememberAb: Boolean = true,
    val restoreEnabled: Boolean = true,
    val jumpToA: Boolean = true,
    val showAbBadge: Boolean = true,
    val mediaStoreEnabled: Boolean = true,
    val sortField: SortField = SortField.TITLE,
    val sortAscending: Boolean = true,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val lastLibraryTab: LibraryTab = LibraryTab.SONGS,
    val libraryOrders: Map<LibraryOrderScope, LibraryOrder> = emptyMap(),
    val detailSeekbarStyle: SeekbarStyle = SeekbarStyle.WAVEFORM,
    val detailContentMode: DetailContentMode = DetailContentMode.COVER,
)

class SettingsRepository(context: Context) {
    private val store = context.settingsStore
    private val sortField = stringPreferencesKey("sortField")
    private val sortAscending = booleanPreferencesKey("sortAscending")
    private val theme = stringPreferencesKey("theme")
    private val lastLibraryTab = stringPreferencesKey("lastLibraryTab")
    private val detailSeekbarStyle = stringPreferencesKey("detailSeekbarStyle")
    private val detailContentMode = stringPreferencesKey("detailContentMode")

    val settings = store.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }.map { values ->
        fun enabled(setting: SettingSwitch) = values[booleanPreferencesKey(setting.key)] ?: true
        MusicSettings(
            rememberAb = enabled(SettingSwitch.REMEMBER_AB),
            restoreEnabled = enabled(SettingSwitch.RESTORE_ENABLED),
            jumpToA = enabled(SettingSwitch.JUMP_TO_A),
            showAbBadge = enabled(SettingSwitch.SHOW_AB_BADGE),
            mediaStoreEnabled = enabled(SettingSwitch.MEDIA_STORE),
            sortField = SortField.entries.firstOrNull { it.name == values[sortField] } ?: SortField.TITLE,
            sortAscending = values[sortAscending] ?: true,
            theme = ThemeMode.entries.firstOrNull { it.name == values[theme] } ?: ThemeMode.SYSTEM,
            lastLibraryTab = LibraryTab.entries.firstOrNull { it.name == values[lastLibraryTab] } ?: LibraryTab.SONGS,
            libraryOrders = LibraryOrderScope.entries.mapNotNull { scope ->
                val field = scope.fields.firstOrNull { it.name == values[orderField(scope)] } ?: return@mapNotNull null
                scope to LibraryOrder(field, values[orderAscending(scope)] ?: scope.defaultOrder.ascending)
            }.toMap(),
            detailSeekbarStyle = SeekbarStyle.entries.firstOrNull { it.name == values[detailSeekbarStyle] }
                ?: SeekbarStyle.WAVEFORM,
            detailContentMode = DetailContentMode.entries.firstOrNull { it.name == values[detailContentMode] }
                ?: DetailContentMode.COVER,
        )
    }

    suspend fun set(setting: SettingSwitch, enabled: Boolean) {
        store.edit { it[booleanPreferencesKey(setting.key)] = enabled }
    }

    suspend fun sort(field: SortField, ascending: Boolean) {
        store.edit {
            it[sortField] = field.name
            it[sortAscending] = ascending
        }
    }

    suspend fun selectLibraryTab(tab: LibraryTab) {
        store.edit { it[lastLibraryTab] = tab.name }
    }

    suspend fun setDetailSeekbarStyle(style: SeekbarStyle) {
        store.edit { it[detailSeekbarStyle] = style.name }
    }

    suspend fun setDetailContentMode(mode: DetailContentMode) {
        store.edit { it[detailContentMode] = mode.name }
    }

    suspend fun sortLibrary(scope: LibraryOrderScope, order: LibraryOrder) {
        require(order.field in scope.fields)
        store.edit {
            it[orderField(scope)] = order.field.name
            it[orderAscending(scope)] = order.ascending
        }
    }

    private fun orderField(scope: LibraryOrderScope) = stringPreferencesKey("librarySort.${scope.name}.field")
    private fun orderAscending(scope: LibraryOrderScope) = booleanPreferencesKey("librarySort.${scope.name}.ascending")
}
