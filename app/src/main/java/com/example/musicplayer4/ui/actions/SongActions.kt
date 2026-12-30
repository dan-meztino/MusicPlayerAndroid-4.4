// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                       SONG ACTIONS
// ════════════════════════════════════════════════════════════════════════════════════════════════
// Everything the user can do to the SELECTED songs (like SongActions on the desktop):
//   rename title / rename the file          favorite toggle           remove from queue <-> add back
//   tags: add / remove / clear for artist, genre, album (one implementation each)
//   copy to playlist                        remove from playlist      move up / down (replaces drag & drop)
// Multi-select everywhere. Multi-song edits run inside library.batch { } so the file is written ONCE.

package com.example.musicplayer4.ui.actions

import com.example.musicplayer4.core.TagKind
import com.example.musicplayer4.ui.MainViewModel

class SongActions(private val vm: MainViewModel) {

    private val lib get() = vm.library

    /** Selected ids, or a toast and an empty list. */
    private fun selected(): List<String> {
        val ids = vm.selectedIds()
        if (ids.isEmpty()) vm.toast("Select at least one song first.")
        return ids
    }

    private fun done() { vm.clearSelection(); vm.reload() }

    // ───────────────────────────────────── renaming ─────────────────────────────────────

    fun rename() {
        val song = selected().firstOrNull()?.let { lib.song(it) } ?: return
        vm.ask("Rename song", "Song name", song.title) { name ->
            if (!lib.validName(name)) { vm.showMessage("Invalid name", "The name cannot be empty or contain  < > : \" / \\ | ? *"); return@ask }
            if (name != song.title) lib.renameSong(song.id, name)
            done()
        }
    }

    fun renameFile() {
        val song = selected().firstOrNull()?.let { lib.song(it) } ?: return
        vm.ask("Rename song file", "New file name (with extension)", song.path.substringAfterLast('/')) { name ->
            if (name.isEmpty()) return@ask
            if (!lib.validName(name.substringBeforeLast('.'))) { vm.showMessage("Invalid name", "The name cannot contain  < > : \" / \\ | ? *"); return@ask }
            val newPath = vm.files.renameFile(song.path, name)
            if (newPath == null) vm.showMessage("Rename failed", "The file may already exist or be missing.")
            else { lib.setPath(song.id, newPath); done() }
        }
    }

    // ───────────────────────────── favorite / removed-from-queue ─────────────────────────────

    /** If every selected song is a favorite, unfavorite them all; otherwise favorite them all. */
    fun toggleFavorite() {
        val ids = selected(); if (ids.isEmpty()) return
        val make = !ids.all { lib.song(it)?.favorite == true }
        lib.batch { ids.forEach { lib.setFavorite(it, make) } }
        done()
    }

    /** If ANY selected song is removed from the queue, put them all back; otherwise remove them all. */
    fun toggleQueue() {
        val ids = selected(); if (ids.isEmpty()) return
        if (ids.any { it in vm.session.skipped }) vm.session.unskip(ids) else vm.session.skip(ids)
        vm.clearSelection(); vm.syncQueue(); vm.saveSession(); vm.refresh()
    }

    // ───────────────────────────────────── tags ─────────────────────────────────────

    private fun label(kind: TagKind) = kind.name.lowercase().replaceFirstChar { it.uppercase() }

    fun addTag(kind: TagKind) {
        val ids = selected(); if (ids.isEmpty()) return
        vm.pickOrEnter("Add ${label(kind)}", "${label(kind)} (type a new one)", lib.allTagValues(kind)) { value ->
            if (value.isEmpty()) return@pickOrEnter
            var added = 0; var skipped = 0
            lib.batch {
                for (id in ids) {
                    val song = lib.song(id) ?: continue
                    if (value in lib.tagValues(song, kind)) skipped++            // duplicate check
                    else if (lib.addTag(id, kind, value)) added++
                }
            }
            if (added == 0 && skipped > 0) vm.showMessage("Already exists", "This ${kind.name.lowercase()} is already on the selected song(s).")
            else if (skipped > 0) vm.showMessage("Songs updated", "Added to $added song(s). Skipped $skipped that already had it.")
            done()
        }
    }

    fun removeTag(kind: TagKind) {
        val ids = selected(); if (ids.isEmpty()) return
        val options = ids.mapNotNull { lib.song(it) }.flatMap { lib.tagValues(it, kind) }.distinct().sorted()
        if (options.isEmpty()) { vm.toast("The selected songs have no ${kind.name.lowercase()}s."); return }
        vm.choose("Remove ${label(kind)}", options) { choice ->
            lib.batch { ids.forEach { lib.removeTag(it, kind, choice) } }
            done()
        }
    }

    fun clearTag(kind: TagKind) {
        val ids = selected(); if (ids.isEmpty()) return
        vm.confirm("Clear ${label(kind)}s", "Remove all ${kind.name.lowercase()}s from ${ids.size} song(s)?") {
            lib.batch { ids.forEach { lib.clearTags(it, kind) } }
            done()
        }
    }

    // ─────────────────────────────── playlist membership ───────────────────────────────

    fun copyToPlaylist() {
        val ids = selected(); if (ids.isEmpty()) return
        val names = lib.allPlaylists().map { it.name }
        if (names.isEmpty()) { vm.toast("Create a playlist first."); return }
        vm.choose("Add to playlist", names) { target ->
            val added = lib.addSongsToPlaylist(target, ids)
            vm.toast("Added $added of ${ids.size} song(s) to '$target'.")
            done()
        }
    }

    fun removeFromPlaylist() {
        val name = vm.session.playlist
        if (name == null) { vm.toast("Open a playlist first."); return }
        val ids = selected(); if (ids.isEmpty()) return
        vm.confirm("Remove from playlist", "Remove ${ids.size} song(s) from '$name'? They stay in your library.") {
            lib.removeSongsFromPlaylist(name, ids)
            vm.stopIfCurrentGone(vm.session.remove(ids))
            done()
        }
    }

    /** Move the selected song up (-1) or down (+1) in a plain playlist. This replaces drag-and-drop. */
    fun move(delta: Int) {
        val name = vm.session.playlist
        if (name == null || !vm.view.canReorder(vm.session)) {
            vm.toast("Open a playlist and turn off filter, sort and shuffle to reorder."); return
        }
        val id = selected().firstOrNull() ?: return
        val index = lib.playlist(name)?.songIds?.indexOf(id) ?: return
        if (lib.moveSong(name, index, index + delta)) {
            vm.view.apply(lib, vm.session, true)
            vm.syncQueue(); vm.saveSession(); vm.refresh()
        }
    }
}
