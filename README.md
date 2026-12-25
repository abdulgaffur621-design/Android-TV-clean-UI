# Kino — Android TV Clean UI

A clean, living-room-first **Android TV streaming interface** delivered as a zero-dependency, self-contained web application (`index.html`). Built for smooth **D-pad / keyboard remote navigation**, crisp 16:9 widescreen curation, and instant startup on any browser, Android TV WebView, or GitHub Pages.

## Features

- **Full D-Pad & Keyboard Navigation Everywhere**
  - **Left Navigation Rail**: Expands on focus (`Home`, `Search`, `Movies`, `TV Shows`, `Watchlist`, `Settings`, and quick `Nav Sound` toggle). Pressing `←` from column 0 or `Esc` returns cleanly to the rail, and `→` restores your previous Home focus position.
  - **Hero Spotlight Carousel**: Featured 4K HDR showcase with `Play / Resume`, `More Info`, and `Watchlist` actions; press `→` past Watchlist to cycle featured spotlights.
  - **2D Grid Navigation**: Seamless `↑ ↓ ← →` navigation across `Search`, `Movies`, `TV Shows`, and `Watchlist`, including genre filter chips and dynamic grid column awareness.
  - **Detail Modal & Series Episodes**: D-pad navigable action bar (`Play / Resume`, `Watchlist`, `Restart`, `Back`) plus a multi-episode Season 1 selector for series.
  - **Interactive 4K Media Player**:
    - Seek `-15s` / `+30s` with `←` / `→`
    - Play/Pause with `Space` / `Enter`
    - Live synced multi-language closed captions (`English (CC)`, `Malayalam`, `Arabic`, `Off`)
    - Audio track switcher (`Dolby Atmos` / `5.1 Surround`) and `Next Ep` binge button for series
- **Persistent State (`localStorage`)**
  - Automatically saves your **Watchlist**, **Playback Progress & Active Episode**, and **TV Settings** (`Navigation Sound Effects`, `High-Contrast Focus Ring`, and `12h / 24h Clock`).
  - Includes a **Reset Watchlist & Playback History** option in Settings.
- **Built-in Virtual TV Remote & Web Audio Feedback**
  - Toggle the on-screen D-pad remote via the bottom-right **TV Remote** pill (or press `R`), with visual key-press feedback and synthesized Web Audio tick/select cues (toggle anytime with `M`).
- **100% Self-Contained & Offline-Ready**
  - All 8 catalog titles feature bespoke embedded 16:9 cinema artwork, inline SVG icons, and self-contained CSS — no build tools or external CDNs required.

## Controls

| Action | Keyboard / D-Pad |
| :--- | :--- |
| Move focus / Seek in player | `↑` `↓` `←` `→` |
| Select / Play / Pause / Toggle | `Enter` or `Space` |
| Back / Exit modal or player / Jump to Rail | `Esc` or `Backspace` |
| Toggle Virtual TV Remote | `R` |
| Mute / Unmute Navigation Sounds | `M` |

## Running Locally

Because `index.html` is completely self-contained, you can either open it directly in any modern browser or serve it over HTTP:

```bash
# Option 1: Open directly in your browser
open index.html

# Option 2: Serve locally with Python
python3 -m http.server 8080
```

Then visit `http://localhost:8080`.

## Project Structure

```text
Android-TV-clean-UI/
├── index.html   # Complete self-contained Kino Android TV Clean UI web app
├── README.md    # Documentation and controls reference
├── .nojekyll    # Enables clean static serving on GitHub Pages
└── .gitignore   # Standard ignore rules
```
