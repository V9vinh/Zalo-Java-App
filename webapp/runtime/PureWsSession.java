package webapp.runtime;

import java.io.IOException;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Phiên WebSocket RFC 6455 thuần Java (không phụ thuộc Spring/Tomcat),
 * khóa ghi theo từng phiên để không chặn luồng gửi của các người dùng khác.
 */
public class PureWsSession {
    private final String id = UUID.randomUUID().toString();
    private final Socket socket;
    private final OutputStream out;
    private final Map<String, Object> attributes = new ConcurrentHashMap<>();
    private final Object writeLock = new Object();
    private volatile boolean open = true;

    public PureWsSession(Socket socket, OutputStream out) {
        this.socket = socket;
        this.out = out;
    }

    public String getId() {
        return id;
    }

    public Map<String, Object> getAttributes() {
        return attributes;
    }

    public boolean isOpen() {
        return open && !socket.isClosed() && socket.isConnected();
    }

    public void sendText(String text) throws IOException {
        if (!isOpen()) {
            throw new IOException("WebSocket session closed");
        }
        byte[] payload = (text == null ? "" : text).getBytes(StandardCharsets.UTF_8);
        writeFrame(0x81, payload);
    }

    public void sendPong(byte[] payload) throws IOException {
        if (!isOpen()) return;
        writeFrame(0x8A, payload == null ? new byte[0] : payload);
    }

    private void writeFrame(int firstByte, byte[] payload) throws IOException {
        int len = payload.length;
        synchronized (writeLock) {
            if (!open || socket.isClosed()) {
                throw new IOException("WebSocket session closed");
            }
            out.write(firstByte);
            if (len <= 125) {
                out.write(len);
            } else if (len <= 65535) {
                out.write(126);
                out.write((len >>> 8) & 0xFF);
                out.write(len & 0xFF);
            } else {
                out.write(127);
                long l = len;
                for (int shift = 56; shift >= 0; shift -= 8) {
                    out.write((int) ((l >>> shift) & 0xFF));
                }
            }
            if (len > 0) {
                out.write(payload);
            }
            out.flush();
        }
    }

    public void close() {
        close(1000, "");
    }

    public void close(int statusCode, String reason) {
        if (!open) return;
        open = false;
        try {
            byte[] rBytes = reason == null ? new byte[0] : reason.getBytes(StandardCharsets.UTF_8);
            byte[] payload = new byte[2 + Math.min(123, rBytes.length)];
            payload[0] = (byte) ((statusCode >>> 8) & 0xFF);
            payload[1] = (byte) (statusCode & 0xFF);
            System.arraycopy(rBytes, 0, payload, 2, payload.length - 2);
            synchronized (writeLock) {
                if (!socket.isClosed()) {
                    out.write(0x88);
                    out.write(payload.length);
                    out.write(payload);
                    out.flush();
                }
            }
        } catch (Exception ignored) {
        }
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
