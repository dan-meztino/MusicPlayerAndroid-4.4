// Run on a computer (not part of the Android build):  see tools/core-tests/README.txt
import com.example.musicplayer4.core.*
import kotlin.random.Random

var passed = 0
val failed = mutableListOf<String>()
fun check(name: String, ok: Boolean) { if (ok) passed++ else { failed.add(name); println("FAIL: $name") } }
fun titles(lib: Library, ids: List<String>) = ids.map { lib.song(it)!!.title }

fun main() {
    val lib = Library()
    var saves = 0
    lib.onChange = { saves++ }
    val ids = mutableMapOf<String, String>()
    for ((i, n) in listOf("Alpha", "Bravo", "Charlie", "Delta", "Echo").withIndex())
        ids[n] = lib.addSong("$n.mp3", duration = (120 + i * 60).toDouble())
    lib.addTag(ids["Alpha"]!!, TagKind.ARTIST, "Zed"); lib.addTag(ids["Bravo"]!!, TagKind.ARTIST, "Abe")
    lib.addTag(ids["Charlie"]!!, TagKind.ARTIST, "Zed"); lib.addTag(ids["Alpha"]!!, TagKind.GENRE, "Rock")
    lib.addTag(ids["Delta"]!!, TagKind.GENRE, "Pop"); lib.setFavorite(ids["Echo"]!!, true)

    // ---- titles / paths / tags ----
    check("title defaults to file name", lib.song(ids["Alpha"])!!.title == "Alpha")
    check("duplicate tag refused", !lib.addTag(ids["Alpha"]!!, TagKind.ARTIST, "Zed"))
    check("artists sorted unique", lib.allTagValues(TagKind.ARTIST) == listOf("Abe", "Zed"))
    check("songs by tag case-insensitive", lib.songsByTag(TagKind.ARTIST, "zed").size == 2)

    // ---- batch saves once ----
    saves = 0
    lib.batch { for (id in ids.values) lib.setFavorite(id, false) }
    check("batch saves once", saves == 1)
    saves = 0
    try { lib.batch { lib.setFavorite(ids["Echo"]!!, true); throw IllegalStateException("x") } } catch (e: IllegalStateException) {}
    check("batch saves even when block throws", saves == 1)

    // ---- playlists ----
    check("create playlist", lib.createPlaylist("Mix", listOf("Alpha", "Bravo", "Charlie", "Delta").map { ids[it]!! }))
    check("duplicate playlist name refused", !lib.createPlaylist("Mix"))
    check("hidden = [Echo]", titles(lib, lib.hiddenSongs().map { it.id }) == listOf("Echo"))
    check("add songs counts only new", lib.addSongsToPlaylist("Mix", listOf(ids["Alpha"]!!, ids["Echo"]!!)) == 1)
    check("remove songs", lib.removeSongsFromPlaylist("Mix", listOf(ids["Echo"]!!)) == 1)
    lib.createPlaylist("Other"); lib.renamePlaylist("Other", "Other2")
    check("rename keeps position", lib.playlists.keys.toList() == listOf("Mix", "Other2"))
    check("duplicate playlist", lib.duplicatePlaylist("Mix", "Copy") && lib.playlist("Copy")!!.songIds.size == 4)

    // ---- sort: missing last in both directions ----
    val all = lib.allSongs()
    check("sort title reverse", titles(lib, lib.sortSongs(all, SortField.TITLE, true).map { it.id }) == listOf("Echo", "Delta", "Charlie", "Bravo", "Alpha"))
    check("artist sort asc missing last", titles(lib, lib.sortSongs(all, SortField.ARTIST, false).map { it.id }).take(3) == listOf("Bravo", "Alpha", "Charlie"))
    check("artist sort desc missing STILL last", titles(lib, lib.sortSongs(all, SortField.ARTIST, true).map { it.id }).takeLast(2).toSet() == setOf("Delta", "Echo"))
    check("duration sort", titles(lib, lib.sortSongs(all, SortField.DURATION, true).map { it.id }).first() == "Echo")

    // ---- multi filter ----
    check("filter artist", lib.filterSongs(all, Filters(artists = listOf("Zed"))).size == 2)
    check("filter artist AND genre", titles(lib, lib.filterSongs(all, Filters(artists = listOf("Zed"), genres = listOf("Rock"))).map { it.id }) == listOf("Alpha"))
    check("filter artist OR within kind", lib.filterSongs(all, Filters(artists = listOf("Zed", "Abe"))).size == 3)
    check("filter duration", lib.filterSongs(all, Filters(minSeconds = 150.0, maxSeconds = 270.0)).size == 2)
    check("filter favorites", lib.filterSongs(all, Filters(favoritesOnly = true)).size == 1)

    // ---- rename everywhere ----
    lib.addTag(ids["Bravo"]!!, TagKind.GENRE, "Rock")
    check("rename genre everywhere", lib.renameTagEverywhere(TagKind.GENRE, "Rock", "Metal") == 2 && "Rock" !in lib.allTagValues(TagKind.GENRE))
    lib.addTag(ids["Delta"]!!, TagKind.GENRE, "Metal")
    check("rename into existing value does not duplicate", lib.renameTagEverywhere(TagKind.GENRE, "Pop", "Metal") == 1 && lib.song(ids["Delta"])!!.genres == mutableListOf("Metal"))

    // ---- session: shuffle / restore ----
    val s = Session(Random(1)); val view = ViewState()
    view.source = Source.PlaylistSource("Mix"); s.playlist = "Mix"
    view.apply(lib, s, false)
    val plain = s.songs.toList()
    check("session = playlist order", plain == lib.playlist("Mix")!!.songIds)
    s.current = plain[1]
    s.toggleShuffle()
    check("shuffle keeps current first", s.shuffle && s.songs.first() == plain[1] && s.songs.toSet() == plain.toSet())
    s.toggleShuffle()
    check("unshuffle restores order", !s.shuffle && s.songs == plain)

    // ---- skip / queue ----
    check("skip counts", s.skip(listOf(plain[2], "nope")) == 1)
    check("queue excludes skipped", s.queue { true } == plain.filter { it != plain[2] })
    check("queue excludes missing files", s.queue { it != plain[0] } == plain.filter { it != plain[2] && it != plain[0] })
    check("unskip", s.unskip(listOf(plain[2])) == 1 && s.skipped.isEmpty())
    check("remove current reports it", s.remove(listOf(plain[1])) && s.current == null)
    check("loop cycles", listOf(s.cycleLoop(), s.cycleLoop(), s.cycleLoop()) == listOf(LoopMode.PLAYLIST, LoopMode.SONG, LoopMode.OFF))

    // ---- view pipeline ----
    val v = ViewState(); val s2 = Session(Random(2))
    v.source = Source.PlaylistSource("Mix"); v.apply(lib, s2, false)
    v.sortBy = SortField.TITLE; v.sortReverse = true; v.apply(lib, s2, true)
    check("pipeline sort reverse", titles(lib, s2.songs) == listOf("Delta", "Charlie", "Bravo", "Alpha"))
    v.filters = Filters(artists = listOf("Zed")); v.apply(lib, s2, true)
    check("pipeline filter+sort", titles(lib, s2.songs) == listOf("Charlie", "Alpha"))
    check("status text", v.statusText(s2).contains("Filter: Artist = Zed") && v.statusText(s2).contains("Sort: Title ↓"))
    check("cannot reorder while filtered", !v.canReorder(s2))
    v.source = Source.Tag(TagKind.ARTIST, "Zed"); v.apply(lib, s2, false)
    check("filter+sort persist across source", titles(lib, s2.songs) == listOf("Charlie", "Alpha"))
    s2.skip(listOf(s2.songs[0])); v.apply(lib, s2, true)
    check("keepSkipped keeps marks", s2.skipped.size == 1)
    v.apply(lib, s2, false); check("new source drops marks", s2.skipped.isEmpty())
    v.filters = Filters(); v.sortBy = null; v.apply(lib, s2, true)
    check("clear filter+sort restores source order", titles(lib, s2.songs) == listOf("Alpha", "Charlie"))
    s2.toggleShuffle(); v.sortBy = SortField.TITLE; v.apply(lib, s2, true)
    check("sort cancels shuffle", !s2.shuffle)
    s2.toggleShuffle(); v.onShuffleChanged(s2); check("shuffle clears sort", v.sortBy == null)
    s2.toggleShuffle()
    v.filters = Filters(favoritesOnly = true); s2.toggleShuffle(); v.apply(lib, s2, true)
    check("filter does NOT cancel shuffle", s2.shuffle)
    v.filters = Filters(); v.apply(lib, s2, true)
    check("shuffled session keeps all songs after un-filtering", s2.songs.toSet() == setOf(ids["Alpha"]!!, ids["Charlie"]!!))
    v.source = Source.PlaylistSource("Mix"); lib.deletePlaylist("Mix")
    check("deleted playlist falls back to All", v.reload(lib, s2) && v.source == Source.All)
    check("hidden songs view", run { v.source = Source.Hidden; v.baseSongs(lib).size == 1 })

    // ---- set playlist order / move ----
    lib.setPlaylistOrder("Copy", listOf("Delta", "Charlie", "Bravo", "Alpha").map { ids[it]!! })
    check("set default order", titles(lib, lib.playlist("Copy")!!.songIds) == listOf("Delta", "Charlie", "Bravo", "Alpha"))
    lib.moveSong("Copy", 0, 3); check("move song", titles(lib, lib.playlist("Copy")!!.songIds).last() == "Delta")

    // ---- remove song from library cleans playlists ----
    lib.removeSong(ids["Alpha"]!!); check("remove song cleans playlists", ids["Alpha"]!! !in lib.playlist("Copy")!!.songIds)

    // ---- search ----
    val lib2 = Library()
    val a = lib2.addSong("Comfortably Numb.mp3", artists = listOf("Pink Floyd"), genres = listOf("Rock"))
    lib2.addSong("Another Brick.mp3", artists = listOf("Pink Floyd"), albums = listOf("The Wall"))
    lib2.createPlaylist("Road Trip", listOf(a))
    check("search exact-ish", Search.search(lib2, "comfort").songs.firstOrNull()?.id == a)
    check("search typo", Search.search(lib2, "comfortbly").songs.isNotEmpty())
    check("search artist typo + sub songs", Search.search(lib2, "pink flod").artists.firstOrNull()?.songs?.size == 2)
    check("search playlist", Search.search(lib2, "road").playlists == listOf("Road Trip"))
    check("search genre", Search.search(lib2, "rock").genres.size == 1)
    check("search junk", Search.search(lib2, "zzzzqq").isEmpty)
    check("scores ordered", Search.score("a", "a") > Search.score("a", "abc") && Search.score("a", "abc") > Search.score("a", "bab"))

    // ---- missing-field filter + "missing first" sort ----
    val lib3 = Library()
    val full = lib3.addSong("Full.mp3"); val noAlbum = lib3.addSong("NoAlbum.mp3"); val bare = lib3.addSong("Bare.mp3")
    lib3.addTag(full, TagKind.ARTIST, "Ann"); lib3.addTag(full, TagKind.ALBUM, "One"); lib3.addTag(full, TagKind.GENRE, "Pop")
    lib3.addTag(noAlbum, TagKind.ARTIST, "Ann"); lib3.addTag(noAlbum, TagKind.GENRE, "Pop")
    fun names(f: Filters) = lib3.filterSongs(lib3.allSongs(), f).map { it.title }.sorted()
    check("filter: no album", names(Filters(missing = setOf(TagKind.ALBUM))) == listOf("Bare", "NoAlbum"))
    check("filter: no artist", names(Filters(missing = setOf(TagKind.ARTIST))) == listOf("Bare"))
    check("filter: no genre", names(Filters(missing = setOf(TagKind.GENRE))) == listOf("Bare"))
    check("filter: no artist AND no album", names(Filters(missing = setOf(TagKind.ARTIST, TagKind.ALBUM))) == listOf("Bare"))
    check("filter: album value OR no album", names(Filters(albums = listOf("One"), missing = setOf(TagKind.ALBUM))) == listOf("Bare", "Full", "NoAlbum"))
    check("filter: missing makes filter active", Filters(missing = setOf(TagKind.GENRE)).isActive && !Filters().isActive)
    val byAlbum = lib3.sortSongs(lib3.allSongs(), SortField.ALBUM, false)
    check("sort: missing last by default", byAlbum.first().title == "Full")
    check("sort: missing last when reversed", lib3.sortSongs(lib3.allSongs(), SortField.ALBUM, true).first().title == "Full")
    check("sort: missing first", lib3.sortSongs(lib3.allSongs(), SortField.ALBUM, false, missingFirst = true).last().title == "Full")

    // ---- importing the Windows library + path conversion ----
    check("strip artist: dash", PathTools.stripArtistPrefix("Queen - Bohemian Rhapsody", listOf("Queen")) == "Bohemian Rhapsody")
    check("strip artist: en dash, case", PathTools.stripArtistPrefix("queen \u2013 Radio Ga Ga", listOf("Queen")) == "Radio Ga Ga")
    check("strip artist: other artist untouched", PathTools.stripArtistPrefix("Queen - X", listOf("ABBA")) == "Queen - X")
    check("strip artist: name only untouched", PathTools.stripArtistPrefix("Queen", listOf("Queen")) == "Queen")
    check("strip artist: no dash untouched", PathTools.stripArtistPrefix("Queenie Song", listOf("Queen")) == "Queenie Song")
    check("add artist", PathTools.addArtistPrefix("Radio Ga Ga", listOf("Queen")) == "Queen - Radio Ga Ga")
    check("add artist: already there", PathTools.addArtistPrefix("Queen - Radio Ga Ga", listOf("Queen")) == "Queen - Radio Ga Ga")
    check("add artist: no artist", PathTools.addArtistPrefix("Radio Ga Ga", emptyList()) == "Radio Ga Ga")
    check("path: plain", PathTools.toRelative("Song.mp3") == "Song.mp3")
    check("path: backslash sub-folder", PathTools.toRelative("My List\\Song.mp3") == "My List/Song.mp3")
    check("path: absolute inside a Music folder", PathTools.toRelative("C:\\Users\\dan\\App\\Music\\Sub\\Song.mp3") == "Sub/Song.mp3")
    check("path: absolute elsewhere -> file name", PathTools.toRelative("D:\\Other\\x.mp3") == "x.mp3")
    check("path: unix absolute", PathTools.toRelative("/storage/emulated/0/Music/a.mp3") == "a.mp3")
    check("safe file name", PathTools.safeFileName("AC/DC: Back?") == "AC_DC_ Back_" && PathTools.safeFileName("...") == "Untitled")

    val phone = Library()
    val keep = phone.addSong("Keep.mp3"); phone.addTag(keep, TagKind.ARTIST, "Ann"); phone.createPlaylist("Mine", listOf(keep))
    val win = Library()
    win.songs["w1"] = Song("w1", "Keep", "Keep.mp3", 10.0, mutableListOf("Bob"), mutableListOf(), mutableListOf(), true)     // same file as the phone's
    win.songs["w2"] = Song("w2", "Sub Song", "Sub\\Sub Song.mp3", 20.0, mutableListOf("Cy"))
    win.songs["w3"] = Song("w3", "Other", "C:\\x\\Music\\Other.mp3", 30.0)
    win.playlists["Mine"] = Playlist("Mine", mutableListOf("w1", "w2"))
    win.playlists["Win list"] = Playlist("Win list", mutableListOf("w3", "w2"))
    var writes = 0; phone.onChange = { writes++ }
    val sum = phone.importFrom(win, replace = false) { PathTools.toRelative(it) }
    check("import: counts", sum.songsAdded == 2 && sum.songsMatched == 1 && sum.playlistsAdded == 1 && sum.playlistsMerged == 1)
    check("import: saved once", writes == 1)
    check("import: same file not duplicated", phone.songs.values.count { it.path == "Keep.mp3" } == 1)
    check("import: tags merged, favorite kept", phone.song(keep)!!.artists == listOf("Ann", "Bob") && phone.song(keep)!!.favorite)
    check("import: ids and paths", phone.song("w2")?.path == "Sub/Sub Song.mp3" && phone.song("w3")?.path == "Other.mp3")
    check("import: playlist merged", phone.playlist("Mine")!!.songIds == listOf(keep, "w2"))
    check("import: new playlist linked", phone.playlist("Win list")!!.songIds == listOf("w3", "w2"))
    val sum2 = phone.importFrom(win, replace = false) { PathTools.toRelative(it) }
    check("import twice adds nothing", sum2.songsAdded == 0 && sum2.songsMatched == 3 && phone.songs.size == 3)
    phone.importFrom(win, replace = true) { PathTools.toRelative(it) }
    check("import replace", phone.songs.size == 3 && !phone.songs.containsKey(keep) && phone.playlists.keys.toSet() == setOf("Mine", "Win list"))

    println("\n$passed passed, ${failed.size} failed")
    if (failed.isNotEmpty()) kotlin.system.exitProcess(1)
}
