package desktop.net;

import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import webapp.WebProgram;

import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Kiểm tra xem server cục bộ đã chạy ở cổng 8080 chưa;
 * nếu chưa chạy và host là localhost thì tự khởi chạy backend Spring Boot (cùng toàn bộ TLS/P2P/UDP Multicast/FTP 2121/SQLite).
 */
public class LocalServerHost {
    private volatile ConfigurableApplicationContext context;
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
        if (isPortOpen(host, port, 500)) {
            return true;
        }
        if (!isLocalHost(host)) {
            return false;
        }
        if (context != null && context.isActive()) {
            return true;
        }
        try {
            System.out.println("[Desktop] Đang khởi động ZChat Backend Server cục bộ trên cổng " + port + "...");
            this.context = SpringApplication.run(WebProgram.class, "--server.port=" + port);
            this.startedByUs = true;
            return isPortOpen("127.0.0.1", port, 1500);
        } catch (Exception e) {
            System.err.println("[Desktop] Không thể khởi chạy Server cục bộ: " + e.getMessage());
            return false;
        }
    }

    public boolean isStartedByUs() {
        return startedByUs;
    }

    public synchronized void shutdown() {
        if (context != null) {
            try { context.close(); } catch (Exception ignored) { }
            context = null;
        }
    }
}
