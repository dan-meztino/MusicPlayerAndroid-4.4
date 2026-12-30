# Music Player 4 — Android

Android version of the MusicPlayer4 desktop app. Native Kotlin + Jetpack Compose, Media3 ExoPlayer, youtubedl-android.
Built in the cloud by GitHub Actions — no Android Studio needed. See `GITHUB_AND_PHONE_GUIDE.md`.

## Same as desktop
Library (All / Favorites / Hidden / by artist, album, genre), playlists with a saved session each (order, shuffle, loop,
removed-from-queue marks, position), sort / filter (sort cancels shuffle, filter doesn't), fuzzy search, multi-select
actions, tags, favorites, relink missing songs, YouTube song / playlist download, background playback with notification.

## Different on a phone
* No writing tags INTO the audio files (tags live in the app's library).
* No volume slider (use the phone's buttons).
* No drag-and-drop: select a song in a plain playlist and use "Move up / Move down" in the ⋮ menu of the selection bar.
* Desktop menus became the ⋮ sheet at the top right.

## Folder layout
* `core/`     pure Kotlin logic (no Android) — tested with `tools/core-tests` (89 checks)
* `data/`     Storage (JSON files) and FileTools (file copy / tags / duration)
* `player/`   PlaybackService (ExoPlayer) and Downloader (yt-dlp)
* `ui/`       view model, screens, dialogs, and `actions/` (the controllers)

## Where things are stored
Both folders are visible over USB:
* `Android/data/com.example.musicplayer4/files/data/`  – `library.json`, `settings.json`, `sessions.json`
* `Android/data/com.example.musicplayer4/files/Music/` – the audio files

**Copying files into `Music` does NOT add them to the library.** Only the import functions add songs.
`library.json` uses the same fields as the Windows app. `sessions.json` is NOT compatible and is never imported.

## Moving from Windows
1. Copy the Windows app folder (the one holding `data` and `Music`) to the phone, anywhere (e.g. Downloads).
2. Menu > **Data > Import from Windows (library + music)…** and pick that folder (or just its `data` folder).
3. Choose Merge or Replace. Audio is copied, tags/favorites/playlists are merged, paths are converted.

Other data tools (Menu > Data): show the folders, try to open them in Files, export the three JSON files.

## Features added in this version
* Sort/filter: **Missing first**, and **No artist / No album / No genre** chips.
* Pin artists/albums (Menu > Library > Pin…) – they appear at the top of the drawer.
* Artist / album / genre entry: pick an existing value or type a new one.
* Menu > **Library** is laid out like the desktop menu: Refresh, Repair ▸, folders, Import/Export data and music, **Update metadata ▸** (remove artist from titles, rename files from titles, add artist to filenames, write metadata to files, update files from library), Rename artist/genre/album, import/remove songs, Clear library. Tags can only be written into MP3 files on Android. "Change library location / data folder" do not exist on Android (the folders are fixed).
* Next always advances, even in song-loop mode (same as desktop).
* Faster: background save, background missing-file scan, no disk access while scrolling.

## Status
The `core` package is compiled and tested. The Android layer (UI, service, downloader) was written without being able to
compile it, so the first GitHub build may show errors — paste the red error text back and it gets fixed.
