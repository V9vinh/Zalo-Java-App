package desktop.state;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Các mô hình dữ liệu và hàm tiện ích định dạng cho ZChat Desktop (tương đương model/helper trong app.js).
 */
public final class Models {
    private Models() {}

    public static final Map<String, Boolean> GROUP_DEFAULT_SETTINGS;
    static {
        Map<String, Boolean> m = new LinkedHashMap<>();
        m.put("allowEditInfo", true);
        m.put("allowPin", true);
        m.put("allowNotes", true);
        m.put("allowPolls", true);
        m.put("allowSendMessage", true);
        m.put("requireApproval", false);
        m.put("highlightOwnerMsg", true);
        m.put("allowNewMemberHistory", true);
        GROUP_DEFAULT_SETTINGS = Collections.unmodifiableMap(m);
    }

    public static final List<String> REACTION_EMOJIS = List.of(
            "❤️", "😂", "👍", "😮", "😢", "🔥", "🎉", "😍"
    );

    public static final Map<String, List<String>> EMOJI_CATEGORIES = new LinkedHashMap<>();
    static {
        EMOJI_CATEGORIES.put("Mới dùng", new ArrayList<>());
        EMOJI_CATEGORIES.put("Cảm xúc", List.of(
                "🙂","🥺","😍","😂","😎","😭","🥹","🤗",
                "😴","😫","😱","😡","😜","😁","😲","😕",
                "😊","😳","🤩","😘","🤭","😌","😔","🤔",
                "🙄","😋","🤢","🥵","😖","😄","🤠","😤",
                "🫠","😶‍🌫️","🤧","🙏","😃","😣","😑","🥱",
                "🤬","😵‍💫","🤫","😵","🤡","💣","💀","😓",
                "🥳","🤧","😥","😞","😆","😅","😗","🤪",
                "😇","😒","🤐","🤮","🥳","🧐","🤑","🍺"
        ));
        EMOJI_CATEGORIES.put("Mặt cười & Cử chỉ", List.of(
                "😀","😃","😄","😁","😆","😅","🤣","😂","🙂","🙃","😉","😊","😇","🥰","😍","🤩",
                "👍","👎","👊","✊","🤛","🤜","🤞","✌️","🤟","🤘","🤙","👋","👏","🙌","🤝","🙏","💪","👀"
        ));
        EMOJI_CATEGORIES.put("Công cụ & Ký hiệu", List.of(
                "⚙️","🔧","🔨","🪛","🔒","🔓","🔑","📌","📎","💻","📱","⌨️","🖥️","📷","✅","❌","⚠️","ℹ️"
        ));
        EMOJI_CATEGORIES.put("Đồ ăn & Đồ uống", List.of(
                "🍔","🍕","🍟","🌭","🍿","🍜","🍣","🍱","🍰","🎂","🧁","🍩","🍪","☕","🍵","🍺","🍻","🥂"
        ));
        EMOJI_CATEGORIES.put("Thể thao & Giải trí", List.of(
                "⚽","🏀","🏈","⚾","🎾","🏐","🏓","🏸","🏆","🥇","🎮","🎯","🎲","🎵","🎶","🎸","🎤","🎧"
        ));
        EMOJI_CATEGORIES.put("Du lịch & Địa điểm", List.of(
                "✈️","🚀","🚗","🚕","🚌","🚆","⛵","🛳️","🌍","🗺️","🏖️","🏔️","🏕️","🏙️","🏠","🏢"
        ));
        EMOJI_CATEGORIES.put("Đồ vật & Ý tưởng", List.of(
                "💡","🔥","⭐","🌟","✨","💥","⚡","🎁","🎀","🎉","🎊","🎈","📣","🔔","📚","📝"
        ));
        EMOJI_CATEGORIES.put("Trái tim & Thiên nhiên", List.of(
                "❤️","🧡","💛","💚","💙","💜","🖤","🤍","💔","❣️","💕","💞","💓","💗","💖","💘",
                "🌸","🌺","🌻","🌼","🌷","🌹","🍀","🌈","☀️","🌙","❄️","💧"
        ));
    }

    public static class Conversation {
        public String id;
        public String type; // "dm" | "group" | "global"
        public String name;
        public final List<MessageItem> messages = new ArrayList<>();
        public int unread;
        public String lastMsg = "";
        public String lastTime = "";
        public String lastTimestamp = "";
        public String peerLastReadAt = "";
        public PinnedMessageInfo pinnedMessage;
    }

    public static class MessageItem {
        public String type = "private_message"; // private_message, group_message, file_share, system, revoked
        public String messageType;
        public String from = "";
        public String to = "";
        public String content = "";
        public String timestamp = "";
        public String messageId = "";
        public String conversationId = "";
        public String fileId;
        public String filename;
        public String fileSize;
        public String mimeType;
        public String replyToId;
        public String replyToUsername;
        public String replyToContent;
        public boolean starred;
        public List<ReactionInfo> reactions = new ArrayList<>();
    }

    public static class ReactionInfo {
        public String username;
        public String emoji;
        public String avatar;
    }

    public static class PinnedMessageInfo {
        public String messageId;
        public String sender;
        public String content;
        public String filename;
        public String mimeType;
        public String pinnedBy;
        public String pinnedAt;
    }

    public static class GroupInfo {
        public String id;
        public String name;
        public String createdBy;
        public String avatarPath;
        public String multicastIp;
        public final List<String> members = new ArrayList<>();
        public final Map<String, Boolean> settings = new LinkedHashMap<>(GROUP_DEFAULT_SETTINGS);

        public boolean getSetting(String key, boolean fallback) {
            return settings.getOrDefault(key, fallback);
        }
    }

    public static class FriendInfo {
        public String username;
        public String since;
        public boolean online;
        public boolean conversationDeleted;
        public String lastSeen;
    }

    public static class FriendRequestInfo {
        public String requestId;
        public String sender;
        public String createdAt;
    }

    public static class UserProfileInfo {
        public String username;
        public String phone;
        public String bio;
        public String avatarPath;
        public String coverPath;
        public String lastSeen;
        public String relationship; // friend, pending_sent, pending_received, stranger
        public String requestId;
        public boolean online;
    }

    public static class PostInfo {
        public String postId;
        public String username;
        public String content;
        public String imageFileId;
        public String timestamp;
    }

    public static class SearchUserItem {
        public String username;
        public String phone;
        public String relationship;
        public String requestId;
    }

    public static class RecentSearchEntry {
        public String kind; // "group" | "dm" | "user"
        public String id;
        public String name;
        public String phone;
    }

    public static class MediaItem {
        public String url;
        public String fileId;
        public String filename;
        public boolean isVideo;
        public String sender;
        public String timestamp;
    }

    public record PhoneParseResult(String normalized, boolean isPhone, boolean looksLikePhoneDigits) {}
    public record FileBadgeMeta(String colorHex, String label) {}

    public static String dmConvId(String a, String b) {
        if (a == null || a.isBlank()) return "dm:" + Objects.toString(b, "");
        if (b == null || b.isBlank()) return "dm:" + a;
        return "dm:" + (a.compareTo(b) < 0 ? a + ":" + b : b + ":" + a);
    }

    public static PhoneParseResult normalizeVnPhone(String raw) {
        String cleaned = Objects.toString(raw, "").replaceAll("[\\s.\\-()]", "");
        String normalized = cleaned;
        if (cleaned.startsWith("+84") && cleaned.length() >= 11) {
            normalized = "0" + cleaned.substring(3);
        } else if (cleaned.startsWith("84") && cleaned.length() >= 10) {
            normalized = "0" + cleaned.substring(2);
        } else if (cleaned.matches("^[35789][0-9]{8}$")) {
            normalized = "0" + cleaned;
        }
        boolean isPhone = normalized.matches("^0[0-9]{9}$");
        boolean looks = cleaned.matches("^[+0-9][0-9]{2,}$");
        return new PhoneParseResult(normalized, isPhone, looks);
    }

    public static String getInitials(String name) {
        if (name == null || name.isBlank()) return "?";
        String clean = name.replaceAll("[^\\p{L}\\p{N}]", "");
        if (clean.isEmpty()) return "?";
        return clean.substring(0, 1).toUpperCase(Locale.ROOT);
    }

    public static Instant parseInstantSafe(String iso) {
        if (iso == null || iso.isBlank()) return null;
        try {
            return Instant.parse(iso);
        } catch (Exception e) {
            try {
                return OffsetDateTime.parse(iso).toInstant();
            } catch (Exception ex) {
                return null;
            }
        }
    }

    public static String formatRelativeShort(String isoStr) {
        Instant inst = parseInstantSafe(isoStr);
        if (inst == null) return "";
        long diffMin = ChronoUnit.MINUTES.between(inst, Instant.now());
        if (diffMin >= 0 && diffMin < 1) return "Vừa xong";
        if (diffMin >= 1 && diffMin < 60) return diffMin + " phút";
        long diffHr = diffMin / 60;
        ZoneId zone = ZoneId.systemDefault();
        LocalDate dDate = inst.atZone(zone).toLocalDate();
        LocalDate today = LocalDate.now(zone);
        if (diffHr >= 1 && diffHr < 24 && dDate.equals(today)) return diffHr + " giờ";
        return dDate.format(DateTimeFormatter.ofPattern("dd/MM"));
    }

    public static String formatTime(String isoStr) {
        Instant inst = parseInstantSafe(isoStr);
        if (inst == null) return "";
        ZoneId zone = ZoneId.systemDefault();
        ZonedDateTime zdt = inst.atZone(zone);
        LocalDate today = LocalDate.now(zone);
        if (zdt.toLocalDate().equals(today)) {
            return zdt.format(DateTimeFormatter.ofPattern("HH:mm"));
        }
        return zdt.format(DateTimeFormatter.ofPattern("dd/MM"));
    }

    public static String formatDateTimeFull(String isoStr) {
        Instant inst = parseInstantSafe(isoStr);
        if (inst == null) return "";
        ZonedDateTime zdt = inst.atZone(ZoneId.systemDefault());
        return zdt.format(DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy"));
    }

    public static String formatTimeOnly(String isoStr) {
        Instant inst = parseInstantSafe(isoStr);
        if (inst == null) return "";
        return inst.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"));
    }

    public static String getDayLabel(String isoStr) {
        Instant inst = parseInstantSafe(isoStr);
        if (inst == null) return "";
        ZoneId zone = ZoneId.systemDefault();
        LocalDate d = inst.atZone(zone).toLocalDate();
        LocalDate today = LocalDate.now(zone);
        if (d.equals(today)) return "Hôm nay";
        if (d.equals(today.minusDays(1))) return "Hôm qua";
        String dow = switch (d.getDayOfWeek()) {
            case MONDAY -> "T2";
            case TUESDAY -> "T3";
            case WEDNESDAY -> "T4";
            case THURSDAY -> "T5";
            case FRIDAY -> "T6";
            case SATURDAY -> "T7";
            case SUNDAY -> "CN";
        };
        return dow + " " + d.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }

    public static String formatDateShort(String isoStr) {
        Instant inst = parseInstantSafe(isoStr);
        if (inst == null) return "";
        return inst.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }

    public static String formatPresenceStatus(String username, boolean isOnline, String isoLastSeen) {
        if (isOnline) return "● Đang hoạt động";
        Instant seen = parseInstantSafe(isoLastSeen);
        if (seen == null) return "○ Ngoại tuyến";
        Instant now = Instant.now();
        long diffSec = Math.max(0, ChronoUnit.SECONDS.between(seen, now));
        if (diffSec < 60) return "○ Truy cập vừa xong";
        long diffMin = diffSec / 60;
        if (diffMin < 60) return "○ Truy cập " + diffMin + " phút trước";
        long diffHours = diffMin / 60;
        ZoneId zone = ZoneId.systemDefault();
        LocalDate seenDate = seen.atZone(zone).toLocalDate();
        LocalDate today = LocalDate.now(zone);
        if (seenDate.equals(today)) return "○ Truy cập " + diffHours + " giờ trước";
        if (seenDate.equals(today.minusDays(1))) return "○ Truy cập hôm qua";
        return "○ Truy cập vào ngày " + seenDate.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }

    public static boolean isImageMsg(MessageItem msg) {
        if (msg == null || msg.fileId == null || msg.fileId.isBlank()) return false;
        String m = Objects.toString(msg.mimeType, "").toLowerCase(Locale.ROOT);
        if (m.startsWith("image/")) return true;
        String ext = getExtension(msg.filename);
        return Set.of("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "avif", "heic", "tif", "tiff", "ico").contains(ext);
    }

    public static boolean isVideoMsg(MessageItem msg) {
        if (msg == null || msg.fileId == null || msg.fileId.isBlank()) return false;
        String m = Objects.toString(msg.mimeType, "").toLowerCase(Locale.ROOT);
        if (m.startsWith("audio/")) return false;
        String ext = getExtension(msg.filename);
        if (Set.of("mp4", "mov", "mkv", "avi", "m4v", "wmv", "flv", "3gp", "ts", "ogv").contains(ext)) return true;
        return m.startsWith("video/") || ("webm".equals(ext) && !Objects.toString(msg.filename, "").toLowerCase(Locale.ROOT).startsWith("voice"));
    }

    public static boolean isAudioMsg(MessageItem msg) {
        if (msg == null || msg.fileId == null || msg.fileId.isBlank() || isVideoMsg(msg)) return false;
        String m = Objects.toString(msg.mimeType, "").toLowerCase(Locale.ROOT);
        if (m.startsWith("audio/")) return true;
        String ext = getExtension(msg.filename);
        return Set.of("mp3", "wav", "m4a", "ogg", "oga", "opus", "flac", "aac", "wma", "amr", "mka").contains(ext)
                || "webm".equals(ext);
    }

    public static boolean isVoiceRecordingMsg(MessageItem msg) {
        if (!isAudioMsg(msg)) return false;
        String fn = Objects.toString(msg.filename, "").toLowerCase(Locale.ROOT);
        String m = Objects.toString(msg.mimeType, "").toLowerCase(Locale.ROOT);
        return fn.startsWith("voice_") || fn.startsWith("record_") || m.contains("voice");
    }

    public static boolean isFileCardMsg(MessageItem msg) {
        if (msg == null) return false;
        return !(isImageMsg(msg) || isVideoMsg(msg) || isAudioMsg(msg));
    }

    public static String summarizeReplyTarget(MessageItem m) {
        if (m == null) return "Tin nhắn";
        if (m.fileId != null && !m.fileId.isBlank()) {
            if (isImageMsg(m)) return "[Hình ảnh]";
            if (isVideoMsg(m)) return ("[Video] " + Objects.toString(m.filename, "")).trim();
            if (isVoiceRecordingMsg(m)) return "[Tin nhắn thoại]";
            if (isAudioMsg(m)) return "[Âm thanh]";
            return "[Tệp] " + Objects.toString(m.filename, "Tệp đính kèm");
        }
        String c = Objects.toString(m.content, "Tin nhắn").replaceAll("\\s+", " ").trim();
        return c.isEmpty() ? "Tin nhắn" : c;
    }

    public static String computeLastMessagePreview(Conversation conv, String currentUsername) {
        if (conv == null || conv.messages.isEmpty()) return "";
        List<MessageItem> msgs = conv.messages;
        MessageItem last = msgs.get(msgs.size() - 1);
        boolean isGroup = "group".equals(conv.type);
        String sender = Objects.toString(last.from, "");
        boolean isSys = "system".equalsIgnoreCase(last.type)
                || "system".equalsIgnoreCase(last.messageType)
                || "SYSTEM".equals(sender);
        if (isSys) return Objects.toString(last.content, "");
        String prefix = sender.equals(currentUsername) ? "Bạn: "
                : (isGroup && !sender.isEmpty() ? sender + ": " : "");

        String t = Objects.toString(last.type, "").toLowerCase(Locale.ROOT);
        if ("revoked".equals(t)) {
            return isGroup ? prefix + "đã thu hồi 1 tin nhắn." : "Tin nhắn đã được thu hồi";
        }
        if ("file_share".equals(t) || (last.fileId != null && !last.fileId.isBlank())) {
            if (isImageMsg(last)) {
                int imgCount = 0;
                for (int i = msgs.size() - 1; i >= 0; i--) {
                    MessageItem m = msgs.get(i);
                    String ms = Objects.toString(m.from, "");
                    String mt = Objects.toString(m.type, "").toLowerCase(Locale.ROOT);
                    if (ms.equals(sender) && ("file_share".equals(mt) || (m.fileId != null && !m.fileId.isBlank())) && isImageMsg(m)) {
                        imgCount++;
                    } else {
                        break;
                    }
                }
                return prefix + "đã gửi " + Math.max(1, imgCount) + " ảnh.";
            }
            if (isVideoMsg(last)) return prefix + "đã gửi 1 video.";
            if (isVoiceRecordingMsg(last)) return prefix + "đã gửi 1 tin nhắn thoại.";
            if (isAudioMsg(last)) return prefix + "đã gửi 1 tệp âm thanh.";
            return prefix + "đã gửi 1 file.";
        }
        return prefix + Objects.toString(last.content, "");
    }

    public static String formatBytesHuman(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.1f GB", mb / 1024.0);
    }

    public static String getExtension(String filename) {
        if (filename == null) return "";
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot >= filename.length() - 1) return "";
        return filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    public static FileBadgeMeta fileTypeBadgeMeta(String mime, String filename) {
        String m = Objects.toString(mime, "").toLowerCase(Locale.ROOT);
        String ext = getExtension(filename);
        if (ext.equals("pdf") || m.contains("pdf")) return new FileBadgeMeta("#e5484d", "PDF");
        if (Set.of("doc", "docx", "dot", "dotx", "rtf", "odt").contains(ext) || m.contains("word"))
            return new FileBadgeMeta("#2b6be6", "W");
        if (Set.of("xls", "xlsx", "xlsm", "csv", "ods", "tsv").contains(ext) || m.contains("excel") || m.contains("spreadsheet"))
            return new FileBadgeMeta("#1f9d55", "X");
        if (Set.of("ppt", "pptx", "pps", "odp").contains(ext) || m.contains("powerpoint") || m.contains("presentation"))
            return new FileBadgeMeta("#e8702a", "P");
        if (Set.of("zip", "rar", "7z", "tar", "gz").contains(ext) || m.contains("zip") || m.contains("rar"))
            return new FileBadgeMeta("#e0a31a", "ZIP");
        if (Set.of("txt", "md", "log").contains(ext))
            return new FileBadgeMeta("#7b8799", "TXT");
        if (Set.of("js", "ts", "py", "java", "c", "cpp", "cs", "go", "rs", "php", "html", "css", "json", "xml", "sql", "sh", "jsx", "tsx").contains(ext))
            return new FileBadgeMeta("#6e56cf", "</>");
        String label = (!ext.isEmpty() && ext.length() <= 4 && ext.matches("[a-z0-9]+"))
                ? ext.toUpperCase(Locale.ROOT)
                : "FILE";
        return new FileBadgeMeta("#5b6b82", label);
    }
}
