package desktop.state;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import desktop.state.Models.RecentSearchEntry;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Lưu trữ trạng thái client cục bộ trên ổ đĩa (~/.zchat-desktop/),
 * hỗ trợ khóa slot phiên riêng để có thể mở nhiều cửa sổ tài khoản khác nhau cùng lúc.
 */
public class ClientPreferencesStore {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final Path baseDir;
    private final Path prefsFile;
    private FileChannel slotLockChannel;
    private FileLock slotLock;
    private final int slotIndex;
    private PrefsData data = new PrefsData();

    public ClientPreferencesStore(String explicitProfile) {
        this.baseDir = Path.of(System.getProperty("user.home"), ".zchat-desktop").toAbsolutePath().normalize();
        try {
            Files.createDirectories(baseDir.resolve("slots"));
        } catch (IOException ignored) { }

        if (explicitProfile != null && !explicitProfile.isBlank()) {
            String safe = explicitProfile.replaceAll("[^A-Za-z0-9_-]", "_");
            this.slotIndex = -1;
            this.prefsFile = baseDir.resolve("profile_" + safe + ".json");
        } else {
            this.slotIndex = acquireFreeSlot();
            this.prefsFile = baseDir.resolve("slots").resolve("slot_" + slotIndex + ".json");
        }
        load();
    }

    private int acquireFreeSlot() {
        for (int i = 0; i < 16; i++) {
            Path lockPath = baseDir.resolve("slots").resolve("slot_" + i + ".lock");
            try {
                FileChannel ch = FileChannel.open(lockPath,
                        StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                FileLock lock = ch.tryLock();
                if (lock != null) {
                    this.slotLockChannel = ch;
                    this.slotLock = lock;
                    return i;
                }
                ch.close();
            } catch (Exception ignored) { }
        }
        return 0;
    }

    public int getSlotIndex() {
        return slotIndex;
    }

    public synchronized void load() {
        if (!Files.exists(prefsFile)) return;
        try {
            String raw = Files.readString(prefsFile, StandardCharsets.UTF_8);
            PrefsData loaded = GSON.fromJson(raw, PrefsData.class);
            if (loaded != null) this.data = loaded;
        } catch (Exception ignored) { }
    }

    public synchronized void save() {
        try {
            Files.createDirectories(prefsFile.getParent());
            Path tmp = prefsFile.resolveSibling(prefsFile.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(data), StandardCharsets.UTF_8);
            Files.move(tmp, prefsFile, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception ignored) { }
    }

    public synchronized String getSessionToken() { return Objects.toString(data.sessionToken, ""); }
    public synchronized String getSessionUser() { return Objects.toString(data.sessionUser, ""); }

    public synchronized void saveSession(String username, String token) {
        if (username != null && !username.isBlank()) data.sessionUser = username;
        if (token != null && !token.isBlank()) data.sessionToken = token;
        save();
    }

    public synchronized void clearSession() {
        data.sessionToken = "";
        data.sessionUser = "";
        save();
    }

    public synchronized String getSavedActiveConv(String username) {
        if (username == null || data.activeConvByUser == null) return null;
        return data.activeConvByUser.get(username);
    }

    public synchronized void saveActiveConv(String username, String convId) {
        if (username == null || convId == null) return;
        if (data.activeConvByUser == null) data.activeConvByUser = new LinkedHashMap<>();
        data.activeConvByUser.put(username, convId);
        save();
    }

    public synchronized void clearActiveConv(String username) {
        if (username != null && data.activeConvByUser != null) {
            data.activeConvByUser.remove(username);
            save();
        }
    }

    public synchronized List<String> getRecentEmojis() {
        return data.recentEmojis == null ? List.of() : new ArrayList<>(data.recentEmojis);
    }

    public synchronized void addRecentEmoji(String emoji) {
        if (emoji == null || emoji.isBlank()) return;
        if (data.recentEmojis == null) data.recentEmojis = new ArrayList<>();
        data.recentEmojis.remove(emoji);
        data.recentEmojis.add(0, emoji);
        if (data.recentEmojis.size() > 24) {
            data.recentEmojis = new ArrayList<>(data.recentEmojis.subList(0, 24));
        }
        save();
    }

    public synchronized List<RecentSearchEntry> getRecentSearches() {
        return data.recentSearches == null ? List.of() : new ArrayList<>(data.recentSearches);
    }

    public synchronized void saveRecentSearch(RecentSearchEntry entry) {
        if (entry == null || entry.name == null || entry.name.isBlank()) return;
        if (data.recentSearches == null) data.recentSearches = new ArrayList<>();
        String key = entry.kind + ":" + (entry.id != null ? entry.id : entry.name);
        data.recentSearches.removeIf(r -> (r.kind + ":" + (r.id != null ? r.id : r.name)).equals(key));
        data.recentSearches.add(0, entry);
        if (data.recentSearches.size() > 8) {
            data.recentSearches = new ArrayList<>(data.recentSearches.subList(0, 8));
        }
        save();
    }

    public synchronized void clearRecentSearches() {
        if (data.recentSearches != null) data.recentSearches.clear();
        save();
    }

    public synchronized List<RecentSearchEntry> getRecentPhoneSearches() {
        return data.recentPhoneSearches == null ? List.of() : new ArrayList<>(data.recentPhoneSearches);
    }

    public synchronized void saveRecentPhoneSearch(String username, String phone) {
        if (username == null || username.isBlank()) return;
        if (data.recentPhoneSearches == null) data.recentPhoneSearches = new ArrayList<>();
        data.recentPhoneSearches.removeIf(r -> username.equals(r.name));
        RecentSearchEntry e = new RecentSearchEntry();
        e.kind = "user";
        e.id = username;
        e.name = username;
        e.phone = Objects.toString(phone, "");
        data.recentPhoneSearches.add(0, e);
        if (data.recentPhoneSearches.size() > 5) {
            data.recentPhoneSearches = new ArrayList<>(data.recentPhoneSearches.subList(0, 5));
        }
        save();
    }

    public synchronized Set<String> getPinnedConversations(String username) {
        if (username == null || data.pinnedByUser == null) return new LinkedHashSet<>();
        List<String> list = data.pinnedByUser.get(username);
        return list == null ? new LinkedHashSet<>() : new LinkedHashSet<>(list);
    }

    public synchronized void savePinnedConversations(String username, Set<String> pinned) {
        if (username == null) return;
        if (data.pinnedByUser == null) data.pinnedByUser = new LinkedHashMap<>();
        data.pinnedByUser.put(username, new ArrayList<>(pinned));
        save();
    }

    public synchronized Set<String> getDownloadedFiles() {
        return data.downloadedFiles == null ? new HashSet<>() : new HashSet<>(data.downloadedFiles);
    }

    public synchronized void markFileDownloaded(String fileId) {
        markFileDownloaded(fileId, null);
    }

    public synchronized void markFileDownloaded(String fileId, String localPath) {
        if (fileId == null || fileId.isBlank()) return;
        if (data.downloadedFiles == null) data.downloadedFiles = new ArrayList<>();
        data.downloadedFiles.remove(fileId);
        data.downloadedFiles.add(fileId);
        if (data.downloadedFiles.size() > 500) {
            data.downloadedFiles = new ArrayList<>(data.downloadedFiles.subList(data.downloadedFiles.size() - 500, data.downloadedFiles.size()));
        }
        if (localPath != null && !localPath.isBlank()) {
            if (data.downloadedFilePaths == null) data.downloadedFilePaths = new LinkedHashMap<>();
            data.downloadedFilePaths.put(fileId, localPath);
        }
        save();
    }

    public synchronized Path getDownloadedLocalPath(String fileId, String filename) {
        if (data.downloadedFilePaths != null && fileId != null) {
            String p = data.downloadedFilePaths.get(fileId);
            if (p != null && !p.isBlank()) {
                Path path = Path.of(p);
                if (Files.isRegularFile(path)) return path;
            }
        }
        if (filename != null && !filename.isBlank()) {
            String cleanName = filename.replaceAll("[\\\\/:*?\"<>|]", "_");
            Path dlPath = Paths.get(System.getProperty("user.home"), "Downloads", cleanName);
            if (Files.isRegularFile(dlPath) && fileId != null && data.downloadedFiles != null && data.downloadedFiles.contains(fileId)) {
                return dlPath;
            }
        }
        return null;
    }

    public synchronized boolean isNotificationsEnabled() { return data.notificationsEnabled; }
    public synchronized void setNotificationsEnabled(boolean enabled) {
        data.notificationsEnabled = enabled;
        save();
    }

    public synchronized String getLastHost() { return data.lastHost == null || data.lastHost.isBlank() ? "localhost" : data.lastHost; }
    public synchronized int getLastPort() { return data.lastPort > 0 ? data.lastPort : 8080; }
    public synchronized boolean hasExplicitServerChoice() { return data.serverConfiguredExplicitly; }
    public synchronized void saveServerAddress(String host, int port) {
        saveServerAddress(host, port, data.serverConfiguredExplicitly);
    }
    public synchronized void saveServerAddress(String host, int port, boolean explicit) {
        data.lastHost = host;
        data.lastPort = port;
        if (explicit) data.serverConfiguredExplicitly = true;
        save();
    }

    public synchronized String getFriendCategory(String owner, String friendUsername) {
        if (owner == null || friendUsername == null || data.friendCategoriesByUser == null) return "";
        Map<String, String> m = data.friendCategoriesByUser.get(owner);
        return m == null ? "" : Objects.toString(m.get(friendUsername), "");
    }

    public synchronized void setFriendCategory(String owner, String friendUsername, String category) {
        if (owner == null || friendUsername == null) return;
        if (data.friendCategoriesByUser == null) data.friendCategoriesByUser = new LinkedHashMap<>();
        Map<String, String> m = data.friendCategoriesByUser.computeIfAbsent(owner, k -> new LinkedHashMap<>());
        if (category == null || category.isBlank()) m.remove(friendUsername);
        else m.put(friendUsername, category.trim());
        save();
    }

    public synchronized String getFriendAlias(String owner, String friendUsername) {
        if (owner == null || friendUsername == null || data.friendAliasesByUser == null) return "";
        Map<String, String> m = data.friendAliasesByUser.get(owner);
        return m == null ? "" : Objects.toString(m.get(friendUsername), "");
    }

    public synchronized void setFriendAlias(String owner, String friendUsername, String alias) {
        if (owner == null || friendUsername == null) return;
        if (data.friendAliasesByUser == null) data.friendAliasesByUser = new LinkedHashMap<>();
        Map<String, String> m = data.friendAliasesByUser.computeIfAbsent(owner, k -> new LinkedHashMap<>());
        if (alias == null || alias.isBlank()) m.remove(friendUsername);
        else m.put(friendUsername, alias.trim());
        save();
    }

    public void close() {
        try { if (slotLock != null) slotLock.release(); } catch (Exception ignored) { }
        try { if (slotLockChannel != null) slotLockChannel.close(); } catch (Exception ignored) { }
    }

    private static final class PrefsData {
        String sessionToken = "";
        String sessionUser = "";
        String lastHost = "localhost";
        int lastPort = 8080;
        boolean serverConfiguredExplicitly = false;
        boolean notificationsEnabled = true;
        List<String> recentEmojis = new ArrayList<>();
        List<RecentSearchEntry> recentSearches = new ArrayList<>();
        List<RecentSearchEntry> recentPhoneSearches = new ArrayList<>();
        Map<String, List<String>> pinnedByUser = new LinkedHashMap<>();
        Map<String, String> activeConvByUser = new LinkedHashMap<>();
        List<String> downloadedFiles = new ArrayList<>();
        Map<String, String> downloadedFilePaths = new LinkedHashMap<>();
        Map<String, Map<String, String>> friendCategoriesByUser = new LinkedHashMap<>();
        Map<String, Map<String, String>> friendAliasesByUser = new LinkedHashMap<>();
    }
}
