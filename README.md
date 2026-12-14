# PhotoCast TV

An Android TV / Google TV app that plays a full-screen photo slideshow from **USB drives, local folders, and Windows PC shared folders over Wi-Fi**, while playing **YouTube music videos or playlists** in a movable corner player.

## Features
- **Unified Collective Library**: Add multiple USB, local, and PC Wi-Fi folders — every main folder and all subfolders are scanned recursively into one combined library.
- **3 Play Modes**:
  - **Random Mix (Default)**: Picks from a random subfolder each time so smaller folders aren't drowned out by huge folders, with no recent repeats.
  - **Shuffle**: Plays every photo across all enabled folders once, then reshuffles.
  - **Sequential**: Folder by folder in sorted order.
- **Saved Photo Cache**: Instant startup for thousands of photos, with source checkboxes and optional startup rescan.
- **Display & Comfort**: Fade / Slide / Slow Zoom transitions, Fit (with Ambient Blurred Backdrop) or Fill, Clock & File Name overlays, Night Auto-Dim, Sleep Timer, Boot Auto-Start, and Android TV Screensaver (`DreamService`).
- **YouTube Background Music**:
  - Corner mini-player (4 movable corners, remote Play/Pause/Next/Move shortcuts).
  - **Phone Link Sender (QR Code)**: Paste YouTube links, control playback, or enter PC SMB details from your phone.
  - **TV-Remote Music Hub**: Saved favorites, starter moods, Voice Mic search, optional YouTube Data API v3 search, and built-in **Browse YouTube with Remote** picker.
- **Encrypted Storage**: PC SMB passwords and API keys are stored via `EncryptedSharedPreferences`.

---

## How to Upload to GitHub & Build in the Cloud

1. Create a free account at [github.com](https://github.com) and create a **New Repository** (for example, `photocast-tv`, Public).
2. Upload this entire `TV App` folder:
   - **Easiest (No tools needed)**: On your new GitHub repo page, click **uploading an existing file**, drag-and-drop all files and folders inside `c:\Users\786\Downloads\TV App` (make sure `.github` is included! In Windows File Explorer, turn on *View -> Show -> Hidden items* so `.github` is visible when dragging), and click **Commit changes**.
   - **Or via GitHub Desktop**: Install [GitHub Desktop](https://desktop.github.com), choose *File -> Add local repository*, select `c:\Users\786\Downloads\TV App`, and click **Publish repository**.
3. Go to the **Actions** tab in your GitHub repository. The **Build PhotoCast TV APK** workflow will run automatically (~3–5 minutes).
4. Once finished, go to **Releases** on the right side of your GitHub repository — you will see **PhotoCast TV (Latest Build)** with `PhotoCastTV.apk`!

---

## How to Download & Install on Your Android TV

Your permanent direct APK link will be:
```text
https://github.com/<YOUR-USERNAME>/<YOUR-REPO>/releases/latest/download/PhotoCastTV.apk
```
*(Tip: You can also turn on **Settings -> Pages -> Deploy from branch `main` / `/docs`** in GitHub to get a clean TV-friendly download page at `https://<YOUR-USERNAME>.github.io/<YOUR-REPO>/`!)*

On your Android TV:
1. Open the **Downloader** app (free on Google Play Store) or your TV web browser.
2. Enter your direct `.apk` link (or your `github.io` page link).
3. When Android TV asks, allow **Install unknown apps** for Downloader / your browser.
4. Click **Install** and open **PhotoCast TV**!

---

## Remote Controls During Slideshow
- **Left / Right**: Previous / Next photo
- **OK / Center / Up / Down / Menu**: Open Quick Control Bar (Pause, Play Mode, Fit/Fill, Hide This Photo, Music controls, Sources, Music Hub, Phone QR, Settings)
- **Media Play/Pause**: Play / Pause music
- **Media Next**: Next song / track
- **Back**: Close Quick Bar or return to Slideshow
