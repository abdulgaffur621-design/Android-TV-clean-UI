# Kino — Android TV Clean UI

A clean, living-room-first **Android TV streaming interface** delivered as a zero-dependency, self-contained web application ([`index.html`](index.html)) **and** an installable **Android TV APK** wrapper ([`android-tv/`](android-tv/)). Built for smooth **D-pad / TV remote navigation**, crisp 16:9 widescreen curation, and instant startup on any browser, Android TV device, or GitHub Pages.

- **Live Web App (GitHub Pages)**: https://abdulgaffur621-design.github.io/Android-TV-clean-UI/
- **Android TV APK**: Auto-built on every push to `main` via [GitHub Actions](.github/workflows/build-apk.yml) and published under **Releases → `Kino-Android-TV.apk`** (and workflow artifacts).

---

## Features

- **Full D-Pad & TV Remote Navigation Everywhere**
  - **Left Navigation Rail**: Expands on focus (`Home`, `Search`, `Movies`, `TV Shows`, `Watchlist`, `Settings`, and quick `Nav Sound` toggle). Pressing `←` from column 0 or `Esc`/`Back` returns to the rail, and `→` restores your previous Home focus position.
  - **Hero Spotlight Carousel**: Featured 4K HDR showcase with `Play / Resume`, `More Info`, and `Watchlist` actions; press `→` past Watchlist to cycle featured spotlights.
  - **2D Grid Navigation**: Seamless `↑ ↓ ← →` navigation across `Search`, `Movies`, `TV Shows`, and `Watchlist`, including dynamic genre filter chips and responsive grid column tracking.
  - **Detail Modal & Series Episodes**: D-pad navigable action bar (`Play / Resume`, `Watchlist`, `Restart`, `Back`) plus a multi-episode Season 1 selector for series.
  - **Interactive 4K Media Player**:
    - Seek `-15s` / `+30s` with `←` / `→` (or media rewind/fast-forward keys)
    - Play/Pause with `Space` / `Enter` / `OK` / `Play-Pause`
    - Live synced multi-language closed captions (`English (CC)`, `Malayalam`, `Arabic`, `Off`)
    - Audio track switcher (`Dolby Atmos` / `5.1 Surround`) and `Next Ep` binge button for series
- **Persistent State (`localStorage`)**
  - Automatically saves your **Watchlist**, **Playback Progress & Active Episode**, and **TV Settings** (`Navigation Sound Effects`, `High-Contrast Focus Ring`, and `12h / 24h Clock`), with a **Reset Watchlist & Playback History** control in Settings.
- **Built-in Virtual TV Remote & Web Audio Feedback**
  - In web browsers, toggle the on-screen D-pad remote via **TV Remote** (or press `R`) with live key feedback and Web Audio tick/select cues (`M` to mute). Inside the native Android TV APK, the redundant on-screen remote dock automatically hides so your physical TV remote takes center stage.
- **100% Self-Contained & Offline-Ready**
  - All 8 catalog titles feature bespoke embedded 16:9 cinema artwork, inline SVG icons, and self-contained CSS—zero runtime CDN or build dependencies.

---

## Controls

| Action | Web Keyboard | Android TV Remote |
| :--- | :--- | :--- |
| Move focus / Seek in player | `↑` `↓` `←` `→` | D-Pad Arrows |
| Select / Play / Pause / Toggle | `Enter` or `Space` | `OK` / `DPAD_CENTER` / `Play-Pause` |
| Back / Exit modal or player / Jump to Rail | `Esc` or `Backspace` | `Back` |
| Jump directly to Navigation Rail | `←` (left edge) / `Esc` | `Menu` / `Back` |
| Toggle Virtual TV Remote (browser only) | `R` | — |
| Mute / Unmute Navigation Sounds | `M` | — |

---

## Install & Use the Android TV APK

### 1. Download (or Build) the APK
- **From GitHub Releases (easiest)**: Open **Releases** in this repository and download **`Kino-Android-TV.apk`** (auto-built by GitHub Actions).
- **Build locally from source**:
  ```bash
  cd android-tv
  ./gradlew assembleRelease
  ```
  Output APK: `android-tv/app/build/outputs/apk/release/app-release.apk`

### 2. Sideload onto Your Android TV / Google TV
1. On your TV, go to **Settings → System → About → Android TV OS build** and press **OK** 7 times to enable **Developer options**.
2. Open **Settings → System → Developer options** and enable **USB debugging** (or **Network debugging**).
3. Install over Wi‑Fi using ADB from your computer (find your TV IP in **Settings → Network & Internet**):
   ```bash
   adb connect <TV_IP_ADDRESS>:5555
   adb install Kino-Android-TV.apk
   ```
   *(Alternatively, copy `Kino-Android-TV.apk` to a USB drive and open it on the TV with a file manager app after allowing "Install unknown apps".)*
4. Open **Kino TV** from your Android TV **Apps** row and control everything with your TV remote.

---

## Run the Web App Locally

```bash
# Option 1: Open directly in any browser
open index.html

# Option 2: Serve locally with Python
python3 -m http.server 8080
```

Then visit `http://localhost:8080`.

---

## Project Structure

```text
Android-TV-clean-UI/
├── index.html                        # Self-contained Kino Android TV Clean UI web app
├── android-tv/                       # Native Android TV WebView wrapper (Leanback launcher + D-pad bridge)
│   ├── app/
│   │   ├── build.gradle              # Bundles root index.html automatically into Android assets
│   │   └── src/main/
│   │       ├── AndroidManifest.xml   # LEANBACK_LAUNCHER, banner, and TV manifest configuration
│   │       ├── java/com/kino/tv/MainActivity.java
│   │       └── res/                  # TV launcher banner (320x180) and mipmap app icons
│   ├── build.gradle
│   ├── settings.gradle
│   └── gradlew
├── .github/workflows/build-apk.yml   # Automated APK build + GitHub Release workflow
├── README.md                         # Documentation and controls reference
├── .nojekyll                         # Clean static serving on GitHub Pages
└── .gitignore                        # Ignores OS and Gradle build artifacts
```
