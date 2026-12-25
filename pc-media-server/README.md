# Kino PC Media Server

Stream any video folder on your Windows, macOS, or Linux PC directly to **Kino TV** on your Android TV (or any browser on your local Wi-Fi) with zero external Python packages required.

## Quick Start

### Windows
Double-click `start-windows.bat` (or drag & drop your Movies folder onto it), pick your video folder, and note the printed URL (for example `http://192.168.1.25:8765`).

### macOS / Linux
```bash
chmod +x start-mac-linux.sh
./start-mac-linux.sh /path/to/your/movies
```
Or run directly with Python 3:
```bash
python3 kino_server.py /path/to/your/movies
```

## Connecting from Android TV
1. Make sure your PC and Android TV are on the same Wi-Fi network.
2. Open **Kino TV** on your Android TV → select **Sources** in the left rail.
3. Enter the printed URL (e.g. `http://192.168.1.25:8765`) and choose **Connect**.
4. Your PC folders and video files appear immediately on Home, Search, and Movies with instant seeking and `.srt`/`.vtt` subtitles.

> Tip: If `ffmpeg` / `ffprobe` are installed on your PC, Kino PC Media Server also automatically extracts video durations and 16:9 poster thumbnails. Without them, everything still streams and plays cleanly using your browser/TV player metadata.
