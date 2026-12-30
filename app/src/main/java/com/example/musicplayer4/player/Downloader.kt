// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                       DOWNLOADER
// ════════════════════════════════════════════════════════════════════════════════════════════════
// YouTube -> mp3 using youtubedl-android (yt-dlp + ffmpeg bundled inside the app).
// Android twin of core/yt_downloader.py.
//
//   ensureInit()   start the bundled yt-dlp and ffmpeg (once)
//   inspect()      look at a link: single video or playlist, with titles
//   downloadOne()  download one video as mp3 into a folder and report progress
//   cancel()       stop the running download
//   update()       update the bundled yt-dlp (YouTube changes often - do this first if downloads fail)
//
// Everything here blocks: call it from a background thread (the app uses Dispatchers.IO).

package com.example.musicplayer4.player

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.io.File

/** One video to download. */
data class Entry(val url: String, val title: String)

/** What inspect() found. */
data class LinkInfo(val isPlaylist: Boolean, val title: String, val entries: List<Entry>)

/** A finished download. */
data class Downloaded(val file: File, val title: String, val artist: String?, val album: String?, val duration: Double)

object Downloader {

    private var initialised = false

    /** Start yt-dlp / ffmpeg. Throws with a readable message if that fails. */
    @Synchronized
    fun ensureInit(context: Context) {
        if (initialised) return
        try {
            YoutubeDL.getInstance().init(context.applicationContext)
            FFmpeg.getInstance().init(context.applicationContext)
            initialised = true
        } catch (e: Exception) {
            throw RuntimeException("Could not start the downloader: ${e.message}")
        }
    }

    /** Look at a link without downloading. [allowPlaylist]=false treats it as one video. */
    fun inspect(url: String, allowPlaylist: Boolean): LinkInfo {
        val request = YoutubeDLRequest(url)
        request.addOption("--dump-single-json")
        request.addOption("--flat-playlist")
        request.addOption(if (allowPlaylist) "--yes-playlist" else "--no-playlist")
        val response = try {
            YoutubeDL.getInstance().execute(request)
        } catch (e: Exception) {
            throw RuntimeException(friendly(e.message))
        }
        val json = try { JSONObject(response.out) } catch (e: Exception) { throw RuntimeException("Could not read that link.") }

        val entries = json.optJSONArray("entries")
        if (entries != null) {
            val list = mutableListOf<Entry>()
            for (i in 0 until entries.length()) {
                val e = entries.optJSONObject(i) ?: continue
                var link = e.optString("url", "")
                val id = e.optString("id", "")
                if (!link.startsWith("http") && id.isNotEmpty()) link = "https://www.youtube.com/watch?v=$id"
                if (link.isNotEmpty()) list.add(Entry(link, e.optString("title", "Untitled")))
            }
            return LinkInfo(true, json.optString("title", "YouTube Playlist"), list)
        }
        val link = json.optString("webpage_url", url)
        val title = json.optString("title", "Untitled")
        return LinkInfo(false, title, listOf(Entry(link, title)))
    }

    /**
     * Download one video as mp3 (192k) into [dir].
     * [processId] lets cancel() stop it. [onProgress] gets 0..100.
     */
    fun downloadOne(url: String, dir: File, processId: String, onProgress: (Float) -> Unit): Downloaded {
        dir.mkdirs()
        val startedAt = System.currentTimeMillis()

        // 1) metadata (title / artist / album / length)
        val infoRequest = YoutubeDLRequest(url)
        infoRequest.addOption("--dump-single-json")
        infoRequest.addOption("--no-playlist")
        val info = try { JSONObject(YoutubeDL.getInstance().execute(infoRequest).out) } catch (e: Exception) { JSONObject() }

        // 2) the audio itself
        val request = YoutubeDLRequest(url)
        request.addOption("--no-playlist")
        request.addOption("-x")
        request.addOption("--audio-format", "mp3")
        request.addOption("--audio-quality", "192K")
        request.addOption("--embed-metadata")
        request.addOption("--no-mtime")
        request.addOption("--windows-filenames")
        request.addOption("-o", dir.absolutePath + "/%(title)s.%(ext)s")
        // Ask yt-dlp to WRITE DOWN the final file path. This works even when the file already existed and
        // yt-dlp skipped the download (then the file's modified time is old and a "newest file" guess fails).
        val pathNote = File(dir, ".last-download-path.txt").also { it.delete() }
        request.addCommands(listOf("--print-to-file", "after_move:filepath", pathNote.absolutePath))
        try {
            YoutubeDL.getInstance().execute(request, processId) { progress, _, _ -> onProgress(progress) }
        } catch (e: Exception) {
            throw RuntimeException(friendly(e.message))
        }

        // 3) find the file: the path yt-dlp wrote down, else the newest mp3 written during this run
        val printed = try { pathNote.readLines().lastOrNull { it.isNotBlank() }?.trim() } catch (_: Exception) { null }
        pathNote.delete()
        val file = printed?.let { File(it) }?.takeIf { it.isFile }
            ?: dir.listFiles()?.filter { it.isFile && it.extension == "mp3" && it.lastModified() >= startedAt - 2000 }
                ?.maxByOrNull { it.lastModified() }
            ?: throw RuntimeException("The download finished but the file could not be found.")

        val artist = (info.optString("artist", "").ifEmpty { info.optString("creator", "") }
            .ifEmpty { info.optString("uploader", "").removeSuffix(" - Topic") }).ifEmpty { null }
        return Downloaded(
            file = file,
            title = info.optString("track", "").ifEmpty { info.optString("title", file.nameWithoutExtension) },
            artist = artist?.substringBefore(",")?.trim(),
            album = info.optString("album", "").ifEmpty { null },
            duration = info.optDouble("duration", 0.0),
        )
    }

    fun cancel(processId: String) {
        try { YoutubeDL.getInstance().destroyProcessById(processId) } catch (_: Exception) {}
    }

    /** Update the bundled yt-dlp. Returns a short status text. */
    fun update(context: Context): String = try {
        ensureInit(context)
        val status = YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext, YoutubeDL.UpdateChannel.STABLE)
        "yt-dlp update: ${status ?: "done"}"
    } catch (e: Exception) {
        "Update failed: ${e.message}"
    }

    /** Turn raw yt-dlp errors into something readable. */
    private fun friendly(raw: String?): String {
        val text = raw ?: "Unknown error"
        val l = text.lowercase()
        return when {
            "private video" in l || "sign in" in l -> "That video is private or needs a login."
            "unavailable" in l -> "That video is unavailable (deleted, region-blocked or age-restricted)."
            "requested format is not available" in l -> "YouTube did not offer an audio format. Use Menu > YouTube > Update yt-dlp, then try again."
            "unsupported url" in l -> "That link is not a supported video link."
            "unable to download" in l || "urlopen" in l || "network" in l -> "Network problem - check your connection."
            else -> text.lines().firstOrNull { it.isNotBlank() }?.take(300) ?: text.take(300)
        }
    }
}
