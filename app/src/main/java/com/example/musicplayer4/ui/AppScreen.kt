// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                        MAIN SCREEN
// ════════════════════════════════════════════════════════════════════════════════════════════════
// Layout (top to bottom):  top bar (or selection bar)  ·  status line  ·  song list / search results
//                          ·  download banner  ·  bottom player bar.
// Side drawer: library views and playlists.   Menu sheet: every action, grouped like the desktop menus.
// This file only DISPLAYS and forwards taps; all the logic lives in the view model and the actions.

package com.example.musicplayer4.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.musicplayer4.ui.actions.LibraryActions
import com.example.musicplayer4.core.Search
import com.example.musicplayer4.core.SortField
import com.example.musicplayer4.core.Song
import com.example.musicplayer4.core.Source
import com.example.musicplayer4.core.TagKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScreen(vm: MainViewModel) {
    vm.rev                                                                  // redraw whenever data changes
    val scope = rememberCoroutineScope()
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val snackbar = remember { SnackbarHostState() }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var showMenu by remember { mutableStateOf(false) }
    var showSortFilter by remember { mutableStateOf(false) }

    // ── system file pickers (SAF): import files / import a folder ──
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.libraryActions.importFiles(it) }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm.libraryActions::importFolder) }
    val pickWindows = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm.dataActions::importWindows) }
    val pickExport = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm.dataActions::exportData) }

    // an action (e.g. "Data & music folders > Export") asked for a picker
    LaunchedEffect(vm.pickerRequest) {
        if (vm.pickerRequest == "export") pickExport.launch(null)
        vm.pickerRequest = null
    }

    // ── tick: keep the seek bar and play state fresh ──
    LaunchedEffect(Unit) { while (true) { vm.tick(); delay(500) } }

    // ── one-line messages ──
    LaunchedEffect(vm.message) { vm.message?.let { snackbar.showSnackbar(it); vm.message = null } }

    BackHandler(enabled = vm.selection.isNotEmpty() || searching) {
        if (vm.selection.isNotEmpty()) vm.clearSelection() else { searching = false; query = "" }
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = { LibraryDrawer(vm) { scope.launch { drawer.close() } } },
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                if (vm.selection.isNotEmpty()) SelectionBar(vm)
                else MainBar(
                    vm, searching, query,
                    onQuery = { query = it },
                    onDrawer = { scope.launch { drawer.open() } },
                    onSearch = { searching = !searching; if (!searching) query = "" },
                    onSortFilter = { showSortFilter = true },
                    onMenu = { showMenu = true },
                )
            },
            bottomBar = {
                Column {
                    vm.download?.let { DownloadBanner(vm, it) }
                    vm.busy?.let { BusyBanner(it) }
                    BottomPlayer(vm)
                }
            },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                if (searching && query.isNotBlank()) {
                    SearchResultsList(vm, query) { searching = false; query = "" }
                } else {
                    Text(
                        vm.view.statusText(vm.session),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), maxLines = 2,
                    )
                    SongList(vm)
                }
            }
        }
    }

    if (showMenu) MenuSheet(vm, onClose = { showMenu = false }, onPickFiles = { pickFiles.launch(arrayOf("audio/*")) },
        onPickFolder = { pickFolder.launch(null) }, onPickWindows = { pickWindows.launch(null) })
    if (showSortFilter) SortFilterSheet(vm) { showSortFilter = false }
    AppDialogs(vm.dialog) { vm.dialog = null }
}

// ═════════════════════════════════════════════ TOP BARS ═════════════════════════════════════════════

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainBar(
    vm: MainViewModel, searching: Boolean, query: String,
    onQuery: (String) -> Unit, onDrawer: () -> Unit, onSearch: () -> Unit, onSortFilter: () -> Unit, onMenu: () -> Unit,
) {
    Surface(tonalElevation = 2.dp) {
        Row(Modifier.statusBarsPadding().fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onDrawer) { Icon(Icons.Default.Menu, "Library") }
            if (searching) {
                OutlinedTextField(
                    query, onQuery, singleLine = true, placeholder = { Text("Search songs, playlists, artists…") },
                    modifier = Modifier.weight(1f),
                )
            } else {
                Text(vm.view.sourceLabel().substringAfter(": "), style = MaterialTheme.typography.titleMedium, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
            }
            IconButton(onClick = onSearch) { Icon(if (searching) Icons.Default.Close else Icons.Default.Search, "Search") }
            IconButton(onClick = onSortFilter) {
                Icon(Icons.Default.FilterList, "Sort and filter",
                    tint = if (vm.view.filters.isActive || vm.view.sortBy != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
            IconButton(onClick = onMenu) { Icon(Icons.Default.MoreVert, "Menu") }
        }
    }
}

/** Shown instead of the top bar while songs are selected. */
@Composable
private fun SelectionBar(vm: MainViewModel) {
    var more by remember { mutableStateOf(false) }
    val a = vm.songActions
    Surface(color = MaterialTheme.colorScheme.primaryContainer) {
        Row(Modifier.statusBarsPadding().fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { vm.clearSelection() }) { Icon(Icons.Default.Close, "Cancel selection") }
            Text("${vm.selection.size} selected", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { a.toggleFavorite() }) { Icon(Icons.Default.Star, "Favorite") }
            IconButton(onClick = { a.toggleQueue() }) { Icon(Icons.Default.VisibilityOff, "Remove from / add to queue") }
            IconButton(onClick = { more = true }) { Icon(Icons.Default.MoreVert, "More") }
            DropdownMenu(more, { more = false }) {
                @Composable fun item(text: String, action: () -> Unit) = DropdownMenuItem(text = { Text(text) }, onClick = { more = false; action() })
                item("Rename song") { a.rename() }
                item("Rename file") { a.renameFile() }
                item("Add to playlist…") { a.copyToPlaylist() }
                item("Update file from library") { vm.libraryActions.updateSelectedFiles() }
                item("Remove from this playlist") { a.removeFromPlaylist() }
                item("Move up") { a.move(-1) }
                item("Move down") { a.move(+1) }
                HorizontalDivider()
                for (kind in TagKind.entries) {
                    val n = kind.name.lowercase().replaceFirstChar { it.uppercase() }
                    item("Add $n") { a.addTag(kind) }
                    item("Remove $n") { a.removeTag(kind) }
                    item("Clear ${n}s") { a.clearTag(kind) }
                }
                HorizontalDivider()
                item("Remove from library") { vm.libraryActions.removeSelected() }
            }
        }
    }
}

// ═════════════════════════════════════════════ SONG LIST ═════════════════════════════════════════════

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongList(vm: MainViewModel) {
    val songs = remember(vm.rev) { vm.visibleSongs() }
    if (songs.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No songs here.\nOpen the ⋮ menu to import files or download from YouTube.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        items(songs, key = { it.id }) { song ->
            val selected = song.id in vm.selection
            val playing = song.id == vm.session.current
            val removed = song.id in vm.session.skipped
            val missing = song.id in vm.missingIds                                 // from the background scan: no disk access here
            Row(
                Modifier.fillMaxWidth()
                    .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.background)
                    .combinedClickable(
                        onClick = { if (vm.selection.isNotEmpty()) vm.toggleSelect(song.id) else vm.playSong(song.id) },
                        onLongClick = { vm.toggleSelect(song.id) },
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        (if (playing) "▶ " else "") + song.title,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (playing) FontWeight.Bold else FontWeight.Normal,
                        color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                    )
                    val sub = listOf(song.artists.joinToString(", "), song.albums.joinToString(", ")).filter { it.isNotEmpty() }.joinToString("  ·  ")
                    if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // markers: removed from queue / favorite / file missing, then the length
                Text(
                    (if (removed) "⛔ " else "") + (if (song.favorite) "⭐ " else "") + (if (missing) "⚠ " else "") + lengthText(song),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false, textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
    }
}

private fun lengthText(song: Song): String {
    val s = song.duration.toLong()
    return if (s <= 0) "" else "%d:%02d".format(s / 60, s % 60)
}

// ═════════════════════════════════════════════ SEARCH RESULTS ═════════════════════════════════════════════

@Composable
private fun SearchResultsList(vm: MainViewModel, query: String, close: () -> Unit) {
    val results = remember(query, vm.rev) { Search.search(vm.library, query) }
    if (results.isEmpty) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("No matches.") }
        return
    }
    @Composable fun header(text: String) = Text(text, Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    @Composable fun line(text: String, sub: String = "", onClick: () -> Unit) = Column(
        Modifier.fillMaxWidth().combinedClickableSimple(onClick).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
    LazyColumn(Modifier.fillMaxSize()) {
        if (results.songs.isNotEmpty()) {
            item { header("Songs") }
            items(results.songs) { s ->
                line(s.title, s.artists.joinToString(", ")) { vm.selectLibrary(Source.All); vm.playSong(s.id); close() }
            }
        }
        if (results.playlists.isNotEmpty()) {
            item { header("Playlists") }
            items(results.playlists) { p -> line(p) { vm.selectPlaylist(p); close() } }
        }
        for ((title, hits) in listOf("Artists" to results.artists, "Albums" to results.albums, "Genres" to results.genres)) {
            if (hits.isEmpty()) continue
            item { header(title) }
            items(hits) { h -> line(h.name, h.songs.joinToString(", ") { it.title }) { vm.selectLibrary(Source.Tag(h.kind, h.name)); close() } }
        }
    }
}

private fun Modifier.combinedClickableSimple(onClick: () -> Unit): Modifier =
    this.then(Modifier.clickable(onClick = onClick))

// ═════════════════════════════════════════════ DRAWER ═════════════════════════════════════════════

@Composable
private fun LibraryDrawer(vm: MainViewModel, close: () -> Unit) {
    ModalDrawerSheet {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {
            @Composable fun item(text: String, selected: Boolean = false, action: () -> Unit) =
                NavigationDrawerItem(label = { Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis) }, selected = selected,
                    onClick = { close(); action() }, modifier = Modifier.padding(horizontal = 12.dp))

            Text("Library", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            item("All Songs", vm.view.source == Source.All) { vm.selectLibrary(Source.All) }
            item("Favorites", vm.view.source == Source.Favorites) { vm.selectLibrary(Source.Favorites) }
            item("Hidden Songs", vm.view.source == Source.Hidden) { vm.selectLibrary(Source.Hidden) }

            // pinned artists and albums (Menu > Library > Pin artists / albums)
            val pins = listOf(TagKind.ARTIST, TagKind.ALBUM).flatMap { kind ->
                val have = vm.library.allTagValues(kind).toSet()
                vm.pinned(kind).filter { it in have }.map { kind to it }
            }
            if (pins.isNotEmpty()) {
                Text("Pinned", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                for ((kind, value) in pins) item("📌 $value", vm.view.source == Source.Tag(kind, value)) { vm.selectLibrary(Source.Tag(kind, value)) }
            }

            Text("Browse", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            for (kind in TagKind.entries) {
                val label = kind.name.lowercase().replaceFirstChar { it.uppercase() } + "s…"
                item(label) {
                    val values = vm.library.allTagValues(kind)
                    if (values.isEmpty()) { vm.toast("Nothing here yet.") } else {
                        val pinned = if (kind == TagKind.GENRE) emptyList() else vm.pinned(kind).filter { it in values }
                        val ordered = pinned + values.filter { it !in pinned }                     // pinned first
                        vm.choose(label.removeSuffix("…"), ordered.map { if (it in pinned) "📌 $it" else it }) {
                            vm.selectLibrary(Source.Tag(kind, it.removePrefix("📌 ")))
                        }
                    }
                }
            }

            Text("Playlists", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            for (p in vm.library.allPlaylists()) item(p.name, vm.session.playlist == p.name) { vm.selectPlaylist(p.name) }
            item("＋ New playlist") { vm.playlistActions.create() }
        }
    }
}

// ═════════════════════════════════════════════ BANNERS ═════════════════════════════════════════════

@Composable
private fun DownloadBanner(vm: MainViewModel, d: DownloadState) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("⬇ ${d.label}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { vm.downloadActions.cancel() }) { Text("Cancel") }
            }
            LinearProgressIndicator(progress = { (d.percent / 100f).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun BusyBanner(text: String) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
            Text(text, style = MaterialTheme.typography.bodySmall)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

// ═════════════════════════════════════════════ SORT / FILTER SHEET ═════════════════════════════════════════════

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SortFilterSheet(vm: MainViewModel, close: () -> Unit) {
    val v = vm.viewActions
    ModalBottomSheet(onDismissRequest = close) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Text("Sort by (turns shuffle off)", style = MaterialTheme.typography.titleSmall)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (f in SortField.entries) {
                    FilterChip(selected = vm.view.sortBy == f, onClick = { v.setSort(f) },
                        label = { Text(f.name.lowercase().replaceFirstChar { it.uppercase() }) })
                }
                FilterChip(selected = vm.view.sortReverse, onClick = { v.toggleReverse() }, label = { Text("Reverse") })
                FilterChip(selected = vm.view.sortMissingFirst, onClick = { v.toggleMissingFirst() }, label = { Text("Missing first") })
                TextButton(onClick = { v.clearSort() }) { Text("Clear sort") }
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text("Filter", style = MaterialTheme.typography.titleSmall)
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = vm.view.filters.artists.isNotEmpty(), onClick = { close(); v.pickFilterValues(TagKind.ARTIST) }, label = { Text("Artists") })
                FilterChip(selected = vm.view.filters.albums.isNotEmpty(), onClick = { close(); v.pickFilterValues(TagKind.ALBUM) }, label = { Text("Albums") })
                FilterChip(selected = vm.view.filters.genres.isNotEmpty(), onClick = { close(); v.pickFilterValues(TagKind.GENRE) }, label = { Text("Genres") })
                FilterChip(selected = TagKind.ARTIST in vm.view.filters.missing, onClick = { v.toggleMissing(TagKind.ARTIST) }, label = { Text("No artist") })
                FilterChip(selected = TagKind.ALBUM in vm.view.filters.missing, onClick = { v.toggleMissing(TagKind.ALBUM) }, label = { Text("No album") })
                FilterChip(selected = TagKind.GENRE in vm.view.filters.missing, onClick = { v.toggleMissing(TagKind.GENRE) }, label = { Text("No genre") })
                FilterChip(selected = vm.view.filters.favoritesOnly, onClick = { v.toggleFavoritesOnly() }, label = { Text("Favorites only") })
                FilterChip(selected = vm.view.filters.hasDuration, onClick = { close(); v.pickDuration() }, label = { Text("Duration") })
                TextButton(onClick = { v.clearFilters() }) { Text("Clear filters") }
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            FilterChip(selected = vm.view.hideSkipped, onClick = { v.toggleHideSkipped() }, label = { Text("Hide songs removed from queue") })
            Text(vm.view.statusText(vm.session), Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

// ═════════════════════════════════════════════ MENU SHEET ═════════════════════════════════════════════

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MenuSheet(vm: MainViewModel, onClose: () -> Unit, onPickFiles: () -> Unit, onPickFolder: () -> Unit, onPickWindows: () -> Unit) {
    val p = vm.playlistActions; val l = vm.libraryActions; val d = vm.downloadActions
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            @Composable fun section(text: String) = Text(text, Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            @Composable fun item(text: String, action: () -> Unit) = Text(text, Modifier.fillMaxWidth()
                .combinedClickableSimple { onClose(); action() }.padding(horizontal = 20.dp, vertical = 12.dp))

            section("Playlist")
            item("Create playlist") { p.create() }
            item("Rename playlist") { p.rename() }
            item("Copy playlist") { p.copy() }
            item("Add songs from library…") { p.addFromLibrary() }
            item("Add all songs by artist…") { p.addByTag(TagKind.ARTIST) }
            item("Add all songs by album…") { p.addByTag(TagKind.ALBUM) }
            item("Add all songs by genre…") { p.addByTag(TagKind.GENRE) }
            item("Remove songs by artist…") { p.removeByTag(TagKind.ARTIST) }
            item("Remove songs by album…") { p.removeByTag(TagKind.ALBUM) }
            item("Remove songs by genre…") { p.removeByTag(TagKind.GENRE) }
            item("Set current order as default") { p.setOrderFromCurrent() }
            item("Clear session (shuffle, removed marks)") { p.clearSession() }
            item("Clear all songs from playlist") { p.clearSongs() }
            item("Delete playlist") { p.delete() }

            section("Library")
            var open by remember { mutableStateOf<String?>(null) }
            // a row that opens / closes a sub-menu (does not close the sheet)
            @Composable fun group(name: String, content: @Composable () -> Unit) {
                Text((if (open == name) "▾  " else "▸  ") + name, Modifier.fillMaxWidth()
                    .combinedClickableSimple { open = if (open == name) null else name }.padding(horizontal = 20.dp, vertical = 12.dp))
                if (open == name) Column(Modifier.padding(start = 20.dp)) { content() }
            }
            item("Refresh (check for missing files)") { l.refresh() }
            group("Repair") {
                item("Relink missing songs") { l.relinkMissing() }
                item("Recalculate durations") { l.recalculateDurations() }
            }
            item("View library & data folders") { vm.dataActions.showFolders() }
            item("Import data and music…") { onPickWindows() }
            item("Export data and music…") { vm.pickExportFolder() }
            group("Update metadata") {
                item("Remove artist from song titles") { l.removeArtistFromTitles() }
                item("Rename song files from library titles") { l.updateAll(LibraryActions.FileOp.RENAME) }
                item("Add artist to song filenames") { l.updateAll(LibraryActions.FileOp.ARTIST_IN_NAMES) }
                item("Write metadata to files") { l.updateAll(LibraryActions.FileOp.TAGS) }
                item("Update song files from library metadata") { l.updateAll(LibraryActions.FileOp.BOTH) }
            }
            item("Rename artist…") { l.renameTag(TagKind.ARTIST) }
            item("Rename genre…") { l.renameTag(TagKind.GENRE) }
            item("Rename album…") { l.renameTag(TagKind.ALBUM) }
            item("Pin artists to the top…") { vm.viewActions.pinTags(TagKind.ARTIST) }
            item("Pin albums to the top…") { vm.viewActions.pinTags(TagKind.ALBUM) }
            item("Import song(s) to library…") { onPickFiles() }
            item("Import a folder as a playlist…") { onPickFolder() }
            item("Add songs found in the Music folder") { vm.dataActions.addUnlisted() }
            item("Remove selected song(s) from library") { l.removeSelected() }
            item("Clear library") { l.clearLibrary() }

            section("YouTube")
            item("Download a song…") { d.downloadSong() }
            item("Download a playlist…") { d.downloadPlaylist() }
            item("Update yt-dlp") { d.updateYtDlp() }

            section("About")
            Text("Music folder: ${vm.files.root.absolutePath}", Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
