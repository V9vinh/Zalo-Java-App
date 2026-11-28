package webapp;

import server.DatabaseManager;
import server.UserStore;
import webapp.runtime.ChatMessageBus;
import webapp.runtime.ChatPresenceRegistry;
import webapp.runtime.EmbeddedFtpServer;
import webapp.runtime.P2PAndMulticastManager;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Điểm khởi chạy thuần Java cho ZChat Server (không dùng Spring Boot / Embedded Tomcat):
 * - SQLite trực tiếp qua DatabaseManager (WAL + cache/mmap)
 * - PureJavaServer HTTPS/WSS hoặc HTTP/WS (:8080)
 * - TCP/TLS Server (:5000)
 * - P2P Direct Socket + UDP Multicast (:6789)
 * - Embedded FTP Server (:2121)
 */
public final class WebProgram {
    private static final String KEYSTORE_PATH = "server/certificates/server.p12";

    private WebProgram() {}

    public static final class ServerRuntime {
        private final PureJavaServer webServer;
        private final TcpServerLifecycle tcpLifecycle;
        private final P2PAndMulticastManager p2pMulticast;
        private final EmbeddedFtpServer ftpServer;

        private ServerRuntime(PureJavaServer webServer, TcpServerLifecycle tcpLifecycle,
                              P2PAndMulticastManager p2pMulticast, EmbeddedFtpServer ftpServer) {
            this.webServer = webServer;
            this.tcpLifecycle = tcpLifecycle;
            this.p2pMulticast = p2pMulticast;
            this.ftpServer = ftpServer;
        }

        public boolean isActive() {
            return webServer != null;
        }

        public void shutdown() {
            try { if (webServer != null) webServer.shutdown(); } catch (Exception ignored) { }
            try { if (tcpLifecycle != null) tcpLifecycle.stopTcpServer(); } catch (Exception ignored) { }
            try { if (p2pMulticast != null) p2pMulticast.shutdown(); } catch (Exception ignored) { }
            try { if (ftpServer != null) ftpServer.shutdown(); } catch (Exception ignored) { }
        }
    }

    public static void main(String[] args) throws Exception {
        int port = 0;
        for (String arg : args) {
            if (arg.startsWith("--server.port=")) {
                try { port = Integer.parseInt(arg.substring("--server.port=".length()).trim()); }
                catch (NumberFormatException ignored) { }
            }
        }
        ServerRuntime runtime = startEmbedded(port);
        Runtime.getRuntime().addShutdownHook(new Thread(runtime::shutdown, "zchat-shutdown"));
        Thread.currentThread().join();
    }

    public static ServerRuntime startEmbedded(int overridePort) throws Exception {
        long t0 = System.currentTimeMillis();
        Properties props = loadProperties();
        int webPort = overridePort > 0
                ? overridePort
                : parseInt(props.getProperty("server.port"), 8080);
        int tcpPort = parseInt(props.getProperty("chat.tcp.port"), 5000);
        boolean tlsEnabled = Boolean.parseBoolean(props.getProperty("chat.web.tls.enabled", "true"));
        String keystorePassword = props.getProperty("chat.tls.keystore-password", "");
        if (keystorePassword.isBlank()) {
            keystorePassword = System.getenv().getOrDefault("CHAT_KEYSTORE_PASSWORD", "");
        }

        // Khởi tạo SQLite + các dịch vụ mạng lõi thuần Java
        DatabaseManager.getInstance();
        UserStore userStore = new UserStore();
        ChatMessageBus bus = new ChatMessageBus();
        ChatPresenceRegistry presence = new ChatPresenceRegistry();
        P2PAndMulticastManager p2pMulticast = new P2PAndMulticastManager();
        EmbeddedFtpServer ftpServer = new EmbeddedFtpServer();

        ChatWebSocketHandler wsHandler = new ChatWebSocketHandler(userStore, presence, bus, p2pMulticast);
        FileController fileController = new FileController(wsHandler, ftpServer);
        TcpServerLifecycle tcpLifecycle = new TcpServerLifecycle(userStore, bus, presence, tcpPort, keystorePassword);

        PureJavaServer webServer = new PureJavaServer(
                webPort, KEYSTORE_PATH, keystorePassword, tlsEnabled, wsHandler, fileController);
        webServer.start();
        tcpLifecycle.startTcpServer();

        System.out.println("[PureJava] ZChat Server sẵn sàng trong " + (System.currentTimeMillis() - t0) + " ms (cổng " + webPort + ").");
        return new ServerRuntime(webServer, tcpLifecycle, p2pMulticast, ftpServer);
    }

    private static Properties loadProperties() {
        Properties props = new Properties();
        Path local = Path.of("application.properties");
        if (Files.isRegularFile(local)) {
            try (InputStream in = Files.newInputStream(local)) {
                props.load(in);
                return props;
            } catch (Exception ignored) { }
        }
        try (InputStream in = WebProgram.class.getResourceAsStream("/application.properties")) {
            if (in != null) props.load(in);
        } catch (Exception ignored) { }
        return props;
    }

    private static int parseInt(String val, int def) {
        if (val == null || val.isBlank()) return def;
        try { return Integer.parseInt(val.trim()); }
        catch (NumberFormatException e) { return def; }
    }
}
