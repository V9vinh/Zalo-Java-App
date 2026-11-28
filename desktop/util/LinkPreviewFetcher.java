package desktop.util;

import javafx.scene.image.Image;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tải bất đồng bộ thông tin OpenGraph (og:title, og:description, og:image) cho liên kết trong tin nhắn
 * để dựng thẻ xem trước giống Zalo PC (vd repo GitHub, Google Forms, YouTube...).
 */
public final class LinkPreviewFetcher {
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private static final ConcurrentHashMap<String, CompletableFuture<LinkPreviewData>> CACHE = new ConcurrentHashMap<>();

    private static final Pattern META_TAG_PAT = Pattern.compile("<meta\\s+([^>]+?)>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern ATTR_PAT = Pattern.compile("([a-zA-Z0-9_:-]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+))");
    private static final Pattern TITLE_PAT = Pattern.compile("<title[^>]*>(.*?)</title>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    public record LinkPreviewData(String url, String host, String title, String description, String imageUrl, Image previewImage) {}

    private LinkPreviewFetcher() {}

    public static CompletableFuture<LinkPreviewData> fetchAsync(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return CompletableFuture.completedFuture(new LinkPreviewData("", "", "", "", "", null));
        }
        return CACHE.computeIfAbsent(rawUrl, u -> CompletableFuture.supplyAsync(() -> loadInternal(u)));
    }

    private static LinkPreviewData loadInternal(String rawUrl) {
        String host = extractHost(rawUrl);
        try {
            URI uri = URI.create(rawUrl);
            String scheme = Objects.toString(uri.getScheme(), "").toLowerCase(Locale.ROOT);
            if (!"http".equals(scheme) && !"https".equals(scheme)) {
                return new LinkPreviewData(rawUrl, host, host, "", "", null);
            }
            if (isPrivateOrLocalHost(uri.getHost())) {
                return new LinkPreviewData(rawUrl, host, host, "", "", null);
            }

            HttpRequest req = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(6))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
                    .header("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "vi-VN,vi;q=0.9,en-US;q=0.8,en;q=0.7")
                    .GET()
                    .build();

            HttpResponse<InputStream> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofInputStream());
            if (resp.statusCode() >= 400) {
                return new LinkPreviewData(rawUrl, host, host, "", "", null);
            }
            byte[] htmlBytes;
            try (InputStream is = resp.body()) {
                htmlBytes = is.readNBytes(256 * 1024);
            }
            String html = new String(htmlBytes, StandardCharsets.UTF_8);

            Map<String, String> metas = new HashMap<>();
            Matcher mm = META_TAG_PAT.matcher(html);
            while (mm.find()) {
                String attrs = mm.group(1);
                String key = null;
                String val = null;
                Matcher am = ATTR_PAT.matcher(attrs);
                while (am.find()) {
                    String aName = am.group(1).toLowerCase(Locale.ROOT);
                    String aVal = am.group(2) != null ? am.group(2)
                            : (am.group(3) != null ? am.group(3) : am.group(4));
                    if ("property".equals(aName) || "name".equals(aName)) {
                        key = aVal.toLowerCase(Locale.ROOT);
                    } else if ("content".equals(aName)) {
                        val = aVal;
                    }
                }
                if (key != null && val != null && !val.isBlank()) {
                    metas.putIfAbsent(key, unescapeHtml(val).strip());
                }
            }

            String title = firstNonBlank(metas.get("og:title"), metas.get("twitter:title"), extractHtmlTitle(html), host);
            String desc = firstNonBlank(metas.get("og:description"), metas.get("twitter:description"), metas.get("description"), "");
            String rawImgUrl = firstNonBlank(metas.get("og:image"), metas.get("og:image:secure_url"), metas.get("twitter:image"), "");
            String resolvedImgUrl = resolveUrl(uri, rawImgUrl);

            Image previewImg = null;
            if (!resolvedImgUrl.isBlank()) {
                previewImg = downloadPreviewImage(resolvedImgUrl);
            }
            return new LinkPreviewData(rawUrl, host, truncate(title, 120), truncate(desc, 180), resolvedImgUrl, previewImg);
        } catch (Exception ignored) {
            return new LinkPreviewData(rawUrl, host, host, "", "", null);
        }
    }

    private static Image downloadPreviewImage(String imgUrl) {
        try {
            URI u = URI.create(imgUrl);
            String s = Objects.toString(u.getScheme(), "").toLowerCase(Locale.ROOT);
            if ((!"http".equals(s) && !"https".equals(s)) || isPrivateOrLocalHost(u.getHost())) return null;

            HttpRequest req = HttpRequest.newBuilder(u)
                    .timeout(Duration.ofSeconds(6))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                    .GET()
                    .build();
            HttpResponse<InputStream> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofInputStream());
            if (resp.statusCode() >= 400) return null;
            byte[] bytes;
            try (InputStream is = resp.body()) {
                bytes = is.readNBytes(4 * 1024 * 1024);
            }
            if (bytes.length == 0) return null;
            Image img = new Image(new ByteArrayInputStream(bytes));
            if (img.isError()) {
                byte[] png = LocalMediaTranscoder.convertImageBytesToPng(bytes);
                if (png != null && png.length > 0) {
                    img = new Image(new ByteArrayInputStream(png));
                }
            }
            return (img.isError() || img.getWidth() <= 0) ? null : img;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String resolveUrl(URI base, String candidate) {
        if (candidate == null || candidate.isBlank()) return "";
        try {
            return base.resolve(candidate).toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean isPrivateOrLocalHost(String host) {
        if (host == null || host.isBlank()) return true;
        String h = host.toLowerCase(Locale.ROOT);
        if ("localhost".equals(h) || h.endsWith(".local")) return true;
        try {
            InetAddress addr = InetAddress.getByName(h);
            return addr.isAnyLocalAddress() || addr.isLoopbackAddress() || addr.isSiteLocalAddress() || addr.isLinkLocalAddress();
        } catch (Exception e) {
            return true;
        }
    }

    private static String extractHost(String rawUrl) {
        try {
            URI u = URI.create(rawUrl);
            if (u.getHost() != null && !u.getHost().isBlank()) {
                return u.getHost().replaceFirst("^www\\.", "");
            }
        } catch (Exception ignored) { }
        return rawUrl;
    }

    private static String extractHtmlTitle(String html) {
        Matcher m = TITLE_PAT.matcher(html);
        if (m.find()) {
            String raw = m.group(1).replaceAll("\\s+", " ").strip();
            return unescapeHtml(raw);
        }
        return "";
    }

    private static String unescapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&#x27;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&nbsp;", " ");
    }

    private static String firstNonBlank(String... vals) {
        for (String v : vals) {
            if (v != null && !v.isBlank()) return v;
        }
        return "";
    }

    private static String truncate(String s, int max) {
        if (s == null || s.length() <= max) return Objects.toString(s, "");
        return s.substring(0, max - 1) + "…";
    }
}
