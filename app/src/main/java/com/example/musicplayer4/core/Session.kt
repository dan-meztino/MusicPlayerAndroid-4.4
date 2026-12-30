// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                  SESSION  (pure logic)
// ════════════════════════════════════════════════════════════════════════════════════════════════
// The Kotlin twin of the SESSION half of core/playback_manager.py.
// It knows nothing about audio. It only answers: "which songs are in play, in what order, which are
// removed from the queue, is shuffle on, what loop mode".  The Android player is fed from queue().
//
//   songs          the play order AND what the song list shows
//   skipped        "removed from queue": shown (marked) but never played
//   shuffle        remembers originalOrder so turning it off restores the order
//   loop           OFF / PLAYLIST / SONG

package com.example.musicplayer4.core

import kotlin.random.Random

class Session(private val rng: Random = Random.Default) {

    var playlist: String? = null                      // open playlist name, or null in library views
    var current: String? = null                       // id of the loaded song
    var songs: MutableList<String> = mutableListOf()  // session order
    val skipped: MutableList<String> = mutableListOf()
    var originalOrder: MutableList<String> = mutableListOf()
    var shuffle = false
    var loop = LoopMode.OFF
    var positionMs = 0L                               // saved play position of [current]

    /**
     * Replace the song list. With shuffle on, songs that survive keep their shuffled order and new
     * songs are appended shuffled; [originalOrder] becomes the unshuffled list.
     */
    fun set(ids: List<String>, keepSkipped: Boolean) {
        val valid = ids.distinct()
        val ordered: List<String>
        if (shuffle) {
            val wanted = valid.toSet()
            val survivors = songs.filter { it in wanted }
            val survivorSet = survivors.toSet()
            val newcomers = valid.filter { it !in survivorSet }.shuffled(rng)
            originalOrder = valid.toMutableList()
            ordered = survivors + newcomers
        } else {
            ordered = valid
        }
        val oldSkipped = if (keepSkipped) skipped.toList() else emptyList()
        songs = ordered.toMutableList()
        val present = ordered.toSet()
        skipped.clear()
        skipped.addAll(oldSkipped.filter { it in present })
    }

    /** Shuffle on: remember the order and shuffle (current song first, try not to repeat the order). Off: restore. */
    fun toggleShuffle(): Boolean {
        shuffle = !shuffle
        if (shuffle) {
            originalOrder = songs.toMutableList()
            val rest = songs.filter { it != current }
            var mixed = rest.shuffled(rng)
            repeat(5) { if (rest.size >= 2 && mixed == rest) mixed = rest.shuffled(rng) }
            songs = (if (current != null && current in songs) listOf(current!!) + mixed else mixed).toMutableList()
        } else if (originalOrder.isNotEmpty()) {
            val present = songs.toSet()
            val restored = originalOrder.filter { it in present }
            songs = (restored + songs.filter { it !in restored.toSet() }).toMutableList()
            originalOrder = mutableListOf()
        }
        return shuffle
    }

    /** Shuffle off WITHOUT restoring the old order (used when the user sorts). */
    fun cancelShuffle() { shuffle = false; originalOrder = mutableListOf() }

    /** OFF -> PLAYLIST -> SONG -> OFF. */
    fun cycleLoop(): LoopMode {
        loop = when (loop) { LoopMode.OFF -> LoopMode.PLAYLIST; LoopMode.PLAYLIST -> LoopMode.SONG; LoopMode.SONG -> LoopMode.OFF }
        return loop
    }

    /** Mark songs as removed from the queue. Returns how many changed. */
    fun skip(ids: Collection<String>): Int {
        var n = 0
        for (id in ids) if (id in songs && id !in skipped) { skipped.add(id); n++ }
        return n
    }

    fun unskip(ids: Collection<String>): Int {
        var n = 0
        for (id in ids) if (skipped.remove(id)) n++
        return n
    }

    /** Take songs out of the session. Returns true if the current song was one of them (caller must stop audio). */
    fun remove(ids: Collection<String>): Boolean {
        val gone = ids.toSet()
        val hadCurrent = current in gone
        if (hadCurrent) { current = null; positionMs = 0 }
        songs = songs.filter { it !in gone }.toMutableList()
        skipped.removeAll(gone)
        originalOrder = originalOrder.filter { it !in gone }.toMutableList()
        return hadCurrent
    }

    /** Back to a plain playlist order: no shuffle, no marks, nothing loaded. */
    fun reset(order: List<String>) {
        songs = order.toMutableList()
        skipped.clear()
        originalOrder = mutableListOf()
        shuffle = false
        loop = LoopMode.OFF
        current = null
        positionMs = 0
    }

    /** What the player should actually play: the session minus removed songs minus unplayable (missing) files. */
    fun queue(isPlayable: (String) -> Boolean): List<String> =
        songs.filter { it !in skipped && isPlayable(it) }
}
