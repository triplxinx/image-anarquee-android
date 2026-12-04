package studio.ellis.archivedesk;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.URL;
import java.util.HashSet;
import java.util.Set;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLSocketFactory;

/** Connect to public HTTPS feeds without using ambient proxies or accepting redirects. */
final class PublicSourceConnection {
    static HttpsURLConnection open(String address) throws IOException {
        if (address == null || address.length() > 600) throw new IOException("Invalid source URL");
        URL url = new URL(address);
        String host = url.getHost();
        if (!"https".equals(url.getProtocol()) || (url.getPort() != -1 && url.getPort() != 443)
                || url.getUserInfo() != null || !host.matches("(?i)[a-z0-9.-]+\\.[a-z][a-z0-9-]*")) {
            throw new IOException("Public HTTPS URL required");
        }
        Set<InetAddress> allowed = new HashSet<>();
        for (InetAddress addressResult : InetAddress.getAllByName(host)) {
            if (publicAddress(addressResult)) allowed.add(addressResult);
        }
        if (allowed.isEmpty()) throw new IOException("Source has no public address");
        HttpsURLConnection connection = (HttpsURLConnection) url.openConnection(Proxy.NO_PROXY);
        connection.setSSLSocketFactory(new PinnedPeer(connection.getSSLSocketFactory(), host, allowed));
        return connection;
    }

    static boolean publicAddress(InetAddress address) {
        byte[] bytes = address.getAddress();
        int a = bytes[0] & 255, b = bytes[1] & 255, c = bytes[2] & 255;
        if (bytes.length == 16) {
            return (a & 0xe0) == 0x20
                && !(a == 0x20 && b == 0x01 && (c < 2 || (c == 0x0d && (bytes[3] & 255) == 0xb8)))
                && !(a == 0x20 && b == 0x02) && !(a == 0x3f && b == 0xff);
        }
        return a > 0 && a < 224 && a != 10 && a != 127
            && !(a == 100 && b >= 64 && b <= 127)
            && !(a == 169 && b == 254) && !(a == 172 && b >= 16 && b <= 31)
            && !(a == 192 && (b == 168 || (b == 0 && (c == 0 || c == 2)) || (b == 88 && c == 99)))
            && !(a == 198 && (b == 18 || b == 19 || (b == 51 && c == 100)))
            && !(a == 203 && b == 0 && c == 113);
    }

    private static final class PinnedPeer extends SSLSocketFactory {
        private final SSLSocketFactory factory;
        private final String host;
        private final Set<InetAddress> addresses;

        PinnedPeer(SSLSocketFactory factory, String host, Set<InetAddress> addresses) {
            this.factory = factory;
            this.host = host;
            this.addresses = addresses;
        }

        @Override public Socket createSocket(Socket peer, String server, int port, boolean close) throws IOException {
            if (!host.equalsIgnoreCase(server) || port != 443 || !addresses.contains(peer.getInetAddress())) {
                throw new IOException("Source peer failed validation");
            }
            return factory.createSocket(peer, server, port, close);
        }

        @Override public String[] getDefaultCipherSuites() { return factory.getDefaultCipherSuites(); }
        @Override public String[] getSupportedCipherSuites() { return factory.getSupportedCipherSuites(); }
        @Override public Socket createSocket() throws IOException { throw unsupported(); }
        @Override public Socket createSocket(String h, int p) throws IOException { throw unsupported(); }
        @Override public Socket createSocket(String h, int p, InetAddress l, int lp) throws IOException { throw unsupported(); }
        @Override public Socket createSocket(InetAddress h, int p) throws IOException { throw unsupported(); }
        @Override public Socket createSocket(InetAddress h, int p, InetAddress l, int lp) throws IOException { throw unsupported(); }

        private IOException unsupported() { return new IOException("Connected HTTPS socket required"); }
    }
}
