// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                PATH TOOLS  (pure Kotlin)
// ════════════════════════════════════════════════════════════════════════════════════════════════
// Turns a file path written by the WINDOWS app into a path that makes sense inside the phone's Music folder.
// Windows stores   "Song.mp3"   "PlaylistName\Song.mp3"   or an absolute "C:\Users\me\Music\Sub\Song.mp3".

package com.example.musicplayer4.core

object PathTools {

    private val driveLetter = Regex("^[A-Za-z]:[/\\\\].*")

    /**
     * Best guess of where the file sits RELATIVE to the Music folder, using "/" as the separator:
     *   relative path           -> same path, backslashes turned into "/"
     *   absolute path with a ".../Music/..." part -> what comes after that Music folder
     *   any other absolute path -> just the file name
     */
    fun toRelative(raw: String): String {
        val p = raw.trim().replace('\\', '/')
        val absolute = p.startsWith("/") || driveLetter.matches(raw.trim())
        if (!absolute) return p.trimStart('/')
        val at = p.lowercase().lastIndexOf("/music/")
        return if (at >= 0) p.substring(at + "/music/".length) else p.substringAfterLast('/')
    }

    /** File name of a stored path (either separator). */
    fun fileName(path: String): String = path.replace('\\', '/').substringAfterLast('/')

    /** Replace the characters Windows and Android file names cannot hold; never returns an empty name. */
    fun safeFileName(title: String, maxLength: Int = 120): String {
        val cleaned = title.map { if (it in "<>:\"/\\|?*" || it.code < 32) '_' else it }.joinToString("")
            .trim().trim('.').take(maxLength).trim().trim('.')
        return cleaned.ifEmpty { "Untitled" }
    }

    private val dashes = charArrayOf('-', '\u2013', '\u2014')

    /** "Artist - Title" -> "Title" when the title starts with one of the song's artists; otherwise unchanged. */
    fun stripArtistPrefix(title: String, artists: List<String>): String {
        for (a in artists.filter { it.isNotBlank() }.sortedByDescending { it.length }) {
            if (title.length > a.length && title.startsWith(a, ignoreCase = true)) {
                val rest = title.substring(a.length).trimStart()
                if (rest.isNotEmpty() && rest[0] in dashes) {
                    val cleaned = rest.substring(1).trim()
                    if (cleaned.isNotEmpty()) return cleaned
                }
            }
        }
        return title
    }

    /** "Title" -> "Artist - Title" using the first artist; unchanged when there is no artist or it is already there. */
    fun addArtistPrefix(title: String, artists: List<String>): String {
        val a = artists.firstOrNull { it.isNotBlank() } ?: return title
        return if (stripArtistPrefix(title, listOf(a)) != title) title else "$a - $title"
    }
}
