package com.xxxink.bridge;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;

/** Private staged files and their link state. Never use the public website root here. */
final class SecretShares {
    static final String PREFIX = "/secretshit/";
    static final String PUBLIC_URL = "https://777.xxxink.xyz";
    static final String TOKEN_PATTERN = "[0-9a-f]{48}";
    static final int[] DURATIONS = {777, 7 * 60 + 77, 7 * 3600 + 7 * 60 + 7};
    private static final SecureRandom RANDOM = new SecureRandom();
    private static SecretShares instance;

    static synchronized SecretShares in(File filesDir) throws IOException {
        if (instance == null) instance = new SecretShares(new File(filesDir, "private-777-shares"));
        return instance;
    }

    static final class Share {
        final String token, name;
        final long expires;
        final File file;
        volatile String recipient;
        volatile boolean revoked;

        Share(String token, String name, long expires, File file, String recipient) {
            this.token = token;
            this.name = name;
            this.expires = expires;
            this.file = file;
            this.recipient = recipient;
        }

        String path() { return PREFIX + token; }
        boolean claimed() { return !recipient.isEmpty(); }
        boolean matches(String credential) { return claimed() && recipient.equals(credential); }
    }

    private final File directory;
    private final Map<String, Share> shares = new HashMap<>();

    SecretShares(File directory) throws IOException {
        this.directory = directory;
        Files.createDirectories(directory.toPath());
        File[] entries = directory.listFiles();
        if (entries == null) throw new IOException("Private share storage is unavailable.");
        for (File entry : entries) {
            String filename = entry.getName();
            if (!filename.matches(TOKEN_PATTERN + "\\.json")) continue;
            String token = filename.substring(0, 48);
            File data = data(token);
            try {
                JSONObject meta = new JSONObject(new String(Files.readAllBytes(entry.toPath()), StandardCharsets.UTF_8));
                String recipient = meta.getString("recipient");
                if (!data.isFile() || (!recipient.isEmpty() && !recipient.matches(TOKEN_PATTERN))) continue;
                Share share = new Share(token, meta.getString("name"), meta.getLong("expires"), data, recipient);
                shares.put(token, share);
            } catch (Exception ignored) {
                // Incomplete or corrupt records must never become downloadable.
                Files.deleteIfExists(entry.toPath());
            }
        }
        for (File entry : entries) {
            String filename = entry.getName();
            if (filename.endsWith(".tmp") || (filename.matches(TOKEN_PATTERN + "\\.(bin|json)")
                    && !shares.containsKey(filename.substring(0, 48)))) {
                Files.deleteIfExists(entry.toPath());
            }
        }
        prune();
    }

    Share stage(InputStream input, String name, int seconds) throws IOException {
        if (input == null) throw new IOException("The file manager did not provide a readable file.");
        String token = random();
        File staged = new File(directory, token + ".copy.tmp");
        File data = data(token);
        boolean saved = false;
        try {
            try (OutputStream output = Files.newOutputStream(staged.toPath())) {
                byte[] buffer = new byte[256 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("Sharing cancelled.");
                    output.write(buffer, 0, read);
                }
            }
            if (Thread.currentThread().isInterrupted()) throw new IOException("Sharing cancelled.");
            Files.move(staged.toPath(), data.toPath(), StandardCopyOption.ATOMIC_MOVE);
            Share share = new Share(token, name, System.currentTimeMillis() + seconds * 1000L, data, "");
            synchronized (this) {
                persist(share, "");
                shares.put(token, share);
            }
            saved = true;
            return share;
        } finally {
            Files.deleteIfExists(staged.toPath());
            if (!saved) Files.deleteIfExists(data.toPath());
        }
    }

    synchronized Share get(String token) {
        Share share = shares.get(token);
        if (share != null && !share.claimed() && share.expires <= System.currentTimeMillis()) {
            discard(share);
            return null;
        }
        return share;
    }

    synchronized String claim(String token, String credential) throws IOException {
        Share share = get(token);
        if (share == null) return null;
        if (share.claimed()) return share.matches(credential) ? credential : null;
        String key = random();
        persist(share, key);
        share.recipient = key;
        return key;
    }

    synchronized boolean confirm(String token, String credential) {
        Share share = get(token);
        return share != null && share.matches(credential) && discard(share);
    }

    synchronized boolean revoke(String token) {
        Share share = shares.get(token);
        return share == null || discard(share);
    }

    synchronized void prune() {
        long now = System.currentTimeMillis();
        for (Share share : new ArrayList<>(shares.values())) {
            if (!share.claimed() && share.expires <= now) discard(share);
        }
    }

    synchronized List<Share> list() {
        prune();
        List<Share> result = new ArrayList<>(shares.values());
        result.sort(Comparator.comparingLong((Share share) -> share.expires).reversed());
        return result;
    }

    private boolean discard(Share share) {
        try {
            Files.deleteIfExists(metadata(share.token).toPath());
        } catch (IOException ignored) {
            return false;
        }
        share.revoked = true;
        shares.remove(share.token);
        try {
            Files.deleteIfExists(share.file.toPath());
        } catch (IOException ignored) {
            // The startup pass retries removal of orphaned data.
        }
        return true;
    }

    private void persist(Share share, String recipient) throws IOException {
        File temp = new File(directory, share.token + ".json.tmp");
        try {
            JSONObject meta = new JSONObject();
            meta.put("name", share.name);
            meta.put("expires", share.expires);
            meta.put("recipient", recipient);
            Files.write(temp.toPath(), meta.toString().getBytes(StandardCharsets.UTF_8));
            Files.move(temp.toPath(), metadata(share.token).toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (org.json.JSONException e) {
            throw new IOException("Cannot save private share.", e);
        } finally {
            Files.deleteIfExists(temp.toPath());
        }
    }

    private File metadata(String token) { return new File(directory, token + ".json"); }
    private File data(String token) { return new File(directory, token + ".bin"); }

    private static String random() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        char[] hex = "0123456789abcdef".toCharArray();
        StringBuilder result = new StringBuilder(48);
        for (byte value : bytes) result.append(hex[(value & 0xff) >>> 4]).append(hex[value & 15]);
        return result.toString();
    }
}
