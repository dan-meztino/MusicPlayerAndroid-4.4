// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                       STORAGE
// ════════════════════════════════════════════════════════════════════════════════════════════════
// The ONLY place that reads/writes the JSON files (like core/storage.py on the desktop).
//
//   Music folder   <external app folder>/Music   (visible over USB at Android/data/<package>/files/Music)
//   Data folder    <external app folder>/data    (visible over USB at Android/data/<package>/files/data)
//   library.json   songs + playlists   (same field names as the desktop app)
//   sessions.json  one saved session per playlist + last_playlist + view_state
//   settings.json  download options + pinned artists / albums
//
// Writes are ATOMIC (temp file then rename). A corrupt file is renamed "<name>.corrupt-<time>" and
// replaced by an empty one, so nothing is ever lost silently.

package com.example.musicplayer4.data

import android.content.Context
import com.example.musicplayer4.core.Library
import com.example.musicplayer4.core.Song
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class Storage(context: Context) {

    /** Where audio files live. Falls back to private storage if no external folder exists. */
    val musicRoot: File = File(context.getExternalFilesDir(null) ?: context.filesDir, "Music").apply { mkdirs() }

    /**
     * Where the JSON files live. In the app's external folder (next to Music) so you can SEE and copy them
     * over USB; falls back to private storage when there is no external folder. Files from the old private
     * location are moved over once.
     */
    val dataDir: File = run {
        val privateDir = File(context.filesDir, "data")
        val external = context.getExternalFilesDir(null)
        if (external == null) {
            privateDir.apply { mkdirs() }
        } else {
            val dir = File(external, "data").apply { mkdirs() }
            privateDir.listFiles()?.forEach { old ->
                val target = File(dir, old.name)
                if (old.isFile && !target.exists()) {
                    try { old.copyTo(target); old.delete() } catch (_: Exception) { target.delete() }
                }
            }
            dir
        }
    }
    private val libraryFile = File(dataDir, "library.json")
    private val sessionsFile = File(dataDir, "sessions.json")
    private val settingsFile = File(dataDir, "settings.json")

    // ───────────────────────────── safe read / write ─────────────────────────────

    private fun readJson(file: File): JSONObject {
        if (!file.exists() || file.length() == 0L) return JSONObject()
        return try {
            JSONObject(file.readText())
        } catch (e: Exception) {                                   // corrupt: keep a copy, start fresh
            file.renameTo(File(file.parentFile, file.name + ".corrupt-" + System.currentTimeMillis()))
            JSONObject()
        }
    }

    private fun writeJson(file: File, json: JSONObject) {
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(json.toString(2))
        if (!temp.renameTo(file)) {                                // rename can fail on some file systems
            file.delete()
            temp.renameTo(file)
        }
    }

    // ─────────────────────────────── library.json ────────────────────────────────

    private fun JSONArray.toStringList(): MutableList<String> {
        val list = mutableListOf<String>()
        for (i in 0 until length()) list.add(optString(i))
        return list
    }

    fun loadLibrary(): Library = parseLibrary(readJson(libraryFile))

    /** Build a Library from library.json content (ours or the Windows app's: same field names). */
    fun parseLibrary(root: JSONObject): Library {
        val lib = Library()
        val songs = root.optJSONObject("songs") ?: JSONObject()
        for (id in songs.keys()) {
            val d = songs.getJSONObject(id)
            lib.songs[id] = Song(
                id = d.optString("id", id),
                title = d.optString("title", "Untitled"),
                path = d.optString("filepath", ""),
                duration = d.optDouble("duration", 0.0),
                artists = (d.optJSONArray("artists") ?: JSONArray()).toStringList(),
                albums = (d.optJSONArray("albums") ?: JSONArray()).toStringList(),
                genres = (d.optJSONArray("genres") ?: JSONArray()).toStringList(),
                favorite = d.optBoolean("favorite", false),
            )
        }
        val playlists = root.optJSONObject("playlists") ?: JSONObject()
        for (name in playlists.keys()) {
            val d = playlists.getJSONObject(name)
            lib.playlists[name] = com.example.musicplayer4.core.Playlist(
                d.optString("name", name),
                (d.optJSONArray("song_ids") ?: JSONArray()).toStringList(),
            )
        }
        return lib
    }

    /** Save now, on the calling thread. */
    fun saveLibrary(lib: Library) = writeLibraryJson(libraryToJson(lib))

    fun writeLibraryJson(json: JSONObject) = writeJson(libraryFile, json)

    /** A snapshot of the library as JSON (build it on the thread that owns the library, write it anywhere). */
    fun libraryToJson(lib: Library): JSONObject {
        val songs = JSONObject()
        for ((id, s) in lib.songs) {
            songs.put(id, JSONObject()
                .put("id", s.id).put("title", s.title).put("filepath", s.path).put("duration", s.duration)
                .put("artists", JSONArray(s.artists)).put("albums", JSONArray(s.albums))
                .put("genres", JSONArray(s.genres)).put("favorite", s.favorite))
        }
        val playlists = JSONObject()
        for ((name, p) in lib.playlists) {
            playlists.put(name, JSONObject().put("name", p.name).put("song_ids", JSONArray(p.songIds)).put("folder_path", ""))
        }
        return JSONObject().put("songs", songs).put("playlists", playlists)
    }

    /** Parse a library.json text picked from elsewhere (null if it is not valid JSON). */
    fun parseLibraryText(text: String): Library? = try { parseLibrary(JSONObject(text)) } catch (_: Exception) { null }

    // ─────────────────────────────── sessions.json ───────────────────────────────

    fun loadSessions(): JSONObject = readJson(sessionsFile)
    fun saveSessions(json: JSONObject) = writeJson(sessionsFile, json)

    // ─────────────────────────────── settings.json ───────────────────────────────

    fun loadSettings(): JSONObject = readJson(settingsFile)
    fun saveSettings(json: JSONObject) = writeJson(settingsFile, json)
}
