// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                       FILE TOOLS
// ════════════════════════════════════════════════════════════════════════════════════════════════
// Everything that touches audio FILES (the Android twin of the file helpers in playback_manager.py):
//   duration + tags   read with MediaMetadataRetriever
//   import            copy files / folders chosen with the system picker into the Music folder
//   rename / delete   the real file
//   relink            find files that moved (by file name)

package com.example.musicplayer4.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.example.musicplayer4.core.Id3
import com.example.musicplayer4.core.PathTools
import com.example.musicplayer4.core.Song
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** What [FileTools.updateSongFile] did to one song's file. */
class UpdateResult(
    val tagsWritten: Boolean,            // title / artist / album / genre written into the file (MP3 only)
    val tagsUnsupported: Boolean,        // not an MP3: tags cannot be written on Android
    val newPath: String?,                // the file was renamed to the song's title: its new stored path
    val error: String?,                  // something went wrong (the file was left as it was)
)

/** Tags read from a file. */
data class FileMeta(
    val title: String?, val artists: List<String>, val albums: List<String>, val genres: List<String>,
    val durationSeconds: Double,
)

class FileTools(private val context: Context, val root: File) {

    val audioExtensions = setOf("mp3", "m4a", "aac", "flac", "wav", "ogg", "opus", "wma")

    // ───────────────────────────────── paths ─────────────────────────────────

    /** Full file for a stored path (relative paths are inside the Music folder). */
    fun file(path: String): File = File(path).let { if (it.isAbsolute) it else File(root, path) }

    fun exists(path: String): Boolean = file(path).isFile

    /** Path to STORE for a file: relative to the Music folder when it lives there. */
    fun relative(f: File): String =
        if (f.absolutePath.startsWith(root.absolutePath + File.separator)) f.absolutePath.removePrefix(root.absolutePath + File.separator)
        else f.absolutePath

    /** A free file name in [dir]: "Song.mp3", else "Song (1).mp3", "Song (2).mp3"... */
    fun uniqueTarget(name: String, dir: File = root): File {
        dir.mkdirs()
        var target = File(dir, name)
        val base = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
        var n = 1
        while (target.exists()) { target = File(dir, "$base ($n)$ext"); n++ }
        return target
    }

    // ─────────────────────────────── tags / duration ──────────────────────────────

    private fun splitValues(text: String?): List<String> =
        text?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct() ?: emptyList()

    /** Title / artist / album / genre / length of an audio file (empty values when unreadable). */
    fun readMeta(f: File): FileMeta {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(f.absolutePath)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            FileMeta(
                title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() },
                artists = splitValues(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)),
                albums = splitValues(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)),
                genres = splitValues(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)),
                durationSeconds = ms / 1000.0,
            )
        } catch (e: Exception) {
            FileMeta(null, emptyList(), emptyList(), emptyList(), 0.0)
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    fun duration(f: File): Double = readMeta(f).durationSeconds

    // ─────────────────────────────────── import ───────────────────────────────────

    /** Display name and size of a picked document. */
    fun describe(uri: Uri): Pair<String, Long> {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "audio"
        var size = -1L
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = c.getString(it) ?: name }
                    c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 }?.let { size = c.getLong(it) }
                }
            }
        } catch (_: Exception) {}
        return name to size
    }

    /** Copy a picked file into [dir]. Returns the new file, or null on failure. */
    fun copyFromUri(uri: Uri, name: String, dir: File = root): File? {
        val target = uniqueTarget(name, dir)
        return try {
            context.contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
            if (target.exists() && target.length() > 0) target else { target.delete(); null }
        } catch (e: Exception) {
            target.delete(); null
        }
    }

    /** Audio files directly inside a picked folder (not recursive): (document uri, file name). */
    fun listAudioInTree(treeUri: Uri): Pair<String, List<Pair<Uri, String>>> {
        val dir = DocumentFile.fromTreeUri(context, treeUri) ?: return "" to emptyList()
        val files = dir.listFiles()
            .filter { it.isFile && (it.name ?: "").substringAfterLast('.', "").lowercase() in audioExtensions }
            .mapNotNull { f -> f.name?.let { f.uri to it } }
        return (dir.name ?: "Imported") to files
    }

    // ───────────────────────────── rename / delete / scan ─────────────────────────────

    /** Rename the real file. Returns the new STORED path, or null if it failed (missing / name taken). */
    fun renameFile(path: String, newName: String): String? {
        val old = file(path)
        if (!old.isFile) return null
        val target = File(old.parentFile, newName)
        if (target.exists()) return null
        return if (old.renameTo(target)) relative(target) else null
    }

    /** Is [f] inside the Music folder? (Only files there are ever deleted.) */
    fun isInsideRoot(f: File): Boolean = try {
        f.canonicalFile.toPath().startsWith(root.canonicalFile.toPath())
    } catch (_: Exception) { false }

    /** Remove [start] and its parents while they are empty. Never removes the Music folder itself. */
    private fun pruneEmptyFolders(start: File?) {
        var dir = start
        val top = root.canonicalFile
        while (dir != null && dir.canonicalFile != top && isInsideRoot(dir)) {
            if (dir.list()?.isEmpty() == true && dir.delete()) dir = dir.parentFile else break
        }
    }

    /**
     * Delete a song's audio file. SAFE: files outside the Music folder are never touched.
     * Empty sub-folders left behind are removed. Returns true if a file was deleted.
     */
    fun delete(path: String): Boolean {
        val f = file(path)
        if (!isInsideRoot(f) || !f.isFile) return false
        val ok = try { f.delete() } catch (_: Exception) { false }
        if (ok) pruneEmptyFolders(f.parentFile)
        return ok
    }

    // ───────────────────────────── content hashes (duplicate detection) ─────────────────────────────

    private fun digest(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-1")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            md.update(buffer, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun sha1(f: File): String? = try { f.inputStream().use { digest(it) } } catch (_: Exception) { null }

    fun sha1(uri: Uri): String? = try { context.contentResolver.openInputStream(uri)?.use { digest(it) } } catch (_: Exception) { null }

    /** Every audio file under the Music folder, keyed by lower-case file name. */
    // ───────────────────────────── update a song's file from the library ─────────────────────────────

    /**
     * Make a song's FILE match the library: write title / artist / album / genre into the tags (MP3 only) and
     * rename the file to "<title>.<ext>". The old file is only replaced after the new one was written completely.
     */
    fun updateSongFile(song: Song, writeTags: Boolean = true, rename: Boolean = true, fileTitle: String = song.title): UpdateResult {
        val file = file(song.path)
        if (!file.isFile) return UpdateResult(false, false, null, "the audio file is missing")

        var written = false
        var unsupported = false
        if (!writeTags) {
            // tags untouched
        } else if (Id3.isMp3(file)) {
            val temp = File(file.parentFile, file.name + ".tagtmp")
            try {
                Id3.writeTags(file, temp, Id3.Fields(song.title, song.artists, song.albums, song.genres))
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                written = true
            } catch (e: Exception) {
                temp.delete()
                return UpdateResult(false, false, null, "could not write tags: ${e.message}")
            }
        } else {
            unsupported = true
        }

        var newPath: String? = null
        if (rename && isInsideRoot(file)) {
            val ext = file.extension
            val wanted = PathTools.safeFileName(fileTitle) + if (ext.isNotEmpty()) ".$ext" else ""
            if (wanted != file.name) {
                val target = uniqueTarget(wanted, file.parentFile ?: root)
                if (file.renameTo(target)) newPath = relative(target)
            }
        }
        return UpdateResult(written, unsupported, newPath, null)
    }

    // ───────────────────────────── bringing in a Windows library ─────────────────────────────

    /** Stored path for a song that came from the Windows app: its file under Music if we can find it, else the best guess. */
    fun resolveImportedPath(raw: String, byName: Map<String, File>): String {
        val guess = PathTools.toRelative(raw)
        if (File(root, guess).isFile) return guess
        byName[PathTools.fileName(guess).lowercase()]?.let { return relative(it) }
        return guess                                                   // not here yet: shows as missing until the file arrives
    }

    /** Copy one picked document into [target]. */
    fun copyDocument(doc: DocumentFile, target: File): Boolean = try {
        target.parentFile?.mkdirs()
        context.contentResolver.openInputStream(doc.uri)?.use { input -> target.outputStream().use { input.copyTo(it) } }
        target.isFile && target.length() > 0
    } catch (_: Exception) { target.delete(); false }

    /**
     * Copy every audio file under [dir] into [into], keeping sub-folders. A file that is already there with the
     * same size is skipped, so an interrupted copy can simply be run again. Returns (copied, skipped).
     */
    fun copyAudioTree(dir: DocumentFile, into: File, onProgress: (copied: Int, skipped: Int) -> Unit): Pair<Int, Int> {
        var copied = 0; var skipped = 0
        fun walk(d: DocumentFile, target: File) {
            for (child in d.listFiles()) {
                val name = child.name ?: continue
                if (child.isDirectory) { walk(child, File(target, name)); continue }
                if (name.substringAfterLast('.', "").lowercase() !in audioExtensions) continue
                val destination = File(target, name)
                if (destination.isFile && destination.length() == child.length()) skipped++
                else if (copyDocument(child, destination)) copied++
                onProgress(copied, skipped)
            }
        }
        walk(dir, into)
        return copied to skipped
    }

    fun indexByName(): Map<String, File> {
        val index = HashMap<String, File>()
        root.walkTopDown().filter { it.isFile && it.extension.lowercase() in audioExtensions }
            .forEach { index.putIfAbsent(it.name.lowercase(), it) }
        return index
    }
}


/**
 * A snapshot of every audio file under the Music folder. The importer asks it "would this file create a
 * copy?" BEFORE copying anything. Matches by CONTENT (size, then SHA-1, so a renamed copy is caught) and by NAME.
 */
class FolderIndex(private val tools: FileTools) {
    private val bySize = HashMap<Long, MutableList<File>>()
    private val byName = HashMap<String, MutableList<File>>()
    private val hashes = HashMap<String, String?>()                      // path -> sha1, computed only when needed

    init {
        tools.root.walkTopDown()
            .filter { it.isFile && it.extension.lowercase() in tools.audioExtensions }
            .forEach { add(it) }
    }

    fun add(f: File) {
        bySize.getOrPut(f.length()) { mutableListOf() } += f
        byName.getOrPut(f.name.lowercase()) { mutableListOf() } += f
    }

    private fun hashOf(f: File): String? = hashes.getOrPut(f.absolutePath) { tools.sha1(f) }

    /** A file in the folder with exactly the same bytes as the source, or null. [sourceHash] is only called when sizes match. */
    fun findIdentical(size: Long, sourceHash: () -> String?): File? {
        val candidates = bySize[size] ?: return null
        val wanted = sourceHash() ?: return null
        return candidates.firstOrNull { hashOf(it) == wanted }
    }

    /** A file in the folder with the same name (it may be a different recording), or null. */
    fun findSameName(name: String): File? = byName[name.lowercase()]?.firstOrNull()
}
