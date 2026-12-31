package io.github.hspthinking.abmusic.ui.library

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hspthinking.abmusic.R
import io.github.hspthinking.abmusic.data.local.Song
import io.github.hspthinking.abmusic.data.media.audioPermission
import io.github.hspthinking.abmusic.data.repository.SettingSwitch
import io.github.hspthinking.abmusic.data.repository.SeekbarStyle
import io.github.hspthinking.abmusic.data.repository.SortField
import io.github.hspthinking.abmusic.domain.model.LibraryOrder
import io.github.hspthinking.abmusic.domain.model.LibraryOrderField
import io.github.hspthinking.abmusic.domain.model.LibraryTab
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.merge

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicLibrary(
    model: LibraryViewModel,
    onSong: ((List<Song>, Song) -> Unit)? = null,
    currentSong: String? = null,
    miniPlayer: @Composable () -> Unit = {},
    playbackNotices: Flow<Notice> = emptyFlow(),
) {
    val initialTab by model.initialTab.collectAsStateWithLifecycle()
    val startTab = initialTab ?: return
    val pager = rememberPagerState(initialPage = libraryTabs.indexOf(startTab).coerceAtLeast(0)) { libraryTabs.size }
    val pageIndex = pager.currentPage.coerceIn(libraryTabs.indices)
    val tabScope = rememberCoroutineScope()
    val tabsState = rememberSaveableStateHolder()
    val context = LocalContext.current
    val resources = LocalResources.current
    val songs by model.songs.collectAsStateWithLifecycle()
    val folders by model.folders.collectAsStateWithLifecycle()
    val counts by model.folderCounts.collectAsStateWithLifecycle()
    val loops by model.loops.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val permission by model.permission.collectAsStateWithLifecycle()
    val progress by model.scanProgress.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf("library") }
    var favoritesSelected by rememberSaveable { mutableStateOf(startTab == LibraryTab.FAVORITES) }
    val tab = if (favoritesSelected) LibraryTab.FAVORITES else libraryTabs[pageIndex]
    val favorites by model.favorites.collectAsStateWithLifecycle()
    var detailKey by rememberSaveable { mutableStateOf<String?>(null) }
    var detailName by rememberSaveable { mutableStateOf<String?>(null) }
    var detailTab by rememberSaveable { mutableStateOf<LibraryTab?>(null) }
    var detailSearching by rememberSaveable { mutableStateOf(false) }
    var detailSearch by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    var favoritesSearching by rememberSaveable { mutableStateOf(false) }
    var favoritesSearch by rememberSaveable { mutableStateOf("") }
    var sortOpen by remember { mutableStateOf(false) }
    var aboutOpen by rememberSaveable { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    val grant = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.onResume() }
    val pickFolder = rememberLauncherForActivityResult(LocalDirectoryContract()) { it?.let(model::addFolder) }
    val badges = remember(loops, settings.rememberAb, settings.showAbBadge) {
        if (settings.rememberAb && settings.showAbBadge) loops.filter { it.aMs != null && it.bMs != null }.associateBy { it.songId }
        else emptyMap()
    }
    val activeSearch = when {
        favoritesSelected -> favoritesSearch
        detailKey != null -> detailSearch
        else -> search
    }
    val searchVisible = when {
        favoritesSelected -> favoritesSearching
        detailKey != null -> detailSearching
        else -> searching
    }
    val scope = (detailTab ?: tab).orderScope(detailKey != null, activeSearch.isNotBlank())
    val order = settings.order(scope)
    fun changeOrder(next: LibraryOrder) {
        if (scope == null) model.sort(SortField.valueOf(next.field.name), next.ascending)
        else model.sortLibrary(scope, next)
    }
    fun closeGroup() {
        detailKey = null
        detailName = null
        detailTab = null
        detailSearching = false
        detailSearch = ""
    }
    val back = {
        when {
            page == "directories" -> page = "settings"
            page == "settings" -> page = "library"
            favoritesSelected && favoritesSearching -> { favoritesSearching = false; favoritesSearch = "" }
            favoritesSelected -> favoritesSelected = false
            detailKey != null && detailSearching -> { detailSearching = false; detailSearch = "" }
            detailKey != null -> closeGroup()
            searching -> { searching = false; search = "" }
        }
    }
    BackHandler(page != "library" || favoritesSelected || searchVisible || detailKey != null, onBack = back)
    LaunchedEffect(pager, favoritesSelected) {
        if (favoritesSelected) model.selectTab(LibraryTab.FAVORITES)
        else snapshotFlow { pager.settledPage }.collect { model.selectTab(libraryTabs[it.coerceIn(libraryTabs.indices)]) }
    }
    LifecycleResumeEffect(model) {
        model.onResume()
        onPauseOrDispose {}
    }
    LaunchedEffect(model, playbackNotices, resources) {
        merge(model.notices, playbackNotices).collect { notice ->
            snack.currentSnackbarData?.dismiss()
            snack.showSnackbar(resources.getString(notice.message, *notice.args.toTypedArray()))
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (page) {
                            "settings" -> stringResource(R.string.settings)
                            "directories" -> stringResource(R.string.manage_directories)
                            else -> detailName ?: stringResource(if (favoritesSelected) R.string.favorites else R.string.app_name)
                        },
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    if (page == "directories" || page == "library" && detailKey != null) {
                        TextButton(onClick = back) { Text(stringResource(R.string.back)) }
                    }
                },
                actions = {
                    if (page == "library") {
                        TextButton(onClick = {
                            if (favoritesSelected) { favoritesSearching = !favoritesSearching; if (!favoritesSearching) favoritesSearch = "" }
                            else if (detailKey == null) { searching = !searching; if (!searching) search = "" }
                            else { detailSearching = !detailSearching; if (!detailSearching) detailSearch = "" }
                        }) {
                            Text(stringResource(if (searchVisible) R.string.close_search else R.string.search))
                        }
                        Box {
                            TextButton(onClick = { sortOpen = true }) { Text(stringResource(R.string.sort)) }
                            DropdownMenu(expanded = sortOpen, onDismissRequest = { sortOpen = false }) {
                                val fields = scope?.fields ?: listOf(LibraryOrderField.TITLE, LibraryOrderField.ARTIST, LibraryOrderField.ADDED)
                                fields.forEach { field ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(field.label(scope)) + if (field == order.field) " ✓" else "") },
                                        onClick = { changeOrder(order.copy(field = field)); sortOpen = false },
                                    )
                                }
                                HorizontalDivider()
                                listOf(true to R.string.ascending, false to R.string.descending).forEach { (ascending, label) ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(label) + if (ascending == order.ascending) " ✓" else "") },
                                        onClick = { changeOrder(order.copy(ascending = ascending)); sortOpen = false },
                                    )
                                }
                            }
                        }
                    }
                },
            )
        },
        bottomBar = {
            Column {
                miniPlayer()
                NavigationBar {
                    NavigationBarItem(page == "library" && !favoritesSelected,
                        onClick = { favoritesSelected = false; page = "library" },
                        modifier = Modifier.testTag("nav-library"),
                        icon = { Text("♪") }, label = { Text(stringResource(R.string.library)) })
                    NavigationBarItem(page == "library" && favoritesSelected,
                        onClick = { closeGroup(); favoritesSelected = true; page = "library" },
                        modifier = Modifier.testTag("nav-favorites"),
                        icon = { Text("♥") }, label = { Text(stringResource(R.string.favorites)) })
                    NavigationBarItem(page != "library", onClick = { page = "settings" }, icon = { Text("⚙") }, label = { Text(stringResource(R.string.settings)) })
                }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            progress?.let {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.scanning, it))
                    TextButton(onClick = model::cancelScan) { Text(stringResource(R.string.cancel)) }
                }
            }
            when (page) {
                "settings" -> LazyColumn(Modifier.fillMaxSize()) {
                    item { SettingRow(R.string.remember_ab, R.string.remember_ab_summary, settings.rememberAb) { model.set(SettingSwitch.REMEMBER_AB, it) } }
                    item { SettingRow(R.string.restore_ab, R.string.restore_ab_summary, settings.restoreEnabled) { model.set(SettingSwitch.RESTORE_ENABLED, it) } }
                    item { SettingRow(R.string.jump_to_a, R.string.jump_to_a_summary, settings.jumpToA) { model.set(SettingSwitch.JUMP_TO_A, it) } }
                    item { SettingRow(R.string.show_ab, null, settings.showAbBadge) { model.set(SettingSwitch.SHOW_AB_BADGE, it) } }
                    item { SeekbarStyleSetting(settings.detailSeekbarStyle) { model.seekbarStyle(it) } }
                    item {
                        val waves by model.waveformStatus.collectAsStateWithLifecycle()
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.waveform_library)) },
                            supportingContent = {
                                Column {
                                    Text(stringResource(R.string.waveform_library_status, waves.ready, waves.pending, waves.failed))
                                    if (waves.limited) Text(stringResource(R.string.waveform_library_limited))
                                }
                            },
                        )
                    }
                    item { HorizontalDivider() }
                    item { SettingRow(R.string.media_store, R.string.media_store_summary, settings.mediaStoreEnabled) { model.set(SettingSwitch.MEDIA_STORE, it) } }
                    item { ListItem(headlineContent = { Text(stringResource(R.string.manage_directories)) }, modifier = Modifier.clickable { page = "directories" }) }
                    item { ListItem(headlineContent = { Text(stringResource(R.string.rescan)) }, modifier = Modifier.clickable { model.refresh(report = true) }) }
                    item { HorizontalDivider() }
                    item { ListItem(headlineContent = { Text(stringResource(R.string.about)) }, modifier = Modifier.clickable { aboutOpen = true }) }
                }
                "directories" -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                    item { SourceActions({ pickFolder.launch(null) }, { model.refresh(report = true) }) }
                    item {
                        Text(stringResource(R.string.directory_help), Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                    items(folders, key = { it.folderId }) { folder ->
                        val count = counts.firstOrNull { it.folderId == folder.folderId }?.songCount ?: 0
                        ListItem(
                            headlineContent = { Text(folder.displayName) },
                            supportingContent = { Text(stringResource(if (folder.available) R.string.song_count else R.string.directory_unavailable, count)) },
                            trailingContent = { TextButton(onClick = { model.removeFolder(folder) }) { Text(stringResource(R.string.remove)) } },
                        )
                    }
                }
                else -> {
                    if (!favoritesSelected && detailKey == null) PrimaryScrollableTabRow(selectedTabIndex = pageIndex, edgePadding = 6.dp) {
                        libraryTabs.forEachIndexed { index, entry ->
                            Tab(tab == entry, onClick = { tabScope.launch { pager.animateScrollToPage(index) } },
                                text = { Text(stringResource(entry.label()), maxLines = 1) })
                        }
                    }
                    if (searchVisible) OutlinedTextField(
                        value = activeSearch,
                        onValueChange = {
                            when {
                                favoritesSelected -> favoritesSearch = it
                                detailKey == null -> search = it
                                else -> detailSearch = it
                            }
                        },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        singleLine = true,
                        label = {
                            Text(stringResource(when {
                                detailKey != null -> R.string.search_hint
                                tab == LibraryTab.ARTISTS -> R.string.search_artist
                                tab == LibraryTab.ALBUMS -> R.string.search_album
                                else -> R.string.search_hint
                            }))
                        },
                    )
                    if (settings.mediaStoreEnabled && !permission) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(stringResource(R.string.permission_explanation))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { grant.launch(audioPermission()) }) { Text(stringResource(R.string.grant_audio)) }
                                TextButton(onClick = {
                                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
                                }) { Text(stringResource(R.string.system_settings)) }
                            }
                        }
                    }
                    val picker: @Composable () -> Unit = {
                        SourceActions({ pickFolder.launch(null) }, { model.refresh(report = true) })
                    }
                    val opened = detailTab
                    if (favoritesSelected) {
                        tabsState.SaveableStateProvider(LibraryTab.FAVORITES.name) {
                            LibraryBrowser(LibraryTab.FAVORITES, null, songs, favorites, badges, settings, favoritesSearch,
                                currentSong, onSong, { id, enabled -> model.favorite(id, enabled) }, {}, {})
                        }
                    } else if (opened != null && detailKey != null) {
                        LibraryBrowser(opened, detailKey, songs, favorites, badges, settings, detailSearch, currentSong, onSong,
                            { id, enabled -> model.favorite(id, enabled) }, {}, picker)
                    } else {
                        HorizontalPager(state = pager, modifier = Modifier.weight(1f)) { index ->
                            val entry = libraryTabs[index]
                            tabsState.SaveableStateProvider(entry.name) {
                                LibraryBrowser(entry, null, songs, favorites, badges, settings, search, currentSong, onSong,
                                    { id, enabled -> model.favorite(id, enabled) },
                                    { group -> detailKey = group.key; detailName = group.name; detailTab = entry },
                                    {
                                        picker()
                                        if (entry == LibraryTab.FOLDERS) TextButton(onClick = { page = "directories" }) {
                                            Text(stringResource(R.string.manage_directories))
                                        }
                                    })
                            }
                        }
                    }
                }
            }
        }
    }
    if (aboutOpen) {
        val license = remember(context) {
            runCatching { context.assets.open("apache-2.0.txt").bufferedReader().use { it.readText() } }.getOrDefault("")
        }
        var showLicense by rememberSaveable { mutableStateOf(false) }
        ModalBottomSheet(onDismissRequest = { aboutOpen = false }) {
            LazyColumn(contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
                item { Text(stringResource(R.string.about), style = MaterialTheme.typography.headlineSmall) }
                item { Text(stringResource(R.string.about_summary), Modifier.padding(vertical = 12.dp)) }
                item { Text(stringResource(R.string.license_summary), Modifier.padding(bottom = 8.dp)) }
                item {
                    TextButton(onClick = { showLicense = !showLicense }) {
                        Text(stringResource(if (showLicense) R.string.hide_license else R.string.show_license))
                    }
                }
                if (showLicense) item { Text(license, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

private val libraryTabs = LibraryTab.entries.filterNot { it == LibraryTab.FAVORITES }

@Composable
private fun SeekbarStyleSetting(style: SeekbarStyle, change: (SeekbarStyle) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        ListItem(
            headlineContent = { Text(stringResource(R.string.seekbar_style)) },
            supportingContent = { Text(stringResource(style.label())) },
            modifier = Modifier.clickable { expanded = true },
        )
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            SeekbarStyle.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(stringResource(option.label()) + if (option == style) " ✓" else "") },
                    onClick = { expanded = false; change(option) },
                )
            }
        }
    }
}

private fun SeekbarStyle.label() = if (this == SeekbarStyle.WAVEFORM) R.string.waveform else R.string.linear_seekbar

@Composable
private fun SettingRow(title: Int, summary: Int?, checked: Boolean, change: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(title)) },
        supportingContent = if (summary != null) ({ Text(stringResource(summary)) }) else null,
        trailingContent = { Switch(checked, onCheckedChange = null) },
        modifier = Modifier.toggleable(checked, role = Role.Switch, onValueChange = change),
    )
}

@Composable
private fun SourceActions(add: () -> Unit, scan: () -> Unit) {
    FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = add) { Text(stringResource(R.string.add_folder)) }
        TextButton(onClick = scan) { Text(stringResource(R.string.rescan)) }
    }
}

@Composable
internal fun EmptyMessage(message: Int) {
    Text(stringResource(message), Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

fun clockTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    val h = seconds / 3600
    val m = seconds / 60 % 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

private class LocalDirectoryContract : ActivityResultContracts.OpenDocumentTree() {
    override fun createIntent(context: android.content.Context, input: Uri?): Intent =
        super.createIntent(context, input)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            .putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}
