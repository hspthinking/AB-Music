package io.github.hspthinking.abmusic.ui.library

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.hspthinking.abmusic.ABMusicApplication
import io.github.hspthinking.abmusic.R
import io.github.hspthinking.abmusic.data.local.ScanFolder
import io.github.hspthinking.abmusic.data.media.hasAudioPermission
import io.github.hspthinking.abmusic.data.repository.MusicSettings
import io.github.hspthinking.abmusic.data.repository.DetailContentMode
import io.github.hspthinking.abmusic.data.repository.SeekbarStyle
import io.github.hspthinking.abmusic.data.repository.SettingSwitch
import io.github.hspthinking.abmusic.data.repository.SortField
import io.github.hspthinking.abmusic.domain.model.LibraryOrder
import io.github.hspthinking.abmusic.domain.model.LibraryOrderScope
import io.github.hspthinking.abmusic.domain.model.LibraryTab
import io.github.hspthinking.abmusic.domain.lyrics.LrcException
import io.github.hspthinking.abmusic.domain.lyrics.LrcProblem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class Notice(val message: Int, val args: List<Any> = emptyList())

@OptIn(FlowPreview::class)
class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ABMusicApplication
    private val repo = app.library
    private var scanning: Job? = null
    val permission = MutableStateFlow(app.hasAudioPermission())
    val scanProgress = MutableStateFlow<Int?>(null)
    val notices = MutableSharedFlow<Notice>(extraBufferCapacity = 12)
    val songs = repo.songs.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val folders = repo.folders.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val folderCounts = repo.folderCounts.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val loops = repo.loops.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val settings = app.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, MusicSettings())
    val initialTab = MutableStateFlow<LibraryTab?>(null)
    val favorites = app.favorites.favorites.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    internal val waveformStatus = app.waveformScheduler.status

    init {
        viewModelScope.launch { initialTab.value = app.settings.settings.first().lastLibraryTab }
        refresh()
        viewModelScope.launch {
            repo.mediaChanges.debounce(1_500).collect {
                if (settings.value.mediaStoreEnabled && permission.value) refresh()
            }
        }
    }

    fun onResume() {
        val granted = app.hasAudioPermission()
        val changed = permission.value != granted
        permission.value = granted
        if (changed || folders.value.isNotEmpty()) refresh()
    }

    fun refresh(report: Boolean = false) {
        scanning?.cancel()
        scanning = viewModelScope.launch {
            scanProgress.value = 0
            try {
                val result = repo.scan { scanProgress.value = it }
                if (report || result.failures > 0 || result.changedFiles > 0) {
                    notices.emit(Notice(R.string.scan_result, listOf(result.available, result.failures, result.changedFiles)))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                notices.emit(Notice(R.string.scan_failed))
            } finally {
                scanProgress.value = null
            }
        }
    }

    fun cancelScan() { scanning?.cancel() }

    fun addFolder(uri: Uri) = edit(R.string.folder_add_failed, rescan = true) { repo.addFolder(uri) }

    fun removeFolder(folder: ScanFolder) = edit(R.string.folder_remove_failed, rescan = true) { repo.removeFolder(folder) }

    fun set(setting: SettingSwitch, value: Boolean) = edit(R.string.settings_write_failed, setting == SettingSwitch.MEDIA_STORE) {
        app.settings.set(setting, value)
    }

    fun sort(field: SortField, ascending: Boolean) = edit(R.string.settings_write_failed) { app.settings.sort(field, ascending) }

    fun selectTab(tab: LibraryTab) = edit(R.string.settings_write_failed) { app.settings.selectLibraryTab(tab) }

    fun sortLibrary(scope: LibraryOrderScope, order: LibraryOrder) = edit(R.string.settings_write_failed) {
        app.settings.sortLibrary(scope, order)
    }

    fun favorite(songId: String, enabled: Boolean) = edit(R.string.favorite_write_failed) { app.favorites.set(songId, enabled) }

    fun seekbarStyle(style: SeekbarStyle) = edit(R.string.settings_write_failed) { app.settings.setDetailSeekbarStyle(style) }

    fun detailContent(mode: DetailContentMode) = edit(R.string.settings_write_failed) { app.settings.setDetailContentMode(mode) }

    fun importLyrics(songId: String, uri: Uri) = edit(R.string.lyric_import_failed) {
        try {
            app.lyrics.importLrc(songId, uri)
        } catch (error: LrcException) {
            notices.emit(Notice(when (error.problem) {
                LrcProblem.FORMAT -> R.string.lyric_format_error
                LrcProblem.TOO_LARGE -> R.string.lyric_too_large
            }))
        }
    }

    fun clearManualLyrics(songId: String) = edit(R.string.lyric_save_failed) { app.lyrics.clearManual(songId) }

    fun offsetLyrics(songId: String, deltaMs: Long?) = edit(R.string.lyric_save_failed) { app.lyrics.adjust(songId, deltaMs) }

    private fun edit(failure: Int, rescan: Boolean = false, action: suspend () -> Unit) {
        viewModelScope.launch(Dispatchers.Main) {
            try {
                action()
                if (rescan) refresh(report = true)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                notices.emit(Notice(failure))
            }
        }
    }
}
