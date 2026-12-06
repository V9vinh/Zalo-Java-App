package desktop.net;

import com.google.gson.*;
import desktop.util.LocalMediaTranscoder;
import javafx.application.Platform;
import javafx.scene.image.Image;

import javax.net.ssl.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.KeyStore;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

/**
 * Khách hàng mạng cho ZChat Desktop:
 * - Kết nối WebSocket (wss:// nếu TLS bật, tự fallback ws:// nếu server chạy HTTP mode)
 * - Xác thực chứng chỉ server bằng client/certificates/server.crt (hoặc server/certificates/server.crt)
 * - Upload multipart kèm tiến độ, tải file/ảnh/media kèm bộ nhớ đệm cục bộ
 */
public class ZChatNetworkClient {
    private final Gson gson = new Gson();
    private final ConcurrentHashMap<String, byte[]> fileBytesCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Image> imageCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CompletableFuture<Image>> pendingImageLoads = new ConcurrentHashMap<>();
    private final Path mediaTempDir;
    private final Object wsSendLock = new Object();

    private HttpClient httpClient;
    private volatile WebSocket webSocket;
    private volatile String host = "localhost";
    private volatile int port = 8080;
    private volatile boolean useTls = true;
    private volatile boolean intentionalClose = false;

    private Consumer<JsonObject> onMessageCallback;
    private Runnable onOpenCallback;
    private Consumer<String> onCloseCallback;

    public ZChatNetworkClient() {
        this.mediaTempDir = Path.of(System.getProperty("java.io.tmpdir"), "zchat-desktop-media");
        try { Files.createDirectories(mediaTempDir); } catch (IOException ignored) { }
        this.httpClient = buildHttpClient();
    }

    public void setHandlers(Runnable onOpen, Consumer<JsonObject> onMessage, Consumer<String> onClose) {
        this.onOpenCallback = onOpen;
        this.onMessageCallback = onMessage;
        this.onCloseCallback = onClose;
    }

    public String getHost() { return host; }
    public int getPort() { return port; }
    public boolean isUsingTls() { return useTls; }
    public Path getMediaTempDir() { return mediaTempDir; }

    public String getHttpBaseUrl() {
        return (useTls ? "https://" : "http://") + host + ":" + port;
    }

    public String getWsUrl() {
        return (useTls ? "wss://" : "ws://") + host + ":" + port + "/ws";
    }

    public boolean isConnected() {
        WebSocket ws = this.webSocket;
        return ws != null && !ws.isOutputClosed() && !ws.isInputClosed();
    }

    private HttpClient buildHttpClient() {
        HttpClient.Builder builder = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(6));
        SSLContext ssl = createTrustSSLContext();
        if (ssl != null) {
            builder.sslContext(ssl);
        }
        return builder.build();
    }

    private SSLContext createTrustSSLContext() {
        Path certPath = Path.of("client", "certificates", "server.crt");
        if (!Files.isRegularFile(certPath)) {
            certPath = Path.of("server", "certificates", "server.crt");
        }
        if (!Files.isRegularFile(certPath)) {
            return null;
        }
        try (InputStream in = Files.newInputStream(certPath)) {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            java.security.cert.Certificate cert = cf.generateCertificate(in);
            final byte[] pinnedEncoded = cert.getEncoded();

            KeyStore trustStore = KeyStore.getInstance("PKCS12");
            trustStore.load(null, null);
            trustStore.setCertificateEntry("zchat-server", cert);

            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(trustStore);

            X509ExtendedTrustManager rawTm = null;
            for (TrustManager tm : tmf.getTrustManagers()) {
                if (tm instanceof X509ExtendedTrustManager ext) {
                    rawTm = ext;
                    break;
                }
            }
            if (rawTm == null) {
                SSLContext fallbackCtx = SSLContext.getInstance("TLS");
                fallbackCtx.init(null, tmf.getTrustManagers(), null);
                return fallbackCtx;
            }
            final X509ExtendedTrustManager delegate = rawTm;
            TrustManager[] radminAwareManagers = new TrustManager[] {
                new X509ExtendedTrustManager() {
                    @Override
                    public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                        delegate.checkClientTrusted(chain, authType);
                    }
                    @Override
                    public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                        delegate.checkServerTrusted(chain, authType);
                    }
                    @Override
                    public X509Certificate[] getAcceptedIssuers() {
                        return delegate.getAcceptedIssuers();
                    }
                    @Override
                    public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) throws CertificateException {
                        delegate.checkClientTrusted(chain, authType, socket);
                    }
                    @Override
                    public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) throws CertificateException {
                        String peer = socket != null && socket.getInetAddress() != null
                                ? socket.getInetAddress().getHostAddress() : "";
                        if (RadminNetworkHelper.isLanOrVpnHost(peer) && matchesPinnedOrTrusted(chain, authType)) {
                            return;
                        }
                        delegate.checkServerTrusted(chain, authType, socket);
                    }
                    @Override
                    public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) throws CertificateException {
                        delegate.checkClientTrusted(chain, authType, engine);
                    }
                    @Override
                    public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) throws CertificateException {
                        String peer = engine != null ? engine.getPeerHost() : "";
                        if (RadminNetworkHelper.isLanOrVpnHost(peer) && matchesPinnedOrTrusted(chain, authType)) {
                            return;
                        }
                        delegate.checkServerTrusted(chain, authType, engine);
                    }
                    private boolean matchesPinnedOrTrusted(X509Certificate[] chain, String authType) {
                        if (chain == null || chain.length == 0) return false;
                        try {
                            if (Arrays.equals(chain[0].getEncoded(), pinnedEncoded)) {
                                chain[0].checkValidity();
                                return true;
                            }
                            delegate.checkServerTrusted(chain, authType);
                            return true;
                        } catch (Exception ignored) {
                            return false;
                        }
                    }
                }
            };

            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, radminAwareManagers, null);
            return ctx;
        } catch (Exception e) {
            System.err.println("[Net] Không thể nạp chứng chỉ server.crt: " + e.getMessage());
            return null;
        }
    }

    /**
     * Dò giao thức HTTPS/WSS hoặc HTTP/WS của server rồi mở WebSocket.
     */
    public CompletableFuture<Boolean> connect(String targetHost, int targetPort) {
        this.host = (targetHost == null || targetHost.isBlank()) ? "localhost" : targetHost.strip();
        this.port = targetPort > 0 ? targetPort : 8080;
        this.intentionalClose = false;
        closeSocketSilently();

        return CompletableFuture.supplyAsync(() -> {
            Boolean detectedTls = probeProtocol(this.host, this.port);
            if (detectedTls == null) {
                throw new CompletionException(new IOException("Không thể kết nối tới " + this.host + ":" + this.port));
            }
            this.useTls = detectedTls;
            openWebSocketBlocking();
            return true;
        });
    }

    private Boolean probeProtocol(String h, int p) {
        if (tryHttpEndpoint("https://" + h + ":" + p + "/api/files/ftp-status")) return true;
        if (tryHttpEndpoint("http://" + h + ":" + p + "/api/files/ftp-status")) return false;
        return null;
    }

    private boolean tryHttpEndpoint(String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(3))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() >= 200 && resp.statusCode() < 500;
        } catch (Exception e) {
            return false;
        }
    }

    private void openWebSocketBlocking() {
        StringBuilder frameBuffer = new StringBuilder();
        WebSocket.Listener listener = new WebSocket.Listener() {
            @Override
            public void onOpen(WebSocket ws) {
                ws.request(1);
                if (onOpenCallback != null) Platform.runLater(onOpenCallback);
            }

            @Override
            public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                frameBuffer.append(data);
                if (last) {
                    String full = frameBuffer.toString();
                    frameBuffer.setLength(0);
                    try {
                        JsonObject obj = JsonParser.parseString(full).getAsJsonObject();
                        if (onMessageCallback != null) {
                            Platform.runLater(() -> onMessageCallback.accept(obj));
                        }
                    } catch (Exception ex) {
                        System.err.println("[WS] JSON lỗi: " + ex.getMessage());
                    }
                }
                ws.request(1);
                return null;
            }

            @Override
            public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
                boolean wasCurrent = (webSocket == ws);
                if (wasCurrent) webSocket = null;
                if (wasCurrent && !intentionalClose && onCloseCallback != null) {
                    Platform.runLater(() -> onCloseCallback.accept(reason));
                }
                return null;
            }

            @Override
            public void onError(WebSocket ws, Throwable error) {
                boolean wasCurrent = (webSocket == ws);
                if (wasCurrent) webSocket = null;
                if (wasCurrent && !intentionalClose && onCloseCallback != null) {
                    Platform.runLater(() -> onCloseCallback.accept(error != null ? error.getMessage() : "WebSocket error"));
                }
            }
        };

        try {
            this.webSocket = httpClient.newWebSocketBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .buildAsync(URI.create(getWsUrl()), listener)
                    .join();
        } catch (CompletionException e) {
            throw new CompletionException(e.getCause() != null ? e.getCause() : e);
        }
    }

    public void sendJson(Map<String, Object> payload) {
        sendRawJson(gson.toJson(payload));
    }

    public void sendRawJson(String json) {
        WebSocket ws = this.webSocket;
        if (ws == null || ws.isOutputClosed()) return;
        synchronized (wsSendLock) {
            try {
                ws.sendText(json, true);
            } catch (Exception e) {
                System.err.println("[WS] Gửi thất bại: " + e.getMessage());
            }
        }
    }

    public void close(boolean intentional) {
        this.intentionalClose = intentional;
        closeSocketSilently();
    }

    private void closeSocketSilently() {
        WebSocket ws = this.webSocket;
        this.webSocket = null;
        if (ws != null) {
            try { ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye"); } catch (Exception ignored) { }
            try { ws.abort(); } catch (Exception ignored) { }
        }
    }

    // ── File Upload / Download / Image Cache ───────────────────────────────

    public CompletableFuture<JsonObject> uploadFile(File file, String uploader, String to, String groupId,
                                                    String conversationId, DoubleConsumer progressCb) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                String mime = Files.probeContentType(file.toPath());
                if (mime == null || mime.isBlank() || "application/octet-stream".equalsIgnoreCase(mime)) {
                    mime = guessMimeFromName(file.getName());
                }
                Map<String, String> fields = new LinkedHashMap<>();
                fields.put("uploader", uploader);
                if (conversationId != null) fields.put("conversationId", conversationId);
                if (to != null && !to.isBlank()) fields.put("to", to);
                if (groupId != null && !groupId.isBlank()) fields.put("groupId", groupId);
                return postMultipart("/api/files/upload", fields, "file", file.getName(), mime,
                        Files.readAllBytes(file.toPath()), progressCb);
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        });
    }

    public CompletableFuture<JsonObject> uploadBytes(String filename, String mime, byte[] bytes, String uploader,
                                                     String to, String groupId, String conversationId,
                                                     DoubleConsumer progressCb) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                Map<String, String> fields = new LinkedHashMap<>();
                fields.put("uploader", uploader);
                if (conversationId != null) fields.put("conversationId", conversationId);
                if (to != null && !to.isBlank()) fields.put("to", to);
                if (groupId != null && !groupId.isBlank()) fields.put("groupId", groupId);
                return postMultipart("/api/files/upload", fields, "file", filename,
                        mime != null ? mime : "application/octet-stream", bytes, progressCb);
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        });
    }

    public CompletableFuture<JsonObject> uploadAvatar(File file, String uploader, String target, String groupId) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                String mime = Files.probeContentType(file.toPath());
                if (mime == null || !mime.startsWith("image/")) mime = guessMimeFromName(file.getName());
                if (!mime.startsWith("image/")) throw new IllegalArgumentException("Chỉ chấp nhận tệp ảnh.");
                Map<String, String> fields = new LinkedHashMap<>();
                fields.put("uploader", uploader);
                fields.put("target", target != null ? target : "avatar");
                if (groupId != null && !groupId.isBlank()) fields.put("groupId", groupId);
                return postMultipart("/api/files/avatar", fields, "file", file.getName(), mime,
                        Files.readAllBytes(file.toPath()), null);
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        });
    }

    private JsonObject postMultipart(String path, Map<String, String> fields, String fileField,
                                     String filename, String mime, byte[] fileBytes,
                                     DoubleConsumer progressCb) throws Exception {
        String boundary = "----ZChatBoundary" + UUID.randomUUID().toString().replace("-", "");
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        for (Map.Entry<String, String> e : fields.entrySet()) {
            head.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
            head.write(("Content-Disposition: form-data; name=\"" + e.getKey() + "\"\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            head.write((Objects.toString(e.getValue(), "") + "\r\n").getBytes(StandardCharsets.UTF_8));
        }
        head.write(("--" + boundary + "\r\n").getBytes(StandardCharsets.UTF_8));
        head.write(("Content-Disposition: form-data; name=\"" + fileField + "\"; filename=\"" + filename.replace("\"", "_") + "\"\r\n").getBytes(StandardCharsets.UTF_8));
        head.write(("Content-Type: " + mime + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));

        byte[] headBytes = head.toByteArray();
        byte[] tailBytes = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] fullBody = new byte[headBytes.length + fileBytes.length + tailBytes.length];
        System.arraycopy(headBytes, 0, fullBody, 0, headBytes.length);
        System.arraycopy(fileBytes, 0, fullBody, headBytes.length, fileBytes.length);
        System.arraycopy(tailBytes, 0, fullBody, headBytes.length + fileBytes.length, tailBytes.length);

        HttpRequest.BodyPublisher publisher;
        if (progressCb != null) {
            publisher = createProgressPublisher(fullBody, progressCb);
        } else {
            publisher = HttpRequest.BodyPublishers.ofByteArray(fullBody);
        }

        HttpRequest req = HttpRequest.newBuilder(URI.create(getHttpBaseUrl() + path))
                .timeout(Duration.ofSeconds(120))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(publisher)
                .build();

        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        JsonObject json = JsonParser.parseString(resp.body()).getAsJsonObject();
        if (resp.statusCode() >= 300) {
            String err = json.has("error") ? json.get("error").getAsString() : "HTTP " + resp.statusCode();
            throw new IOException(err);
        }
        return json;
    }

    private HttpRequest.BodyPublisher createProgressPublisher(byte[] data, DoubleConsumer progressCb) {
        final int chunkSize = 32 * 1024;
        Iterable<byte[]> chunks = () -> new Iterator<>() {
            int offset = 0;

            @Override
            public boolean hasNext() {
                return offset < data.length;
            }

            @Override
            public byte[] next() {
                int len = Math.min(chunkSize, data.length - offset);
                byte[] slice = Arrays.copyOfRange(data, offset, offset + len);
                offset += len;
                double pct = (double) offset / Math.max(1, data.length);
                Platform.runLater(() -> progressCb.accept(pct));
                return slice;
            }
        };
        return HttpRequest.BodyPublishers.fromPublisher(
                HttpRequest.BodyPublishers.ofByteArrays(chunks), data.length);
    }

    public String resolveFileUrl(String fileIdOrUrl) {
        if (fileIdOrUrl == null || fileIdOrUrl.isBlank()) return "";
        if (fileIdOrUrl.startsWith("http://") || fileIdOrUrl.startsWith("https://")) {
            try {
                URI u = URI.create(fileIdOrUrl);
                String uHost = u.getHost();
                if (uHost != null && LocalServerHost.isLocalHost(uHost) && !LocalServerHost.isLocalHost(this.host)) {
                    String pathAndQuery = (u.getRawPath() != null ? u.getRawPath() : "")
                            + (u.getRawQuery() != null ? "?" + u.getRawQuery() : "");
                    return getHttpBaseUrl() + pathAndQuery;
                }
            } catch (Exception ignored) { }
            return fileIdOrUrl;
        }
        if (fileIdOrUrl.startsWith("/")) return getHttpBaseUrl() + fileIdOrUrl;
        return getHttpBaseUrl() + "/api/files/" + URLEncoder.encode(fileIdOrUrl, StandardCharsets.UTF_8);
    }

    public CompletableFuture<byte[]> fetchFileBytes(String fileIdOrUrl) {
        String url = resolveFileUrl(fileIdOrUrl);
        if (url.isEmpty()) return CompletableFuture.failedFuture(new IllegalArgumentException("Empty URL"));
        byte[] cached = fileBytesCache.get(url);
        if (cached != null) return CompletableFuture.completedFuture(cached);
        return CompletableFuture.supplyAsync(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(120))
                        .GET()
                        .build();
                HttpResponse<byte[]> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
                if (resp.statusCode() >= 300) throw new IOException("HTTP " + resp.statusCode());
                byte[] bytes = resp.body();
                if (bytes.length <= 15 * 1024 * 1024) {
                    fileBytesCache.put(url, bytes);
                }
                return bytes;
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        });
    }

    public CompletableFuture<Image> loadImage(String fileIdOrUrl) {
        String url = resolveFileUrl(fileIdOrUrl);
        if (url.isEmpty()) return CompletableFuture.completedFuture(null);
        Image cached = imageCache.get(url);
        if (cached != null) return CompletableFuture.completedFuture(cached);

        return pendingImageLoads.computeIfAbsent(url, k ->
                fetchFileBytes(fileIdOrUrl).thenApply(bytes -> {
                    Image img = new Image(new ByteArrayInputStream(bytes));
                    if (img.isError()) {
                        byte[] pngBytes = LocalMediaTranscoder.convertImageBytesToPng(bytes);
                        if (pngBytes != null && pngBytes.length > 0) {
                            img = new Image(new ByteArrayInputStream(pngBytes));
                        }
                    }
                    if (!img.isError()) imageCache.put(url, img);
                    pendingImageLoads.remove(url);
                    return img;
                }).exceptionally(ex -> {
                    pendingImageLoads.remove(url);
                    return null;
                })
        );
    }

    public void invalidateImageCache(String fileIdOrUrl) {
        String url = resolveFileUrl(fileIdOrUrl);
        imageCache.remove(url);
        fileBytesCache.remove(url);
    }

    public CompletableFuture<Path> fetchToTempFile(String fileIdOrUrl, String suggestedFilename) {
        String url = resolveFileUrl(fileIdOrUrl);
        if (url.isEmpty()) return CompletableFuture.failedFuture(new IllegalArgumentException("Empty URL"));
        String rawSafe = Objects.toString(suggestedFilename, "file").replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").strip();
        final String safe = rawSafe.isBlank() ? "file" : rawSafe;
        String key = Integer.toHexString(url.hashCode());
        Path target = mediaTempDir.resolve(key + "_" + safe);
        try {
            if (Files.isRegularFile(target) && Files.size(target) > 0) {
                return CompletableFuture.completedFuture(target);
            }
        } catch (IOException ignored) { }

        byte[] cached = fileBytesCache.get(url);
        if (cached != null) {
            return CompletableFuture.supplyAsync(() -> {
                try {
                    Path part = mediaTempDir.resolve(key + "_" + safe + ".part");
                    Files.write(part, cached);
                    Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
                    return target;
                } catch (IOException e) {
                    throw new CompletionException(e);
                }
            });
        }
        return CompletableFuture.supplyAsync(() -> {
            Path part = mediaTempDir.resolve(key + "_" + safe + ".part");
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(180))
                        .GET()
                        .build();
                HttpResponse<Path> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofFile(part));
                if (resp.statusCode() >= 300) {
                    Files.deleteIfExists(part);
                    throw new IOException("HTTP " + resp.statusCode());
                }
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
                return target;
            } catch (Exception e) {
                try { Files.deleteIfExists(part); } catch (IOException ignored) { }
                throw new CompletionException(e);
            }
        });
    }

    /** Lưu bản mở tạm giữ nguyên tên gốc (vd TempDownloads/TT.pdf) giống Zalo PC khi mở trình đọc ngoài. */
    public CompletableFuture<Path> fetchToNamedTempDownloads(String fileIdOrUrl, String originalFilename) {
        return fetchToTempFile(fileIdOrUrl, originalFilename).thenApply(src -> {
            try {
                String clean = Objects.toString(originalFilename, "file").replaceAll("[\\\\/:*?\"<>|]", "_");
                if (clean.isBlank()) clean = "file";
                Path tempDlDir = Path.of(System.getProperty("java.io.tmpdir"), "ZChat Temp", "TempDownloads");
                Files.createDirectories(tempDlDir);
                Path named = tempDlDir.resolve(clean);
                Files.copy(src, named, StandardCopyOption.REPLACE_EXISTING);
                return named;
            } catch (IOException e) {
                return src;
            }
        });
    }

    public CompletableFuture<Path> downloadToDestination(String fileIdOrUrl, Path destination) {
        String url = resolveFileUrl(fileIdOrUrl);
        if (url.isEmpty()) return CompletableFuture.failedFuture(new IllegalArgumentException("Empty URL"));
        byte[] cached = fileBytesCache.get(url);
        if (cached != null) {
            return CompletableFuture.supplyAsync(() -> {
                try {
                    if (destination.getParent() != null) Files.createDirectories(destination.getParent());
                    Files.write(destination, cached);
                    return destination;
                } catch (IOException e) {
                    throw new CompletionException(e);
                }
            });
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                if (destination.getParent() != null) Files.createDirectories(destination.getParent());
                HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(180))
                        .GET()
                        .build();
                HttpResponse<Path> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofFile(destination));
                if (resp.statusCode() >= 300) {
                    Files.deleteIfExists(destination);
                    throw new IOException("HTTP " + resp.statusCode());
                }
                return destination;
            } catch (Exception e) {
                try { Files.deleteIfExists(destination); } catch (IOException ignored) {}
                throw new CompletionException(e);
            }
        });
    }

    private String guessMimeFromName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".gif")) return "image/gif";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".bmp")) return "image/bmp";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".wav")) return "audio/wav";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".m4a")) return "audio/mp4";
        if (n.endsWith(".ogg") || n.endsWith(".oga")) return "audio/ogg";
        if (n.endsWith(".aac")) return "audio/aac";
        if (n.endsWith(".flac")) return "audio/flac";
        if (n.endsWith(".wma")) return "audio/x-ms-wma";
        if (n.endsWith(".mp4") || n.endsWith(".m4v")) return "video/mp4";
        if (n.endsWith(".webm")) return "video/webm";
        if (n.endsWith(".mov")) return "video/quicktime";
        if (n.endsWith(".mkv")) return "video/x-matroska";
        if (n.endsWith(".avi")) return "video/x-msvideo";
        if (n.endsWith(".wmv")) return "video/x-ms-wmv";
        if (n.endsWith(".pdf")) return "application/pdf";
        if (n.endsWith(".docx")) return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
        if (n.endsWith(".xlsx")) return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        if (n.endsWith(".pptx")) return "application/vnd.openxmlformats-officedocument.presentationml.presentation";
        return "application/octet-stream";
    }
}
