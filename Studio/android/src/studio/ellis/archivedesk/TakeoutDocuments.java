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
import org.json.JSONArray;
import org.json.JSONObject;

/** Persistent, read-only access to ZIPs chosen by the user in Android Files. */
final class TakeoutDocuments {
    private static final int MAX_READ = 128 * 1024 * 1024;
    private static final int MAX_LINKS = 64;
    private final ContentResolver resolver;
    private final SharedPreferences records;

    TakeoutDocuments(Context context) {
        resolver = context.getContentResolver();
        records = context.getSharedPreferences("takeout-documents", Context.MODE_PRIVATE);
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

        String id = null;
        for (Map.Entry<String, ?> saved : records.getAll().entrySet()) {
            JSONObject record = new JSONObject((String)saved.getValue());
            if (uri.toString().equals(record.getString("uri"))) {
                id = saved.getKey();
                if (record.getLong("size") != size || record.optLong("modified") != modified) {
                    records.edit().remove(id).apply();
                    id = null;
                }
                break;
            }
        }
        if (id == null && records.getAll().size() >= MAX_LINKS) {
            throw new IOException("Unlink a previously imported ZIP before adding more");
        }
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (id == null) id = UUID.randomUUID().toString();
        JSONObject record = new JSONObject().put("uri", uri.toString()).put("name", name)
            .put("size", size).put("modified", modified);
        records.edit().putString(id, record.toString()).apply();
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
            resolver.releasePersistableUriPermission(Uri.parse(value.getString("uri")), Intent.FLAG_GRANT_READ_URI_PERMISSION);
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
