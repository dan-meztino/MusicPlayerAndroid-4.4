# Step by step: GitHub → APK → your phone

## A. Put the project on GitHub
1. Go to github.com and sign in (or create a free account).
2. Click **+** (top right) → **New repository**. Name it `MusicPlayer4Android`, leave it **Public** (free build minutes are unlimited on public repos), click **Create repository**.
3. Unzip `MusicPlayer4Android.zip` on your computer. Open the unzipped folder: you should directly see `app`, `build.gradle.kts`, `settings.gradle.kts`…
4. On the new repo page click **uploading an existing file**. Drag in EVERYTHING from inside that folder (select all, drag). The files must land in the repo ROOT, not inside an extra folder.
5. Click **Commit changes**.

## B. Make sure the hidden workflow file arrived
Browsers often skip folders that start with a dot (`.github`).
1. In your repo, look for the folder `.github/workflows` with `build.yml`. If it is there, go to part C.
2. If not: **Add file → Create new file**. In the name box type `.github/workflows/build.yml` (typing the slashes makes the folders).
3. Open `build.yml.copy.txt` from the zip, copy ALL of it, paste it into the big box, click **Commit changes**.

## C. Build the APK
1. Click the **Actions** tab. (If asked, click "I understand my workflows, enable them".)
2. The build starts by itself after your commit. Or: click **Build APK** on the left → **Run workflow** → **Run workflow**.
3. Wait ~5–10 minutes (first time is slowest). A green ✓ means success; a red ✗ means an error.
4. **If red:** click the run → click **build** → click the red step (usually "Build debug APK") → copy the error lines and send them to me.

## D. Download it to your phone
1. On your PHONE, open github.com in the browser, sign in, open the repo → **Actions** → the green run.
2. Scroll down to **Artifacts** and tap **MusicPlayer4-apk**. It downloads a ZIP.
3. Open the ZIP with your Files app (tap it → Extract). Inside is `app-debug.apk`.
   (Easier alternative: download on the computer, unzip, send the .apk to the phone by USB / Drive / email.)
4. Tap `app-debug.apk`. Android asks to allow installs from this source — **Settings → allow** — go back and tap **Install**.
   If Play Protect warns, choose **Install anyway** (it's your own unsigned debug app).
5. Open **Music Player**. Tap **Allow** for notifications.

## E. Add music
* Easy: ⋮ menu → **Library → Import audio files…** (or "Import a folder as a playlist…").
* From Windows: ⋮ → **Data → Import from Windows (library + music)…** (see README). Copying files over USB alone does not add them; use an import function.
* YouTube: ⋮ → **YouTube → Download a song…** and paste a link. If it fails, first run ⋮ → **YouTube → Update yt-dlp**, then retry.

## F. Updating later
Change files in the repo (GitHub: open file → pencil icon → commit). Actions rebuilds; download the new APK and install over the old one — your library is kept. If Android refuses ("conflicts"), uninstall first (that erases the app's library).
