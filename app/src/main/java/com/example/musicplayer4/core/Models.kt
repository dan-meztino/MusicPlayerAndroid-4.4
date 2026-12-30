// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                      MODELS  (pure Kotlin)
// ════════════════════════════════════════════════════════════════════════════════════════════════
// Plain data objects, the same shapes as core/models.py on the desktop.
// Nothing in the "core" package imports Android, so this code can be compiled and tested anywhere.

package com.example.musicplayer4.core

/** What happens when a song ends. */
enum class LoopMode { OFF, PLAYLIST, SONG }

/** Which kind of tag a value is (artist / album / genre). */
enum class TagKind { ARTIST, ALBUM, GENRE }

/** One song in the library. [path] is relative to the music folder (or absolute if it lives elsewhere). */
data class Song(
    val id: String,                                   // unique id, never changes
    var title: String,                                // text shown in the UI
    var path: String,                                 // audio file location
    var duration: Double = 0.0,                       // seconds
    val artists: MutableList<String> = mutableListOf(),
    val albums: MutableList<String> = mutableListOf(),
    val genres: MutableList<String> = mutableListOf(),
    var favorite: Boolean = false,
)

/** A named, ordered list of song ids. The order of [songIds] is the default play order. */
data class Playlist(
    var name: String,
    val songIds: MutableList<String> = mutableListOf(),
)
