// ════════════════════════════════════════════════════════════════════════════════════════════════
//                               VIEW STATE  (pure logic)
// ════════════════════════════════════════════════════════════════════════════════════════════════
// Kotlin twin of ui/controllers/view_controller.py: decides WHICH songs are shown and in what order.
//
//   source    where songs come from (All / Favorites / Hidden / Artist / Album / Genre / Playlist)
//   filters   several at once
//   sort      field + reverse (songs missing the field are last)
//   pipeline  source songs -> filter -> sort -> session.set(...)
//
// Rules: filter and sort STAY when the source changes. Sorting turns shuffle off, filtering does not.
// Turning shuffle ON clears the sort. Drag-reorder only in a plain playlist.

package com.example.musicplayer4.core

/** Where the shown songs come from. */
sealed class Source {
    object All : Source()
    object Favorites : Source()
    object Hidden : Source()
    data class Tag(val kind: TagKind, val value: String) : Source()
    data class PlaylistSource(val name: String) : Source()
}

class ViewState {
    var source: Source = Source.All
    var filters = Filters()
    var sortBy: SortField? = null
    var sortReverse = false
    var sortMissingFirst = false                       // songs without the sorted field go first instead of last
    var hideSkipped = false

    val isPlaylist: Boolean get() = source is Source.PlaylistSource

    /** Song objects of the current source, in the source's own order. */
    fun baseSongs(lib: Library): List<Song> = when (val s = source) {
        Source.All -> lib.allSongs()
        Source.Favorites -> lib.favoriteSongs()
        Source.Hidden -> lib.hiddenSongs()
        is Source.Tag -> lib.songsByTag(s.kind, s.value)
        is Source.PlaylistSource -> lib.playlistSongs(s.name)
    }

    /** Does the current source still exist (playlist deleted, artist renamed...)? */
    fun sourceExists(lib: Library): Boolean = when (val s = source) {
        is Source.Tag -> s.value in lib.allTagValues(s.kind)
        is Source.PlaylistSource -> lib.playlistExists(s.name)
        else -> true
    }

    /** THE pipeline: source -> filter -> sort -> session. */
    fun apply(lib: Library, session: Session, keepSkipped: Boolean) {
        var songs = lib.filterSongs(baseSongs(lib), filters)
        val by = sortBy
        if (by != null) {
            if (session.shuffle) session.cancelShuffle()     // sort and shuffle contradict: sort wins
            songs = lib.sortSongs(songs, by, sortReverse, sortMissingFirst)
        }
        session.set(songs.map { it.id }, keepSkipped)
    }

    /** Re-run after data changed. Falls back to All Songs if the source vanished. Returns true if it fell back. */
    fun reload(lib: Library, session: Session): Boolean {
        var fellBack = false
        if (!sourceExists(lib)) { source = Source.All; session.playlist = null; fellBack = true }
        apply(lib, session, keepSkipped = true)
        return fellBack
    }

    /** Called after shuffle was turned on: the order is random now, so a sort is meaningless. */
    fun onShuffleChanged(session: Session) {
        if (session.shuffle && sortBy != null) { sortBy = null; sortReverse = false; sortMissingFirst = false }
    }

    fun canReorder(session: Session): Boolean = isPlaylist && !filters.isActive && sortBy == null && !session.shuffle

    fun sourceLabel(): String = when (val s = source) {
        Source.All -> "All Songs"
        Source.Favorites -> "Favorites"
        Source.Hidden -> "Hidden Songs"
        is Source.Tag -> "${s.kind.name.lowercase().replaceFirstChar { it.uppercase() }}: ${s.value}"
        is Source.PlaylistSource -> "Playlist: ${s.name}"
    }

    fun filterSummary(): String {
        val f = filters
        val parts = mutableListOf<String>()
        if (f.artists.isNotEmpty()) parts.add("Artist = " + f.artists.joinToString(", "))
        if (f.albums.isNotEmpty()) parts.add("Album = " + f.albums.joinToString(", "))
        if (f.genres.isNotEmpty()) parts.add("Genre = " + f.genres.joinToString(", "))
        for (kind in f.missing) parts.add("No " + kind.name.lowercase())
        if (f.favoritesOnly) parts.add("Favorites")
        if (f.hasDuration) {
            val lo = f.minSeconds?.let { "%g".format(it / 60) } ?: "0"
            val hi = f.maxSeconds?.let { "%g".format(it / 60) } ?: "∞"
            parts.add("Duration $lo–$hi min")
        }
        return parts.joinToString(" · ")
    }

    /** One-line summary shown above the list. */
    fun statusText(session: Session): String {
        val parts = mutableListOf(sourceLabel())
        if (filters.isActive) parts.add("Filter: " + filterSummary())
        sortBy?.let { parts.add("Sort: ${it.name.lowercase().replaceFirstChar { c -> c.uppercase() }} ${if (sortReverse) "↓" else "↑"}${if (sortMissingFirst) " (missing first)" else ""}") }
        if (session.shuffle) parts.add("Shuffled")
        var count = "${session.songs.size} songs"
        if (session.skipped.isNotEmpty()) count += " (${session.skipped.size} removed)"
        parts.add(count)
        return parts.joinToString("  |  ")
    }
}
