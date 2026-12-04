package com.xxxink.bridge;

import android.net.Uri;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.FilterInputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import static fi.iki.elonen.NanoHTTPD.*;

final class LargeFiles {
    private static final String BINARY = "application/octet-stream";
    private static final int PAGE_SIZE = 48;

    static boolean allowed(String name) {
        return name != null && name.length() <= 255 && !name.startsWith(".")
                && name.indexOf('/') < 0 && name.indexOf(92) < 0
                && name.chars().noneMatch(Character::isISOControl)
                && name.toLowerCase(Locale.ROOT).matches(".*\\.(mp4|webm|mp3|wav|pdf|zip|iso|7z|tar|gz|mkv|mov)$");
    }

    static Response serve(File root, String uri, IHTTPSession session) throws IOException {
        File directory = new File(root.getCanonicalFile(), "files");
        if (!directory.getCanonicalFile().equals(directory)) return fail(Response.Status.FORBIDDEN);
        if (uri.equals("/files") || uri.equals("/files/")) return list(directory, session);

        String name = uri.substring("/files/".length());
        if (!allowed(name)) return fail(Response.Status.NOT_FOUND);
        File candidate = new File(directory, name);
        if (!candidate.getCanonicalFile().equals(candidate) || !candidate.isFile()) return fail(Response.Status.NOT_FOUND);
        String mime = mime(name);
        boolean download = "1".equals(session.getParms().get("download")) || mime.equals(BINARY);
        return stream(candidate, session, mime, download ? name : null);
    }

    private static Response list(File directory, IHTTPSession session) throws IOException {
        String query = session.getParms().get("q");
        query = query == null ? "" : query.trim();
        if (query.length() > 160) query = query.substring(0, 160);
        String lower = query.toLowerCase(Locale.ROOT);
        int offset;
        try {
            offset = Math.max(0, Integer.parseInt(session.getParms().get("start")));
        } catch (NumberFormatException e) {
            offset = 0;
        }
        StringBuilder html = new StringBuilder("<!doctype html><html lang=en><meta charset=utf-8>"
                + "<meta name=viewport content='width=device-width,initial-scale=1'><title>XXX!NK File library</title>"
                + "<link rel=stylesheet href='/_pocket/mobile.css'><header><a class=action href='/'>XXX!NK / Home</a>"
                + "<h1>File library</h1></header><main><div class=page-tools>"
                + "<button type=button data-reader aria-pressed=false>Reader mode</button>"
                + "<button type=button data-share>Share page</button><input data-share-link aria-label='Page link' readonly hidden></div>"
                + "<form class=collection-filter method=get action='/files/'><label for=q>Find a file"
                + "<input id=q name=q type=search maxlength=160 value='" + PhpCompat.esc(query)
                + "'></label><button>Search</button></form><div class=grid>");
        File[] files = directory.listFiles();
        int count = 0;
        if (files != null) {
            Arrays.sort(files, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
            for (File file : files) {
                String name = file.getName();
                if (!allowed(name) || !name.toLowerCase(Locale.ROOT).contains(lower) || !file.isFile()
                        || !file.getCanonicalFile().equals(file)) continue;
                int position = count++;
                if (position < offset || position - offset >= PAGE_SIZE) continue;
                String link = "/files/" + PhpCompat.esc(Uri.encode(name));
                html.append("<article class=media-card><h2>").append(PhpCompat.esc(name)).append("</h2><p>")
                        .append(String.format(Locale.ROOT, "%,d bytes", file.length())).append("</p>");
                String mime = mime(name);
                if (mime.startsWith("video/")) html.append("<video controls playsinline preload=none src='").append(link).append("'></video>");
                if (mime.startsWith("audio/")) html.append("<audio controls preload=none src='").append(link).append("'></audio>");
                html.append("<a class=action href='").append(link).append("?download=1' download>Download</a></article>");
            }
        }
        html.append("</div><p role=status>").append(count).append(count == 1 ? " file" : " files").append("</p>");
        if (offset > 0 || count - offset > PAGE_SIZE) {
            String url = "/files/?q=" + PhpCompat.esc(Uri.encode(query)) + "&amp;start=";
            html.append("<nav aria-label='File pages'>");
            if (offset > 0) html.append("<a href='").append(url).append(Math.max(0, offset - PAGE_SIZE)).append("'>Previous</a>");
            if (count - offset > PAGE_SIZE) html.append("<a href='").append(url).append(offset + PAGE_SIZE).append("'>Next</a>");
            html.append("</nav>");
        }
        html.append("</main><script src='/_pocket/mobile.js' defer></script></html>");
        Response response = newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html.toString());
        response.addHeader("Cache-Control", "no-store");
        return response;
    }

    private static String mime(String name) {
        String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        switch (extension) {
            case "mp4": return "video/mp4";
            case "webm": return "video/webm";
            case "mp3": return "audio/mpeg";
            case "wav": return "audio/wav";
            default: return BINARY;
        }
    }

    private static Response fail(Response.Status status) {
        return newFixedLengthResponse(status, "text/plain", status.getDescription());
    }

    private static final class Span {
        final long start, end;
        final boolean partial;
        Span(long start, long end, boolean partial) {
            this.start = start;
            this.end = end;
            this.partial = partial;
        }
        long length() { return end - start + 1; }
    }

    private static Span range(long size, IHTTPSession session) {
        String range = session.getMethod() == Method.GET && !session.getHeaders().containsKey("if-range")
                ? session.getHeaders().get("range") : null;
        if (range == null) return new Span(0, size - 1, false);
        if (size <= 0 || !range.matches("bytes=(?:[0-9]+-[0-9]*|-[0-9]+)")) return null;
        String[] parts = range.substring(6).split("-", -1);
        try {
            long start = parts[0].isEmpty() ? Math.max(0, size - Long.parseLong(parts[1])) : Long.parseLong(parts[0]);
            long end = parts[0].isEmpty() || parts[1].isEmpty() ? size - 1 : Math.min(size - 1, Long.parseLong(parts[1]));
            return start <= end ? new Span(start, end, true) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Response rangeUnavailable(long size) {
        Response response = newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "");
        response.addHeader("Content-Range", "bytes */" + size);
        response.addHeader("Accept-Ranges", "bytes");
        return response;
    }

    private static Response response(InputStream in, Span span, long size, String mime) {
        Response response = newFixedLengthResponse(span.partial ? Response.Status.PARTIAL_CONTENT : Response.Status.OK,
                mime, in, span.length());
        if (span.partial) response.addHeader("Content-Range", "bytes " + span.start + "-" + span.end + "/" + size);
        response.addHeader("Accept-Ranges", "bytes");
        response.addHeader("X-Content-Type-Options", "nosniff");
        return response;
    }

    static Response asset(byte[] data, IHTTPSession session, String mime) {
        Span span = range(data.length, session);
        if (span == null) return rangeUnavailable(data.length);
        Response response = response(new ByteArrayInputStream(data, (int)span.start, (int)span.length()),
                span, data.length, mime);
        response.addHeader("Cache-Control", "public, max-age=86400");
        return response;
    }

    static Response stream(File file, IHTTPSession session, String mime, String download) throws IOException {
        return stream(file, session, mime, download, null);
    }

    static Response stream(File file, IHTTPSession session, String mime, String download,
            BooleanSupplier valid) throws IOException {
        FileInputStream in = new FileInputStream(file);
        boolean handedOff = false;
        try {
            long size = in.getChannel().size();
            Span span = range(size, session);
            if (span == null) return rangeUnavailable(size);
            in.getChannel().position(span.start);
            InputStream body = valid == null ? in : new FilterInputStream(in) {
                @Override public int read(byte[] buffer, int offset, int count) throws IOException {
                    if (!valid.getAsBoolean()) throw new IOException("Share is closed");
                    return super.read(buffer, offset, count);
                }
            };
            Response response = response(body, span, size, mime);
            response.addHeader("Cache-Control", "private, no-store, no-transform");
            if (download != null) {
                String fallback = download.replaceAll("[^A-Za-z0-9._-]", "_");
                response.addHeader("Content-Disposition", "attachment; filename=\"" + fallback
                        + "\"; filename*=UTF-8''" + java.net.URLEncoder.encode(download, "UTF-8").replace("+", "%20").replace("*", "%2A"));
            }
            handedOff = true;
            return response;
        } finally {
            if (!handedOff) in.close();
        }
    }
}
