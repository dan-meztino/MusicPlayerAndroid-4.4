// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                   ID3  (writes MP3 tags)
// ════════════════════════════════════════════════════════════════════════════════════════════════
// Android has no built-in way to WRITE tags into audio files, so this is a small ID3v2.3 writer for MP3.
// Pure Kotlin / java.io only (no Android), so it is tested on a computer.
//
//   * Title / artist / album / genre frames (TIT2 / TPE1 / TALB / TCON) are written as UTF-16 text.
//   * Several values are joined with ";"  (the app splits on ";" when it reads tags back).
//   * Existing ID3v2.3 tags keep every OTHER frame (cover art, year, comments ...).
//   * Existing ID3v2.4 tags keep only the cover art (APIC); ID3v2.2 and unusual tags are replaced.
//   * The audio itself is copied byte for byte. An old ID3v1 tag at the end is left alone.
// Other formats (m4a, flac, ogg ...) are NOT supported: [isMp3] tells the caller to skip them.

package com.example.musicplayer4.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile

object Id3 {

    /** The values to store. Empty lists / blank title mean "no such frame". */
    data class Fields(val title: String, val artists: List<String>, val albums: List<String>, val genres: List<String>)

    private val OURS = setOf("TIT2", "TPE1", "TALB", "TCON")           // frames we replace

    /** Does the file start like an MP3 (an ID3 tag or an MPEG frame)? */
    fun isMp3(file: File): Boolean = try {
        file.inputStream().use { input ->
            val h = ByteArray(3); val n = input.read(h)
            n >= 2 && ((h[0] == 'I'.code.toByte() && h[1] == 'D'.code.toByte() && n == 3 && h[2] == '3'.code.toByte()) ||
                (h[0] == 0xFF.toByte() && (h[1].toInt() and 0xE0) == 0xE0))
        }
    } catch (_: Exception) { false }

    // ───────────────────────────────── helpers ─────────────────────────────────

    private fun syncsafe(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0x7F) shl 21) or ((b[at + 1].toInt() and 0x7F) shl 14) or
            ((b[at + 2].toInt() and 0x7F) shl 7) or (b[at + 3].toInt() and 0x7F)

    private fun bigEndian(b: ByteArray, at: Int): Int =
        ((b[at].toInt() and 0xFF) shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or
            ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)

    private fun putBigEndian(out: ByteArrayOutputStream, v: Int) {
        out.write(v ushr 24); out.write(v ushr 16); out.write(v ushr 8); out.write(v)
    }

    private fun syncsafeBytes(v: Int) = byteArrayOf(((v shr 21) and 0x7F).toByte(), ((v shr 14) and 0x7F).toByte(), ((v shr 7) and 0x7F).toByte(), (v and 0x7F).toByte())

    /** A text frame: encoding 1 (UTF-16 with BOM), "FF FE" + UTF-16LE, ending in a terminator. */
    private fun textFrame(id: String, text: String): ByteArray {
        val body = ByteArrayOutputStream()
        body.write(1)                                                    // encoding: UTF-16 with BOM
        body.write(0xFF); body.write(0xFE)
        body.write(text.toByteArray(Charsets.UTF_16LE))
        body.write(0); body.write(0)
        val frame = ByteArrayOutputStream()
        frame.write(id.toByteArray(Charsets.ISO_8859_1))
        putBigEndian(frame, body.size())                                 // v2.3 sizes are plain big-endian
        frame.write(0); frame.write(0)                                   // flags
        frame.write(body.toByteArray())
        return frame.toByteArray()
    }

    /** What an existing tag told us: where the audio starts, and the frames worth keeping (already in v2.3 layout). */
    private class OldTag(val audioStart: Long, val keptFrames: ByteArray)

    private val NONE = ByteArray(0)

    private fun readOldTag(file: File): OldTag {
        RandomAccessFile(file, "r").use { raf ->
            if (raf.length() < 10) return OldTag(0, NONE)
            val head = ByteArray(10); raf.readFully(head)
            if (!(head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte())) return OldTag(0, NONE)

            val major = head[3].toInt()
            val flags = head[5].toInt() and 0xFF
            val size = syncsafe(head, 6)
            val footer = if (major == 4 && (flags and 0x10) != 0) 10 else 0
            val audioStart = minOf(10L + size + footer, raf.length())
            if (major !in 3..4 || (flags and 0x80) != 0 || (flags and 0x40) != 0) return OldTag(audioStart, NONE)  // v2.2, unsynchronised, extended header: replace
            if (10L + size > raf.length()) return OldTag(audioStart, NONE)                                           // damaged

            val body = ByteArray(size); raf.readFully(body)
            val kept = ByteArrayOutputStream()
            var pos = 0
            while (pos + 10 <= body.size) {
                if (body[pos].toInt() == 0) break                                // padding: no more frames
                val id = String(body, pos, 4, Charsets.ISO_8859_1)
                if (!id.all { it in 'A'..'Z' || it in '0'..'9' }) break
                val length = if (major == 4) syncsafe(body, pos + 4) else bigEndian(body, pos + 4)
                val end = pos + 10 + length
                if (length < 0 || end > body.size) break
                if (id !in OURS) {
                    if (major == 3) {
                        kept.write(body, pos, 10 + length)                       // v2.3: copy the frame exactly
                    } else if (id == "APIC" && body[pos + 8].toInt() == 0 && body[pos + 9].toInt() == 0) {
                        kept.write(body, pos, 4); putBigEndian(kept, length)     // v2.4: only plain cover art, re-sized for v2.3
                        kept.write(0); kept.write(0); kept.write(body, pos + 10, length)
                    }
                }
                pos = end
            }
            return OldTag(audioStart, kept.toByteArray())
        }
    }

    // ───────────────────────────────── writing ─────────────────────────────────

    /**
     * Write [src] to [dest] with title / artist / album / genre replaced by [fields].
     * [src] is not changed; the caller swaps [dest] in when it succeeded.
     */
    fun writeTags(src: File, dest: File, fields: Fields) {
        val old = readOldTag(src)
        val frames = ByteArrayOutputStream()
        if (fields.title.isNotBlank()) frames.write(textFrame("TIT2", fields.title))
        if (fields.artists.isNotEmpty()) frames.write(textFrame("TPE1", fields.artists.joinToString(";")))
        if (fields.albums.isNotEmpty()) frames.write(textFrame("TALB", fields.albums.joinToString(";")))
        if (fields.genres.isNotEmpty()) frames.write(textFrame("TCON", fields.genres.joinToString(";")))
        frames.write(old.keptFrames)
        val body = frames.toByteArray()

        dest.outputStream().buffered().use { out ->
            out.write("ID3".toByteArray(Charsets.ISO_8859_1))
            out.write(3); out.write(0); out.write(0)                             // ID3v2.3.0, no flags
            out.write(syncsafeBytes(body.size))
            out.write(body)
            RandomAccessFile(src, "r").use { raf ->                              // the audio, byte for byte
                raf.seek(old.audioStart)
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = raf.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                }
            }
        }
    }
}
