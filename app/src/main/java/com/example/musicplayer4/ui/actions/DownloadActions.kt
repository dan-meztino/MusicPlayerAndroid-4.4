// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                     DOWNLOAD ACTIONS
// ════════════════════════════════════════════════════════════════════════════════════════════════
// YouTube (and other sites yt-dlp supports) -> mp3 files in the Music folder -> library songs.
//   downloadSong      one video            downloadPlaylist  a whole playlist link -> a new playlist
//   cancel            stop the running job updateYtDlp     fetch the newest yt-dlp (fixes most "it stopped working")
// The heavy work is in player/Downloader.kt. Here we only run it in the background and update the UI.

package com.example.musicplayer4.ui.actions

import androidx.lifecycle.viewModelScope
import com.example.musicplayer4.player.Downloader
import com.example.musicplayer4.ui.DownloadState
import com.example.musicplayer4.ui.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DownloadActions(private val vm: MainViewModel) {

    private val lib get() = vm.library
    private val processId = "musicplayer4-download"
    @Volatile private var cancelled = false

    private fun context() = vm.getApplication<android.app.Application>()

    /** Library id for a downloaded file: the existing entry when this exact file is already in the library, else a new song. */
    private fun addOrReuse(got: com.example.musicplayer4.player.Downloaded): String {
        val stored = vm.files.relative(got.file)
        lib.findByPath(stored)?.let { return it.id }
        return lib.addSong(stored, got.duration, got.title, listOfNotNull(got.artist), listOfNotNull(got.album))
    }

    private fun running(): Boolean {
        if (vm.download?.running == true) { vm.toast("A download is already running."); return true }
        return false
    }

    // ───────────────────────────────────── one song ─────────────────────────────────────

    fun downloadSong() {
        if (running()) return
        vm.ask("Download song", "Video link") { url ->
            if (url.isEmpty()) return@ask
            cancelled = false
            vm.download = DownloadState("Checking link…", 0f, true)
            vm.viewModelScope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    try {
                        Downloader.ensureInit(context())
                        val info = Downloader.inspect(url, allowPlaylist = false)
                        val title = info.entries.firstOrNull()?.title ?: info.title
                        vm.download = DownloadState(title, 0f, true)
                        val got = Downloader.downloadOne(url, vm.files.root, processId) { p -> vm.download = DownloadState(title, p, true) }
                        withContext(Dispatchers.Main) { addOrReuse(got) }
                        "Downloaded: ${got.title}"
                    } catch (e: Exception) {
                        if (cancelled) "Download cancelled." else (e.message ?: "Download failed.")
                    }
                }
                vm.download = null
                vm.reload()
                vm.showMessage("YouTube", outcome)
            }
        }
    }

    // ───────────────────────────────────── a playlist link ─────────────────────────────────────

    fun downloadPlaylist() {
        if (running()) return
        vm.ask("Download playlist", "Playlist link") { url ->
            if (url.isEmpty()) return@ask
            cancelled = false
            vm.download = DownloadState("Checking link…", 0f, true)
            vm.viewModelScope.launch {
                val summary = withContext(Dispatchers.IO) {
                    try {
                        Downloader.ensureInit(context())
                        val info = Downloader.inspect(url, allowPlaylist = true)
                        if (info.entries.isEmpty()) return@withContext "No videos were found at that link."
                        val ids = mutableListOf<String>()
                        val failed = mutableListOf<String>()
                        for ((i, entry) in info.entries.withIndex()) {
                            if (cancelled) break
                            val label = "${i + 1}/${info.entries.size}  ${entry.title}"
                            vm.download = DownloadState(label, 0f, true)
                            try {
                                val got = Downloader.downloadOne(entry.url, vm.files.root, processId) { p -> vm.download = DownloadState(label, p, true) }
                                ids += withContext(Dispatchers.Main) { addOrReuse(got) }
                            } catch (e: Exception) {
                                if (!cancelled) failed += entry.title
                            }
                        }
                        if (ids.isNotEmpty()) {
                            var name = info.title.replace(Regex("[<>:\"/\\\\|?*]"), "").trim().ifEmpty { "Downloaded playlist" }
                            val base = name; var n = 2
                            while (!withContext(Dispatchers.Main) { lib.validPlaylistName(name) }) name = "$base ($n)".also { n++ }
                            withContext(Dispatchers.Main) { lib.createPlaylist(name, ids) }
                        }
                        buildString {
                            append("Downloaded ${ids.size} of ${info.entries.size} song(s).")
                            if (cancelled) append("\nCancelled.")
                            if (failed.isNotEmpty()) append("\nFailed:\n• " + failed.take(10).joinToString("\n• ") + if (failed.size > 10) "\n…and ${failed.size - 10} more" else "")
                        }
                    } catch (e: Exception) {
                        e.message ?: "Download failed."
                    }
                }
                vm.download = null
                vm.reload()
                vm.showMessage("YouTube playlist", summary)
            }
        }
    }

    // ───────────────────────────────────── control ─────────────────────────────────────

    fun cancel() {
        cancelled = true
        Downloader.cancel(processId)
        vm.toast("Cancelling…")
    }

    fun updateYtDlp() {
        if (running()) return
        vm.busy = "Updating yt-dlp…"
        vm.viewModelScope.launch {
            val text = withContext(Dispatchers.IO) { Downloader.update(context()) }
            vm.busy = null
            vm.showMessage("yt-dlp", text)
        }
    }
}
