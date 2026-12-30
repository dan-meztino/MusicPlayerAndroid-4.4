// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                   SEARCH  (pure logic)
// ════════════════════════════════════════════════════════════════════════════════════════════════
// Fuzzy, grouped search: songs, playlists, artists, albums, genres.
//   score 100 exact | 80 starts with | 60 contains | up to 50 "close enough" (typo tolerant)

package com.example.musicplayer4.core

/** Result groups shown under their own headers. */
data class SearchResults(
    val songs: List<Song>,
    val playlists: List<String>,
    val artists: List<TagHit>,
    val albums: List<TagHit>,
    val genres: List<TagHit>,
) {
    val isEmpty: Boolean get() = songs.isEmpty() && playlists.isEmpty() && artists.isEmpty() && albums.isEmpty() && genres.isEmpty()
}

/** An artist/album/genre hit plus a few of its songs. */
data class TagHit(val kind: TagKind, val name: String, val songs: List<Song>)

object Search {

    /** Levenshtein-based similarity 0.0 .. 1.0 (1 = identical). */
    fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(current[j - 1] + 1, previous[j] + 1, previous[j - 1] + cost)
            }
            previous = current
        }
        return 1.0 - previous[b.length].toDouble() / maxOf(a.length, b.length)
    }

    fun score(query: String, text: String): Int {
        val q = query.trim().lowercase()
        val t = text.lowercase()
        if (q.isEmpty() || t.isEmpty()) return 0
        if (t == q) return 100
        if (t.startsWith(q)) return 80
        if (q in t) return 60
        if (q.length < 3) return 0                                   // too short to guess typos
        // typo tolerance: compare against the whole text and against each word
        val best = maxOf(similarity(q, t), t.split(' ', '-', '_').maxOf { similarity(q, it) })
        return if (best >= 0.6) (best * 50).toInt() else 0
    }

    private fun songScore(q: String, s: Song): Int {
        var best = score(q, s.title)
        for (v in s.artists + s.albums + s.genres) best = maxOf(best, score(q, v))
        return best
    }

    fun search(lib: Library, query: String, perGroup: Int = 8, subSongs: Int = 4): SearchResults {
        val q = query.trim()
        if (q.isEmpty()) return SearchResults(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())

        val songs = lib.allSongs().map { songScore(q, it) to it }.filter { it.first > 0 }
            .sortedByDescending { it.first }.take(perGroup + 2).map { it.second }
        val playlists = lib.allPlaylists().map { score(q, it.name) to it.name }.filter { it.first > 0 }
            .sortedByDescending { it.first }.take(perGroup).map { it.second }

        fun hits(kind: TagKind): List<TagHit> = lib.allTagValues(kind).map { score(q, it) to it }.filter { it.first > 0 }
            .sortedByDescending { it.first }.take(perGroup)
            .map { (_, name) -> TagHit(kind, name, lib.songsByTag(kind, name).take(subSongs)) }

        return SearchResults(songs, playlists, hits(TagKind.ARTIST), hits(TagKind.ALBUM), hits(TagKind.GENRE))
    }
}
