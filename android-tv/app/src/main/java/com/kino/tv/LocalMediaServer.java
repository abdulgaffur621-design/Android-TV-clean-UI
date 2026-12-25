package com.kino.tv;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LocalMediaServer {

    public static final class MediaSourceEntry {
        public final String id;
        public final String filePath;
        public final Uri contentUri;
        public final String mimeType;
        public final long size;
        public final String subtitlePath;
        public final Uri subtitleUri;

        public MediaSourceEntry(
                String id,
                String filePath,
                Uri contentUri,
                String mimeType,
                long size,
                String subtitlePath,
                Uri subtitleUri
        ) {
            this.id = id;
            this.filePath = filePath;
            this.contentUri = contentUri;
            this.mimeType = mimeType;
            this.size = size;
            this.subtitlePath = subtitlePath;
            this.subtitleUri = subtitleUri;
        }
    }

    private static final Pattern RANGE_PATTERN = Pattern.compile("bytes=(\\d*)-(\\d*)");
    private static final Pattern SRT_TIME_PATTERN = Pattern.compile("(\\d{2}:\\d{2}:\\d{2}),(\\d{3})");

    private final Context context;
    private final File thumbCacheDir;
    private final Map<String, MediaSourceEntry> entries = new ConcurrentHashMap<>();
    private final ExecutorService pool = Executors.newCachedThreadPool();

    private ServerSocket serverSocket;
    private volatile boolean running = false;
    private int port = 0;

    public LocalMediaServer(Context context) {
        this.context = context.getApplicationContext();
        this.thumbCacheDir = new File(this.context.getCacheDir(), "kino_thumbs");
        if (!this.thumbCacheDir.exists()) {
            this.thumbCacheDir.mkdirs();
        }
    }

    public synchronized void start() throws IOException {
        if (running) return;
        serverSocket = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        port = serverSocket.getLocalPort();
        running = true;

        Thread acceptThread = new Thread(() -> {
            while (running && serverSocket != null && !serverSocket.isClosed()) {
                try {
                    Socket client = serverSocket.accept();
                    pool.execute(() -> handleClient(client));
                } catch (IOException ignored) {
                    if (!running) break;
                }
            }
        }, "KinoLocalMediaServer");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    public synchronized void stop() {
        running = false;
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
            serverSocket = null;
        }
        pool.shutdownNow();
    }

    public int getPort() {
        return port;
    }

    public String getBaseUrl() {
        return "http://127.0.0.1:" + port;
    }

    public void replaceEntries(Map<String, MediaSourceEntry> next) {
        entries.clear();
        entries.putAll(next);
    }

    private void handleClient(Socket socket) {
        try (Socket s = socket) {
            s.setSoTimeout(15000);
            BufferedReader reader = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII));
            String requestLine = reader.readLine();
            if (requestLine == null || requestLine.isEmpty()) return;

            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0].toUpperCase(Locale.US);
            String path = parts[1];
            int qIdx = path.indexOf('?');
            if (qIdx >= 0) path = path.substring(0, qIdx);

            String rangeHeader = null;
            String line;
            while ((line = reader.readLine()) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    String name = line.substring(0, colon).trim().toLowerCase(Locale.US);
                    if ("range".equals(name)) {
                        rangeHeader = line.substring(colon + 1).trim();
                    }
                }
            }

            OutputStream out = new BufferedOutputStream(s.getOutputStream(), 65536);

            if ("OPTIONS".equals(method)) {
                sendSimpleHeaders(out, "204 No Content", "text/plain", 0);
                out.flush();
                return;
            }

            if (path.startsWith("/video/")) {
                String id = path.substring("/video/".length());
                MediaSourceEntry entry = entries.get(id);
                if (entry == null) {
                    sendNotFound(out);
                } else {
                    serveVideo(out, entry, rangeHeader, "HEAD".equals(method));
                }
            } else if (path.startsWith("/thumb/")) {
                String id = path.substring("/thumb/".length());
                MediaSourceEntry entry = entries.get(id);
                if (entry == null) {
                    sendNotFound(out);
                } else {
                    serveThumb(out, entry, "HEAD".equals(method));
                }
            } else if (path.startsWith("/sub/") && path.endsWith(".vtt")) {
                String id = path.substring("/sub/".length(), path.length() - ".vtt".length());
                MediaSourceEntry entry = entries.get(id);
                if (entry == null) {
                    sendNotFound(out);
                } else {
                    serveSubtitle(out, entry, "HEAD".equals(method));
                }
            } else {
                sendNotFound(out);
            }
            out.flush();
        } catch (IOException ignored) {
        }
    }

    private void serveVideo(OutputStream out, MediaSourceEntry entry, String rangeHeader, boolean headOnly) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        ParcelFileDescriptor pfd = null;
        FileInputStream fis = null;
        InputStream fallbackStream = null;

        try {
            long totalLength = entry.size;
            if (entry.filePath != null) {
                File f = new File(entry.filePath);
                if (!f.exists() || !f.canRead()) {
                    sendNotFound(out);
                    return;
                }
                totalLength = f.length();
                fis = new FileInputStream(f);
            } else if (entry.contentUri != null) {
                pfd = resolver.openFileDescriptor(entry.contentUri, "r");
                if (pfd != null) {
                    long statSize = pfd.getStatSize();
                    if (statSize > 0) totalLength = statSize;
                    fis = new FileInputStream(pfd.getFileDescriptor());
                } else {
                    fallbackStream = resolver.openInputStream(entry.contentUri);
                }
            }

            if (fis == null && fallbackStream == null) {
                sendNotFound(out);
                return;
            }

            long start = 0;
            long end = totalLength > 0 ? totalLength - 1 : -1;
            boolean isPartial = false;

            if (rangeHeader != null && totalLength > 0) {
                Matcher m = RANGE_PATTERN.matcher(rangeHeader);
                if (m.find()) {
                    String sPart = m.group(1);
                    String ePart = m.group(2);
                    if ((sPart == null || sPart.isEmpty()) && ePart != null && !ePart.isEmpty()) {
                        long suffix = Long.parseLong(ePart);
                        start = Math.max(0, totalLength - suffix);
                        end = totalLength - 1;
                    } else {
                        start = (sPart != null && !sPart.isEmpty()) ? Long.parseLong(sPart) : 0;
                        end = (ePart != null && !ePart.isEmpty()) ? Math.min(Long.parseLong(ePart), totalLength - 1) : totalLength - 1;
                    }
                    if (start >= totalLength || start > end) {
                        StringBuilder sb = new StringBuilder();
                        sb.append("HTTP/1.1 416 Range Not Satisfiable\r\n");
                        sb.append("Content-Range: bytes */").append(totalLength).append("\r\n");
                        sb.append("Access-Control-Allow-Origin: *\r\n");
                        sb.append("Connection: close\r\n\r\n");
                        out.write(sb.toString().getBytes(StandardCharsets.US_ASCII));
                        return;
                    }
                    isPartial = true;
                }
            }

            StringBuilder headers = new StringBuilder();
            headers.append(isPartial ? "HTTP/1.1 206 Partial Content\r\n" : "HTTP/1.1 200 OK\r\n");
            headers.append("Content-Type: ").append(entry.mimeType).append("\r\n");
            headers.append("Accept-Ranges: bytes\r\n");
            if (totalLength > 0 && end >= start) {
                long contentLen = (end - start) + 1;
                headers.append("Content-Length: ").append(contentLen).append("\r\n");
                if (isPartial) {
                    headers.append("Content-Range: bytes ").append(start).append("-").append(end).append("/").append(totalLength).append("\r\n");
                }
            }
            headers.append("Access-Control-Allow-Origin: *\r\n");
            headers.append("Cache-Control: no-store\r\n");
            headers.append("Connection: close\r\n\r\n");
            out.write(headers.toString().getBytes(StandardCharsets.US_ASCII));

            if (headOnly) return;

            InputStream streamToRead = fis != null ? fis : fallbackStream;
            if (start > 0) {
                if (fis != null) {
                    try {
                        fis.getChannel().position(start);
                    } catch (IOException channelErr) {
                        skipFully(streamToRead, start);
                    }
                } else {
                    skipFully(streamToRead, start);
                }
            }

            byte[] buf = new byte[65536];
            long remaining = (totalLength > 0 && end >= start) ? (end - start + 1) : Long.MAX_VALUE;
            while (remaining > 0) {
                int toRead = (int) Math.min(buf.length, remaining);
                int read = streamToRead.read(buf, 0, toRead);
                if (read < 0) break;
                out.write(buf, 0, read);
                remaining -= read;
            }
        } finally {
            if (fis != null) try { fis.close(); } catch (IOException ignored) {}
            if (fallbackStream != null) try { fallbackStream.close(); } catch (IOException ignored) {}
            if (pfd != null) try { pfd.close(); } catch (IOException ignored) {}
        }
    }

    private void skipFully(InputStream in, long bytes) throws IOException {
        long remaining = bytes;
        byte[] skipBuf = new byte[8192];
        while (remaining > 0) {
            long skipped = in.skip(remaining);
            if (skipped > 0) {
                remaining -= skipped;
            } else {
                int r = in.read(skipBuf, 0, (int) Math.min(skipBuf.length, remaining));
                if (r < 0) break;
                remaining -= r;
            }
        }
    }

    private void serveThumb(OutputStream out, MediaSourceEntry entry, boolean headOnly) throws IOException {
        File cached = new File(thumbCacheDir, entry.id + ".jpg");
        if (!cached.exists() || cached.length() == 0) {
            generateThumb(entry, cached);
        }
        if (!cached.exists() || cached.length() == 0) {
            sendSimpleHeaders(out, "204 No Content", "text/plain", 0);
            return;
        }
        sendSimpleHeaders(out, "200 OK", "image/jpeg", cached.length());
        if (headOnly) return;
        try (InputStream in = new BufferedInputStream(new FileInputStream(cached))) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
            }
        }
    }

    private void generateThumb(MediaSourceEntry entry, File targetFile) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            if (entry.filePath != null) {
                retriever.setDataSource(entry.filePath);
            } else if (entry.contentUri != null) {
                retriever.setDataSource(context, entry.contentUri);
            } else {
                return;
            }

            long durationMs = 0;
            String durStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (durStr != null) {
                try {
                    durationMs = Long.parseLong(durStr);
                } catch (NumberFormatException ignored) {}
            }
            long frameTimeUs = durationMs > 5000 ? Math.min(durationMs * 150L, 45_000_000L) : 1_000_000L;

            Bitmap bmp;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                bmp = retriever.getScaledFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 270);
            } else {
                Bitmap raw = retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                bmp = raw != null ? Bitmap.createScaledBitmap(raw, 480, 270, true) : null;
                if (raw != null && raw != bmp) raw.recycle();
            }

            if (bmp != null) {
                try (FileOutputStream fos = new FileOutputStream(targetFile)) {
                    bmp.compress(Bitmap.CompressFormat.JPEG, 82, fos);
                } finally {
                    bmp.recycle();
                }
            }
        } catch (Exception ignored) {
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
            }
        }
    }

    private void serveSubtitle(OutputStream out, MediaSourceEntry entry, boolean headOnly) throws IOException {
        if (entry.subtitlePath == null && entry.subtitleUri == null) {
            sendNotFound(out);
            return;
        }
        byte[] rawBytes;
        boolean isSrt;
        if (entry.subtitlePath != null) {
            File f = new File(entry.subtitlePath);
            if (!f.exists()) {
                sendNotFound(out);
                return;
            }
            isSrt = entry.subtitlePath.toLowerCase(Locale.US).endsWith(".srt");
            try (InputStream in = new FileInputStream(f)) {
                rawBytes = readAllBytes(in);
            }
        } else {
            String uriStr = entry.subtitleUri.toString().toLowerCase(Locale.US);
            isSrt = uriStr.endsWith(".srt");
            try (InputStream in = context.getContentResolver().openInputStream(entry.subtitleUri)) {
                if (in == null) {
                    sendNotFound(out);
                    return;
                }
                rawBytes = readAllBytes(in);
            }
        }

        String text = new String(rawBytes, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        if (isSrt || !text.trim().startsWith("WEBVTT")) {
            text = "WEBVTT\n\n" + SRT_TIME_PATTERN.matcher(text.replace("\r\n", "\n")).replaceAll("$1.$2");
        }
        byte[] vttBytes = text.getBytes(StandardCharsets.UTF_8);
        sendSimpleHeaders(out, "200 OK", "text/vtt; charset=utf-8", vttBytes.length);
        if (!headOnly) {
            out.write(vttBytes);
        }
    }

    private byte[] readAllBytes(InputStream in) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) >= 0) {
            baos.write(buf, 0, n);
        }
        return baos.toByteArray();
    }

    private void sendSimpleHeaders(OutputStream out, String status, String contentType, long length) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 ").append(status).append("\r\n");
        sb.append("Content-Type: ").append(contentType).append("\r\n");
        sb.append("Content-Length: ").append(length).append("\r\n");
        sb.append("Access-Control-Allow-Origin: *\r\n");
        sb.append("Connection: close\r\n\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.US_ASCII));
    }

    private void sendNotFound(OutputStream out) throws IOException {
        byte[] msg = "Not Found".getBytes(StandardCharsets.UTF_8);
        sendSimpleHeaders(out, "404 Not Found", "text/plain; charset=utf-8", msg.length);
        out.write(msg);
    }
}
