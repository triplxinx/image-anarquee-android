package studio.ellis.archivedesk;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.webkit.WebResourceResponse;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Persistent, read-only access to ZIPs chosen by the user in Android Files. */
final class TakeoutDocuments {
    private static final int MAX_READ = 128 * 1024 * 1024;
    private static final int MAX_LINKS = 64;
    private final ContentResolver resolver;
    private final SharedPreferences records;
    private final SharedPreferences watch;
    private final SharedPreferences ignored;

    TakeoutDocuments(Context context) {
        resolver = context.getContentResolver();
        records = context.getSharedPreferences("takeout-documents", Context.MODE_PRIVATE);
        watch = context.getSharedPreferences("takeout-watch-folder", Context.MODE_PRIVATE);
        ignored = context.getSharedPreferences("takeout-unlinked", Context.MODE_PRIVATE);
    }

    synchronized void link(Uri uri) throws Exception {
        if (uri == null || !"content".equals(uri.getScheme())) throw new IOException("Choose a file from Android Files");
        String name = "";
        long modified = 0;
        try (Cursor cursor = resolver.query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int modifiedIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED);
                if (nameIndex >= 0) name = cursor.getString(nameIndex);
                if (modifiedIndex >= 0) modified = cursor.getLong(modifiedIndex);
            }
        }
        if (name == null || !name.toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) {
            throw new IOException("Choose a downloaded ZIP file");
        }
        long size;
        try (ParcelFileDescriptor.AutoCloseInputStream stream = open(uri)) {
            size = stream.getChannel().size();
            byte[] signature = new byte[4];
            if (size < 22) throw new IOException("Download the complete ZIP to the phone first");
            new DataInputStream(stream).readFully(signature);
            if (signature[0] != 'P' || signature[1] != 'K') {
                throw new IOException("ZIP unavailable. Download it to the phone first");
            }
            stream.getChannel().position(size - 22);
        }

        register(uri, name, size, modified, "");
    }

    synchronized void setFolder(Uri tree) throws Exception {
        if (tree == null || !DocumentsContract.isTreeUri(tree)) throw new IOException("Choose a folder in Android Files");
        Uri folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        String name = "Takeout folder";
        try (Cursor cursor = resolver.query(folder, new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && cursor.getString(0) != null) name = cursor.getString(0);
        }
        resolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        String previous = watch.getString("uri", "");
        watch.edit().putString("uri", tree.toString()).putString("name", name).apply();
        if (!previous.equals(tree.toString())) releaseUnusedFolder(previous);
    }

    String folderName() {
        String uri = watch.getString("uri", "");
        for (android.content.UriPermission grant : resolver.getPersistedUriPermissions()) {
            if (grant.isReadPermission() && grant.getUri().toString().equals(uri)) return watch.getString("name", "");
        }
        return "";
    }

    JSONObject scanFolder() throws Exception {
        String folderUri = watch.getString("uri", "");
        if (folderName().isEmpty()) throw new IOException("Choose a Takeout folder to scan.");
        Uri tree = Uri.parse(folderUri);
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        String[] columns = {DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED};
        int added = 0, pending = 0, unavailable = 0;
        try (Cursor cursor = resolver.query(children, columns, null, null, null)) {
            if (cursor == null) throw new IOException("Unable to open the Takeout folder");
            while (cursor.moveToNext()) {
                String name = cursor.getString(1);
                if (name == null || !name.toLowerCase(Locale.ROOT).matches("takeout(?:[-_ ].+)?\\.zip")) continue;
                Uri file = DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0));
                long size = cursor.getLong(2), modified = cursor.getLong(3);
                if (ignored.getString(documentKey(file), "").equals(stamp(size, modified))
                        || alreadyLinked(file, size, modified)) continue;
                if (size < 22) { pending++; continue; }
                try {
                    if (completeZip(file, size)) {
                        if (register(file, name, size, modified, folderUri)) added++;
                    } else pending++;
                } catch (IOException | SecurityException e) {
                    unavailable++;
                }
            }
        }
        return new JSONObject().put("added", added).put("pending", pending).put("unavailable", unavailable);
    }

    private static String stamp(long size, long modified) { return size + ":" + modified; }

    private synchronized boolean alreadyLinked(Uri uri, long size, long modified) throws Exception {
        for (Map.Entry<String, ?> saved : records.getAll().entrySet()) {
            JSONObject value = new JSONObject((String)saved.getValue());
            if (sameDocument(uri, value) && value.getLong("size") == size && value.optLong("modified") == modified) return true;
        }
        return false;
    }

    private static String documentKey(Uri uri) {
        try { return uri.getAuthority() + ":" + DocumentsContract.getDocumentId(uri); }
        catch (IllegalArgumentException ignored) { return uri.toString(); }
    }

    private static boolean sameDocument(Uri uri, JSONObject value) {
        return documentKey(uri).equals(documentKey(Uri.parse(value.optString("uri"))));
    }

    private boolean completeZip(Uri uri, long size) throws IOException {
        try (ParcelFileDescriptor.AutoCloseInputStream stream = open(uri)) {
            if (stream.getChannel().size() != size) return false;
            byte[] tail = new byte[(int)Math.min(size, 65557)];
            stream.getChannel().position(size - tail.length);
            new DataInputStream(stream).readFully(tail);
            for (int p = tail.length - 22; p >= 0; p--) {
                if (tail[p] == 0x50 && tail[p+1] == 0x4b && tail[p+2] == 5 && tail[p+3] == 6
                        && p + 22 + ((tail[p+20] & 255) | ((tail[p+21] & 255) << 8)) == tail.length) return true;
            }
            return false;
        }
    }

    private synchronized boolean register(Uri uri, String name, long size, long modified, String tree) throws Exception {
        String replacedId = null;
        JSONObject previous = null;
        Map<String,?> savedRecords = records.getAll();
        for (Map.Entry<String, ?> saved : savedRecords.entrySet()) {
            JSONObject value = new JSONObject((String)saved.getValue());
            if (!sameDocument(uri, value)) continue;
            if (value.getLong("size") == size && value.optLong("modified") == modified) return false;
            replacedId = saved.getKey();
            previous = value;
            break;
        }
        if (replacedId == null && savedRecords.size() >= MAX_LINKS) throw new IOException("Unlink an old ZIP before adding more.");
        if (tree.isEmpty()) resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        String id = UUID.randomUUID().toString();
        JSONObject record = new JSONObject().put("uri", uri.toString()).put("name", name)
            .put("size", size).put("modified", modified).put("tree", tree);
        SharedPreferences.Editor edit = records.edit().putString(id, record.toString());
        if (replacedId != null) edit.remove(replacedId);
        edit.apply();
        if (previous != null && !previous.optString("uri").equals(uri.toString())) releaseRecord(previous);
        return true;
    }

    private void releaseRecord(JSONObject record) {
        String tree = record.optString("tree");
        if (!tree.isEmpty()) {
            releaseUnusedFolder(tree);
        } else {
            release(Uri.parse(record.optString("uri")));
        }
    }

    private void releaseUnusedFolder(String tree) {
        if (tree.isEmpty() || tree.equals(watch.getString("uri", ""))) return;
        for (Object saved : records.getAll().values()) {
            try {
                if (tree.equals(new JSONObject((String)saved).optString("tree"))) return;
            } catch (Exception ignored) {}
        }
        release(Uri.parse(tree));
    }

    private void release(Uri uri) {
        try {
            resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {}
    }

    synchronized String list() {
        JSONArray out = new JSONArray();
        for (Map.Entry<String, ?> entry : records.getAll().entrySet()) {
            try {
                JSONObject value = new JSONObject((String)entry.getValue());
                out.put(new JSONObject().put("id", entry.getKey()).put("name", value.getString("name"))
                    .put("size", value.getLong("size")));
            } catch (Exception ignored) {}
        }
        return out.toString();
    }

    synchronized void unlink(String id) {
        try {
            JSONObject value = record(id);
            records.edit().remove(id).apply();
            Uri uri = Uri.parse(value.getString("uri"));
            ignored.edit().putString(documentKey(uri), stamp(value.getLong("size"), value.optLong("modified"))).apply();
            releaseRecord(value);
        } catch (Exception ignored) {}
    }

    WebResourceResponse read(String id, String offset, String length) throws Exception {
        JSONObject value = record(id);
        long start = Long.parseLong(offset);
        int count = Integer.parseInt(length);
        long size = value.getLong("size");
        if (start < 0 || count <= 0 || count > MAX_READ || start > size - count) {
            throw new IOException("Invalid ZIP read");
        }
        ParcelFileDescriptor.AutoCloseInputStream stream = open(Uri.parse(value.getString("uri")));
        try {
            if (stream.getChannel().size() != size) throw new IOException("ZIP changed");
            stream.getChannel().position(start);
            Map<String,String> headers = new LinkedHashMap<>();
            headers.put("Content-Length", Integer.toString(count));
            headers.put("Cache-Control", "no-store");
            return new WebResourceResponse("application/octet-stream", null, 200, "OK", headers, new InputStream() {
                private int remaining = count;
                @Override public int read() throws IOException {
                    if (remaining == 0) return -1;
                    int next = stream.read();
                    if (next >= 0) remaining--;
                    return next;
                }
                @Override public int read(byte[] target, int at, int requested) throws IOException {
                    if (requested == 0) return 0;
                    if (remaining == 0) return -1;
                    int read = stream.read(target, at, Math.min(requested, remaining));
                    if (read > 0) remaining -= read;
                    return read;
                }
                @Override public void close() throws IOException { stream.close(); }
            });
        } catch (Exception e) {
            stream.close();
            throw e;
        }
    }

    private JSONObject record(String id) throws Exception {
        if (id == null || !id.matches("[0-9a-f-]{36}")) throw new IOException("Unknown ZIP");
        String value = records.getString(id, null);
        if (value == null) throw new IOException("ZIP is no longer linked");
        return new JSONObject(value);
    }

    private ParcelFileDescriptor.AutoCloseInputStream open(Uri uri) throws IOException {
        ParcelFileDescriptor file = resolver.openFileDescriptor(uri, "r");
        if (file == null) throw new IOException("ZIP unavailable");
        return new ParcelFileDescriptor.AutoCloseInputStream(file);
    }
}
