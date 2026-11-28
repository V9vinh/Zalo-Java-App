package webapp;

import server.ChatServer;
import server.UserStore;
import webapp.runtime.ChatMessageBus;
import webapp.runtime.ChatPresenceRegistry;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Vòng đời TCP/TLS Server thuần Java (không dùng Spring). */
public class TcpServerLifecycle {
    private final ChatServer chatServer;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "secure-tcp-server");
        t.setDaemon(true);
        return t;
    });

    public TcpServerLifecycle(UserStore users, ChatMessageBus bus, ChatPresenceRegistry presence,
                              int port, String configuredPassword) {
        String password = configuredPassword == null ? "" : configuredPassword;
        if (password.isBlank()) password = System.getenv().getOrDefault("CHAT_KEYSTORE_PASSWORD", "");
        if (password.isBlank()) {
            this.chatServer = null;
            System.out.println("[PureJava] CẢNH BÁO: Chưa có CHAT_KEYSTORE_PASSWORD. TCP/TLS Server (:5000) tạm tắt (Web/WS/SQLite/FTP vẫn chạy bình thường).");
        } else {
            this.chatServer = new ChatServer(port, password, users, bus, presence);
        }
    }

    public void startTcpServer() {
        if (chatServer == null) return;
        java.util.concurrent.Future<?> task = executor.submit(() -> {
            try { chatServer.start(); }
            catch (Exception e) { throw new java.util.concurrent.CompletionException(e); }
        });
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        while (!chatServer.isRunning() && System.nanoTime() < deadline) {
            if (task.isDone()) {
                try { task.get(); }
                catch (Exception e) { throw new IllegalStateException("TCP/TLS Server startup failed", e); }
            }
            try { Thread.sleep(25); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
        }
        if (chatServer.isRunning()) {
            System.out.println("[PureJava] TCP/TLS Server đã khởi động tại cổng " + chatServer.getPort());
        }
    }

    public void stopTcpServer() {
        if (chatServer != null) {
            chatServer.stop();
        }
        executor.shutdownNow();
    }
}
