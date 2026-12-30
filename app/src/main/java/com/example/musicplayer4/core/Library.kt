// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                   LIBRARY  (pure data)
// ════════════════════════════════════════════════════════════════════════════════════════════════
// The Kotlin twin of core/library_manager.py.
//
//   Songs        add / remove / rename / favorite / duration / path
//   Tags         artists, albums, genres: add / remove / clear / rename everywhere / lookups
//   Playlists    create / rename / copy / clear / delete / add / remove / move / set order
//   Views        hidden songs (in no playlist), favorites, songs by tag
//   Filter/Sort  multi-filter + sort (songs missing the field always last)
//   Saving       changed() tells the owner to save; batch { } makes many edits save ONCE
//
// It never touches files, JSON, audio or UI. The Android layer (data/Storage.kt) saves it.

package com.example.musicplayer4.core

import java.util.UUID

/** Which field to sort by. */
enum class SortField { TITLE, ARTIST, ALBUM, GENRE, FAVORITE, DURATION }

/**
 * Active filters. Values of the same kind are OR-ed, different kinds are AND-ed.
 * [missing] = "songs with NO artist / album / genre"; it is OR-ed with the picked values of that kind,
 * so "Album = Abbey Road" plus "No album" shows Abbey Road songs AND album-less songs.
 */
data class Filters(
    val artists: List<String> = emptyList(),
    val albums: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val missing: Set<TagKind> = emptySet(),
    val favoritesOnly: Boolean = false,
    val minSeconds: Double? = null,
    val maxSeconds: Double? = null,
) {
    val hasDuration: Boolean get() = minSeconds != null || maxSeconds != null
    val isActive: Boolean
        get() = artists.isNotEmpty() || albums.isNotEmpty() || genres.isNotEmpty() || missing.isNotEmpty() || favoritesOnly || hasDuration
}

class Library {

    val songs = LinkedHashMap<String, Song>()          // id -> Song (insertion order kept)
    val playlists = LinkedHashMap<String, Playlist>()  // name -> Playlist (creation order kept)

    /** Called whenever data changed and should be saved. Set by the Android layer. */
    var onChange: () -> Unit = {}

    private var batchDepth = 0                         // how many batch { } blocks are open
    private var dirty = false                          // a save was requested inside a batch

    // ─────────────────────────────────────── saving ───────────────────────────────────────

    /** Data changed: save now, or remember to save when the outermost batch ends. */
    fun changed() {
        if (batchDepth > 0) { dirty = true; return }
        dirty = false
        onChange()
    }

    /** Group many edits into ONE save. Nested batches are fine; only the outermost saves. */
    fun <T> batch(block: () -> T): T {
        batchDepth++
        try {
            return block()
        } finally {
            batchDepth--
            if (batchDepth == 0 && dirty) { dirty = false; onChange() }
        }
    }

    // ─────────────────────────────────────── songs ────────────────────────────────────────

    fun song(id: String?): Song? = if (id == null) null else songs[id]
    fun allSongs(): List<Song> = songs.values.toList()
    fun songExists(id: String): Boolean = songs.containsKey(id)

    /** Add a song and return its new id. [title] defaults to the file name without extension. */
    fun addSong(
        path: String, duration: Double = 0.0, title: String? = null,
        artists: List<String> = emptyList(), albums: List<String> = emptyList(), genres: List<String> = emptyList(),
    ): String {
        val id = UUID.randomUUID().toString()
        val fallback = path.substringAfterLast('/').substringBeforeLast('.')
        songs[id] = Song(id, if (title.isNullOrBlank()) fallback else title, path, duration,
            artists.toMutableList(), albums.toMutableList(), genres.toMutableList())
        changed()
        return id
    }

    /** Remove from the library AND every playlist. (Deleting the audio file is the caller's job.) */
    fun removeSong(id: String): Boolean {
        if (songs.remove(id) == null) return false
        playlists.values.forEach { it.songIds.remove(id) }
        changed()
        return true
    }

    fun clearAll() { songs.clear(); playlists.clear(); changed() }

    /** Titles / playlist names must be non-empty and free of characters Windows/Android file names dislike. */
    fun validName(text: String): Boolean = text.isNotBlank() && text.none { it in "<>:\"/\\|?*" }

    fun renameSong(id: String, title: String): Boolean {
        val s = songs[id] ?: return false
        s.title = title; changed(); return true
    }

    fun setFavorite(id: String, favorite: Boolean): Boolean {
        val s = songs[id] ?: return false
        s.favorite = favorite; changed(); return true
    }

    fun setDuration(id: String, seconds: Double): Boolean {
        val s = songs[id] ?: return false
        s.duration = seconds; changed(); return true
    }

    fun setPath(id: String, path: String): Boolean {
        val s = songs[id] ?: return false
        s.path = path; changed(); return true
    }

    fun findByPath(path: String): Song? = songs.values.firstOrNull { it.path == path }

    // ───────────────────────────────── importing another library ─────────────────────────────────

    /** What [importFrom] did. */
    data class ImportSummary(val songsAdded: Int, val songsMatched: Int, val playlistsAdded: Int, val playlistsMerged: Int)

    /**
     * Bring the songs and playlists of [incoming] (e.g. the Windows library.json) into this library.
     *  - [replace] = true : this library is emptied first.
     *  - a song whose (resolved) file path is already here is NOT duplicated: playlists point at the existing one,
     *    and any tags / favorite it has are merged in.
     *  - songs keep their original ids when free, so the playlists of [incoming] stay linked.
     *  - playlists with a name that already exists get the missing songs appended.
     * [resolvePath] turns a path as stored by the other app into the path to store here.
     * Everything is saved once.
     */
    fun importFrom(incoming: Library, replace: Boolean, resolvePath: (String) -> String): ImportSummary {
        var added = 0; var matched = 0; var newLists = 0; var mergedLists = 0
        batch {
            if (replace) { songs.clear(); playlists.clear() }
            val idMap = HashMap<String, String>()                          // incoming id -> id used in this library
            for (s in incoming.songs.values) {
                val path = resolvePath(s.path)
                val existing = findByPath(path)
                if (existing != null) {
                    idMap[s.id] = existing.id
                    for (kind in TagKind.entries) for (v in tagValues(s, kind)) {
                        if (tagValues(existing, kind).none { it.equals(v, true) }) tagValues(existing, kind).add(v)
                    }
                    if (s.favorite) existing.favorite = true
                    matched++
                    continue
                }
                val id = if (songs.containsKey(s.id)) UUID.randomUUID().toString() else s.id
                songs[id] = Song(id, s.title, path, s.duration, s.artists.toMutableList(), s.albums.toMutableList(),
                    s.genres.toMutableList(), s.favorite)
                idMap[s.id] = id
                added++
            }
            for (p in incoming.playlists.values) {
                val mapped = p.songIds.mapNotNull { idMap[it] }.distinct()
                val have = playlists[p.name]
                if (have == null) { playlists[p.name] = Playlist(p.name, mapped.toMutableList()); newLists++ }
                else {
                    val before = have.songIds.size
                    mapped.filter { it !in have.songIds }.forEach { have.songIds.add(it) }
                    if (have.songIds.size > before) mergedLists++
                }
            }
            changed()
        }
        return ImportSummary(added, matched, newLists, mergedLists)
    }

    // ─────────────────────────────────────── tags ─────────────────────────────────────────

    fun tagValues(song: Song, kind: TagKind): MutableList<String> = when (kind) {
        TagKind.ARTIST -> song.artists
        TagKind.ALBUM -> song.albums
        TagKind.GENRE -> song.genres
    }

    /** Add a value unless the song already has it. True if added. */
    fun addTag(id: String, kind: TagKind, value: String): Boolean {
        val s = songs[id] ?: return false
        val list = tagValues(s, kind)
        if (value in list) return false
        list.add(value); changed(); return true
    }

    fun removeTag(id: String, kind: TagKind, value: String): Boolean {
        val s = songs[id] ?: return false
        if (!tagValues(s, kind).remove(value)) return false
        changed(); return true
    }

    fun clearTags(id: String, kind: TagKind): Boolean {
        val s = songs[id] ?: return false
        tagValues(s, kind).clear(); changed(); return true
    }

    /** Rename a value on every song (no duplicates are created). Returns how many songs changed. */
    fun renameTagEverywhere(kind: TagKind, old: String, new: String): Int {
        var count = 0
        for (s in songs.values) {
            val list = tagValues(s, kind)
            val index = list.indexOf(old)
            if (index < 0) continue
            if (new in list) list.removeAt(index) else list[index] = new
            count++
        }
        if (count > 0) changed()
        return count
    }

    /** Sorted unique values of a kind across the library. */
    fun allTagValues(kind: TagKind): List<String> =
        songs.values.flatMap { tagValues(it, kind) }.toSet().sortedBy { it.lowercase() }

    /** All songs having this value (case-insensitive). */
    fun songsByTag(kind: TagKind, value: String): List<Song> =
        songs.values.filter { s -> tagValues(s, kind).any { it.equals(value, ignoreCase = true) } }

    // ───────────────────────────────────── playlists ──────────────────────────────────────

    fun playlist(name: String?): Playlist? = if (name == null) null else playlists[name]
    fun allPlaylists(): List<Playlist> = playlists.values.toList()
    fun playlistExists(name: String): Boolean = playlists.containsKey(name)
    fun validPlaylistName(name: String): Boolean = validName(name) && !playlistExists(name)

    fun createPlaylist(name: String, songIds: List<String> = emptyList()): Boolean {
        if (playlistExists(name)) return false
        playlists[name] = Playlist(name, songIds.filter { songExists(it) }.distinct().toMutableList())
        changed(); return true
    }

    fun deletePlaylist(name: String): Boolean {
        if (playlists.remove(name) == null) return false
        changed(); return true
    }

    /** Rename keeping the list position. */
    fun renamePlaylist(old: String, new: String): Boolean {
        val p = playlists[old] ?: return false
        if (playlistExists(new)) return false
        val rebuilt = LinkedHashMap<String, Playlist>()
        for ((key, value) in playlists) {
            if (key == old) { value.name = new; rebuilt[new] = value } else rebuilt[key] = value
        }
        playlists.clear(); playlists.putAll(rebuilt)
        changed(); return true
    }

    fun duplicatePlaylist(old: String, new: String): Boolean {
        val p = playlists[old] ?: return false
        if (playlistExists(new)) return false
        playlists[new] = Playlist(new, p.songIds.toMutableList())
        changed(); return true
    }

    fun clearPlaylist(name: String): Boolean {
        val p = playlists[name] ?: return false
        p.songIds.clear(); changed(); return true
    }

    /** Add songs (skipping ones already present). Returns how many were new. One save. */
    fun addSongsToPlaylist(name: String, ids: List<String>): Int {
        val p = playlists[name] ?: return 0
        var added = 0
        for (id in ids) if (songExists(id) && id !in p.songIds) { p.songIds.add(id); added++ }
        if (added > 0) changed()
        return added
    }

    /** Remove songs from a playlist. Returns how many were removed. One save. */
    fun removeSongsFromPlaylist(name: String, ids: Collection<String>): Int {
        val p = playlists[name] ?: return 0
        val before = p.songIds.size
        p.songIds.removeAll(ids.toSet())
        val removed = before - p.songIds.size
        if (removed > 0) changed()
        return removed
    }

    fun moveSong(name: String, from: Int, to: Int): Boolean {
        val p = playlists[name] ?: return false
        if (from !in p.songIds.indices || to !in p.songIds.indices) return false
        p.songIds.add(to, p.songIds.removeAt(from))
        changed(); return true
    }

    /** Make [order] the playlist's permanent order; songs not mentioned keep their place at the end. */
    fun setPlaylistOrder(name: String, order: List<String>): Boolean {
        val p = playlists[name] ?: return false
        val valid = order.filter { it in p.songIds }.distinct()
        val rest = p.songIds.filter { it !in valid }
        p.songIds.clear(); p.songIds.addAll(valid + rest)
        changed(); return true
    }

    fun playlistSongs(name: String): List<Song> =
        playlists[name]?.songIds?.mapNotNull { songs[it] } ?: emptyList()

    // ─────────────────────────────────────── views ────────────────────────────────────────

    /** "Hidden" = songs that are in NO playlist. */
    fun hiddenSongs(): List<Song> {
        val used = playlists.values.flatMap { it.songIds }.toSet()
        return songs.values.filter { it.id !in used }
    }

    fun favoriteSongs(): List<Song> = songs.values.filter { it.favorite }

    // ───────────────────────────────────── filter / sort ──────────────────────────────────

    fun filterSongs(input: List<Song>, f: Filters): List<Song> {
        var result = input
        fun matches(values: List<String>, wanted: List<String>) = values.any { v -> wanted.any { it.equals(v, true) } }
        // one kind: keep a song if it has a picked value, or (when "No ..." is ticked) has no value at all
        fun byKind(kind: TagKind, wanted: List<String>, values: (Song) -> List<String>) {
            val noneToo = kind in f.missing
            if (wanted.isEmpty() && !noneToo) return
            result = result.filter { s -> val v = values(s); (noneToo && v.isEmpty()) || (wanted.isNotEmpty() && matches(v, wanted)) }
        }
        byKind(TagKind.ARTIST, f.artists) { it.artists }
        byKind(TagKind.ALBUM, f.albums) { it.albums }
        byKind(TagKind.GENRE, f.genres) { it.genres }
        if (f.favoritesOnly) result = result.filter { it.favorite }
        f.minSeconds?.let { low -> result = result.filter { it.duration >= low } }
        f.maxSeconds?.let { high -> result = result.filter { it.duration <= high } }
        return result
    }

    /**
     * Sort by a field. Songs with NO value for it go last in both directions, unless [missingFirst] is on
     * (then they go first - handy for finding songs that still need an artist / album / genre).
     */
    fun sortSongs(input: List<Song>, by: SortField, reverse: Boolean, missingFirst: Boolean = false): List<Song> {
        val missing: (Song) -> Boolean = when (by) {
            SortField.TITLE -> { s -> s.title.isEmpty() }
            SortField.ARTIST -> { s -> s.artists.isEmpty() }
            SortField.ALBUM -> { s -> s.albums.isEmpty() }
            SortField.GENRE -> { s -> s.genres.isEmpty() }
            else -> { _ -> false }
        }
        val ci = String.CASE_INSENSITIVE_ORDER
        var cmp: Comparator<Song> = when (by) {
            SortField.TITLE -> compareBy(ci) { s: Song -> s.title }
            SortField.ARTIST -> compareBy(ci) { s: Song -> s.artists.first() }
            SortField.ALBUM -> compareBy(ci) { s: Song -> s.albums.first() }
            SortField.GENRE -> compareBy(ci) { s: Song -> s.genres.first() }
            SortField.FAVORITE -> compareBy { s: Song -> s.favorite }
            SortField.DURATION -> compareBy { s: Song -> s.duration }
        }
        if (reverse) cmp = cmp.reversed()
        val (without, with) = input.partition(missing)
        return if (missingFirst) without + with.sortedWith(cmp) else with.sortedWith(cmp) + without
    }
}
