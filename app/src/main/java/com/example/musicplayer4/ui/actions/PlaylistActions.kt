// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                     PLAYLIST ACTIONS
// ════════════════════════════════════════════════════════════════════════════════════════════════
// Everything the user can do to the OPEN PLAYLIST as a whole:
//   create / rename / copy / clear songs / delete            clear session
//   add songs from library, add/remove all songs of an artist / genre / album
//   "Set current order as default"

package com.example.musicplayer4.ui.actions

import com.example.musicplayer4.core.TagKind
import com.example.musicplayer4.ui.MainViewModel

class PlaylistActions(private val vm: MainViewModel) {

    private val lib get() = vm.library

    /** Name of the open playlist, or a toast and null. */
    private fun open(): String? = vm.session.playlist ?: run { vm.toast("Open a playlist first."); null }

    private fun validNewName(name: String): Boolean {
        if (lib.validPlaylistName(name)) return true
        vm.showMessage("Invalid playlist name", "The name cannot be empty, already used, or contain  < > : \" / \\ | ? *")
        return false
    }

    // ───────────────────────────────────── the playlist ─────────────────────────────────────

    fun create() {
        vm.ask("Create playlist", "Playlist name") { name ->
            if (!validNewName(name)) return@ask
            lib.createPlaylist(name)
            vm.selectPlaylist(name)                          // open it so songs can be added right away
        }
    }

    fun rename() {
        val old = open() ?: return
        vm.ask("Rename playlist", "New name", old) { new ->
            if (new == old || !validNewName(new)) return@ask
            if (lib.renamePlaylist(old, new)) {
                vm.renameSavedSession(old, new)
                vm.session.playlist = new
                vm.view.source = com.example.musicplayer4.core.Source.PlaylistSource(new)
                vm.reload()
            }
        }
    }

    fun copy() {
        val old = open() ?: return
        vm.ask("Copy playlist", "Name of the copy", "$old (copy)") { new ->
            if (validNewName(new)) { lib.duplicatePlaylist(old, new); vm.refresh() }
        }
    }

    fun clearSongs() {
        val name = open() ?: return
        vm.confirm("Clear playlist", "Remove all songs from '$name'? They stay in your library.") {
            val everything = lib.playlist(name)?.songIds?.toList() ?: emptyList()
            lib.clearPlaylist(name)
            vm.stopIfCurrentGone(vm.session.remove(everything))
            vm.reload()
        }
    }

    fun delete() {
        val name = open() ?: return
        vm.confirm("Delete playlist", "Delete '$name'? The songs stay in your library.") {
            lib.deletePlaylist(name)
            vm.clearSavedSession(name)
            vm.closeDeletedPlaylist()                        // stops playback, resets shuffle / loop, shows All Songs
        }
    }

    // ───────────────────────────────────── session ─────────────────────────────────────

    fun clearSession() {
        val name = open() ?: return
        vm.confirm("Clear session", "Reset shuffle, loop, removed-from-queue marks and the saved position?") {
            vm.clearSavedSession(name)
            vm.session.reset(lib.playlist(name)?.songIds?.toList() ?: emptyList())
            vm.view.apply(lib, vm.session, false)
            vm.afterViewChange()
        }
    }

    /** Make the order on screen the playlist's permanent order (refused while a filter hides songs). */
    fun setOrderFromCurrent() {
        val name = open() ?: return
        if (vm.view.filters.isActive) { vm.showMessage("Filter active", "Clear the filter first - a filtered list is missing songs."); return }
        lib.setPlaylistOrder(name, vm.session.songs.toList())
        vm.view.sortBy = null; vm.view.sortReverse = false
        vm.session.cancelShuffle()
        vm.toast("'$name' now uses the current order.")
        vm.afterViewChange()
    }

    // ───────────────────────────────────── adding / removing songs ─────────────────────────────────────

    fun addFromLibrary() {
        val name = open() ?: return
        val inPlaylist = lib.playlist(name)?.songIds?.toSet() ?: emptySet()
        val candidates = lib.allSongs().filter { it.id !in inPlaylist }.sortedBy { it.title.lowercase() }
        if (candidates.isEmpty()) { vm.toast("Every song is already in this playlist."); return }
        // label -> id (the id is appended in the label only when two titles are identical)
        val labels = HashMap<String, String>()
        val options = candidates.map { s ->
            var label = s.title + (if (s.artists.isNotEmpty()) " — " + s.artists.joinToString(", ") else "")
            while (labels.containsKey(label)) label += " "
            labels[label] = s.id
            label
        }
        vm.chooseMany("Add songs to '$name'", options) { picked ->
            val added = lib.addSongsToPlaylist(name, picked.mapNotNull { labels[it] })
            vm.toast("Added $added song(s).")
            vm.reload()
        }
    }

    fun addByTag(kind: TagKind) {
        val name = open() ?: return
        val options = lib.allTagValues(kind)
        if (options.isEmpty()) { vm.toast("No ${kind.name.lowercase()}s in the library yet."); return }
        vm.chooseMany("Add ${kind.name.lowercase()} to '$name'", options) { picked ->
            val ids = picked.flatMap { v -> lib.songsByTag(kind, v).map { it.id } }
            val added = lib.addSongsToPlaylist(name, ids)
            vm.toast("Added $added new song(s).")
            vm.reload()
        }
    }

    fun removeByTag(kind: TagKind) {
        val name = open() ?: return
        val songs = lib.playlistSongs(name)
        val options = songs.flatMap { lib.tagValues(it, kind) }.distinct().sortedBy { it.lowercase() }
        if (options.isEmpty()) { vm.toast("No song in '$name' has a ${kind.name.lowercase()}."); return }
        vm.chooseMany("Remove ${kind.name.lowercase()} from '$name'", options) { picked ->
            val wanted = picked.map { it.lowercase() }.toSet()
            val ids = songs.filter { s -> lib.tagValues(s, kind).any { it.lowercase() in wanted } }.map { it.id }
            if (ids.isEmpty()) return@chooseMany
            vm.confirm("Remove songs", "Remove ${ids.size} song(s) from '$name'?") {
                lib.removeSongsFromPlaylist(name, ids)
                vm.stopIfCurrentGone(vm.session.remove(ids))
                vm.reload()
            }
        }
    }
}
