package webapp;

import com.google.gson.Gson;
import model.ChatMessage;
import model.Group;
import model.MessageType;
import server.DatabaseManager;
import webapp.runtime.EmbeddedFtpServer;
import webapp.runtime.PureWsSession;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Controller thuần Java cho upload/download/preview file qua HTTP/HTTPS + FTP Server (:2121):
 * Upload: POST /api/files/upload  (multipart/form-data)
 * Download: GET /api/files/{fileId}
 * Preview: GET /api/files/{fileId}/preview
 */
public class FileController {

    public record UploadedPart(String filename, String contentType, byte[] bytes) {
        public boolean isEmpty() { return bytes == null || bytes.length == 0; }
        public long getSize() { return bytes == null ? 0 : bytes.length; }
        public String getOriginalFilename() { return filename; }
        public String getContentType() { return contentType; }
        public byte[] getBytes() { return bytes == null ? new byte[0] : bytes; }
    }

    public record HttpResult(int status, Map<String, String> headers, byte[] body) {
        private static final Gson JSON_GSON = new Gson();
        public static HttpResult ok(byte[] body, String contentType) {
            return new HttpResult(200, Map.of("Content-Type", contentType), body);
        }
        public static HttpResult json(int status, Object obj) {
            byte[] b = JSON_GSON.toJson(obj).getBytes(StandardCharsets.UTF_8);
            return new HttpResult(status, Map.of("Content-Type", "application/json; charset=UTF-8"), b);
        }
        public static HttpResult status(int status) {
            return new HttpResult(status, Map.of(), new byte[0]);
        }
    }

    private static final Path UPLOAD_DIR = Path.of("uploads");
    private static final long MAX_FILE_SIZE = 50 * 1024 * 1024; // 50 MB

    private final ChatWebSocketHandler wsHandler;
    private final EmbeddedFtpServer ftpServer;
    private static volatile EmbeddedFtpServer staticFtpServer;
    private final Gson gson = new Gson();

    // fileId → metadata (in-memory, backed by DB for file shares)
    private static final Map<String, FileMetadata> fileRegistry = new java.util.concurrent.ConcurrentHashMap<>();

    public FileController(ChatWebSocketHandler wsHandler, EmbeddedFtpServer ftpServer) {
        this.wsHandler = wsHandler;
        this.ftpServer = ftpServer;
        staticFtpServer = ftpServer;
        try { Files.createDirectories(UPLOAD_DIR); } catch (IOException ignored) { }
    }

    /** Kiểm tra trạng thái hoạt động của FTP Server trên cổng 2121. */
    public HttpResult ftpStatus() {
        return HttpResult.json(200, Map.of(
                "protocol", "FTP (RFC 959)",
                "port", ftpServer != null ? ftpServer.getPort() : EmbeddedFtpServer.DEFAULT_FTP_PORT,
                "running", ftpServer != null && ftpServer.isRunning(),
                "ftpUrl", "ftp://localhost:" + (ftpServer != null ? ftpServer.getPort() : EmbeddedFtpServer.DEFAULT_FTP_PORT),
                "rootDirectory", ftpServer != null ? ftpServer.getRootDir().toString() : UPLOAD_DIR.toAbsolutePath().toString()
        ));
    }

    /** Xóa file vật lý trên FTP Server (cổng 2121) và thư mục uploads dựa theo fileId hoặc đường dẫn /api/files/{fileId}. */
    public static void deleteStoredFile(String fileIdOrUrl) {
        if (fileIdOrUrl == null || fileIdOrUrl.isBlank()) return;
        String id = fileIdOrUrl.strip();
        int slash = id.lastIndexOf('/');
        if (slash >= 0) id = id.substring(slash + 1);
        int q = id.indexOf('?');
        if (q >= 0) id = id.substring(0, q);
        if (id.isBlank()) return;

        FileMetadata removed = fileRegistry.remove(id);
        if (removed != null && removed.storedName() != null) {
            Path p = Path.of(removed.storedName());
            if (staticFtpServer != null) {
                staticFtpServer.deleteViaFtp(staticFtpServer.toRelativeFtpPath(p));
            }
            try { Files.deleteIfExists(p); } catch (IOException ignored) { }
        }
        final String targetId = id;
        if (Files.exists(UPLOAD_DIR)) {
            try (var paths = Files.walk(UPLOAD_DIR)) {
                paths.filter(Files::isRegularFile)
                     .filter(p -> {
                         String fn = p.getFileName().toString();
                         return fn.equals(targetId) || fn.startsWith(targetId + ".");
                     })
                     .forEach(p -> {
                         if (staticFtpServer != null) {
                             staticFtpServer.deleteViaFtp(staticFtpServer.toRelativeFtpPath(p));
                         }
                         try { Files.deleteIfExists(p); } catch (IOException ignored) { }
                     });
            } catch (IOException ignored) { }
        }
    }

    /** Upload file và tuỳ chọn chia sẻ ngay cho người dùng/nhóm. */
    public HttpResult upload(
            UploadedPart file,
            String uploader,
            String to,
            String groupId,
            String conversationId
    ) {
        if (uploader == null || uploader.isBlank()) {
            return HttpResult.json(401, Map.of("error", "Bạn chưa đăng nhập hoặc đã đăng xuất."));
        }
        var uploaderSession = wsHandler.getSessions().get(uploader);
        if (uploaderSession == null || !uploaderSession.isOpen()) {
            return HttpResult.json(401, Map.of("error", "Bạn chưa đăng nhập hoặc đã đăng xuất."));
        }
        if (groupId != null && !groupId.isBlank()) {
            Group targetGroup = wsHandler.getGroups().get(groupId);
            if (targetGroup == null || !targetGroup.hasMember(uploader)) {
                return HttpResult.json(403, Map.of("error", "Bạn không thuộc nhóm nhận file này."));
            }
        } else if (to != null && !to.isBlank()) {
            if (to.equals(uploader)) return HttpResult.json(400, Map.of("error", "Không thể gửi file cho chính mình."));
            if (DatabaseManager.getInstance().isBlockedEitherWay(uploader, to))
                return HttpResult.json(403, Map.of("error", "Không thể gửi tệp vì một trong hai người đã chặn người còn lại."));
        }
        if (file == null || file.isEmpty()) return HttpResult.json(400, Map.of("error", "File rỗng."));
        if (file.getSize() > MAX_FILE_SIZE) return HttpResult.json(400, Map.of("error", "File vượt quá 50 MB."));

        // Xác định thư mục lưu file theo conversation
        Path targetDir;
        String ftpSubDir;
        if (groupId != null && !groupId.isBlank()) {
            ftpSubDir = "group_" + groupId;
            targetDir = Path.of("uploads/" + ftpSubDir);
        } else if (to != null && !to.isBlank()) {
            String key = uploader.compareTo(to) < 0 ? uploader + "_" + to : to + "_" + uploader;
            ftpSubDir = "dm_" + key;
            targetDir = Path.of("uploads/" + ftpSubDir);
        } else {
            ftpSubDir = "";
            targetDir = UPLOAD_DIR;
        }
        try { Files.createDirectories(targetDir); } catch (IOException ignored) {}

        String originalFilename = sanitizeFilename(file.getOriginalFilename());
        String fileId = UUID.randomUUID().toString();
        String ext = getExtension(originalFilename);
        String storedName = fileId + (ext.isEmpty() ? "" : "." + ext);
        Path dest = targetDir.resolve(storedName);

        byte[] fileBytes = file.getBytes();
        boolean storedViaFtp = ftpServer != null && ftpServer.uploadViaFtp(ftpSubDir, storedName, fileBytes);
        if (!storedViaFtp) {
            try {
                Files.write(dest, fileBytes);
            } catch (IOException e) {
                return HttpResult.json(500, Map.of("error", "Không thể lưu file lên FTP Server: " + e.getMessage()));
            }
        }

        String mimeType = file.getContentType() != null ? file.getContentType() : "application/octet-stream";
        String fileSize = humanReadableSize(file.getSize());
        FileMetadata meta = new FileMetadata(fileId, originalFilename, dest.toString(), uploader, mimeType, fileSize, file.getSize());
        fileRegistry.put(fileId, meta);

        // Gửi thông báo qua WebSocket
        ChatMessage notify = ChatMessage.fileShare(uploader, to, groupId, fileId, originalFilename, fileSize, mimeType);
        String convId = groupId != null && !groupId.isBlank() ? "group:" + groupId
                : (to != null && !to.isBlank()
                    ? "dm:" + (uploader.compareTo(to) < 0 ? uploader + ":" + to : to + ":" + uploader)
                    : "global");
        notify.setConversationId(convId);
        notify.setMessageId(UUID.randomUUID().toString());

        // Save file share to DB
        DatabaseManager.getInstance().saveMessage(notify.getMessageId(), convId, uploader, to,
                "file_share", null, fileId, originalFilename, fileSize, mimeType);

        wsHandler.recordHistory(convId, notify);
        notifyFileShare(notify, uploader, to, groupId);

        return HttpResult.json(200, Map.of(
                "fileId", fileId,
                "filename", originalFilename,
                "fileSize", fileSize,
                "mimeType", mimeType,
                "downloadUrl", "/api/files/" + fileId
        ));
    }

    /** Upload ảnh đại diện hoặc ảnh bìa cho tài khoản đang đăng nhập (hoặc ảnh đại diện nhóm). */
    public HttpResult uploadAvatar(UploadedPart file,
                                   String uploader,
                                   String target,
                                   String groupId) {
        if (uploader == null || uploader.isBlank()) return HttpResult.json(401, Map.of("error", "Bạn chưa đăng nhập."));
        var active = wsHandler.getSessions().get(uploader);
        if (active == null || !active.isOpen())
            return HttpResult.json(401, Map.of("error", "Bạn chưa đăng nhập."));
        if (file == null || file.isEmpty() || file.getSize() > 5 * 1024 * 1024)
            return HttpResult.json(400, Map.of("error", "Ảnh không hợp lệ hoặc vượt quá 5 MB."));
        String mime = file.getContentType() == null ? "" : file.getContentType();
        if (!mime.startsWith("image/"))
            return HttpResult.json(400, Map.of("error", "Chỉ chấp nhận tệp ảnh."));
        if ("group".equalsIgnoreCase(target) && (groupId == null || groupId.isBlank()
                || wsHandler.getGroups().get(groupId) == null
                || !wsHandler.getGroups().get(groupId).hasMember(uploader))) {
            return HttpResult.json(403, Map.of("error", "Bạn không có quyền đổi ảnh đại diện nhóm này."));
        }
        try {
            Path dir = UPLOAD_DIR.resolve("avatars");
            Files.createDirectories(dir);
            String id = UUID.randomUUID().toString();
            String ext = getExtension(sanitizeFilename(file.getOriginalFilename()));
            String storedAvatarName = id + (ext.isEmpty() ? "" : "." + ext);
            Path dest = dir.resolve(storedAvatarName);
            byte[] avatarBytes = file.getBytes();
            boolean storedViaFtp = ftpServer != null && ftpServer.uploadViaFtp("avatars", storedAvatarName, avatarBytes);
            if (!storedViaFtp) {
                Files.write(dest, avatarBytes);
            }
            String url = "/api/files/" + id;
            fileRegistry.put(id, new FileMetadata(id, target + (ext.isEmpty() ? "" : "." + ext),
                    dest.toString(), uploader, mime, humanReadableSize(file.getSize()), file.getSize()));

            if ("cover".equalsIgnoreCase(target)) {
                List<String> oldFiles = DatabaseManager.getInstance().updateProfile(uploader, null, url, null);
                oldFiles.forEach(FileController::deleteStoredFile);
                return HttpResult.json(200, Map.of("avatarUrl", url, "coverUrl", url, "target", "cover"));
            } else if ("group".equalsIgnoreCase(target)) {
                return HttpResult.json(200, Map.of("avatarUrl", url, "groupId", groupId, "target", "group"));
            } else {
                List<String> oldFiles = DatabaseManager.getInstance().updateProfile(uploader, url, null, null);
                oldFiles.forEach(FileController::deleteStoredFile);
                return HttpResult.json(200, Map.of("avatarUrl", url, "target", "avatar"));
            }
        } catch (IOException e) {
            return HttpResult.json(500, Map.of("error", "Không thể lưu ảnh."));
        }
    }

    /** Download file theo fileId. */
    public HttpResult download(String fileId, boolean forceInline, String range) {
        FileMetadata meta = resolveMetadata(fileId);
        if (meta == null) return HttpResult.status(404);

        Path filePath = Path.of(meta.storedName());
        if (!Files.exists(filePath)) return HttpResult.status(404);

        try {
            long total = Files.size(filePath);
            boolean isInlineMime = meta.mimeType() != null && (meta.mimeType().startsWith("image/")
                    || meta.mimeType().startsWith("audio/")
                    || meta.mimeType().startsWith("video/")
                    || meta.mimeType().equals("application/pdf"));
            String disposition = (forceInline || isInlineMime)
                    ? "inline; filename=\"" + meta.filename() + "\""
                    : "attachment; filename=\"" + meta.filename() + "\"";
            if (range != null && range.startsWith("bytes=")) {
                try {
                    String[] bounds = range.substring(6).split("-", 2);
                    long start;
                    long end;
                    if (bounds[0].isBlank()) {
                        long suffix = Long.parseLong(bounds[1]);
                        start = Math.max(0, total - suffix);
                        end = total - 1;
                    } else {
                        start = Long.parseLong(bounds[0]);
                        end = bounds.length > 1 && !bounds[1].isBlank() ? Long.parseLong(bounds[1]) : total - 1;
                    }
                    if (start < 0 || start >= total || end < start) {
                        return new HttpResult(416, Map.of("Content-Range", "bytes */" + total), new byte[0]);
                    }
                    end = Math.min(end, total - 1);
                    int length = (int)(end - start + 1);
                    byte[] data;
                    try (RandomAccessFile raf = new RandomAccessFile(filePath.toFile(), "r")) {
                        raf.seek(start); data = new byte[length]; raf.readFully(data);
                    }
                    Map<String, String> headers = new LinkedHashMap<>();
                    headers.put("Content-Type", meta.mimeType());
                    headers.put("Content-Disposition", disposition);
                    headers.put("Accept-Ranges", "bytes");
                    headers.put("Content-Range", "bytes " + start + "-" + end + "/" + total);
                    headers.put("Content-Length", String.valueOf(length));
                    return new HttpResult(206, headers, data);
                } catch (NumberFormatException | ArrayIndexOutOfBoundsException ex) {
                    return new HttpResult(416, Map.of("Content-Range", "bytes */" + total), new byte[0]);
                }
            }
            byte[] data = null;
            if (ftpServer != null) {
                data = ftpServer.downloadViaFtp(ftpServer.toRelativeFtpPath(filePath));
            }
            if (data == null) {
                data = Files.readAllBytes(filePath);
            }
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Content-Type", meta.mimeType());
            headers.put("Content-Disposition", disposition);
            headers.put("Content-Length", String.valueOf(data.length));
            headers.put("Accept-Ranges", "bytes");
            return new HttpResult(200, headers, data);
        } catch (IOException e) {
            return HttpResult.json(500, Map.of("error", "Không thể đọc file."));
        }
    }

    /** Lấy metadata của file. */
    public HttpResult info(String fileId) {
        FileMetadata meta = resolveMetadata(fileId);
        if (meta == null) return HttpResult.status(404);
        return HttpResult.json(200, Map.of(
                "fileId", meta.fileId(),
                "filename", meta.filename(),
                "fileSize", meta.fileSize(),
                "mimeType", meta.mimeType(),
                "uploader", meta.uploader(),
                "downloadUrl", "/api/files/" + fileId
        ));
    }

    /** Xem trước nội dung file trực tiếp trên nền tảng (Text/Code, CSV, DOCX, ZIP). */
    public HttpResult preview(String fileId) {
        FileMetadata meta = resolveMetadata(fileId);
        if (meta == null) return HttpResult.status(404);
        Path filePath = Path.of(meta.storedName());
        if (!Files.exists(filePath)) return HttpResult.status(404);

        String fname = meta.filename() != null ? meta.filename() : filePath.getFileName().toString();
        String lower = fname.toLowerCase(Locale.ROOT);
        String ext = getExtension(lower);

        try {
            if ("docx".equals(ext)) {
                String docxText = extractDocxText(filePath);
                Map<String, Object> res = new LinkedHashMap<>();
                res.put("mode", "docx");
                res.put("filename", fname);
                res.put("fileSize", meta.fileSize());
                res.put("content", docxText);
                return HttpResult.json(200, res);
            }

            if ("zip".equals(ext)) {
                List<Map<String, Object>> entries = new ArrayList<>();
                try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(filePath.toFile())) {
                    var en = zf.entries();
                    int count = 0;
                    while (en.hasMoreElements() && count < 300) {
                        java.util.zip.ZipEntry ze = en.nextElement();
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("name", ze.getName());
                        item.put("dir", ze.isDirectory());
                        item.put("size", ze.getSize() >= 0 ? humanReadableSize(ze.getSize()) : "");
                        entries.add(item);
                        count++;
                    }
                }
                Map<String, Object> res = new LinkedHashMap<>();
                res.put("mode", "zip");
                res.put("filename", fname);
                res.put("fileSize", meta.fileSize());
                res.put("entries", entries);
                return HttpResult.json(200, res);
            }

            long maxPreviewBytes = 512 * 1024;
            long totalSize = Files.size(filePath);
            byte[] raw;
            boolean truncated = false;
            if (totalSize > maxPreviewBytes) {
                raw = new byte[(int) maxPreviewBytes];
                try (InputStream in = Files.newInputStream(filePath)) {
                    int read = in.readNBytes(raw, 0, raw.length);
                    if (read < raw.length) raw = Arrays.copyOf(raw, read);
                }
                truncated = true;
            } else {
                raw = Files.readAllBytes(filePath);
            }

            int nullBytes = 0;
            int sampleLen = Math.min(raw.length, 4096);
            for (int i = 0; i < sampleLen; i++) {
                if (raw[i] == 0) nullBytes++;
            }
            boolean isTextExt = Set.of(
                    "txt","md","log","csv","tsv","json","xml","yaml","yml","properties","ini","conf","env",
                    "java","js","jsx","ts","tsx","py","c","cpp","h","hpp","cs","go","rs","php","rb","kt","swift",
                    "html","htm","css","scss","sql","sh","bat","ps1","gradle","gitignore"
            ).contains(ext);

            if (!isTextExt && nullBytes > 2) {
                return HttpResult.json(200, Map.of(
                        "mode", "unsupported",
                        "filename", fname,
                        "fileSize", meta.fileSize(),
                        "mimeType", Objects.toString(meta.mimeType(), "application/octet-stream")
                ));
            }

            String text = new String(raw, StandardCharsets.UTF_8);
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("mode", ("csv".equals(ext) || "tsv".equals(ext)) ? "csv" : "text");
            res.put("ext", ext);
            res.put("filename", fname);
            res.put("fileSize", meta.fileSize());
            res.put("truncated", truncated);
            res.put("content", text);
            return HttpResult.json(200, res);
        } catch (Exception e) {
            return HttpResult.json(500, Map.of("error", "Không thể đọc nội dung tệp: " + e.getMessage()));
        }
    }

    private String extractDocxText(Path docxPath) throws IOException {
        try (java.util.zip.ZipFile zf = new java.util.zip.ZipFile(docxPath.toFile())) {
            java.util.zip.ZipEntry entry = zf.getEntry("word/document.xml");
            if (entry == null) return "(Không tìm thấy nội dung văn bản trong tệp DOCX)";
            String xml;
            try (InputStream in = zf.getInputStream(entry)) {
                xml = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
            // Chuyển các thẻ xuống dòng/đoạn văn của Word XML thành ký tự xuống dòng
            String cleaned = xml
                    .replaceAll("</w:p>", "\n")
                    .replaceAll("<w:tab[^>]*/>", "\t")
                    .replaceAll("<w:br[^>]*/>", "\n")
                    .replaceAll("<[^>]+>", "");
            cleaned = cleaned
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                    .replace("&quot;", "\"")
                    .replace("&apos;", "'")
                    .replace("&amp;", "&");
            return cleaned.strip();
        }
    }

    private FileMetadata resolveMetadata(String fileId) {
        FileMetadata cached=fileRegistry.get(fileId);
        if(cached!=null)return cached;
        try {
            if(!Files.exists(UPLOAD_DIR))return null;
            Path path;
            try(var paths=Files.walk(UPLOAD_DIR)){
                path=paths.filter(Files::isRegularFile)
                    .filter(p->p.getFileName().toString().startsWith(fileId))
                    .findFirst().orElse(null);
            }
            if(path==null)return null;
            Map<String,String> saved=DatabaseManager.getInstance().getFileMetadata(fileId);
            String filename=saved!=null?saved.get("filename"):path.getFileName().toString();
            String mime=saved!=null?saved.get("mimeType"):Files.probeContentType(path);
            if(mime==null)mime=guessMime(path.getFileName().toString());
            String size=saved!=null?saved.get("fileSize"):humanReadableSize(Files.size(path));
            String uploader=saved!=null?saved.get("uploader"):"";
            FileMetadata meta=new FileMetadata(fileId,filename,path.toString(),uploader,mime,size,Files.size(path));
            fileRegistry.put(fileId,meta);return meta;
        }catch(IOException e){return null;}
    }

    private String guessMime(String name) {
        String n=name.toLowerCase(Locale.ROOT);
        if(n.endsWith(".webm"))return "video/webm";
        if(n.endsWith(".mp4")||n.endsWith(".m4v"))return "video/mp4";
        if(n.endsWith(".mov"))return "video/quicktime";
        if(n.endsWith(".mkv"))return "video/x-matroska";
        if(n.endsWith(".avi"))return "video/x-msvideo";
        if(n.endsWith(".m4a"))return "audio/mp4";
        if(n.endsWith(".mp3"))return "audio/mpeg";
        if(n.endsWith(".ogg")||n.endsWith(".oga"))return "audio/ogg";
        if(n.endsWith(".wav"))return "audio/wav";
        if(n.endsWith(".aac"))return "audio/aac";
        if(n.endsWith(".flac"))return "audio/flac";
        if(n.endsWith(".png"))return "image/png";
        if(n.endsWith(".jpg")||n.endsWith(".jpeg"))return "image/jpeg";
        if(n.endsWith(".gif"))return "image/gif";
        if(n.endsWith(".webp"))return "image/webp";
        if(n.endsWith(".pdf"))return "application/pdf";
        return "application/octet-stream";
    }

    // ── Utilities ─────────────────────────────────────────────────────

    private void notifyFileShare(ChatMessage msg, String from, String to, String groupId) {
        Map<String, PureWsSession> sessions = wsHandler.getSessions();
        var p2pMulticast = wsHandler.getP2pMulticast();
        try {
            String json = gson.toJson(msg);
            if (groupId != null && !groupId.isBlank()) {
                Group group = wsHandler.getGroups().get(groupId);
                if (group != null) {
                    if (p2pMulticast != null) {
                        p2pMulticast.sendMulticastGroupMessage(from, group, json);
                    } else {
                        for (String member : group.getMembers()) {
                            PureWsSession ms = sessions.get(member);
                            if (ms != null && ms.isOpen()) ms.sendText(json);
                        }
                    }
                }
            } else if (to != null && !to.isBlank()) {
                boolean sentP2p = p2pMulticast != null && p2pMulticast.sendP2PDirectMessage(from, to, json);
                if (!sentP2p) {
                    PureWsSession ts = sessions.get(to);
                    if (ts != null && ts.isOpen()) ts.sendText(json);
                }
                PureWsSession fs = sessions.get(from);
                if (fs != null && fs.isOpen()) fs.sendText(json);
            } else {
                for (PureWsSession s : sessions.values()) {
                    if (s.isOpen()) s.sendText(json);
                }
            }
        } catch (IOException e) {
            System.err.println("[FileController] Lỗi gửi thông báo file: " + e.getMessage());
        }
    }

    private String sanitizeFilename(String name) {
        if (name == null) return "file";
        String base = Path.of(name).getFileName().toString().strip();
        String clean = base.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").replaceAll("\\.{2,}", ".");
        return clean.isBlank() ? "file" : clean;
    }

    private String getExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot >= 0 && dot < filename.length() - 1 ? filename.substring(dot + 1).toLowerCase() : "";
    }

    private String humanReadableSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format("%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format("%.1f MB", mb);
        return String.format("%.1f GB", mb / 1024.0);
    }

    private record FileMetadata(String fileId, String filename, String storedName,
                                String uploader, String mimeType, String fileSize, long sizeBytes) {}
}
