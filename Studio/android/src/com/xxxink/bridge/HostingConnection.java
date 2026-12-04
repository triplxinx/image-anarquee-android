package com.xxxink.bridge;

import android.os.SystemClock;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.util.UUID;

/** Proves that the local server and the HTTPS route reach this app process. */
final class HostingConnection {
    static final String LOCAL = "http://127.0.0.1:8087";
    static final String PREFIX = "/secretshit/check/";
    private static volatile Challenge pending;

    private static final class Challenge {
        final String path = PREFIX + UUID.randomUUID();
        final long expires = SystemClock.elapsedRealtime() + 20_000;
    }

    private HostingConnection() {}

    static boolean accepts(String path) {
        Challenge current = pending;
        return current != null && current.expires > SystemClock.elapsedRealtime() && current.path.equals(path);
    }

    static String verify(boolean paused) {
        Challenge challenge = new Challenge();
        pending = challenge;
        try {
            int local;
            try {
                local = status(LOCAL + challenge.path, true);
            } catch (IOException unreachable) {
                return "Local server unavailable. Start 777 Hosting, then try again.";
            }
            if (local != HttpURLConnection.HTTP_NO_CONTENT) {
                return "The server on port 8087 did not answer for this app. Stop hosting in the older build, "
                        + "then restart 777 Hosting here.";
            }
            if (paused) return "Local server verified. Public access is paused in 777 Hosting.";
            int remote;
            try {
                remote = status(SecretShares.PUBLIC_URL + challenge.path, false);
            } catch (IOException unreachable) {
                return "Local server verified. The phone could not reach 777.xxxink.xyz over HTTPS.";
            }
            if (remote == HttpURLConnection.HTTP_NO_CONTENT) {
                return "Verified. 777.xxxink.xyz reaches this app on this phone.";
            }
            if (remote == 530) {
                return "Local server verified. Cloudflare returned HTTP 530. Check that the existing tunnel "
                        + "is healthy and that Termux is running the connector.";
            }
            if (remote == 502) {
                return "Local server verified. Cloudflare returned HTTP 502. Check the tunnel service URL "
                        + "and keep the phone server running.";
            }
            return "Local server verified. Public check returned HTTP " + remote
                    + ". Check that 777.xxxink.xyz routes to http://127.0.0.1:8087 on this phone.";
        } finally {
            if (pending == challenge) pending = null;
        }
    }

    private static int status(String endpoint, boolean local) throws IOException {
        URL url = new URL(endpoint);
        HttpURLConnection connection = (HttpURLConnection) (local
                ? url.openConnection(Proxy.NO_PROXY) : url.openConnection());
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(4_000);
            connection.setReadTimeout(5_000);
            return connection.getResponseCode();
        } finally {
            connection.disconnect();
        }
    }
}
