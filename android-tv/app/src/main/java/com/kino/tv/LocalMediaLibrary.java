package com.kino.tv;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class LocalMediaLibrary {

    private static final Set<String> VIDEO_EXTS = new HashSet<>();

    static {
        VIDEO_EXTS.add("mp4");
        VIDEO_EXTS.add("mkv");
        VIDEO_EXTS.add("webm");
        VIDEO_EXTS.add("mov");
        VIDEO_EXTS.add("m4v");
        VIDEO_EXTS.add("avi");
        VIDEO_EXTS.add("ts");
        VIDEO_EXTS.add("3gp");
    }

    public static String scanToJson(Context context, LocalMediaServer server, List<Uri> treeUris) {
        Map<String, LocalMediaServer.MediaSourceEntry> entryMap = new LinkedHashMap<>();
        List<JSONObject> itemsJson = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();

        // 1. Scan MediaStore Video Index (Internal Storage + Indexed USB Drives)
        scanMediaStore(context, server, entryMap, itemsJson, seenKeys);

        // 2. Scan standard readable directories & mounted storage volumes directly
        scanDirectStorageRoots(server, entryMap, itemsJson, seenKeys);

        // 3. Scan any user-picked SAF folders (USB drives or custom directories)
        if (treeUris != null) {
            for (Uri treeUri : treeUris) {
                scanSafTree(context, treeUri, server, entryMap, itemsJson, seenKeys);
            }
        }

        server.replaceEntries(entryMap);

        JSONObject root = new JSONObject();
        try {
            JSONArray arr = new JSONArray();
            for (JSONObject obj : itemsJson) arr.put(obj);
            root.put("items", arr);
            root.put("count", arr.length());
            root.put("baseUrl", server.getBaseUrl());
        } catch (Exception ignored) {
        }
        return root.toString();
    }

    private static void scanMediaStore(
            Context context,
            LocalMediaServer server,
            Map<String, LocalMediaServer.MediaSourceEntry> entryMap,
            List<JSONObject> itemsJson,
            Set<String> seenKeys
    ) {
        ContentResolver resolver = context.getContentResolver();
        Uri collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        String[] projection = new String[]{
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DATA,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.MIME_TYPE,
                MediaStore.Video.Media.BUCKET_DISPLAY_NAME
        };

        try (Cursor cursor = resolver.query(
                collection,
                projection,
                null,
                null,
                MediaStore.Video.Media.DATE_MODIFIED + " DESC"
        )) {
            if (cursor == null) return;

            int idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID);
            int nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME);
            int dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA);
            int durCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION);
            int sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE);
            int mimeCol = cursor.getColumnIndex(MediaStore.Video.Media.MIME_TYPE);
            int bucketCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME);

            while (cursor.moveToNext()) {
                long msId = cursor.getLong(idCol);
                String fileName = cursor.getString(nameCol);
                if (fileName == null || fileName.startsWith(".")) continue;

                String filePath = dataCol >= 0 ? cursor.getString(dataCol) : null;
                long durationMs = durCol >= 0 ? cursor.getLong(durCol) : 0L;
                long size = sizeCol >= 0 ? cursor.getLong(sizeCol) : 0L;
                String mime = mimeCol >= 0 ? cursor.getString(mimeCol) : null;
                String folder = bucketCol >= 0 ? cursor.getString(bucketCol) : null;

                File directFile = filePath != null ? new File(filePath) : null;
                boolean canReadDirect = directFile != null && directFile.exists() && directFile.canRead();
                Uri contentUri = Uri.withAppendedPath(collection, String.valueOf(msId));

                String dedupeKey = canReadDirect
                        ? directFile.getAbsolutePath()
                        : (fileName + "::" + size);
                if (!seenKeys.add(dedupeKey)) continue;

                if (folder == null || folder.trim().isEmpty()) {
                    folder = directFile != null && directFile.getParentFile() != null
                            ? directFile.getParentFile().getName()
                            : "TV Storage";
                }

                String subPath = canReadDirect ? findCompanionSubtitlePath(directFile) : null;
                String id = hashId("tv_" + dedupeKey);
                String resolvedMime = resolveMime(fileName, mime);

                LocalMediaServer.MediaSourceEntry entry = new LocalMediaServer.MediaSourceEntry(
                        id,
                        canReadDirect ? directFile.getAbsolutePath() : null,
                        canReadDirect ? null : contentUri,
                        resolvedMime,
                        canReadDirect ? directFile.length() : size,
                        subPath,
                        null
                );
                entryMap.put(id, entry);
                itemsJson.add(buildItemJson(id, fileName, folder, durationMs / 1000L, entry.size, resolvedMime, subPath != null, "TV Storage", server));
            }
        } catch (Exception ignored) {
        }
    }

    private static void scanDirectStorageRoots(
            LocalMediaServer server,
            Map<String, LocalMediaServer.MediaSourceEntry> entryMap,
            List<JSONObject> itemsJson,
            Set<String> seenKeys
    ) {
        List<File> roots = new ArrayList<>();
        File ext = Environment.getExternalStorageDirectory();
        if (ext != null && ext.exists()) {
            roots.add(new File(ext, "Movies"));
            roots.add(new File(ext, "Download"));
            roots.add(new File(ext, "Downloads"));
            roots.add(new File(ext, "Videos"));
            roots.add(new File(ext, "DCIM"));
        }

        // Mounted USB drives under /storage
        File storageDir = new File("/storage");
        File[] volumes = storageDir.listFiles();
        if (volumes != null) {
            for (File vol : volumes) {
                String name = vol.getName();
                if (!"emulated".equals(name) && !"self".equals(name) && vol.isDirectory() && vol.canRead()) {
                    roots.add(vol);
                }
            }
        }

        for (File root : roots) {
            if (root.exists() && root.isDirectory() && root.canRead()) {
                walkDirectory(root, 0, server, entryMap, itemsJson, seenKeys);
            }
        }
    }

    private static void walkDirectory(
            File dir,
            int depth,
            LocalMediaServer server,
            Map<String, LocalMediaServer.MediaSourceEntry> entryMap,
            List<JSONObject> itemsJson,
            Set<String> seenKeys
    ) {
        if (depth > 5) return;
        File[] children = dir.listFiles();
        if (children == null) return;

        for (File f : children) {
            String name = f.getName();
            if (name.startsWith(".")) continue;
            if (f.isDirectory()) {
                if (!"Android".equals(name)) {
                    walkDirectory(f, depth + 1, server, entryMap, itemsJson, seenKeys);
                }
            } else if (f.isFile() && f.canRead() && isVideoFile(name)) {
                String abs = f.getAbsolutePath();
                if (!seenKeys.add(abs)) continue;
                String folder = f.getParentFile() != null ? f.getParentFile().getName() : "TV Storage";
                String id = hashId("tv_" + abs);
                String mime = resolveMime(name, null);
                String subPath = findCompanionSubtitlePath(f);
                String sourceLabel = abs.startsWith("/storage/emulated") ? "TV Storage" : "USB / TV Drive";

                LocalMediaServer.MediaSourceEntry entry = new LocalMediaServer.MediaSourceEntry(
                        id, abs, null, mime, f.length(), subPath, null
                );
                entryMap.put(id, entry);
                itemsJson.add(buildItemJson(id, name, folder, 0L, f.length(), mime, subPath != null, sourceLabel, server));
            }
        }
    }

    private static void scanSafTree(
            Context context,
            Uri treeUri,
            LocalMediaServer server,
            Map<String, LocalMediaServer.MediaSourceEntry> entryMap,
            List<JSONObject> itemsJson,
            Set<String> seenKeys
    ) {
        try {
            String rootDocId = DocumentsContract.getTreeDocumentId(treeUri);
            String rootFolderName = extractFolderLabel(rootDocId);
            walkSafNode(context, treeUri, rootDocId, rootFolderName, 0, server, entryMap, itemsJson, seenKeys);
        } catch (Exception ignored) {
        }
    }

    private static void walkSafNode(
            Context context,
            Uri treeUri,
            String parentDocId,
            String folderName,
            int depth,
            LocalMediaServer server,
            Map<String, LocalMediaServer.MediaSourceEntry> entryMap,
            List<JSONObject> itemsJson,
            Set<String> seenKeys
    ) {
        if (depth > 5) return;
        ContentResolver resolver = context.getContentResolver();
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId);
        String[] cols = new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE
        };

        List<String[]> subDirs = new ArrayList<>();
        List<Object[]> videoDocs = new ArrayList<>();
        Map<String, Uri> subtitleDocs = new HashMap<>();

        try (Cursor c = resolver.query(childrenUri, cols, null, null, null)) {
            if (c == null) return;
            while (c.moveToNext()) {
                String docId = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                long size = c.isNull(3) ? 0L : c.getLong(3);
                if (name == null || name.startsWith(".")) continue;

                if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                    subDirs.add(new String[]{docId, name});
                } else if (isVideoFile(name) || (mime != null && mime.startsWith("video/"))) {
                    videoDocs.add(new Object[]{docId, name, mime, size});
                } else if (isSubtitleFile(name)) {
                    Uri subUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
                    subtitleDocs.put(name.toLowerCase(Locale.US), subUri);
                }
            }
        } catch (Exception ignored) {
            return;
        }

        for (Object[] v : videoDocs) {
            String docId = (String) v[0];
            String name = (String) v[1];
            String mime = (String) v[2];
            long size = (Long) v[3];

            String dedupeKey = name + "::" + size;
            if (!seenKeys.add(dedupeKey)) continue;

            Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
            String base = stripExtension(name).toLowerCase(Locale.US);
            Uri matchedSub = null;
            for (Map.Entry<String, Uri> subEntry : subtitleDocs.entrySet()) {
                String subName = subEntry.getKey();
                if (subName.startsWith(base)) {
                    matchedSub = subEntry.getValue();
                    break;
                }
            }

            String id = hashId("saf_" + docUri.toString());
            String resolvedMime = resolveMime(name, mime);
            LocalMediaServer.MediaSourceEntry entry = new LocalMediaServer.MediaSourceEntry(
                    id, null, docUri, resolvedMime, size, null, matchedSub
            );
            entryMap.put(id, entry);
            itemsJson.add(buildItemJson(id, name, folderName, 0L, size, resolvedMime, matchedSub != null, "TV Folder", server));
        }

        for (String[] sub : subDirs) {
            walkSafNode(context, treeUri, sub[0], sub[1], depth + 1, server, entryMap, itemsJson, seenKeys);
        }
    }

    private static JSONObject buildItemJson(
            String id,
            String fileName,
            String folder,
            long durationSec,
            long sizeBytes,
            String mimeType,
            boolean hasSub,
            String sourceLabel,
            LocalMediaServer server
    ) {
        JSONObject obj = new JSONObject();
        try {
            String baseUrl = server.getBaseUrl();
            obj.put("id", id);
            obj.put("title", cleanTitle(fileName));
            obj.put("fileName", fileName);
            obj.put("folder", folder);
            obj.put("sourceLabel", sourceLabel);
            obj.put("durationSec", durationSec);
            obj.put("sizeBytes", sizeBytes);
            obj.put("mimeType", mimeType);
            obj.put("streamUrl", baseUrl + "/video/" + id);
            obj.put("thumbUrl", baseUrl + "/thumb/" + id);
            if (hasSub) {
                JSONArray subs = new JSONArray();
                JSONObject s = new JSONObject();
                s.put("label", "Subtitle");
                s.put("url", baseUrl + "/sub/" + id + ".vtt");
                subs.put(s);
                obj.put("subtitles", subs);
            }
        } catch (Exception ignored) {
        }
        return obj;
    }

    private static String findCompanionSubtitlePath(File videoFile) {
        File parent = videoFile.getParentFile();
        if (parent == null || !parent.canRead()) return null;
        String base = stripExtension(videoFile.getName()).toLowerCase(Locale.US);
        File[] files = parent.listFiles();
        if (files == null) return null;
        for (File f : files) {
            String lower = f.getName().toLowerCase(Locale.US);
            if (isSubtitleFile(lower) && lower.startsWith(base)) {
                return f.getAbsolutePath();
            }
        }
        return null;
    }

    private static boolean isVideoFile(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0) return false;
        return VIDEO_EXTS.contains(name.substring(dot + 1).toLowerCase(Locale.US));
    }

    private static boolean isSubtitleFile(String name) {
        String lower = name.toLowerCase(Locale.US);
        return lower.endsWith(".srt") || lower.endsWith(".vtt");
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static String cleanTitle(String fileName) {
        String name = stripExtension(fileName);
        return name.replace('_', ' ').replace('.', ' ').replaceAll("\\s+", " ").trim();
    }

    private static String extractFolderLabel(String docId) {
        if (docId == null) return "Picked Folder";
        int colon = docId.indexOf(':');
        String tail = colon >= 0 ? docId.substring(colon + 1) : docId;
        if (tail.isEmpty()) return "USB / Storage Root";
        int slash = tail.lastIndexOf('/');
        return slash >= 0 ? tail.substring(slash + 1) : tail;
    }

    private static String resolveMime(String fileName, String existing) {
        if (existing != null && existing.startsWith("video/")) return existing;
        String lower = fileName.toLowerCase(Locale.US);
        if (lower.endsWith(".webm")) return "video/webm";
        if (lower.endsWith(".mkv")) return "video/x-matroska";
        if (lower.endsWith(".mov")) return "video/quicktime";
        if (lower.endsWith(".avi")) return "video/x-msvideo";
        return "video/mp4";
    }

    private static String hashId(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                sb.append(String.format(Locale.US, "%02x", digest[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(Math.abs(input.hashCode()));
        }
    }
}
