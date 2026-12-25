# Kino — Android TV Clean UI

A clean, living-room-first **Android TV streaming interface** for playing **real videos from your TV folders, USB drives, and PC folders**, delivered as both a zero-dependency web app ([`index.html`](index.html)) and a native **Android TV APK** ([`android-tv/`](android-tv/)).

- **Live Web App (GitHub Pages)**: https://abdulgaffur621-design.github.io/Android-TV-clean-UI/
- **Android TV APK**: Auto-built on every push to `main` via [GitHub Actions](.github/workflows/build-apk.yml) and published under **Releases → `Kino-Android-TV.apk`**.

---

## Live Folder & Playback Features

- **Access TV & USB Folders Directly (Android TV APK)**
  - **Scan TV & USB Storage**: Automatically indexes videos across Android TV internal folders (`/Movies`, `/Download`, `/Videos`) and attached USB drives via `MediaStore` + direct storage scan.
  - **Pick TV Folder**: Select any custom folder or USB directory via Android's document tree picker (`ACTION_OPEN_DOCUMENT_TREE`).
  - **Embedded Local HTTP 206 Streamer**: Streams local & USB videos smoothly to the built-in `<video>` player with instant seeking, auto-generated video frame thumbnails, and automatic `.srt` → `.vtt` subtitle conversion.
- **Access PC Folders Directly (PC Browser)**
  - **Open PC Folder**: Pick any folder on your computer directly inside Chrome/Edge (`showDirectoryPicker`, with saved folder handle reconnection) or Firefox/Safari (`webkitdirectory`).
  - Extracts real video durations, generates real 16:9 poster frame thumbnails in-browser, and loads matching `.srt` / `.vtt` subtitles automatically.
- **Stream PC Folders to Your Android TV Over Wi‑Fi (`pc-media-server/`)**
  - Includes [`pc-media-server/kino_server.py`](pc-media-server/kino_server.py) (zero external Python dependencies) with one-click launchers for Windows (`start-windows.bat`) and macOS/Linux (`start-mac-linux.sh`).
  - Supports HTTP 206 Byte-Range seeking, automatic `.srt` → `.vtt` subtitle conversion, and automatic `ffmpeg` thumbnails/durations when installed.
- **Full D-Pad & TV Remote Navigation Everywhere**
  - Navigate **Home**, **Folders & PC** (`Sources`), **Search**, **Movies**, **TV Shows** (auto-groups multi-video folders into episode lists), **Watchlist**, **Settings**, **Detail Modal**, and the **Live `<video>` Player** completely via D-pad or keyboard.
- **Persistent State & Toggleable Demo Samples**
  - Watchlist, per-video resume timestamps, connected PC server URLs, and preferences (`Nav Sounds`, `High-Contrast Focus Ring`, `24-Hour Clock`, `Show Sample Demo Catalog`) persist in `localStorage`.

---

## Controls

| Action | Web Keyboard | Android TV Remote |
| :--- | :--- | :--- |
| Move focus / Seek (`-15s` / `+30s`) | `↑` `↓` `←` `→` | D-Pad Arrows / Rewind / FF |
| Select / Play / Pause / Toggle | `Enter` or `Space` | `OK` / `DPAD_CENTER` / `Play-Pause` |
| Back / Exit modal or player / Jump to Rail | `Esc` or `Backspace` | `Back` |
| Jump directly to Navigation Rail | `←` (left edge) / `Esc` | `Menu` / `Back` |
| Toggle Virtual TV Remote (browser only) | `R` | — |
| Mute / Unmute Navigation Sounds | `M` | — |

---

## How to Access Your Folders Live

### 1. On Your Android TV (TV & USB Folders)
1. Download **`Kino-Android-TV.apk`** from **Releases** and install on your TV:
   ```bash
   adb connect <TV_IP_ADDRESS>:5555
   adb install Kino-Android-TV.apk
   ```
2. Open **Kino TV** → choose **Scan TV & USB Storage** (or **Folders & PC** in the left rail) and grant video permission.

### 2. Stream a PC Folder to Your Android TV over Wi‑Fi
1. On your PC (same Wi‑Fi as your TV), run:
   - **Windows**: Double-click [`pc-media-server/start-windows.bat`](pc-media-server/start-windows.bat)
   - **macOS / Linux**: `./pc-media-server/start-mac-linux.sh /path/to/movies`
2. Note the printed URL (for example `http://192.168.1.25:8765`).
3. In **Kino TV** on your Android TV → **Folders & PC** → enter that URL and press **Connect**.

### 3. Open a PC Folder Directly in Your PC Browser
Open `index.html` (or https://abdulgaffur621-design.github.io/Android-TV-clean-UI/) in Chrome/Edge, click **Open PC Folder**, and choose any local folder.

---

## Project Structure

```text
Android-TV-clean-UI/
├── index.html                        # Self-contained Kino Android TV UI + HTML5 video & folder engine
├── pc-media-server/                  # Zero-dependency PC-to-TV Wi-Fi folder streaming server
│   ├── kino_server.py
│   ├── start-windows.bat
│   ├── start-mac-linux.sh
│   └── README.md
├── android-tv/                       # Native Android TV APK wrapper (Leanback + LocalMediaServer + SAF/MediaStore)
│   ├── app/
│   │   ├── build.gradle
│   │   └── src/main/
│   │       ├── AndroidManifest.xml
│   │       ├── java/com/kino/tv/
│   │       │   ├── MainActivity.java
│   │       │   ├── LocalMediaLibrary.java
│   │       │   └── LocalMediaServer.java
│   │       └── res/
│   └── gradlew
├── .github/workflows/build-apk.yml   # Automated APK build + GitHub Release workflow
├── README.md
├── .nojekyll
└── .gitignore
```
