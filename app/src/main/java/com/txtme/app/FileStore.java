package com.txtme.app;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Process;
import android.provider.DocumentsContract;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SyncFailedException;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

final class FileStore {

    static final long MAX_EDITABLE_BYTES = 5L * 1024L * 1024L;
    static final long MAX_CONTENT_SEARCH_BYTES = 2L * 1024L * 1024L;
    static final int MAX_SEARCH_DEPTH = 3;
    private static final int SNIPPET_RADIUS = 40;
    private static final int SNIPPET_QUERY_MAX = 80;

    static final class Content {
        final String text;
        final boolean truncated;

        Content(String text, boolean truncated) {
            this.text = text;
            this.truncated = truncated;
        }
    }

    static final class Doc {
        final String name;
        final String mime;
        final Uri uri;
        final long lastModified;
        final long size;
        final boolean directory;
        final String snippet;
        final boolean nameMatch;

        Doc(String name, String mime, Uri uri, long lastModified, long size, boolean directory) {
            this(name, mime, uri, lastModified, size, directory, null, false);
        }

        Doc(String name, String mime, Uri uri, long lastModified, long size, boolean directory,
                String snippet, boolean nameMatch) {
            this.name = name;
            this.mime = mime;
            this.uri = uri;
            this.lastModified = lastModified;
            this.size = size;
            this.directory = directory;
            this.snippet = snippet;
            this.nameMatch = nameMatch;
        }
    }

    private final Context app;

    FileStore(Context context) {
        this.app = context.getApplicationContext();
    }

    private ContentResolver resolver() {
        return app.getContentResolver();
    }

    private Uri treeDocumentUri(Uri treeUri) {
        return DocumentsContract.buildDocumentUriUsingTree(
                treeUri, DocumentsContract.getTreeDocumentId(treeUri));
    }

    List<Doc> list(Uri treeUri) {
        List<Doc> out = new ArrayList<>();
        for (Doc d : children(treeUri, DocumentsContract.getTreeDocumentId(treeUri))) {
            if (!d.directory && isTxt(d)) {
                out.add(d);
            }
        }
        sortNewestFirst(out);
        return out;
    }

    static void sortNewestFirst(List<Doc> docs) {
        Collections.sort(docs, (a, b) -> Long.compare(b.lastModified, a.lastModified));
    }

    static boolean isTxt(Doc d) {
        return d.name != null && d.name.toLowerCase(Locale.ROOT).endsWith(".txt");
    }

    interface Cancellation {
        boolean isCancelled();
    }

    List<Doc> search(Uri treeUri, String query) {
        return search(treeUri, query, null);
    }

    List<Doc> search(Uri treeUri, String query, Cancellation cancellation) {
        List<Doc> out = new ArrayList<>();
        String needle = query == null ? "" : query.trim();
        if (needle.isEmpty()) {
            return out;
        }
        Set<String> visitedDirs = new HashSet<>();
        Set<String> seenFiles = new HashSet<>();
        walk(treeUri, DocumentsContract.getTreeDocumentId(treeUri), needle, out, 0,
                visitedDirs, seenFiles, cancellation);
        out = dedupeByUri(out);
        sortSearchResults(out);
        return out;
    }

    private void walk(Uri treeUri, String parentId, String query, List<Doc> out, int depth,
            Set<String> visitedDirs, Set<String> seenFiles, Cancellation cancellation) {
        if (!withinSearchDepth(depth) || isCancelled(cancellation) || !visitedDirs.add(parentId)) {
            return;
        }
        for (Doc d : children(treeUri, parentId)) {
            if (isCancelled(cancellation)) {
                return;
            }
            if (d.directory) {
                if (d.name != null && !d.name.startsWith(".")) {
                    walk(treeUri, DocumentsContract.getDocumentId(d.uri), query, out, depth + 1,
                            visitedDirs, seenFiles, cancellation);
                }
            } else if (isTxt(d)) {
                String key = d.uri == null ? String.valueOf(d.name) : d.uri.toString();
                if (!seenFiles.add(key)) {
                    continue;
                }
                boolean nameMatch = nameMatches(d.name, query);
                String snippet = nameMatch ? null : contentSnippet(d, query);
                if (nameMatch || snippet != null) {
                    out.add(new Doc(d.name, d.mime, d.uri, d.lastModified, d.size, false,
                            snippet, nameMatch));
                }
            }
        }
    }

    private String contentSnippet(Doc d, String query) {
        if (!isWithinContentSearchLimit(d.size)) {
            return null;
        }
        try {
            Content content = readLimited(d.uri, MAX_CONTENT_SEARCH_BYTES);
            if (content.truncated) {
                return null;
            }
            return snippet(content.text, query);
        } catch (Exception e) {
            return null;
        }
    }

    static boolean nameMatches(String name, String query) {
        if (name == null || query == null) {
            return false;
        }
        String needle = query.trim();
        if (needle.isEmpty()) {
            return false;
        }
        return indexOfIgnoreCase(name, needle) >= 0;
    }

    static int indexOfIgnoreCase(String text, String query) {
        if (text == null || query == null || query.isEmpty()) {
            return -1;
        }
        String lowerText = text.toLowerCase(Locale.ROOT);
        String lowerQuery = query.toLowerCase(Locale.ROOT);
        if (lowerText.length() == text.length() && lowerQuery.length() == query.length()) {
            return lowerText.indexOf(lowerQuery);
        }
        int max = text.length() - query.length();
        for (int i = 0; i <= max; i++) {
            if (text.regionMatches(true, i, query, 0, query.length())) {
                return i;
            }
        }
        return -1;
    }

    static String snippet(String text, String query) {
        if (text == null || text.isEmpty() || query == null) {
            return null;
        }
        String needle = query.trim();
        int index = indexOfIgnoreCase(text, needle);
        if (index < 0) {
            return null;
        }
        int start = Math.max(0, index - SNIPPET_RADIUS);
        int end = Math.min(text.length(),
                index + Math.min(needle.length(), SNIPPET_QUERY_MAX) + SNIPPET_RADIUS);
        if (start > 0 && Character.isLowSurrogate(text.charAt(start))) {
            start--;
        }
        if (end < text.length() && Character.isLowSurrogate(text.charAt(end))) {
            end++;
        }
        String body = text.substring(start, end).replaceAll("\\s+", " ").trim();
        StringBuilder result = new StringBuilder();
        if (start > 0) {
            result.append('\u2026');
        }
        result.append(body);
        if (end < text.length()) {
            result.append('\u2026');
        }
        return result.toString();
    }

    static List<Doc> dedupeByUri(List<Doc> docs) {
        Map<String, Doc> unique = new LinkedHashMap<>();
        for (Doc d : docs) {
            String key = d.uri != null ? d.uri.toString() : String.valueOf(d.name);
            Doc existing = unique.get(key);
            if (existing == null || (!existing.nameMatch && d.nameMatch)) {
                unique.put(key, d);
            }
        }
        return new ArrayList<>(unique.values());
    }

    static void sortSearchResults(List<Doc> docs) {
        Collections.sort(docs, (a, b) -> {
            if (a.nameMatch != b.nameMatch) {
                return a.nameMatch ? -1 : 1;
            }
            return Long.compare(b.lastModified, a.lastModified);
        });
    }

    static boolean withinSearchDepth(int depth) {
        return depth <= MAX_SEARCH_DEPTH;
    }

    static boolean isWithinContentSearchLimit(long size) {
        return size <= MAX_CONTENT_SEARCH_BYTES;
    }

    static boolean isCancelled(Cancellation cancellation) {
        return cancellation != null && cancellation.isCancelled();
    }

    private List<Doc> children(Uri treeUri, String parentDocumentId) {
        List<Doc> out = new ArrayList<>();
        Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocumentId);
        String[] projection = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                DocumentsContract.Document.COLUMN_SIZE
        };
        try (Cursor c = resolver().query(childrenUri, projection, null, null, null)) {
            if (c == null) {
                return out;
            }
            while (c.moveToNext()) {
                String id = c.getString(0);
                String name = c.getString(1);
                String mime = c.getString(2);
                long modified = c.isNull(3) ? 0L : c.getLong(3);
                long size = c.isNull(4) ? 0L : c.getLong(4);
                boolean directory = DocumentsContract.Document.MIME_TYPE_DIR.equals(mime);
                Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id);
                out.add(new Doc(name, mime, docUri, modified, size, directory));
            }
        } catch (RuntimeException ignored) {
            // Provider unavailable or permission revoked: return what we have.
        }
        return out;
    }

    String read(Uri docUri) throws IOException {
        try (InputStream in = resolver().openInputStream(docUri)) {
            return readUtf8(in, Long.MAX_VALUE).text;
        }
    }

    Content readLimited(Uri docUri, long maxBytes) throws IOException {
        try (InputStream in = resolver().openInputStream(docUri)) {
            return readUtf8(in, maxBytes);
        }
    }

    static Content readUtf8(InputStream in, long maxBytes) throws IOException {
        if (in == null) {
            throw new IOException("No stream");
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        boolean truncated = false;
        int read;
        while ((read = in.read(buffer)) != -1) {
            long remaining = maxBytes - total;
            if (read > remaining) {
                int allowed = (int) Math.max(0L, remaining);
                if (allowed > 0) {
                    bos.write(buffer, 0, allowed);
                }
                truncated = true;
                break;
            }
            bos.write(buffer, 0, read);
            total += read;
        }
        byte[] data = bos.toByteArray();
        int length = data.length;
        if (truncated) {
            length = completeUtf8PrefixLength(data, length);
        }
        return new Content(new String(data, 0, length, StandardCharsets.UTF_8), truncated);
    }

    private static int completeUtf8PrefixLength(byte[] data, int length) {
        int index = length - 1;
        while (index >= 0 && (data[index] & 0xC0) == 0x80) {
            index--;
        }
        if (index < 0) {
            return length;
        }
        int lead = data[index] & 0xFF;
        int expected;
        if ((lead & 0x80) == 0) {
            expected = 1;
        } else if ((lead & 0xE0) == 0xC0) {
            expected = 2;
        } else if ((lead & 0xF0) == 0xE0) {
            expected = 3;
        } else if ((lead & 0xF8) == 0xF0) {
            expected = 4;
        } else {
            return length;
        }
        return length - index < expected ? index : length;
    }

    long sizeOf(Uri docUri) {
        try (Cursor cursor = resolver().query(docUri,
                new String[]{DocumentsContract.Document.COLUMN_SIZE}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getLong(0);
            }
        } catch (Exception ignored) {
            // Size unknown; the caller falls back to a limited read.
        }
        return -1L;
    }

    long lastModifiedOf(Uri docUri) {
        try (Cursor cursor = resolver().query(docUri,
                new String[]{DocumentsContract.Document.COLUMN_LAST_MODIFIED}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getLong(0);
            }
        } catch (Exception ignored) {
            // Modification time unknown.
        }
        return -1L;
    }

    static byte[] encodeUtf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    void write(Uri docUri, String text) throws IOException {
        OutputStream out;
        try {
            out = resolver().openOutputStream(docUri, "wt");
        } catch (Exception e) {
            out = resolver().openOutputStream(docUri, "w");
        }
        if (out == null) {
            throw new IOException("No stream for " + docUri);
        }
        try (OutputStream stream = out) {
            stream.write(encodeUtf8(text));
            stream.flush();
        }
    }

    Uri create(Uri treeUri, String displayName) throws IOException {
        List<String> existing = new ArrayList<>();
        for (Doc d : children(treeUri, DocumentsContract.getTreeDocumentId(treeUri))) {
            if (d.name != null) {
                existing.add(d.name);
            }
        }
        String name = uniqueName(displayName, existing);
        Uri created = DocumentsContract.createDocument(resolver(), treeDocumentUri(treeUri), "text/plain", name);
        if (created == null) {
            throw new IOException("createDocument returned null");
        }
        return created;
    }

    void rename(Uri docUri, String displayName) throws IOException {
        requireRenamed(DocumentsContract.renameDocument(
                resolver(), docUri, normalizeName(displayName)));
    }

    static Uri requireRenamed(Uri renamed) throws IOException {
        if (renamed == null) {
            throw new IOException("renameDocument returned null");
        }
        return renamed;
    }

    void delete(Uri docUri) throws IOException {
        if (!DocumentsContract.deleteDocument(resolver(), docUri)) {
            throw new IOException("deleteDocument failed");
        }
    }

    private static String normalizeName(String displayName) {
        String name = displayName == null ? "" : displayName.trim();
        if (!name.toLowerCase(Locale.ROOT).endsWith(".txt")) {
            name = name + ".txt";
        }
        return name;
    }

    static String uniqueName(String displayName, Iterable<String> existingNames) {
        String name = normalizeName(displayName);
        Set<String> existing = new HashSet<>();
        if (existingNames != null) {
            for (String candidate : existingNames) {
                if (candidate != null) {
                    existing.add(candidate.toLowerCase(Locale.ROOT));
                }
            }
        }
        if (!existing.contains(name.toLowerCase(Locale.ROOT))) {
            return name;
        }
        String base = name.substring(0, name.length() - 4);
        int index = 1;
        while (existing.contains((base + " (" + index + ").txt").toLowerCase(Locale.ROOT))) {
            index++;
        }
        return base + " (" + index + ").txt";
    }

    boolean canWrite(Uri uri) {
        for (UriPermission permission : resolver().getPersistedUriPermissions()) {
            if (permission.isWritePermission() && isUnder(uri, permission.getUri())) {
                return true;
            }
        }
        return app.checkUriPermission(uri, Process.myPid(), Process.myUid(),
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED;
    }

    private static boolean isUnder(Uri uri, Uri tree) {
        String u = uri.toString();
        String t = tree.toString();
        return u.equals(t) || u.startsWith(t.endsWith("/") ? t : t + "/");
    }

    void takePersistable(Uri treeUri, int grantedFlags) {
        int flags = grantedFlags & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        if (flags == 0) {
            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION;
        }
        try {
            resolver().takePersistableUriPermission(treeUri, flags);
        } catch (SecurityException ignored) {
            // Provider may only grant read access; reading still works.
        }
    }

    boolean isTreeAccessible(Uri treeUri) {
        if (treeUri == null) {
            return false;
        }
        try (Cursor cursor = resolver().query(treeDocumentUri(treeUri),
                new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID}, null, null, null)) {
            return cursor != null && cursor.moveToFirst();
        } catch (Exception e) {
            return false;
        }
    }

    static String formatSize(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        }
        return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    DraftStore draftStore() {
        return new DraftStore(new File(app.getFilesDir(), "drafts"));
    }

    static String sha256Hex(String text) {
        return bytesToHex(sha256Bytes((text == null ? "" : text).getBytes(StandardCharsets.UTF_8)));
    }

    private static byte[] sha256Bytes(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return md.digest(bytes == null ? new byte[0] : bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String bytesToHex(byte[] bytes) {
        char[] hexChars = "0123456789abcdef".toCharArray();
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            out[i * 2] = hexChars[v >>> 4];
            out[i * 2 + 1] = hexChars[v & 0x0F];
        }
        return new String(out);
    }

    private static String stringToHex(String text) {
        return bytesToHex((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
    }

    private static int hexDigit(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }

    private static int lowerHexDigit(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        return -1;
    }

    private static byte[] parseLowercaseSha256Hex(String hex) {
        if (hex == null || hex.length() != 64) {
            return null;
        }
        byte[] out = new byte[32];
        for (int i = 0; i < 32; i++) {
            int hi = lowerHexDigit(hex.charAt(i * 2));
            int lo = lowerHexDigit(hex.charAt(i * 2 + 1));
            if (hi < 0 || lo < 0) {
                return null;
            }
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    private static String decodeStrictUtf8(byte[] bytes, int offset, int length) {
        try {
            CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            return decoder.decode(ByteBuffer.wrap(bytes, offset, length)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    private static String hexToString(String hex) {
        if (hex == null || (hex.length() & 1) != 0) {
            return null;
        }
        byte[] bytes = new byte[hex.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            int hi = hexDigit(hex.charAt(i * 2));
            int lo = hexDigit(hex.charAt(i * 2 + 1));
            if (hi < 0 || lo < 0) {
                return null;
            }
            bytes[i] = (byte) ((hi << 4) | lo);
        }
        return decodeStrictUtf8(bytes, 0, bytes.length);
    }

    static final class Draft {
        final String uri;
        final String displayName;
        final String baseSha256;
        final long baseModified;
        final long baseSize;
        final long savedAt;
        final String text;
        final boolean integrityVerified;

        Draft(String uri, String displayName, String baseSha256,
                long baseModified, long baseSize, long savedAt, String text) {
            this(uri, displayName, baseSha256, baseModified, baseSize, savedAt, text, false);
        }

        Draft(String uri, String displayName, String baseSha256,
                long baseModified, long baseSize, long savedAt, String text,
                boolean integrityVerified) {
            this.uri = uri;
            this.displayName = displayName == null ? "" : displayName;
            this.baseSha256 = baseSha256 == null ? "" : baseSha256;
            this.baseModified = baseModified;
            this.baseSize = baseSize;
            this.savedAt = savedAt;
            this.text = text == null ? "" : text;
            this.integrityVerified = integrityVerified;
        }
    }

    enum RecoveryAction {
        NONE,
        ALREADY_SYNCED,
        RESTORE_CLEAN,
        CONFLICT_EXTERNAL_MODIFIED,
        SOURCE_UNAVAILABLE
    }

    static final class RecoveryEvaluation {
        final RecoveryAction action;
        final Draft draft;
        final boolean externalNewer;

        RecoveryEvaluation(RecoveryAction action, Draft draft, boolean externalNewer) {
            this.action = action;
            this.draft = draft;
            this.externalNewer = externalNewer;
        }
    }

    static final class DraftStore {
        private static final String HEADER_MAGIC_V1 = "TXTMEDRAFT1";
        private static final String HEADER_MAGIC_V2 = "TXTMEDRAFT2";
        private static final String HEADER_END = "---";
        private static final String DRAFT_EXT = ".draft";
        private static final String TMP_EXT = ".tmp";
        static final int MAX_HEADER_BYTES = 16 * 1024;
        static final long MAX_DRAFT_BYTES = 16L * 1024L * 1024L;
        private static final Map<String, WeakReference<DirState>> DIR_STATES = new HashMap<>();

        private static final class DirState {
            final Object dirLock = new Object();
            final Map<String, Integer> activeTmps = new HashMap<>();
            final Map<String, WeakReference<Object>> uriLocks = new HashMap<>();

            Object lockForKey(String key) {
                synchronized (uriLocks) {
                    Iterator<Map.Entry<String, WeakReference<Object>>> it =
                            uriLocks.entrySet().iterator();
                    while (it.hasNext()) {
                        if (it.next().getValue().get() == null) {
                            it.remove();
                        }
                    }
                    WeakReference<Object> ref = uriLocks.get(key);
                    Object existing = ref == null ? null : ref.get();
                    if (existing != null) {
                        return existing;
                    }
                    Object created = new Object();
                    uriLocks.put(key, new WeakReference<>(created));
                    return created;
                }
            }

            void unmarkTempActive(String tmpName) {
                synchronized (dirLock) {
                    Integer count = activeTmps.get(tmpName);
                    if (count == null || count <= 1) {
                        activeTmps.remove(tmpName);
                    } else {
                        activeTmps.put(tmpName, count - 1);
                    }
                }
            }

            boolean isTempActive(String tmpName) {
                Integer count = activeTmps.get(tmpName);
                return count != null && count > 0;
            }
        }

        private static DirState dirStateFor(File dir) {
            if (dir == null) {
                return new DirState();
            }
            String key;
            try {
                key = dir.getCanonicalPath();
            } catch (IOException e) {
                key = dir.getAbsolutePath();
            }
            synchronized (DIR_STATES) {
                Iterator<Map.Entry<String, WeakReference<DirState>>> it =
                        DIR_STATES.entrySet().iterator();
                while (it.hasNext()) {
                    if (it.next().getValue().get() == null) {
                        it.remove();
                    }
                }
                WeakReference<DirState> ref = DIR_STATES.get(key);
                DirState existing = ref == null ? null : ref.get();
                if (existing != null) {
                    return existing;
                }
                DirState created = new DirState();
                DIR_STATES.put(key, new WeakReference<>(created));
                return created;
            }
        }

        interface Ops {
            OutputStream openTemp(File tmp) throws IOException;

            void sync(OutputStream out) throws IOException;

            boolean rename(File from, File to);

            boolean delete(File file);
        }

        private static final Ops DEFAULT_OPS = new Ops() {
            @Override
            public OutputStream openTemp(File tmp) throws IOException {
                return new FileOutputStream(tmp);
            }

            @Override
            public void sync(OutputStream out) throws IOException {
                if (out instanceof FileOutputStream) {
                    ((FileOutputStream) out).getFD().sync();
                }
            }

            @Override
            public boolean rename(File from, File to) {
                return from.renameTo(to);
            }

            @Override
            public boolean delete(File file) {
                return file.delete();
            }
        };

        private final File dir;
        private final Ops ops;
        private final DirState state;

        DraftStore(File dir) {
            this(dir, DEFAULT_OPS);
        }

        DraftStore(File dir, Ops ops) {
            this.dir = dir;
            this.ops = ops == null ? DEFAULT_OPS : ops;
            this.state = dirStateFor(dir);
        }

        String keyForUri(String uri) {
            return sha256Hex(uri);
        }

        File draftFile(String uri) {
            return new File(dir, keyForUri(uri) + DRAFT_EXT);
        }

        void saveDraft(Draft draft) throws IOException {
            if (draft == null || draft.uri == null || draft.uri.isEmpty()) {
                throw new IOException("Invalid draft URI");
            }
            String key = keyForUri(draft.uri);
            byte[] bodyBytes = encodeUtf8(draft.text);
            String bodySha256 = bytesToHex(sha256Bytes(bodyBytes));
            StringBuilder header = new StringBuilder();
            header.append(HEADER_MAGIC_V2).append('\n')
                    .append("uri=").append(stringToHex(draft.uri)).append('\n')
                    .append("name=").append(stringToHex(draft.displayName)).append('\n')
                    .append("baseSha256=").append(draft.baseSha256).append('\n')
                    .append("baseModified=").append(draft.baseModified).append('\n')
                    .append("baseSize=").append(draft.baseSize).append('\n')
                    .append("savedAt=").append(draft.savedAt).append('\n')
                    .append("bodyBytes=").append(bodyBytes.length).append('\n')
                    .append("bodySha256=").append(bodySha256).append('\n')
                    .append(HEADER_END).append('\n');
            byte[] headerBytes = header.toString().getBytes(StandardCharsets.UTF_8);

            Object uriLock = state.lockForKey(key);
            synchronized (uriLock) {
                String tmpName = key + TMP_EXT;
                File target = new File(dir, key + DRAFT_EXT);
                File tmp = new File(dir, tmpName);
                synchronized (state.dirLock) {
                    if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
                        throw new IOException("Could not create drafts directory");
                    }
                    Integer count = state.activeTmps.get(tmpName);
                    state.activeTmps.put(tmpName, count == null ? 1 : count + 1);
                }
                try {
                    try (OutputStream out = ops.openTemp(tmp)) {
                        out.write(headerBytes);
                        out.write(bodyBytes);
                        out.flush();
                        try {
                            ops.sync(out);
                        } catch (SyncFailedException ignored) {
                            // Filesystem may not support fsync; proceed with rename.
                        }
                    }
                    if (!ops.rename(tmp, target)) {
                        throw new IOException("Could not replace draft file");
                    }
                } catch (IOException | RuntimeException e) {
                    if (tmp.isFile()) {
                        ops.delete(tmp);
                    }
                    if (e instanceof IOException) {
                        throw (IOException) e;
                    }
                    throw new IOException("Draft write failed", e);
                } finally {
                    state.unmarkTempActive(tmpName);
                }
            }
        }

        Draft loadDraft(String uri) {
            if (uri == null || uri.isEmpty()) {
                return null;
            }
            String key = keyForUri(uri);
            synchronized (state.lockForKey(key)) {
                File target = new File(dir, key + DRAFT_EXT);
                if (!target.isFile()) {
                    return null;
                }
                Draft draft = readDraftFile(target);
                if (draft == null || !uri.equals(draft.uri)) {
                    return null;
                }
                return draft;
            }
        }

        List<Draft> listDrafts() {
            List<File> candidateDrafts = new ArrayList<>();
            synchronized (state.dirLock) {
                if (!dir.isDirectory()) {
                    return new ArrayList<>();
                }
                File[] files = dir.listFiles();
                if (files == null) {
                    return new ArrayList<>();
                }
                for (File f : files) {
                    if (!f.isFile()) {
                        continue;
                    }
                    String name = f.getName();
                    if (name.endsWith(TMP_EXT)) {
                        if (!state.isTempActive(name)) {
                            ops.delete(f);
                        }
                    } else if (name.endsWith(DRAFT_EXT)) {
                        candidateDrafts.add(f);
                    }
                }
            }
            List<Draft> out = new ArrayList<>();
            for (File f : candidateDrafts) {
                if (!f.isFile()) {
                    continue;
                }
                String name = f.getName();
                Draft d = readDraftFile(f);
                if (d != null && (keyForUri(d.uri) + DRAFT_EXT).equals(name)) {
                    out.add(d);
                }
            }
            Collections.sort(out, (a, b) -> Long.compare(b.savedAt, a.savedAt));
            return out;
        }

        void deleteDraft(String uri) {
            if (uri == null || uri.isEmpty()) {
                return;
            }
            String key = keyForUri(uri);
            synchronized (state.lockForKey(key)) {
                File target = new File(dir, key + DRAFT_EXT);
                if (target.isFile()) {
                    ops.delete(target);
                }
                File tmp = new File(dir, key + TMP_EXT);
                if (tmp.isFile()) {
                    ops.delete(tmp);
                }
            }
        }

        boolean deleteDraftIfTextMatches(String uri, String savedText) {
            if (uri == null || uri.isEmpty()) {
                return false;
            }
            String expected = savedText == null ? "" : savedText;
            String key = keyForUri(uri);
            synchronized (state.lockForKey(key)) {
                Draft existing = loadDraft(uri);
                if (existing == null || !Objects.equals(existing.text, expected)) {
                    return false;
                }
                deleteDraft(uri);
                return !draftFile(uri).exists();
            }
        }

        static RecoveryEvaluation evaluateRecovery(
                Draft draft, String currentFileText, long currentFileModified, boolean sourceReadable) {
            return evaluateRecovery(draft, currentFileText, currentFileModified, sourceReadable, false);
        }

        static RecoveryEvaluation evaluateRecovery(
                Draft draft, String currentFileText, long currentFileModified,
                boolean sourceReadable, boolean currentFileTruncated) {
            if (draft == null) {
                return new RecoveryEvaluation(RecoveryAction.NONE, null, false);
            }
            if (!sourceReadable) {
                return new RecoveryEvaluation(RecoveryAction.SOURCE_UNAVAILABLE, draft, false);
            }
            if (currentFileTruncated) {
                boolean externalNewer = currentFileModified > 0 && draft.savedAt > 0
                        && currentFileModified > draft.savedAt;
                return new RecoveryEvaluation(
                        RecoveryAction.CONFLICT_EXTERNAL_MODIFIED, draft, externalNewer);
            }
            String currentText = currentFileText == null ? "" : currentFileText;
            if (currentText.equals(draft.text)) {
                return new RecoveryEvaluation(RecoveryAction.ALREADY_SYNCED, draft, false);
            }
            String currentSha = sha256Hex(currentText);
            if (!draft.baseSha256.isEmpty() && draft.baseSha256.equals(currentSha)) {
                return new RecoveryEvaluation(RecoveryAction.RESTORE_CLEAN, draft, false);
            }
            boolean externalNewer = currentFileModified > 0 && draft.savedAt > 0
                    && currentFileModified > draft.savedAt;
            return new RecoveryEvaluation(
                    RecoveryAction.CONFLICT_EXTERNAL_MODIFIED, draft, externalNewer);
        }

        private static Draft readDraftFile(File file) {
            long fileLen = file.length();
            if (fileLen <= 0L || fileLen > MAX_DRAFT_BYTES) {
                return null;
            }
            byte[] headerBuf = new byte[MAX_HEADER_BYTES];
            int headerRead = 0;
            boolean hitEof = false;
            int pos = 0;
            String magic = null;
            boolean isV2 = false;
            String uri = null;
            String name = "";
            String baseSha256 = "";
            long baseModified = -1L;
            long baseSize = -1L;
            long savedAt = 0L;
            long expectedBodyBytes = -1L;
            byte[] expectedBodyDigest = null;
            boolean headerEnded = false;
            boolean seenUri = false;
            boolean seenName = false;
            boolean seenBaseSha256 = false;
            boolean seenBaseModified = false;
            boolean seenBaseSize = false;
            boolean seenSavedAt = false;
            boolean seenBodyBytes = false;
            boolean seenBodySha256 = false;

            try (FileInputStream in = new FileInputStream(file)) {
                while (headerRead < MAX_HEADER_BYTES) {
                    int n = in.read(headerBuf, headerRead, MAX_HEADER_BYTES - headerRead);
                    if (n == -1) {
                        hitEof = true;
                        break;
                    }
                    headerRead += n;
                }
                while (pos < headerRead) {
                    int nl = -1;
                    for (int i = pos; i < headerRead; i++) {
                        if (headerBuf[i] == '\n') {
                            nl = i;
                            break;
                        }
                    }
                    if (nl < 0) {
                        return null;
                    }
                    String line = decodeStrictUtf8(headerBuf, pos, nl - pos);
                    if (line == null) {
                        return null;
                    }
                    pos = nl + 1;
                    if (magic == null) {
                        if (HEADER_MAGIC_V2.equals(line)) {
                            isV2 = true;
                        } else if (!HEADER_MAGIC_V1.equals(line)) {
                            return null;
                        }
                        magic = line;
                        continue;
                    }
                    if (HEADER_END.equals(line)) {
                        headerEnded = true;
                        break;
                    }
                    int eq = line.indexOf('=');
                    if (eq <= 0) {
                        continue;
                    }
                    String k = line.substring(0, eq);
                    String v = line.substring(eq + 1);
                    if ("uri".equals(k)) {
                        if (seenUri) {
                            return null;
                        }
                        String decoded = hexToString(v);
                        if (decoded == null) {
                            return null;
                        }
                        uri = decoded;
                        seenUri = true;
                    } else if ("name".equals(k)) {
                        if (seenName) {
                            return null;
                        }
                        String decoded = hexToString(v);
                        if (decoded == null) {
                            return null;
                        }
                        name = decoded;
                        seenName = true;
                    } else if ("baseSha256".equals(k)) {
                        if (seenBaseSha256) {
                            return null;
                        }
                        baseSha256 = v;
                        seenBaseSha256 = true;
                    } else if ("baseModified".equals(k)) {
                        if (seenBaseModified) {
                            return null;
                        }
                        baseModified = parseLongOrDefault(v, -1L);
                        seenBaseModified = true;
                    } else if ("baseSize".equals(k)) {
                        if (seenBaseSize) {
                            return null;
                        }
                        baseSize = parseLongOrDefault(v, -1L);
                        seenBaseSize = true;
                    } else if ("savedAt".equals(k)) {
                        if (seenSavedAt) {
                            return null;
                        }
                        savedAt = parseLongOrDefault(v, 0L);
                        seenSavedAt = true;
                    } else if ("bodyBytes".equals(k)) {
                        if (!isV2 || seenBodyBytes) {
                            return null;
                        }
                        expectedBodyBytes = parseNonNegativeBoundedLong(v, MAX_DRAFT_BYTES);
                        if (expectedBodyBytes < 0L) {
                            return null;
                        }
                        seenBodyBytes = true;
                    } else if ("bodySha256".equals(k)) {
                        if (!isV2 || seenBodySha256) {
                            return null;
                        }
                        expectedBodyDigest = parseLowercaseSha256Hex(v);
                        if (expectedBodyDigest == null) {
                            return null;
                        }
                        seenBodySha256 = true;
                    }
                }
                if (!headerEnded || uri == null || uri.isEmpty()) {
                    return null;
                }
                if (isV2 && (!seenBodyBytes || !seenBodySha256)) {
                    return null;
                }
                int initialBody = headerRead - pos;
                if (isV2) {
                    if (expectedBodyBytes > MAX_DRAFT_BYTES - pos) {
                        return null;
                    }
                    if (hitEof && initialBody != expectedBodyBytes) {
                        return null;
                    }
                    if (!hitEof && initialBody > expectedBodyBytes) {
                        return null;
                    }
                }
                MessageDigest md = null;
                if (isV2) {
                    try {
                        md = MessageDigest.getInstance("SHA-256");
                    } catch (NoSuchAlgorithmException e) {
                        throw new IllegalStateException("SHA-256 unavailable", e);
                    }
                }
                String body;
                if (hitEof) {
                    if (md != null) {
                        if (initialBody > 0) {
                            md.update(headerBuf, pos, initialBody);
                        }
                        if (!MessageDigest.isEqual(md.digest(), expectedBodyDigest)) {
                            return null;
                        }
                    }
                    body = decodeStrictUtf8(headerBuf, pos, initialBody);
                } else {
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    long actualBodyBytes = 0L;
                    if (initialBody > 0) {
                        bos.write(headerBuf, pos, initialBody);
                        if (md != null) {
                            md.update(headerBuf, pos, initialBody);
                        }
                        actualBodyBytes += initialBody;
                    }
                    long totalRead = headerRead;
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        totalRead += n;
                        if (totalRead > MAX_DRAFT_BYTES) {
                            return null;
                        }
                        actualBodyBytes += n;
                        if (isV2 && actualBodyBytes > expectedBodyBytes) {
                            return null;
                        }
                        bos.write(buf, 0, n);
                        if (md != null) {
                            md.update(buf, 0, n);
                        }
                    }
                    if (isV2) {
                        if (actualBodyBytes != expectedBodyBytes) {
                            return null;
                        }
                        if (!MessageDigest.isEqual(md.digest(), expectedBodyDigest)) {
                            return null;
                        }
                    }
                    byte[] bodyBytes = bos.toByteArray();
                    body = decodeStrictUtf8(bodyBytes, 0, bodyBytes.length);
                }
                if (body == null) {
                    return null;
                }
                return new Draft(uri, name, baseSha256, baseModified, baseSize, savedAt, body, isV2);
            } catch (IOException e) {
                return null;
            }
        }

        private static long parseNonNegativeBoundedLong(String value, long max) {
            if (value == null || value.isEmpty()) {
                return -1L;
            }
            if (value.length() > 1 && value.charAt(0) == '0') {
                return -1L;
            }
            long result = 0L;
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                if (c < '0' || c > '9') {
                    return -1L;
                }
                int digit = c - '0';
                if (result > (max - digit) / 10L) {
                    return -1L;
                }
                result = result * 10L + digit;
            }
            return result;
        }

        private static long parseLongOrDefault(String value, long fallback) {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException e) {
                return fallback;
            }
        }
    }
}
