// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                      MAIN VIEW MODEL
// ════════════════════════════════════════════════════════════════════════════════════════════════
// Holds the app's state and connects the pieces. Like MainWindow on the desktop it ORCHESTRATES:
//
//   library / session / view     pure logic from the "core" package
//   player                       talks to PlaybackService through a MediaController
//   persistence                  sessions.json (per-playlist sessions + view state)
//   actions                      songActions / playlistActions / libraryActions / viewActions / downloadActions
//
// Screens read `rev` (a counter) so they redraw whenever refresh() is called.

package com.example.musicplayer4.ui

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.musicplayer4.core.*
import com.example.musicplayer4.data.FileTools
import com.example.musicplayer4.data.Storage
import com.example.musicplayer4.player.PlaybackService
import com.example.musicplayer4.ui.actions.DataActions
import com.example.musicplayer4.ui.actions.DownloadActions
import com.example.musicplayer4.ui.actions.LibraryActions
import com.example.musicplayer4.ui.actions.PlaylistActions
import com.example.musicplayer4.ui.actions.SongActions
import com.example.musicplayer4.ui.actions.ViewActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** The banner shown while a YouTube download runs. [percent] < 0 means "unknown". */
data class DownloadState(val label: String, val percent: Float, val running: Boolean)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    // ─────────────────────────────────── core objects ───────────────────────────────────
    val storage = Storage(app)
    val files = FileTools(app, storage.musicRoot)
    val library: Library = storage.loadLibrary()
    val session = Session()
    val view = ViewState()

    // ─────────────────────────────────── UI state ───────────────────────────────────────
    var rev by mutableIntStateOf(0); private set                  // bump = redraw
    var selection by mutableStateOf<Set<String>>(emptySet())      // selected song ids (multi-select)
    var dialog by mutableStateOf<DialogSpec?>(null)               // the popup currently shown
    var message by mutableStateOf<String?>(null)                  // one-line snackbar text
    var busy by mutableStateOf<String?>(null)                     // text of a long job (importing, writing...)
    var download by mutableStateOf<DownloadState?>(null)
    var pickerRequest by mutableStateOf<String?>(null)            // an action asks the screen to open a system picker ("export")
    /** Songs whose audio file was not found. Filled in the background so drawing the list never touches the disk. */
    var missingIds by mutableStateOf<Set<String>>(emptySet()); private set

    var isPlaying by mutableStateOf(false)
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var speed by mutableFloatStateOf(1f)

    // ─────────────────────────────────── action groups ──────────────────────────────────
    val songActions = SongActions(this)
    val playlistActions = PlaylistActions(this)
    val libraryActions = LibraryActions(this)
    val viewActions = ViewActions(this)
    val downloadActions = DownloadActions(this)
    val dataActions = DataActions(this)

    private var controller: MediaController? = null
    private var sessionsJson: JSONObject = storage.loadSessions()

    // ═════════════════════════════════════════════════════════════════════════════════════
    //                                       START UP
    // ═════════════════════════════════════════════════════════════════════════════════════

    init {
        library.onChange = { scheduleLibrarySave() }
        restoreViewState()
        val last = sessionsJson.optString("last_playlist", "")
        if (last.isNotEmpty() && library.playlistExists(last)) {
            view.source = Source.PlaylistSource(last)
            session.playlist = last
            loadPlaylistSession(last)
            if (view.filters.isActive || view.sortBy != null) view.apply(library, session, true)
        } else {
            view.apply(library, session, false)
        }
        connect()
        rescanMissing()
    }

    // ═════════════════════════════════════════════════════════════════════════════════════
    //                              SAVING AND SCANNING (kept off the UI thread)
    // ═════════════════════════════════════════════════════════════════════════════════════

    private var saveJob: Job? = null
    private val writeLock = Mutex()                                  // writes happen one at a time, oldest first
    private var scanJob: Job? = null

    /** Many edits in a row cost ONE save: wait a moment, build the JSON here (consistent snapshot), write it in the background. */
    private fun scheduleLibrarySave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(400)
            val json = storage.libraryToJson(library)
            withContext(Dispatchers.IO) { writeLock.withLock { storage.writeLibraryJson(json) } }
        }
    }

    /** Write library.json right now (used when the app leaves the screen, so nothing waits in the queue). */
    fun flushLibrary() {
        saveJob?.cancel(); saveJob = null
        val json = storage.libraryToJson(library)
        runBlocking { writeLock.withLock { storage.writeLibraryJson(json) } }
    }

    /** Look for missing audio files in the background; [onDone] gets the count (main thread). */
    fun rescanMissing(onDone: (Int) -> Unit = {}) {
        scanJob?.cancel()
        val snapshot = library.allSongs().map { it.id to it.path }
        scanJob = viewModelScope.launch {
            val missing = withContext(Dispatchers.IO) { snapshot.filter { (_, path) -> !files.exists(path) }.map { it.first }.toSet() }
            if (missing != missingIds) { missingIds = missing; syncQueue(); refresh() }
            onDone(missing.size)
        }
    }

    // ═════════════════════════════════════════════════════════════════════════════════════
    //                                  PINNED ARTISTS / ALBUMS
    // ═════════════════════════════════════════════════════════════════════════════════════

    /** Artists or albums pinned to the top of the drawer (stored in settings.json like the desktop app). */
    fun pinned(kind: TagKind): List<String> {
        val array = storage.loadSettings().optJSONArray("favorite_${kind.name.lowercase()}s") ?: return emptyList()
        return (0 until array.length()).map { array.optString(it) }.filter { it.isNotEmpty() }
    }

    fun setPinned(kind: TagKind, values: Collection<String>) {
        val settings = storage.loadSettings()
        settings.put("favorite_${kind.name.lowercase()}s", JSONArray(values.sortedBy { it.lowercase() }))
        storage.saveSettings(settings)
        refresh()
    }

    private fun connect() {
        val context = getApplication<Application>()
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            try {
                val c = future.get()
                controller = c
                c.addListener(playerListener)
                applyLoop()
                isPlaying = c.isPlaying
            } catch (e: Exception) {
                message = "Could not start the player: ${e.message}"
            }
        }, ContextCompat.getMainExecutor(context))
    }

    override fun onCleared() {
        flushLibrary()
        saveSession()
        controller?.release()
        controller = null
        super.onCleared()
    }

    // ═════════════════════════════════════════════════════════════════════════════════════
    //                                  SMALL HELPERS
    // ═════════════════════════════════════════════════════════════════════════════════════

    fun refresh() { rev++ }
    fun toast(text: String) { message = text }

    fun showMessage(title: String, text: String) { dialog = DialogSpec.Message(title, text) }
    fun confirm(title: String, text: String, onYes: () -> Unit) { dialog = DialogSpec.Confirm(title, text, onYes) }
    /** Like [confirm] but also tells you when the answer is No (or the popup is dismissed). */
    fun confirmYesNo(title: String, text: String, onYes: () -> Unit, onNo: () -> Unit) { dialog = DialogSpec.Confirm(title, text, onYes, onNo) }
    fun ask(title: String, label: String, initial: String = "", onOk: (String) -> Unit) { dialog = DialogSpec.TextInput(title, label, initial, onOk) }
    /** Type a new value or tap an existing one (used for artist / album / genre). */
    fun pickOrEnter(title: String, label: String, options: List<String>, onOk: (String) -> Unit) { dialog = DialogSpec.PickOrEnter(title, label, options, onOk) }
    /** Ask the screen to open the folder picker for exporting data. */
    fun pickExportFolder() { pickerRequest = "export" }
    fun choose(title: String, options: List<String>, onPick: (String) -> Unit) { dialog = DialogSpec.Choice(title, options, onPick) }
    fun chooseMany(title: String, options: List<String>, pre: Set<String> = emptySet(), onOk: (List<String>) -> Unit) {
        dialog = DialogSpec.Multi(title, options, pre, onOk)
    }

    fun currentSong(): Song? = library.song(session.current)

    /** The songs the list shows, in order (honours "hide removed songs"). */
    fun visibleSongs(): List<Song> =
        session.songs.mapNotNull { library.song(it) }.filter { !(view.hideSkipped && it.id in session.skipped) }

    fun selectedIds(): List<String> = session.songs.filter { it in selection }

    fun toggleSelect(id: String) { selection = if (id in selection) selection - id else selection + id }
    fun clearSelection() { selection = emptySet() }

    /** Fast check for drawing lists and building queues: uses the background scan, never the disk. */
    fun isPlayable(id: String): Boolean = library.songExists(id) && id !in missingIds

    /** The real check, for the moment the user presses play. */
    private fun isPlayableNow(id: String): Boolean = library.song(id)?.let { files.exists(it.path) } == true

    // ═════════════════════════════════════════════════════════════════════════════════════
    //                         CHANGING WHAT IS SHOWN (source / playlist)
    // ═════════════════════════════════════════════════════════════════════════════════════

    /** After the view changed: clear selection, feed the player the new order, redraw, save. */
    fun afterViewChange() {
        selection = emptySet()
        syncQueue()
        saveView()
        saveSession()
        refresh()
    }

    /** Re-run source -> filter -> sort after DATA changed (rename, tags, favorites, deletes...). */
    fun reload() {
        view.reload(library, session)
        selection = selection.filter { it in session.songs }.toSet()
        syncQueue()
        saveSession()
        refresh()
        rescanMissing()                                          // files may have been added, moved or deleted
    }

    /** All Songs / Favorites / Hidden / artist / album / genre. */
    fun selectLibrary(source: Source) {
        leavePlaylist()
        view.source = source
        view.apply(library, session, false)
        afterViewChange()
    }

    fun selectPlaylist(name: String) {
        if (!library.playlistExists(name)) return
        if (session.playlist != null) saveSession()
        stopPlayer()
        session.playlist = name
        view.source = Source.PlaylistSource(name)
        loadPlaylistSession(name)
        if (view.filters.isActive || view.sortBy != null) view.apply(library, session, true)
        applyLoop()
        sessionsJson.put("last_playlist", name)
        afterViewChange()
    }

    /** Leaving a playlist for a library view: save it, and reset loop/shuffle so they do not leak. */
    private fun leavePlaylist() {
        if (session.playlist == null) return
        saveSession()
        session.playlist = null
        session.cancelShuffle()
        session.loop = LoopMode.OFF
        applyLoop()
    }

    /** Fill [session] from the saved session of a playlist (or defaults if it has none). */
    private fun loadPlaylistSession(name: String) {
        val order = library.playlist(name)?.songIds?.filter { library.songExists(it) } ?: emptyList()
        val saved = sessionsJson.optJSONObject("playlists")?.optJSONObject(name)
        if (saved == null) { session.reset(order); return }

        fun list(key: String): List<String> {
            val array = saved.optJSONArray(key) ?: JSONArray()
            return (0 until array.length()).map { array.optString(it) }
        }
        val saveOrder = list("session_songs").filter { it in order }
        val full = saveOrder + order.filter { it !in saveOrder }               // songs added since last time
        session.songs = full.toMutableList()
        session.skipped.clear(); session.skipped.addAll(list("skipped_songs").filter { it in full })
        session.originalOrder = list("original_order").filter { it in full }.toMutableList()
        val current = saved.optString("current_song", "")
        session.current = if (current in full) current else null
        session.positionMs = if (session.current != null) saved.optLong("position_ms", 0L) else 0L
        session.shuffle = saved.optBoolean("shuffle", false)
        session.loop = try { LoopMode.valueOf(saved.optString("loop", "OFF")) } catch (e: Exception) { LoopMode.OFF }
    }

    // ═════════════════════════════════════════════════════════════════════════════════════
    //                                    PERSISTENCE
    // ═════════════════════════════════════════════════════════════════════════════════════

    fun saveSession() {
        val c = controller
        if (c != null && c.currentMediaItem != null) {
            session.positionMs = c.currentPosition
            c.currentMediaItem?.mediaId?.takeIf { it.isNotEmpty() }?.let { session.current = it }
        }
        val name = session.playlist ?: return
        val playlists = sessionsJson.optJSONObject("playlists") ?: JSONObject().also { sessionsJson.put("playlists", it) }
        playlists.put(name, JSONObject()
            .put("current_song", session.current ?: "")
            .put("session_songs", JSONArray(session.songs))
            .put("skipped_songs", JSONArray(session.skipped))
            .put("original_order", JSONArray(session.originalOrder))
            .put("position_ms", session.positionMs)
            .put("shuffle", session.shuffle)
            .put("loop", session.loop.name))
        sessionsJson.put("last_playlist", name)
        storage.saveSessions(sessionsJson)
    }

    fun clearSavedSession(name: String) {
        sessionsJson.optJSONObject("playlists")?.remove(name)
        if (sessionsJson.optString("last_playlist") == name) sessionsJson.put("last_playlist", "")
        storage.saveSessions(sessionsJson)
    }

    fun renameSavedSession(old: String, new: String) {
        val playlists = sessionsJson.optJSONObject("playlists")
        playlists?.optJSONObject(old)?.let { playlists.put(new, it); playlists.remove(old) }
        if (sessionsJson.optString("last_playlist") == old) sessionsJson.put("last_playlist", new)
        storage.saveSessions(sessionsJson)
    }

    fun saveView() {
        val f = view.filters
        sessionsJson.put("view_state", JSONObject()
            .put("artists", JSONArray(f.artists)).put("albums", JSONArray(f.albums)).put("genres", JSONArray(f.genres))
            .put("missing", JSONArray(f.missing.map { it.name }))
            .put("favorites", f.favoritesOnly)
            .put("min_seconds", f.minSeconds ?: JSONObject.NULL).put("max_seconds", f.maxSeconds ?: JSONObject.NULL)
            .put("sort_by", view.sortBy?.name ?: "").put("sort_reverse", view.sortReverse)
            .put("sort_missing_first", view.sortMissingFirst)
            .put("hide_skipped", view.hideSkipped))
        storage.saveSessions(sessionsJson)
    }

    private fun restoreViewState() {
        val v = sessionsJson.optJSONObject("view_state") ?: return
        fun list(key: String): List<String> {
            val array = v.optJSONArray(key) ?: JSONArray()
            return (0 until array.length()).map { array.optString(it) }
        }
        view.filters = Filters(
            artists = list("artists"), albums = list("albums"), genres = list("genres"),
            missing = list("missing").mapNotNull { n -> try { TagKind.valueOf(n) } catch (e: Exception) { null } }.toSet(),
            favoritesOnly = v.optBoolean("favorites", false),
            minSeconds = if (v.isNull("min_seconds")) null else v.optDouble("min_seconds"),
            maxSeconds = if (v.isNull("max_seconds")) null else v.optDouble("max_seconds"),
        )
        view.sortBy = try { SortField.valueOf(v.optString("sort_by", "")) } catch (e: Exception) { null }
        view.sortReverse = v.optBoolean("sort_reverse", false)
        view.sortMissingFirst = v.optBoolean("sort_missing_first", false)
        view.hideSkipped = v.optBoolean("hide_skipped", false)
    }

    /** Called when the app goes to the background. */
    fun persistAll() { flushLibrary(); saveSession(); saveView() }

    // ═════════════════════════════════════════════════════════════════════════════════════
    //                                      PLAYER
    // ═════════════════════════════════════════════════════════════════════════════════════

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            this@MainViewModel.isPlaying = isPlaying
            if (!isPlaying) saveSession()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            session.current = mediaItem?.mediaId?.takeIf { it.isNotEmpty() }
            session.positionMs = 0
            positionMs = 0
            saveSession()
            refresh()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            durationMs = (controller?.duration ?: 0L).coerceAtLeast(0L)
            refresh()
        }
    }

    private fun mediaItem(id: String): MediaItem {
        val song = library.song(id)!!
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(Uri.fromFile(files.file(song.path)))
            .setMediaMetadata(MediaMetadata.Builder().setTitle(song.title).setArtist(song.artists.joinToString(", ")).build())
            .build()
    }

    /** What the player should hold: the session minus removed songs minus missing files ([forceId] is kept even if removed). */
    private fun queueIds(forceId: String?): List<String> =
        session.songs.filter { (it !in session.skipped || it == forceId) && isPlayable(it) }

    fun songMissing(id: String) {
        val title = library.song(id)?.title ?: "This song"
        showMessage("File Not Found", "\"$title\" could not be played - its audio file is missing or was moved.\n\nTry Menu > Library > Relink missing songs.")
    }

    /** Play a song from the current session (double-tap). */
    fun playSong(id: String, startMs: Long = 0L) {
        val c = controller
        if (c == null) { toast("The player is still starting - try again in a moment."); return }
        if (!isPlayableNow(id)) { songMissing(id); return }
        val ids = queueIds(id)
        c.setMediaItems(ids.map { mediaItem(it) }, ids.indexOf(id).coerceAtLeast(0), startMs)
        syncedQueue = queueSignature(ids)
        applyLoop()
        c.setPlaybackSpeed(speed)
        c.prepare()
        c.play()
        session.current = id
        refresh()
    }

    fun playPause() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) {
            val id = selectedIds().firstOrNull() ?: session.current ?: session.songs.firstOrNull { it !in session.skipped && isPlayable(it) }
            if (id == null) { toast("There are no songs to play here."); return }
            playSong(id, if (id == session.current) session.positionMs else 0L)
        } else if (c.isPlaying) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_ENDED) c.seekTo(0)
            c.play()
        }
    }

    /** Next / Previous BUTTONS always move to another song, even in song-loop mode (same as the desktop app). */
    fun next() { controller?.seekToNext() }
    fun previous() { controller?.seekToPrevious() }   // (restarts the song if more than 3 s in)
    fun stopPlayback() { controller?.let { it.pause(); it.seekTo(0) }; positionMs = 0 }
    fun seekTo(ms: Long) { controller?.seekTo(ms); positionMs = ms }

    /** Fully empty the player (used when the whole playlist changes). */
    private fun stopPlayer() { controller?.let { it.stop(); it.clearMediaItems() }; syncedQueue = emptyList(); isPlaying = false; positionMs = 0; durationMs = 0 }

    fun toggleShuffle() {
        session.toggleShuffle()
        view.onShuffleChanged(session)
        syncQueue(); saveView(); saveSession(); refresh()
    }

    fun cycleLoop() { session.cycleLoop(); applyLoop(); saveSession(); refresh() }

    private fun applyLoop() {
        controller?.repeatMode = when (session.loop) {
            LoopMode.OFF -> Player.REPEAT_MODE_OFF
            LoopMode.PLAYLIST -> Player.REPEAT_MODE_ALL
            LoopMode.SONG -> Player.REPEAT_MODE_ONE
        }
    }

    fun setPlaybackSpeed(value: Float) { speed = value; controller?.setPlaybackSpeed(value) }

    /** Poll the player (called twice a second by the UI). */
    fun tick() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        positionMs = c.currentPosition.coerceAtLeast(0L)
        durationMs = c.duration.coerceAtLeast(0L)
    }

    /** What the player's queue is made of (ids, files, titles, artists): equal signatures = nothing to update. */
    private fun queueSignature(ids: List<String>): List<String> =
        ids.map { id -> library.song(id)?.let { "${it.id}|${it.path}|${it.title}|${it.artists}" } ?: id }

    private var syncedQueue: List<String> = emptyList()

    /**
     * Make the player's queue match the session WITHOUT interrupting the song that is playing:
     * everything before and after the current song is replaced, the current song is untouched.
     */
    fun syncQueue() {
        val c = controller ?: return
        val currentId = c.currentMediaItem?.mediaId?.takeIf { it.isNotEmpty() } ?: return
        val ids = queueIds(currentId)
        val at = ids.indexOf(currentId)
        if (at < 0) return                                      // current song left the session: let it finish
        val signature = queueSignature(ids)
        if (signature == syncedQueue) return                    // nothing that matters changed: leave the player alone
        syncedQueue = signature
        val index = c.currentMediaItemIndex
        if (index < c.mediaItemCount - 1) c.removeMediaItems(index + 1, c.mediaItemCount)
        if (index > 0) c.removeMediaItems(0, index)
        c.addMediaItems(0, ids.subList(0, at).map { mediaItem(it) })
        c.addMediaItems(ids.subList(at + 1, ids.size).map { mediaItem(it) })
    }

    /**
     * The open playlist was just deleted: stop, forget it WITHOUT saving it again, drop its shuffle / loop,
     * and show All Songs.
     */
    fun closeDeletedPlaylist() {
        stopPlayer()
        session.playlist = null                                  // first, so nothing re-saves the deleted playlist's session
        session.current = null
        session.cancelShuffle()
        session.loop = LoopMode.OFF
        applyLoop()
        selectLibrary(Source.All)
    }

    /** Stop playing when the current song was removed from the session / library. */
    fun stopIfCurrentGone(removedCurrent: Boolean) { if (removedCurrent) stopPlayer() }
}
