package com.xxxink.bridge;

import java.io.IOException;
import java.util.Locale;
import static fi.iki.elonen.NanoHTTPD.*;

final class SecretShareHttp {
    private static final String COOKIE = "private_777";

    static boolean handles(String path) {
        return path.equals("/secretshit") || path.startsWith(SecretShares.PREFIX);
    }

    static Response serve(SecretShares store, IHTTPSession request) throws IOException {
        String path = request.getUri();
        Method method = request.getMethod();
        if (!path.matches(SecretShares.PREFIX + SecretShares.TOKEN_PATTERN + "(/(start|file|done))?")) {
            return unavailable();
        }
        String token = path.substring(SecretShares.PREFIX.length(), SecretShares.PREFIX.length() + 48);
        SecretShares.Share share = store.get(token);
        if (share == null) return unavailable();

        String authority = request.getHeaders().get("host");
        boolean local = "127.0.0.1:8087".equals(authority);
        if (!local && !"777.xxxink.xyz".equalsIgnoreCase(authority)) return unavailable();
        String credential = request.getCookies().read(COOKIE);
        boolean recipient = share.matches(credential);
        String origin = request.getHeaders().get("origin");
        if (method == Method.POST && origin != null && !origin.equals(local ? "http://127.0.0.1:8087" : SecretShares.PUBLIC_URL)) {
            return unavailable();
        }

        if (path.endsWith("/start") && method == Method.POST) {
            String key = store.claim(token, credential);
            if (key == null) return unavailable();
            Response response = safe(newFixedLengthResponse(Response.Status.REDIRECT_SEE_OTHER, MIME_PLAINTEXT, ""));
            response.addHeader("Location", share.path() + "/file");
            response.addHeader("Set-Cookie", cookie(share, key, local));
            return response;
        }
        if (path.endsWith("/file") && (method == Method.GET || method == Method.HEAD)) {
            if (!recipient) return unavailable();
            try {
                return safe(LargeFiles.stream(share.file, request, "application/octet-stream", share.name, () -> !share.revoked));
            } catch (IOException error) {
                if (share.revoked) return unavailable();
                throw error;
            }
        }
        if (path.endsWith("/done") && method == Method.POST) {
            if (!store.confirm(token, credential)) return unavailable();
            Response response = page(Response.Status.OK, "Download confirmed", "<p>This share is now closed.</p>");
            response.addHeader("Set-Cookie", cookie(share, "", local));
            return response;
        }
        if (!path.equals(share.path()) || (method != Method.GET && method != Method.HEAD)
                || (share.claimed() && !recipient)) return unavailable();
        return page(Response.Status.OK, "Download this file?",
                "<p><strong>" + PhpCompat.esc(share.name) + "</strong></p><p>"
                + String.format(Locale.US, "%,d bytes", share.file.length()) + "</p>"
                + "<form method='post' action='" + share.path() + "/start'><button>Download file</button></form>"
                + "<p>You can retry from this browser. Once your browser shows that the file is saved, "
                + "confirm below to close the link.</p>"
                + "<form method='post' action='" + share.path() + "/done'><button>I saved the file</button></form>");
    }

    private static String cookie(SecretShares.Share share, String key, boolean local) {
        return COOKIE + "=" + key + "; Path=" + share.path()
                + "; HttpOnly; SameSite=Strict" + (local ? "" : "; Secure")
                + (key.isEmpty() ? "; Max-Age=0" : "; Max-Age=31536000");
    }

    static Response unavailable() {
        return page(Response.Status.NOT_FOUND, "Share unavailable",
                "<p>This link may be expired, revoked, or reserved by another browser.</p>");
    }

    private static Response page(Response.Status status, String title, String body) {
        return safe(newFixedLengthResponse(status, "text/html; charset=utf-8",
                "<!doctype html><html lang='en'><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'><title>" + title + " | 777</title>"
                + "<style>body{font:1.05rem system-ui;margin:3rem auto;padding:0 1rem;max-width:35rem;"
                + "background:#151618;color:#f7f5ef}button{font:inherit;padding:.8rem 1rem;"
                + "color:#171717;background:#d0fa7a;border:0;border-radius:.35rem}p{overflow-wrap:anywhere}</style>"
                + "<main><h1>" + title + "</h1>" + body + "</main></html>"));
    }

    private static Response safe(Response response) {
        response.addHeader("Cache-Control", "private, no-store, no-transform");
        response.addHeader("Referrer-Policy", "strict-origin");
        response.addHeader("X-Robots-Tag", "noindex, nofollow");
        response.addHeader("X-Content-Type-Options", "nosniff");
        response.addHeader("Content-Security-Policy",
                "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'");
        return response;
    }
}
