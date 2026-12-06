package desktop.util;

import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Quản lý hiển thị Emoji màu thật (Twemoji 72x72 PNG cache cục bộ tại
 * ~/.zchat-desktop/emoji-cache)
 * cho cả bảng chọn Emoji Zalo PC, Sticker/Reaction và nội dung tin nhắn JavaFX.
 */
public final class ColorEmojiManager {
    private static final String TWEMOJI_BASE = "https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/72x72/";
    private static final Path CACHE_DIR = Path.of(System.getProperty("user.home"), ".zchat-desktop", "emoji-cache");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(4))
            .build();

    private static final ConcurrentHashMap<String, Image> MEM_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, CompletableFuture<Image>> IN_FLIGHT = new ConcurrentHashMap<>();
    private static final java.util.concurrent.ExecutorService EMOJI_IO_POOL = java.util.concurrent.Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "emoji-loader");
        t.setDaemon(true);
        return t;
    });

    static {
        try {
            Files.createDirectories(CACHE_DIR);
        } catch (IOException ignored) {
        }
    }

    private ColorEmojiManager() {
    }

    public static String toTwemojiHex(String emoji, boolean stripAllFe0f) {
        if (emoji == null || emoji.isEmpty())
            return "";
        int[] cps = emoji.codePoints().toArray();
        boolean hasZwj = false;
        for (int cp : cps) {
            if (cp == 0x200D) {
                hasZwj = true;
                break;
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int cp : cps) {
            if (cp == 0xFE0F && (stripAllFe0f || !hasZwj))
                continue;
            if (sb.length() > 0)
                sb.append('-');
            sb.append(Integer.toHexString(cp));
        }
        return sb.toString();
    }

    public static CompletableFuture<Image> loadEmojiImage(String emoji) {
        String key = toTwemojiHex(emoji, false);
        if (key.isEmpty())
            return CompletableFuture.completedFuture(null);

        Image cached = MEM_CACHE.get(key);
        if (cached != null)
            return CompletableFuture.completedFuture(cached);

        Path diskFile = CACHE_DIR.resolve(key + ".png");
        return IN_FLIGHT.computeIfAbsent(key, k -> CompletableFuture.supplyAsync(() -> {
            try {
                try {
                    if (Files.isRegularFile(diskFile) && Files.size(diskFile) > 0) {
                        byte[] diskBytes = Files.readAllBytes(diskFile);
                        Image img = new Image(new ByteArrayInputStream(diskBytes));
                        if (!img.isError() && img.getWidth() > 0) {
                            MEM_CACHE.put(k, img);
                            return img;
                        }
                    }
                } catch (IOException ignored) {
                }

                byte[] png = downloadTwemojiPng(k);
                if (png == null) {
                    String alt = toTwemojiHex(emoji, true);
                    if (!alt.equals(k) && !alt.isEmpty())
                        png = downloadTwemojiPng(alt);
                }
                if (png == null || png.length == 0)
                    return null;
                Image img = new Image(new ByteArrayInputStream(png));
                if (img.isError() || img.getWidth() <= 0)
                    return null;
                MEM_CACHE.put(k, img);
                try {
                    Files.write(diskFile, png);
                } catch (IOException ignored) {
                }
                return img;
            } finally {
                IN_FLIGHT.remove(k);
            }
        }, EMOJI_IO_POOL));
    }

    private static byte[] downloadTwemojiPng(String hexCode) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(TWEMOJI_BASE + hexCode + ".png"))
                    .timeout(Duration.ofSeconds(5))
                    .header("User-Agent", "ZChatDesktop/2.0")
                    .GET()
                    .build();
            HttpResponse<byte[]> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofByteArray());
            if (resp.statusCode() == 200 && resp.body() != null && resp.body().length > 0) {
                return resp.body();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static Node createEmojiNode(String emoji, double size) {
        StackPane holder = new StackPane();
        holder.setMinSize(size, size);
        holder.setPrefSize(size, size);
        holder.setMaxSize(size, size);
        holder.setAlignment(Pos.CENTER);

        String hex = toTwemojiHex(emoji, false);
        Image ready = MEM_CACHE.get(hex);
        if (ready != null) {
            holder.getChildren().setAll(buildImageView(ready, size));
            return holder;
        }

        Label fallback = new Label(Objects.toString(emoji, ""));
        fallback.setStyle("-fx-font-size: " + Math.max(11, Math.round(size * 0.78)) + "px; -fx-padding: 0;");
        holder.getChildren().setAll(fallback);

        loadEmojiImage(emoji).thenAccept(img -> {
            if (img != null && !img.isError()) {
                Platform.runLater(() -> holder.getChildren().setAll(buildImageView(img, size)));
            }
        });
        return holder;
    }

    private static ImageView buildImageView(Image img, double size) {
        ImageView iv = new ImageView(img);
        iv.setFitWidth(size);
        iv.setFitHeight(size);
        iv.setPreserveRatio(true);
        iv.setSmooth(true);
        return iv;
    }

    public static boolean isEmojiStartCodePoint(int cp) {
        return (cp >= 0x1F300 && cp <= 0x1FAFF)
                || (cp >= 0x1F1E6 && cp <= 0x1F1FF)
                || (cp >= 0x2600 && cp <= 0x27BF)
                || (cp >= 0x2300 && cp <= 0x23FF)
                || cp == 0x2B50 || cp == 0x2B55 || cp == 0x203C || cp == 0x2049
                || cp == 0x2122 || cp == 0x2139 || (cp >= 0x2194 && cp <= 0x21AA)
                || (cp >= 0x25AA && cp <= 0x25FE) || cp == 0x3030 || cp == 0x303D || cp == 0x3297 || cp == 0x3299;
    }

    public static List<String> extractEmojiClusters(String text) {
        if (text == null)
            return List.of();
        String t = text.trim();
        if (t.isEmpty())
            return List.of();
        List<String> out = new ArrayList<>();
        int i = 0;
        while (i < t.length()) {
            int cp = t.codePointAt(i);
            if (Character.isWhitespace(cp)) {
                i += Character.charCount(cp);
                continue;
            }
            if (!isEmojiStartCodePoint(cp))
                return List.of();
            int len = advanceEmojiCluster(t, i);
            out.add(t.substring(i, i + len));
            i += len;
        }
        return out;
    }

    public static boolean isPureEmojiMessage(String text) {
        List<String> clusters = extractEmojiClusters(text);
        return !clusters.isEmpty() && clusters.size() <= 6;
    }

    public static boolean containsEmoji(String text) {
        if (text == null || text.isEmpty())
            return false;
        int i = 0;
        while (i < text.length()) {
            int cp = text.codePointAt(i);
            if (isEmojiStartCodePoint(cp))
                return true;
            i += Character.charCount(cp);
        }
        return false;
    }

    public static void appendTextWithColorEmojis(TextFlow flow, String text, String textCssStyle, double emojiSize) {
        if (text == null || text.isEmpty())
            return;
        StringBuilder plain = new StringBuilder();
        int i = 0;
        while (i < text.length()) {
            int cp = text.codePointAt(i);
            if (isEmojiStartCodePoint(cp)) {
                if (!plain.isEmpty()) {
                    Text t = new Text(plain.toString());
                    t.setStyle(textCssStyle);
                    flow.getChildren().add(t);
                    plain.setLength(0);
                }
                int len = advanceEmojiCluster(text, i);
                String cluster = text.substring(i, i + len);
                flow.getChildren().add(createEmojiNode(cluster, emojiSize));
                i += len;
            } else {
                plain.appendCodePoint(cp);
                i += Character.charCount(cp);
            }
        }
        if (!plain.isEmpty()) {
            Text t = new Text(plain.toString());
            t.setStyle(textCssStyle);
            flow.getChildren().add(t);
        }
    }

    private static int advanceEmojiCluster(String s, int start) {
        int firstCp = s.codePointAt(start);
        int len = Character.charCount(firstCp);
        int pos = start + len;
        if (firstCp >= 0x1F1E6 && firstCp <= 0x1F1FF && pos < s.length()) {
            int secondCp = s.codePointAt(pos);
            if (secondCp >= 0x1F1E6 && secondCp <= 0x1F1FF) {
                pos += Character.charCount(secondCp);
            }
        }
        while (pos < s.length()) {
            int nextCp = s.codePointAt(pos);
            int nc = Character.charCount(nextCp);
            if (nextCp == 0xFE0F || nextCp == 0xFE0E || nextCp == 0x20E3 || (nextCp >= 0x1F3FB && nextCp <= 0x1F3FF)) {
                pos += nc;
            } else if (nextCp == 0x200D) {
                pos += nc;
                if (pos < s.length()) {
                    pos += Character.charCount(s.codePointAt(pos));
                }
            } else {
                break;
            }
        }
        return pos - start;
    }
}
