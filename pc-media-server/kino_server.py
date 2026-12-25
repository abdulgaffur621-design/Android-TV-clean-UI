#!/usr/bin/env python3
"""Kino PC Media Server — stream local PC video folders to Kino Android TV or any browser."""

import argparse
import hashlib
import mimetypes
import os
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import unquote

VIDEO_EXTS = {'.mp4', '.mkv', '.webm', '.mov', '.m4v', '.avi', '.ts', '.3gp'}
SUB_EXTS = {'.srt', '.vtt'}
SRT_TIME_RE = re.compile(r'(\d{2}:\d{2}:\d{2}),(\d{3})')
RANGE_RE = re.compile(r'bytes=(\d*)-(\d*)')

CUSTOM_MIMES = {
    '.mp4': 'video/mp4',
    '.m4v': 'video/mp4',
    '.webm': 'video/webm',
    '.mkv': 'video/x-matroska',
    '.mov': 'video/quicktime',
    '.avi': 'video/x-msvideo',
    '.ts': 'video/mp2t',
    '.3gp': 'video/3gpp',
}


def get_lan_ip() -> str:
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(('8.8.8.8', 80))
            return s.getsockname()[0]
    except OSError:
        try:
            return socket.gethostbyname(socket.gethostname())
        except OSError:
            return '127.0.0.1'


def clean_title(filename: str) -> str:
    stem = Path(filename).stem
    return re.sub(r'\s+', ' ', stem.replace('_', ' ').replace('.', ' ')).strip()


def resolve_mime(path: Path) -> str:
    ext = path.suffix.lower()
    if ext in CUSTOM_MIMES:
        return CUSTOM_MIMES[ext]
    guessed, _ = mimetypes.guess_type(str(path))
    return guessed or 'application/octet-stream'


def srt_to_vtt(raw_bytes: bytes) -> bytes:
    for enc in ('utf-8-sig', 'utf-8', 'cp1252', 'latin-1'):
        try:
            text = raw_bytes.decode(enc)
            break
        except UnicodeDecodeError:
            continue
    else:
        text = raw_bytes.decode('utf-8', errors='replace')

    text = text.replace('\r\n', '\n').lstrip('\ufeff')
    if not text.lstrip().startswith('WEBVTT'):
        text = 'WEBVTT\n\n' + SRT_TIME_RE.sub(r'\1.\2', text)
    return text.encode('utf-8')


class MediaCatalog:
    def __init__(self, roots: list[Path]):
        self.roots = [r.resolve() for r in roots]
        self.hostname = socket.gethostname()
        self.ffmpeg = shutil.which('ffmpeg')
        self.ffprobe = shutil.which('ffprobe')
        self.thumb_dir = Path(tempfile.gettempdir()) / 'kino_pc_thumbs'
        self.thumb_dir.mkdir(parents=True, exist_ok=True)
        self._lock = threading.Lock()
        self._items_by_id: dict[str, dict] = {}
        self._duration_cache: dict[str, int] = {}

    def scan(self) -> list[dict]:
        items: list[dict] = []
        by_id: dict[str, dict] = {}
        seen_paths: set[str] = set()

        for root in self.roots:
            if not root.exists():
                continue
            for dirpath, dirnames, filenames in os.walk(root):
                dirnames[:] = sorted(d for d in dirnames if not d.startswith('.'))
                cur_dir = Path(dirpath)
                sub_candidates = [
                    cur_dir / f for f in sorted(filenames)
                    if not f.startswith('.') and Path(f).suffix.lower() in SUB_EXTS
                ]

                for fname in sorted(filenames):
                    if fname.startswith('.'):
                        continue
                    fpath = cur_dir / fname
                    if fpath.suffix.lower() not in VIDEO_EXTS:
                        continue
                    abs_str = str(fpath.resolve())
                    if abs_str in seen_paths:
                        continue
                    seen_paths.add(abs_str)

                    item_id = hashlib.sha1(abs_str.encode('utf-8')).hexdigest()[:16]
                    rel = fpath.relative_to(root)
                    folder = rel.parent.name if rel.parent != Path('.') else root.name
                    stem_lower = fpath.stem.lower()

                    matched_subs = []
                    for sf in sub_candidates:
                        if sf.stem.lower().startswith(stem_lower):
                            sub_idx = len(matched_subs)
                            suffix_tag = sf.stem[len(fpath.stem):].strip('._- ')
                            label = suffix_tag.upper() if suffix_tag else 'Subtitles'
                            matched_subs.append({
                                'path': sf,
                                'label': label,
                                'url': f'/api/subtitle/{item_id}/{sub_idx}.vtt',
                            })

                    size_bytes = fpath.stat().st_size
                    duration_sec = self._probe_duration(item_id, fpath)

                    entry = {
                        'id': item_id,
                        'path': fpath,
                        'title': clean_title(fname),
                        'fileName': fname,
                        'folder': folder or 'PC Videos',
                        'relativePath': str(rel),
                        'sourceLabel': f'PC · {self.hostname}',
                        'sizeBytes': size_bytes,
                        'durationSec': duration_sec,
                        'mimeType': resolve_mime(fpath),
                        'streamUrl': f'/api/stream/{item_id}',
                        'thumbUrl': f'/api/thumb/{item_id}' if self.ffmpeg else '',
                        'subtitles': matched_subs,
                    }
                    by_id[item_id] = entry
                    items.append({
                        k: v for k, v in entry.items()
                        if k != 'path'
                    } | {
                        'subtitles': [{'label': s['label'], 'url': s['url']} for s in matched_subs]
                    })

        with self._lock:
            self._items_by_id = by_id
        return items

    def get(self, item_id: str) -> dict | None:
        with self._lock:
            return self._items_by_id.get(item_id)

    def _probe_duration(self, item_id: str, fpath: Path) -> int:
        if item_id in self._duration_cache:
            return self._duration_cache[item_id]
        if not self.ffprobe:
            return 0
        try:
            res = subprocess.run(
                [
                    self.ffprobe,
                    '-v', 'error',
                    '-show_entries', 'format=duration',
                    '-of', 'default=noprint_wrappers=1:nokey=1',
                    str(fpath),
                ],
                capture_output=True,
                text=True,
                timeout=3,
            )
            dur = int(float(res.stdout.strip() or '0'))
            self._duration_cache[item_id] = max(0, dur)
            return self._duration_cache[item_id]
        except Exception:
            return 0

    def ensure_thumb(self, item_id: str, fpath: Path) -> Path | None:
        if not self.ffmpeg:
            return None
        out = self.thumb_dir / f'{item_id}.jpg'
        if out.exists() and out.stat().st_size > 0:
            return out
        try:
            dur = self._probe_duration(item_id, fpath)
            seek = str(min(max(2, int(dur * 0.15)), 45)) if dur > 5 else '1'
            subprocess.run(
                [
                    self.ffmpeg,
                    '-y',
                    '-ss', seek,
                    '-i', str(fpath),
                    '-frames:v', '1',
                    '-vf', 'scale=480:270:force_original_aspect_ratio=increase,crop=480:270',
                    '-q:v', '4',
                    str(out),
                ],
                capture_output=True,
                timeout=8,
            )
            return out if out.exists() and out.stat().st_size > 0 else None
        except Exception:
            return None


def make_handler(catalog: MediaCatalog, web_index_path: Path | None):
    class KinoHandler(BaseHTTPRequestHandler):
        protocol_version = 'HTTP/1.1'

        def log_message(self, fmt, *args):
            sys.stdout.write(f'[Kino Server] {self.address_string()} - {fmt % args}\n')

        def send_cors_headers(self):
            self.send_header('Access-Control-Allow-Origin', '*')
            self.send_header('Access-Control-Allow-Methods', 'GET, HEAD, OPTIONS')
            self.send_header('Access-Control-Allow-Headers', 'Range, Content-Type')
            self.send_header('Access-Control-Expose-Headers', 'Content-Range, Content-Length, Accept-Ranges')

        def send_json(self, code: int, payload: dict):
            import json
            raw = json.dumps(payload).encode('utf-8')
            self.send_response(code)
            self.send_header('Content-Type', 'application/json; charset=utf-8')
            self.send_header('Content-Length', str(len(raw)))
            self.send_cors_headers()
            self.end_headers()
            if self.command != 'HEAD':
                self.wfile.write(raw)

        def do_OPTIONS(self):
            self.send_response(HTTPStatus.NO_CONTENT)
            self.send_header('Content-Length', '0')
            self.send_cors_headers()
            self.end_headers()

        def do_HEAD(self):
            self._dispatch(head_only=True)

        def do_GET(self):
            self._dispatch(head_only=False)

        def _dispatch(self, head_only: bool):
            path = unquote(self.path.split('?', 1)[0])

            if path in ('/', '/index.html'):
                if web_index_path and web_index_path.exists():
                    data = web_index_path.read_bytes()
                    self.send_response(HTTPStatus.OK)
                    self.send_header('Content-Type', 'text/html; charset=utf-8')
                    self.send_header('Content-Length', str(len(data)))
                    self.send_cors_headers()
                    self.end_headers()
                    if not head_only:
                        self.wfile.write(data)
                else:
                    self.send_json(200, {
                        'ok': True,
                        'service': 'Kino PC Media Server',
                        'serverName': catalog.hostname,
                        'endpoints': ['/api/ping', '/api/library', '/api/stream/<id>'],
                    })
                return

            if path == '/api/ping':
                items = catalog.scan()
                folders = sorted({i['folder'] for i in items})
                self.send_json(200, {
                    'ok': True,
                    'serverName': catalog.hostname,
                    'roots': [str(r) for r in catalog.roots],
                    'folders': folders,
                    'count': len(items),
                })
                return

            if path == '/api/library':
                items = catalog.scan()
                self.send_json(200, {
                    'ok': True,
                    'serverName': catalog.hostname,
                    'count': len(items),
                    'items': items,
                })
                return

            if path.startswith('/api/stream/'):
                item_id = path[len('/api/stream/'):]
                entry = catalog.get(item_id)
                if not entry or not entry['path'].exists():
                    self.send_error(404, 'Video not found')
                    return
                self._serve_video_range(entry['path'], entry['mimeType'], head_only)
                return

            if path.startswith('/api/thumb/'):
                item_id = path[len('/api/thumb/'):]
                entry = catalog.get(item_id)
                if not entry:
                    self.send_error(404, 'Not found')
                    return
                thumb = catalog.ensure_thumb(item_id, entry['path'])
                if not thumb:
                    self.send_response(HTTPStatus.NO_CONTENT)
                    self.send_header('Content-Length', '0')
                    self.send_cors_headers()
                    self.end_headers()
                    return
                raw = thumb.read_bytes()
                self.send_response(HTTPStatus.OK)
                self.send_header('Content-Type', 'image/jpeg')
                self.send_header('Content-Length', str(len(raw)))
                self.send_cors_headers()
                self.end_headers()
                if not head_only:
                    self.wfile.write(raw)
                return

            if path.startswith('/api/subtitle/') and path.endswith('.vtt'):
                rest = path[len('/api/subtitle/'):-len('.vtt')]
                parts = rest.split('/')
                if len(parts) != 2:
                    self.send_error(404, 'Subtitle not found')
                    return
                item_id, idx_str = parts
                entry = catalog.get(item_id)
                try:
                    idx = int(idx_str)
                except ValueError:
                    self.send_error(404, 'Invalid subtitle index')
                    return
                if not entry or idx < 0 or idx >= len(entry['subtitles']):
                    self.send_error(404, 'Subtitle not found')
                    return
                sub_path = entry['subtitles'][idx]['path']
                raw_sub = sub_path.read_bytes()
                vtt_bytes = raw_sub if sub_path.suffix.lower() == '.vtt' else srt_to_vtt(raw_sub)
                self.send_response(HTTPStatus.OK)
                self.send_header('Content-Type', 'text/vtt; charset=utf-8')
                self.send_header('Content-Length', str(len(vtt_bytes)))
                self.send_cors_headers()
                self.end_headers()
                if not head_only:
                    self.wfile.write(vtt_bytes)
                return

            self.send_error(404, 'Not found')

        def _serve_video_range(self, fpath: Path, mime_type: str, head_only: bool):
            total_size = fpath.stat().st_size
            range_hdr = self.headers.get('Range')
            start = 0
            end = max(0, total_size - 1)
            is_partial = False

            if range_hdr and total_size > 0:
                m = RANGE_RE.match(range_hdr.strip())
                if m:
                    s_part, e_part = m.group(1), m.group(2)
                    if not s_part and e_part:
                        suffix = int(e_part)
                        start = max(0, total_size - suffix)
                        end = total_size - 1
                    else:
                        start = int(s_part) if s_part else 0
                        end = min(int(e_part), total_size - 1) if e_part else total_size - 1
                    if start >= total_size or start > end:
                        self.send_response(HTTPStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                        self.send_header('Content-Range', f'bytes */{total_size}')
                        self.send_header('Content-Length', '0')
                        self.send_cors_headers()
                        self.end_headers()
                        return
                    is_partial = True

            content_len = (end - start + 1) if total_size > 0 else 0
            self.send_response(HTTPStatus.PARTIAL_CONTENT if is_partial else HTTPStatus.OK)
            self.send_header('Content-Type', mime_type)
            self.send_header('Accept-Ranges', 'bytes')
            self.send_header('Content-Length', str(content_len))
            if is_partial:
                self.send_header('Content-Range', f'bytes {start}-{end}/{total_size}')
            self.send_cors_headers()
            self.end_headers()

            if head_only or content_len == 0:
                return

            try:
                with fpath.open('rb') as f:
                    f.seek(start)
                    remaining = content_len
                    while remaining > 0:
                        chunk = f.read(min(65536, remaining))
                        if not chunk:
                            break
                        self.wfile.write(chunk)
                        remaining -= len(chunk)
            except (BrokenPipeError, ConnectionResetError):
                pass

    return KinoHandler


def pick_folder_interactive() -> Path:
    # Try native GUI folder picker when running in desktop session
    if os.environ.get('DISPLAY') or sys.platform in ('win32', 'darwin'):
        try:
            import tkinter as tk
            from tkinter import filedialog
            root = tk.Tk()
            root.withdraw()
            root.attributes('-topmost', True)
            chosen = filedialog.askdirectory(title='Select your PC Video Folder for Kino TV')
            root.destroy()
            if chosen:
                return Path(chosen)
        except Exception:
            pass

    default_dir = Path.home() / ('Movies' if (Path.home() / 'Movies').exists() else 'Videos')
    if not default_dir.exists():
        default_dir = Path.cwd()
    if sys.stdin.isatty():
        entered = input(f'Enter folder path to share [{default_dir}]: ').strip().strip('"').strip("'")
        if entered:
            return Path(entered).expanduser()
    return default_dir


def main():
    parser = argparse.ArgumentParser(description='Kino PC Media Server — stream local folders to Kino TV.')
    parser.add_argument('folders', nargs='*', help='One or more local folders containing video files.')
    parser.add_argument('--port', type=int, default=8765, help='Port to listen on (default: 8765).')
    parser.add_argument('--host', default='0.0.0.0', help='Bind address (default: 0.0.0.0).')
    parser.add_argument('--pick', action='store_true', help='Open folder picker dialog before starting.')
    args = parser.parse_args()

    roots: list[Path] = []
    if args.pick or not args.folders:
        roots.append(pick_folder_interactive())
    else:
        roots.extend(Path(f).expanduser() for f in args.folders)

    valid_roots = [r.resolve() for r in roots if r.exists() and r.is_dir()]
    if not valid_roots:
        print('Error: No valid media folder selected.', file=sys.stderr)
        sys.exit(1)

    catalog = MediaCatalog(valid_roots)
    items = catalog.scan()
    lan_ip = get_lan_ip()

    repo_index = Path(__file__).resolve().parent.parent / 'index.html'
    web_index = repo_index if repo_index.exists() else None

    server = ThreadingHTTPServer((args.host, args.port), make_handler(catalog, web_index))
    url = f'http://{lan_ip}:{args.port}'

    print('\n' + '=' * 60)
    print('  Kino PC Media Server is LIVE!')
    print(f'  Shared Folder : {", ".join(str(r) for r in valid_roots)}')
    print(f'  Videos Found  : {len(items)}')
    print(f'  TV / LAN URL  : {url}')
    print('  In Kino TV    : Open Sources -> Enter URL above -> Connect')
    print(f'  In Browser    : Open {url}')
    print('  Press Ctrl+C to stop.')
    print('=' * 60 + '\n')

    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print('\nShutting down Kino PC Media Server...')
        server.server_close()


if __name__ == '__main__':
    main()
