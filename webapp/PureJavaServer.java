package webapp;

import com.google.gson.Gson;
import webapp.runtime.PureWsSession;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLServerSocketFactory;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Máy chủ HTTPS/HTTP + WebSocket (WSS/WS) thuần Java (RFC 6455 + HTTP/1.1 Keep-Alive + Multipart),
 * khởi động tức thì trong ~100ms, không dùng Spring Boot / Embedded Tomcat.
 */
public class PureJavaServer {
    private static final String WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int MAX_BODY_BYTES = 55 * 1024 * 1024;
    private static final int MAX_WS_FRAME_BYTES = 8 * 1024 * 1024;

    private final int port;
    private final boolean tlsActive;
    private final ChatWebSocketHandler wsHandler;
    private final FileController fileController;
    private final Gson gson = new Gson();
    private final ExecutorService pool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "zchat-http-worker");
        t.setDaemon(true);
        return t;
    });

    private ServerSocket serverSocket;
    private volatile boolean running = false;

    public PureJavaServer(int port, String keystorePath, String keystorePassword, boolean tlsEnabled,
                          ChatWebSocketHandler wsHandler, FileController fileController) throws Exception {
        this.port = port;
        this.wsHandler = wsHandler;
        this.fileController = fileController;

        Path ks = Path.of(keystorePath);
        if (tlsEnabled && keystorePassword != null && !keystorePassword.isBlank() && Files.isRegularFile(ks)) {
            KeyStore keyStore = KeyStore.getInstance("PKCS12");
            try (InputStream in = Files.newInputStream(ks)) {
                keyStore.load(in, keystorePassword.toCharArray());
            }
            KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            kmf.init(keyStore, keystorePassword.toCharArray());
            SSLContext sslCtx = SSLContext.getInstance("TLS");
            sslCtx.init(kmf.getKeyManagers(), null, null);
            SSLServerSocketFactory ssf = sslCtx.getServerSocketFactory();
            SSLServerSocket sslSrv = (SSLServerSocket) ssf.createServerSocket();
            sslSrv.setEnabledProtocols(new String[]{"TLSv1.3", "TLSv1.2"});
            sslSrv.setReuseAddress(true);
            sslSrv.bind(new InetSocketAddress(port), 128);
            this.serverSocket = sslSrv;
            this.tlsActive = true;
            System.out.println("[PureJava] Đã kích hoạt HTTPS / WSS (TLSv1.3, TLSv1.2) tại cổng " + port);
        } else {
            ServerSocket srv = new ServerSocket();
            srv.setReuseAddress(true);
            srv.bind(new InetSocketAddress(port), 128);
            this.serverSocket = srv;
            this.tlsActive = false;
            System.out.println("[PureJava] Đang chạy ở chế độ HTTP / WS thường tại cổng " + port);
        }
    }

    public boolean isTlsActive() {
        return tlsActive;
    }

    public int getPort() {
        return port;
    }

    public void start() {
        if (running) return;
        running = true;
        Thread acceptThread = new Thread(() -> {
            while (running && !serverSocket.isClosed()) {
                try {
                    Socket sock = serverSocket.accept();
                    sock.setTcpNoDelay(true);
                    pool.submit(() -> handleConnection(sock));
                } catch (IOException e) {
                    if (running) {
                        System.err.println("[PureJava] Accept error: " + e.getMessage());
                    }
                }
            }
        }, "zchat-http-accept");
        acceptThread.setDaemon(false);
        acceptThread.start();
    }

    public void shutdown() {
        running = false;
        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
            }
        } catch (IOException ignored) {
        }
        pool.shutdownNow();
    }

    private void handleConnection(Socket socket) {
        try {
            socket.setSoTimeout(30_000);
            BufferedInputStream in = new BufferedInputStream(socket.getInputStream(), 16384);
            OutputStream out = new BufferedOutputStream(socket.getOutputStream(), 16384);

            while (running && !socket.isClosed()) {
                HttpRequest req = readHttpRequest(in);
                if (req == null) break;

                String upgrade = req.headers.getOrDefault("upgrade", "");
                if ("websocket".equalsIgnoreCase(upgrade) && "/ws".equals(req.path)) {
                    socket.setSoTimeout(0);
                    handleWebSocket(socket, in, out, req);
                    return;
                }

                boolean keepAlive = !"close".equalsIgnoreCase(req.headers.getOrDefault("connection", ""));
                FileController.HttpResult res = dispatchHttp(req);
                writeHttpResponse(out, res, keepAlive, "HEAD".equalsIgnoreCase(req.method));
                if (!keepAlive) break;
            }
        } catch (Exception ignored) {
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private FileController.HttpResult dispatchHttp(HttpRequest req) {
        String method = req.method.toUpperCase(Locale.ROOT);
        String path = req.path;

        if ("OPTIONS".equals(method)) {
            return FileController.HttpResult.ok(new byte[0], "text/plain");
        }

        if ("GET".equals(method) && "/api/files/ftp-status".equals(path)) {
            return fileController.ftpStatus();
        }
        if ("POST".equals(method) && "/api/files/upload".equals(path)) {
            Map<String, MultipartPart> parts = parseMultipart(req.headers.get("content-type"), req.body);
            if (parts == null) {
                return FileController.HttpResult.json(400, Map.of("error", "Dữ liệu multipart không hợp lệ."));
            }
            MultipartPart filePart = parts.get("file");
            return fileController.upload(
                    filePart != null ? new FileController.UploadedPart(filePart.filename, filePart.contentType, filePart.bytes) : null,
                    textField(parts, "uploader"),
                    textField(parts, "to"),
                    textField(parts, "groupId"),
                    textField(parts, "conversationId")
            );
        }
        if ("POST".equals(method) && "/api/files/avatar".equals(path)) {
            Map<String, MultipartPart> parts = parseMultipart(req.headers.get("content-type"), req.body);
            if (parts == null) {
                return FileController.HttpResult.json(400, Map.of("error", "Dữ liệu multipart không hợp lệ."));
            }
            MultipartPart filePart = parts.get("file");
            String target = textField(parts, "target");
            return fileController.uploadAvatar(
                    filePart != null ? new FileController.UploadedPart(filePart.filename, filePart.contentType, filePart.bytes) : null,
                    textField(parts, "uploader"),
                    target == null || target.isBlank() ? "avatar" : target,
                    textField(parts, "groupId")
            );
        }
        if (("GET".equals(method) || "HEAD".equals(method)) && path.startsWith("/api/files/")) {
            String rest = path.substring("/api/files/".length());
            if (rest.endsWith("/info")) {
                String fid = urlDecode(rest.substring(0, rest.length() - 5));
                return fileController.info(fid);
            }
            if (rest.endsWith("/preview")) {
                String fid = urlDecode(rest.substring(0, rest.length() - 8));
                return fileController.preview(fid);
            }
            if (!rest.isBlank() && !rest.contains("/")) {
                String fid = urlDecode(rest);
                boolean inline = "true".equalsIgnoreCase(req.queryParams.getOrDefault("inline", "false"));
                return fileController.download(fid, inline, req.headers.get("range"));
            }
        }
        if ("GET".equals(method) || "HEAD".equals(method)) {
            return serveStatic(path);
        }
        return FileController.HttpResult.json(404, Map.of("error", "Not Found"));
    }

    private FileController.HttpResult serveStatic(String rawPath) {
        String clean = (rawPath == null || rawPath.isBlank() || "/".equals(rawPath)) ? "/index.html" : rawPath;
        if (clean.startsWith("/")) clean = clean.substring(1);
        if (clean.contains("..")) return FileController.HttpResult.status(403);

        byte[] data = null;
        Path diskRoot = Path.of("static").toAbsolutePath().normalize();
        Path diskTarget = diskRoot.resolve(clean).normalize();
        if (diskTarget.startsWith(diskRoot) && Files.isRegularFile(diskTarget)) {
            try {
                data = Files.readAllBytes(diskTarget);
            } catch (IOException ignored) {
            }
        }
        if (data == null) {
            try (InputStream res = PureJavaServer.class.getResourceAsStream("/static/" + clean)) {
                if (res != null) data = res.readAllBytes();
            } catch (IOException ignored) {
            }
        }
        if (data == null) {
            return FileController.HttpResult.status(404);
        }
        return FileController.HttpResult.ok(data, guessStaticMime(clean));
    }

    private static String guessStaticMime(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".html") || n.endsWith(".htm")) return "text/html; charset=UTF-8";
        if (n.endsWith(".js") || n.endsWith(".mjs")) return "application/javascript; charset=UTF-8";
        if (n.endsWith(".css")) return "text/css; charset=UTF-8";
        if (n.endsWith(".json")) return "application/json; charset=UTF-8";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".ico")) return "image/x-icon";
        if (n.endsWith(".woff2")) return "font/woff2";
        return "application/octet-stream";
    }

    private void handleWebSocket(Socket socket, BufferedInputStream in, OutputStream out, HttpRequest req) {
        String key = req.headers.get("sec-websocket-key");
        if (key == null || key.isBlank()) return;
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            byte[] digest = sha1.digest((key.trim() + WS_GUID).getBytes(StandardCharsets.US_ASCII));
            String accept = Base64.getEncoder().encodeToString(digest);

            StringBuilder hs = new StringBuilder();
            hs.append("HTTP/1.1 101 Switching Protocols\r\n");
            hs.append("Upgrade: websocket\r\n");
            hs.append("Connection: Upgrade\r\n");
            hs.append("Sec-WebSocket-Accept: ").append(accept).append("\r\n\r\n");
            out.write(hs.toString().getBytes(StandardCharsets.US_ASCII));
            out.flush();
        } catch (Exception e) {
            return;
        }

        PureWsSession session = new PureWsSession(socket, out);
        wsHandler.afterConnectionEstablished(session);
        try {
            ByteArrayOutputStream fragBuf = new ByteArrayOutputStream();
            while (running && session.isOpen()) {
                WsFrame frame = readWsFrame(in);
                if (frame == null) break;
                switch (frame.opcode) {
                    case 0x8 -> { // Close
                        session.close(1000, "Client closed");
                        return;
                    }
                    case 0x9 -> session.sendPong(frame.payload);
                    case 0xA -> { /* Pong */ }
                    case 0x1 -> {
                        if (frame.fin) {
                            String txt = new String(frame.payload, StandardCharsets.UTF_8);
                            wsHandler.handleTextMessage(session, txt);
                        } else {
                            fragBuf.reset();
                            fragBuf.write(frame.payload);
                        }
                    }
                    case 0x0 -> {
                        fragBuf.write(frame.payload);
                        if (fragBuf.size() > MAX_WS_FRAME_BYTES) {
                            session.close(1009, "Message too big");
                            return;
                        }
                        if (frame.fin) {
                            String txt = fragBuf.toString(StandardCharsets.UTF_8);
                            fragBuf.reset();
                            wsHandler.handleTextMessage(session, txt);
                        }
                    }
                    default -> { }
                }
            }
        } catch (Exception ignored) {
        } finally {
            wsHandler.afterConnectionClosed(session, 1000);
            session.close();
        }
    }

    private static WsFrame readWsFrame(InputStream in) throws IOException {
        int b1 = in.read();
        if (b1 < 0) return null;
        int b2 = in.read();
        if (b2 < 0) return null;

        boolean fin = (b1 & 0x80) != 0;
        int opcode = b1 & 0x0F;
        boolean masked = (b2 & 0x80) != 0;
        long len = b2 & 0x7F;
        if (len == 126) {
            int hi = in.read();
            int lo = in.read();
            if (hi < 0 || lo < 0) return null;
            len = ((hi & 0xFFL) << 8) | (lo & 0xFFL);
        } else if (len == 127) {
            byte[] ext = in.readNBytes(8);
            if (ext.length < 8) return null;
            len = 0;
            for (int i = 0; i < 8; i++) {
                len = (len << 8) | (ext[i] & 0xFFL);
            }
        }
        if (len < 0 || len > MAX_WS_FRAME_BYTES) {
            throw new IOException("WS frame too large: " + len);
        }
        byte[] maskKey = null;
        if (masked) {
            maskKey = in.readNBytes(4);
            if (maskKey.length < 4) return null;
        }
        byte[] payload = in.readNBytes((int) len);
        if (payload.length < len) return null;
        if (masked && maskKey != null) {
            for (int i = 0; i < payload.length; i++) {
                payload[i] ^= maskKey[i & 3];
            }
        }
        return new WsFrame(fin, opcode, payload);
    }

    private static HttpRequest readHttpRequest(BufferedInputStream in) throws IOException {
        ByteArrayOutputStream headerBytes = new ByteArrayOutputStream(1024);
        int state = 0;
        int b;
        while ((b = in.read()) != -1) {
            headerBytes.write(b);
            if (headerBytes.size() > 65536) {
                throw new IOException("HTTP header too large");
            }
            if ((state == 0 || state == 2) && b == '\r') state++;
            else if (state == 1 && b == '\n') state = 2;
            else if (state == 3 && b == '\n') break;
            else state = (b == '\r') ? 1 : 0;
        }
        if (b == -1 && headerBytes.size() == 0) return null;

        String raw = headerBytes.toString(StandardCharsets.ISO_8859_1);
        String[] lines = raw.split("\r\n");
        if (lines.length == 0 || lines[0].isBlank()) return null;

        String[] reqParts = lines[0].split(" ");
        if (reqParts.length < 2) return null;
        String method = reqParts[0].trim();
        String target = reqParts[1].trim();

        String path = target;
        Map<String, String> queryParams = new LinkedHashMap<>();
        int qIdx = target.indexOf('?');
        if (qIdx >= 0) {
            path = target.substring(0, qIdx);
            String qs = target.substring(qIdx + 1);
            for (String pair : qs.split("&")) {
                if (pair.isEmpty()) continue;
                int eq = pair.indexOf('=');
                if (eq >= 0) {
                    queryParams.put(urlDecode(pair.substring(0, eq)), urlDecode(pair.substring(eq + 1)));
                } else {
                    queryParams.put(urlDecode(pair), "");
                }
            }
        }

        Map<String, String> headers = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            String line = lines[i];
            int colon = line.indexOf(':');
            if (colon > 0) {
                headers.put(line.substring(0, colon).trim().toLowerCase(Locale.ROOT),
                        line.substring(colon + 1).trim());
            }
        }

        byte[] body = new byte[0];
        String clStr = headers.get("content-length");
        if (clStr != null && !clStr.isBlank()) {
            long cl = Long.parseLong(clStr.trim());
            if (cl < 0 || cl > MAX_BODY_BYTES) {
                throw new IOException("Payload too large: " + cl);
            }
            if (cl > 0) {
                body = in.readNBytes((int) cl);
                if (body.length < cl) {
                    throw new EOFException("Truncated HTTP body");
                }
            }
        }
        return new HttpRequest(method, path, queryParams, headers, body);
    }

    private void writeHttpResponse(OutputStream out, FileController.HttpResult res, boolean keepAlive, boolean headOnly) throws IOException {
        byte[] body = res.body() == null ? new byte[0] : res.body();
        StringBuilder sb = new StringBuilder();
        sb.append("HTTP/1.1 ").append(res.status()).append(" ").append(statusReason(res.status())).append("\r\n");
        sb.append("Connection: ").append(keepAlive ? "keep-alive" : "close").append("\r\n");
        boolean hasLength = false;
        if (res.headers() != null) {
            for (var e : res.headers().entrySet()) {
                if ("content-length".equalsIgnoreCase(e.getKey())) hasLength = true;
                sb.append(e.getKey()).append(": ").append(e.getValue()).append("\r\n");
            }
        }
        if (!hasLength) {
            sb.append("Content-Length: ").append(body.length).append("\r\n");
        }
        sb.append("\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.ISO_8859_1));
        if (!headOnly && body.length > 0) {
            out.write(body);
        }
        out.flush();
    }

    private static String statusReason(int code) {
        return switch (code) {
            case 200 -> "OK";
            case 206 -> "Partial Content";
            case 400 -> "Bad Request";
            case 401 -> "Unauthorized";
            case 403 -> "Forbidden";
            case 404 -> "Not Found";
            case 416 -> "Range Not Satisfiable";
            case 500 -> "Internal Server Error";
            default -> "OK";
        };
    }

    private static String urlDecode(String s) {
        try {
            return URLDecoder.decode(s, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return s;
        }
    }

    private static String textField(Map<String, MultipartPart> parts, String key) {
        MultipartPart p = parts.get(key);
        return p == null ? null : new String(p.bytes, StandardCharsets.UTF_8);
    }

    private static Map<String, MultipartPart> parseMultipart(String contentType, byte[] body) {
        if (contentType == null || body == null) return null;
        String boundary = null;
        for (String seg : contentType.split(";")) {
            String s = seg.trim();
            if (s.toLowerCase(Locale.ROOT).startsWith("boundary=")) {
                boundary = s.substring(9).trim();
                if (boundary.startsWith("\"") && boundary.endsWith("\"") && boundary.length() >= 2) {
                    boundary = boundary.substring(1, boundary.length() - 1);
                }
                break;
            }
        }
        if (boundary == null || boundary.isBlank()) return null;

        byte[] delim = ("--" + boundary).getBytes(StandardCharsets.ISO_8859_1);
        byte[] crlfcrlf = new byte[]{'\r', '\n', '\r', '\n'};
        Map<String, MultipartPart> out = new LinkedHashMap<>();

        int pos = indexOfBytes(body, delim, 0);
        while (pos >= 0) {
            int partStart = pos + delim.length;
            if (partStart + 1 < body.length && body[partStart] == '-' && body[partStart + 1] == '-') break;
            if (partStart + 1 < body.length && body[partStart] == '\r' && body[partStart + 1] == '\n') partStart += 2;
            else if (partStart < body.length && body[partStart] == '\n') partStart += 1;

            int nextDelim = indexOfBytes(body, delim, partStart);
            if (nextDelim < 0) break;

            int partEnd = nextDelim;
            if (partEnd >= 2 && body[partEnd - 2] == '\r' && body[partEnd - 1] == '\n') partEnd -= 2;
            else if (partEnd >= 1 && body[partEnd - 1] == '\n') partEnd -= 1;

            int hdrEnd = indexOfBytes(body, crlfcrlf, partStart);
            if (hdrEnd > 0 && hdrEnd < partEnd) {
                String hdrStr = new String(body, partStart, hdrEnd - partStart, StandardCharsets.UTF_8);
                int dataStart = hdrEnd + 4;
                byte[] partBytes = Arrays.copyOfRange(body, dataStart, Math.max(dataStart, partEnd));
                String name = null;
                String filename = null;
                String partCt = "application/octet-stream";
                for (String hLine : hdrStr.split("\r\n")) {
                    String lower = hLine.toLowerCase(Locale.ROOT);
                    if (lower.startsWith("content-disposition:")) {
                        name = extractParam(hLine, "name");
                        filename = extractParam(hLine, "filename");
                    } else if (lower.startsWith("content-type:")) {
                        partCt = hLine.substring(hLine.indexOf(':') + 1).trim();
                    }
                }
                if (name != null) {
                    out.put(name, new MultipartPart(name, filename, partCt, partBytes));
                }
            }
            pos = nextDelim;
        }
        return out;
    }

    private static String extractParam(String header, String key) {
        String target = key + "=\"";
        int idx = header.indexOf(target);
        if (idx < 0) return null;
        int start = idx + target.length();
        int end = header.indexOf('"', start);
        return end > start ? header.substring(start, end) : null;
    }

    private static int indexOfBytes(byte[] haystack, byte[] needle, int from) {
        if (needle.length == 0) return from;
        outer:
        for (int i = from; i <= haystack.length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    private record HttpRequest(String method, String path, Map<String, String> queryParams,
                               Map<String, String> headers, byte[] body) {}

    private record MultipartPart(String name, String filename, String contentType, byte[] bytes) {}

    private record WsFrame(boolean fin, int opcode, byte[] payload) {}
}
