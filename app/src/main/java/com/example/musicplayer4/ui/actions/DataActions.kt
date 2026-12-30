// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                       DATA ACTIONS
// ════════════════════════════════════════════════════════════════════════════════════════════════
// Where the data lives and moving it between devices:
//   showFolders       see the Music and data folders (and try to open them in the Files app)
//   importWindows     bring in the Windows app's library.json AND its Music folder
//   exportData        copy library.json / sessions.json / settings.json into a folder you choose
// Like the other action groups it only orchestrates: the file work is in FileTools / Storage,
// the library merge is the tested Library.importFrom().

package com.example.musicplayer4.ui.actions

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.viewModelScope
import com.example.musicplayer4.core.Library
import com.example.musicplayer4.ui.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class DataActions(private val vm: MainViewModel) {

    private val lib get() = vm.library
    private var lastSeen = ""                                                  // names inside the last picked folder (for the report)
    private fun app() = vm.getApplication<Application>()

    // ───────────────────────────────────── see the folders ─────────────────────────────────────

    private fun locationText(): String {
        val data = vm.storage.dataDir.absolutePath
        val music = vm.files.root.absolutePath
        return "Music folder:\n$music\n\nData folder (library.json, sessions.json, settings.json):\n$data\n\n" +
            "On a computer: connect the phone with a USB cable, choose \"File transfer\", then open\n" +
            "This PC > your phone > Internal storage > Android > data > ${app().packageName} > files"
    }

    fun showFolders() {
        vm.choose("Data & music folders", listOf("Show where they are", "Try to open in the Files app", "Export a copy of my data…")) { pick ->
            when {
                pick.startsWith("Show") -> vm.showMessage("Folders", locationText())
                pick.startsWith("Try") -> tryOpenFolder()
                else -> vm.pickExportFolder()
            }
        }
    }

    /** Ask the Files app to show our folder. Android 11+ may refuse for Android/data, so this can fail: then the locations are shown. */
    private fun tryOpenFolder() {
        try {
            val relative = "Android/data/${app().packageName}/files"
            val uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$relative")
            val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "vnd.android.document/directory")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            app().startActivity(intent)
        } catch (e: Exception) {
            vm.showMessage("Could not open it here", "Android would not open that folder from an app.\n\n" + locationText())
        }
    }

    // ───────────────────────────────────── export ─────────────────────────────────────

    fun exportData(tree: Uri) {
        vm.busy = "Exporting data…"
        vm.viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                vm.flushLibrary()                                               // make sure library.json is current
                val root = DocumentFile.fromTreeUri(app(), tree) ?: return@withContext "Could not open that folder."
                val folder = root.findFile("MusicPlayer4-data") ?: root.createDirectory("MusicPlayer4-data")
                    ?: return@withContext "Could not create a folder there."
                var copied = 0
                for (name in listOf("library.json", "sessions.json", "settings.json")) {
                    val source = File(vm.storage.dataDir, name)
                    if (!source.isFile) continue
                    folder.findFile(name)?.delete()
                    val target = folder.createFile("application/json", name) ?: continue
                    app().contentResolver.openOutputStream(target.uri)?.use { out -> source.inputStream().use { it.copyTo(out) } }
                    copied++
                }
                "Copied $copied file(s) into \"MusicPlayer4-data\".\nYour music is in the Music folder (see Data & music folders)."
            }
            vm.busy = null
            vm.showMessage("Export finished", text)
        }
    }

    // ───────────────────────────────────── import from Windows ─────────────────────────────────────

    private fun child(dir: DocumentFile, name: String): DocumentFile? = dir.listFiles().firstOrNull { it.name.equals(name, true) }

    /**
     * [tree] is the Windows app's folder (the one that holds "data" and "Music"); the "data" folder itself also works.
     * Steps: find library.json -> choose merge or replace -> copy the music -> convert paths -> merge.
     */
    fun importWindows(tree: Uri) {
        val root = DocumentFile.fromTreeUri(app(), tree)
        if (root == null) { vm.showMessage("Import", "Could not open that folder."); return }
        vm.busy = "Looking for library.json…"
        vm.viewModelScope.launch {
            var seen = ""
            val found = withContext(Dispatchers.IO) {
                seen = root.listFiles().mapNotNull { it.name }.sorted().take(25).joinToString(", ").ifEmpty { "(empty or not readable)" }
                val libraryDoc = child(root, "library.json") ?: child(root, "data")?.let { child(it, "library.json") }
                val music = if (root.name.equals("Music", true)) root else child(root, "Music")
                val text = libraryDoc?.let { doc -> app().contentResolver.openInputStream(doc.uri)?.use { it.readBytes().toString(Charsets.UTF_8) } }
                Triple(libraryDoc != null, music, text?.let { vm.storage.parseLibraryText(it) })
            }
            vm.busy = null
            val (hasFile, music, incoming) = found
            when {
                !hasFile && music == null -> vm.showMessage("Nothing found",
                    "That folder has no library.json and no Music folder.\nIt contains: $seen\n\nPick the Windows app's folder (it contains \"data\" and \"Music\"), or its \"data\" folder.")
                !hasFile -> { lastSeen = seen; askMode(root, music, null) }                  // music only
                incoming == null -> vm.showMessage("Import", "library.json could not be read (it is not valid JSON).")
                else -> askMode(root, music, incoming)
            }
        }
    }

    private fun askMode(root: DocumentFile, music: DocumentFile?, incoming: Library?) {
        val summary = buildString {
            append(if (incoming != null) "Found ${incoming.songs.size} songs and ${incoming.playlists.size} playlists.\n" else "No library.json found: only music will be copied.\n")
            append(if (music != null) "Found a Music folder: its audio files will be copied.\n" else "No Music folder found: copy your music over later, then use Relink missing songs.\n")
            append("\nKeep this app open until it finishes.")
        }
        if (incoming == null) { run(music, null, replace = false); return }
        vm.choose("Import from Windows\n$summary", listOf("Merge into my library", "Replace my library (songs and playlists only)")) { pick ->
            run(music, incoming, replace = pick.startsWith("Replace"))
        }
    }

    /**
     * Add every audio file that is in the app's Music folder but not yet in the library (tags are read from the files).
     * Use it after copying music in over USB, or after importing a Music folder without a library.json.
     */
    fun addUnlisted(prefix: String = "") {
        vm.busy = "Looking for songs that are not in the library…"
        vm.viewModelScope.launch {
            val known = lib.allSongs().map { it.path }.toHashSet()
            val found = withContext(Dispatchers.IO) {
                vm.files.root.walkTopDown()
                    .filter { it.isFile && it.extension.lowercase() in vm.files.audioExtensions }
                    .filter { vm.files.relative(it) !in known }
                    .map { it to vm.files.readMeta(it) }
                    .toList()
            }
            lib.batch {
                for ((file, meta) in found)
                    lib.addSong(vm.files.relative(file), meta.durationSeconds, meta.title, meta.artists, meta.albums, meta.genres)
            }
            vm.busy = null
            vm.reload()
            vm.showMessage("Songs added", (prefix + if (found.isEmpty()) "No new songs were found in the Music folder." else "Added ${found.size} song(s) from the Music folder.").trim())
        }
    }

    private fun run(music: DocumentFile?, incoming: Library?, replace: Boolean) {
        vm.busy = "Copying music…"
        vm.viewModelScope.launch {
            // 1) copy the audio files (background)
            var copied = 0; var skipped = 0
            if (music != null) {
                val result = withContext(Dispatchers.IO) {
                    vm.files.copyAudioTree(music, vm.files.root) { c, s -> vm.busy = "Copying music… $c copied, $s already here" }
                }
                copied = result.first; skipped = result.second
            }
            // 2) merge the library (main thread: it owns the library) - one save
            var summary: Library.ImportSummary? = null
            if (incoming != null) {
                vm.busy = "Merging the library…"
                val byName = withContext(Dispatchers.IO) { vm.files.indexByName() }
                if (replace) vm.stopIfCurrentGone(vm.session.remove(lib.songs.keys.toList()))
                summary = lib.importFrom(incoming, replace) { vm.files.resolveImportedPath(it, byName) }
            }
            // 3) how many songs still have no file (background)
            val paths = lib.allSongs().map { it.path }
            val missing = if (incoming != null) withContext(Dispatchers.IO) { paths.count { !vm.files.exists(it) } } else 0
            if (incoming == null) { addUnlisted("No library.json was found in the picked folder, so only music was imported.\nThe folder contained: $lastSeen\nMusic: copied $copied file(s), $skipped were already here.\n"); return@launch }
            vm.busy = null
            vm.reload()
            vm.showMessage("Import finished", buildString {
                if (music != null) append("Music: copied $copied file(s), $skipped were already here.\n")
                if (summary != null) {
                    append("Songs: ${summary.songsAdded} added, ${summary.songsMatched} already in the library.\n")
                    append("Playlists: ${summary.playlistsAdded} added, ${summary.playlistsMerged} merged.\n")
                    append(if (missing == 0) "All songs have their files." else "$missing song(s) have no file yet (marked ⚠). Copy the files into the Music folder and use Relink missing songs.")
                }
            }.trim())
        }
    }
}
