package desktop.net;

import webapp.WebProgram;

import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Kiểm tra xem server cục bộ đã chạy ở cổng 8080 chưa;
 * nếu chưa chạy và host là localhost thì tự khởi chạy backend Java thuần (SQLite + TLS/P2P/UDP Multicast/FTP 2121)
 * trong ~100ms mà không cần Spring Boot.
 */
public class LocalServerHost {
    private volatile WebProgram.ServerRuntime runtime;
    private volatile boolean startedByUs = false;

    public static boolean isPortOpen(String host, int port, int timeoutMs) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(host, port), timeoutMs);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean isLocalHost(String host) {
        if (host == null) return true;
        String h = host.strip().toLowerCase();
        return h.equals("localhost") || h.equals("127.0.0.1") || h.equals("::1");
    }

    public synchronized boolean ensureLocalServerRunningIfNeeded(String host, int port) {
        if (isPortOpen("127.0.0.1", port, 300) || isPortOpen(host, port, 300)) {
            return true;
        }
        if (!RadminNetworkHelper.isOwnLocalIp(host)) {
            return false;
        }
        if (runtime != null && runtime.isActive()) {
            return true;
        }
        try {
            System.out.println("[Desktop] Đang khởi động ZChat Pure Java + SQLite Server trên cổng " + port + " (0.0.0.0)...");
            this.runtime = WebProgram.startEmbedded(port);
            this.startedByUs = true;
            return isPortOpen("127.0.0.1", port, 1200);
        } catch (Exception e) {
            System.err.println("[Desktop] Không thể khởi chạy Server cục bộ: " + e.getMessage());
            return false;
        }
    }

    public boolean isStartedByUs() {
        return startedByUs;
    }

    public synchronized void shutdown() {
        startedByUs = false;
        if (runtime != null) {
            try { runtime.shutdown(); } catch (Exception ignored) { }
            runtime = null;
        }
    }
}
