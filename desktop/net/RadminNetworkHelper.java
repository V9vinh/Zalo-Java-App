package desktop.net;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Tiện ích phát hiện IP Radmin VPN (26.x.x.x), đọc cấu hình mạng Radmin (ZaloChat),
 * kiểm tra kết nối máy cục bộ và hỗ trợ mở cổng Windows Firewall cho Radmin VPN.
 */
public final class RadminNetworkHelper {
    public static final String DEFAULT_NETWORK_NAME = "ZaloChat";
    public static final String DEFAULT_HOST_NAME = "LAPTOP-1CV055I6";
    public static final String DEFAULT_HOST_IP = "26.137.208.58";
    public static final int DEFAULT_HOST_PORT = 8080;
    private static final String DEFAULT_PEERS_SPEC =
            "LAPTOP-1CV055I6@26.137.208.58,DESKTOP-DL1V2PB@26.171.15.145,LAPTOP-7J6PT5QQ@26.179.152.212";

    private RadminNetworkHelper() {}

    public record NetworkEndpointInfo(String interfaceName, String ipAddress, boolean isRadmin) {}

    public record RadminPeerPreset(String machineName, String ipAddress, int port, boolean isConfiguredHost) {}

    public record RadminProfileConfig(boolean autoConnect, String networkName, String hostName, String hostIp,
                                      int hostPort, List<RadminPeerPreset> peers) {}

    /**
     * Nạp cấu hình Radmin VPN từ application.properties (trên đĩa hoặc classpath),
     * fallback về nhóm mặc định ZaloChat (LAPTOP-1CV055I6 làm Host + 2 máy thành viên).
     */
    public static RadminProfileConfig loadRadminConfig() {
        Properties props = new Properties();
        Path extProps = Path.of("application.properties");
        if (Files.isRegularFile(extProps)) {
            try (InputStream in = Files.newInputStream(extProps)) {
                props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            } catch (Exception ignored) { }
        } else {
            try (InputStream in = RadminNetworkHelper.class.getResourceAsStream("/application.properties")) {
                if (in != null) props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            } catch (Exception ignored) { }
        }

        boolean autoConnect = !"false".equalsIgnoreCase(trimOrDefault(props.getProperty("radmin.auto.connect"), "true"));
        String netName = trimOrDefault(props.getProperty("radmin.network.name"), DEFAULT_NETWORK_NAME);
        String hostName = trimOrDefault(props.getProperty("radmin.host.name"), DEFAULT_HOST_NAME);
        String hostIp = trimOrDefault(props.getProperty("radmin.host.ip"), DEFAULT_HOST_IP);
        int hostPort = parsePortOrDefault(props.getProperty("radmin.host.port"),
                parsePortOrDefault(props.getProperty("server.port"), DEFAULT_HOST_PORT));
        String peersRaw = trimOrDefault(props.getProperty("radmin.peers"), DEFAULT_PEERS_SPEC);

        Map<String, RadminPeerPreset> parsed = new LinkedHashMap<>();
        for (String token : peersRaw.split(",")) {
            String item = token.trim();
            if (item.isEmpty()) continue;
            String name = "";
            String ipPort = item;
            int at = item.indexOf('@');
            if (at >= 0) {
                name = item.substring(0, at).trim();
                ipPort = item.substring(at + 1).trim();
            }
            String ip = ipPort;
            int port = hostPort;
            int colon = ipPort.lastIndexOf(':');
            if (colon > 0) {
                ip = ipPort.substring(0, colon).trim();
                port = parsePortOrDefault(ipPort.substring(colon + 1), hostPort);
            }
            if (!isLanOrVpnHost(ip)) continue;
            if (name.isEmpty()) name = ip;
            boolean isHost = ip.equalsIgnoreCase(hostIp);
            parsed.putIfAbsent(ip, new RadminPeerPreset(name, ip, port, isHost));
        }

        if (!hostIp.isEmpty() && isLanOrVpnHost(hostIp) && !parsed.containsKey(hostIp)) {
            parsed.put(hostIp, new RadminPeerPreset(hostName, hostIp, hostPort, true));
        }

        return new RadminProfileConfig(autoConnect, netName, hostName, hostIp, hostPort, List.copyOf(parsed.values()));
    }

    /**
     * Chọn host khởi động hoàn toàn tự động theo cấu hình Radmin VPN trong application.properties:
     * - Nếu radmin.auto.connect=true và máy đang bật Radmin VPN:
     *   + Nếu chính máy này là Host (ip trùng radmin.host.ip) -> trả về "localhost" để tự bật Server Host.
     *   + Nếu máy này là máy thành viên -> trả về radmin.host.ip để tự nối thẳng vào Host.
     * - Nếu chưa bật Radmin VPN -> fallback về "localhost" để vẫn chạy cục bộ được.
     */
    public static String resolveInitialHost(String savedLastHost, boolean hasExplicitServerChoice) {
        RadminProfileConfig cfg = loadRadminConfig();
        if (cfg.autoConnect() && !cfg.hostIp().isBlank()) {
            if (isOwnLocalIp(cfg.hostIp())) {
                return "localhost";
            }
            if (!detectRadminIp().isBlank()) {
                return cfg.hostIp();
            }
            return "localhost";
        }
        String cleanSaved = (savedLastHost == null || savedLastHost.isBlank()) ? "localhost" : savedLastHost.strip();
        return cleanSaved;
    }

    private static String trimOrDefault(String raw, String fallback) {
        return raw == null || raw.isBlank() ? fallback : raw.strip();
    }

    private static int parsePortOrDefault(String raw, int fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        try {
            int p = Integer.parseInt(raw.strip());
            return (p > 0 && p <= 65535) ? p : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    /** Phát hiện IPv4 Radmin VPN của máy hiện tại (ưu tiên interface tên Radmin hoặc dải 26.x.x.x). */
    public static String detectRadminIp() {
        List<NetworkEndpointInfo> all = detectActiveIpv4Endpoints();
        for (NetworkEndpointInfo info : all) {
            if (info.isRadmin()) return info.ipAddress();
        }
        return "";
    }

    /** Trả về danh sách tất cả IPv4 đang hoạt động (Radmin VPN đặt lên đầu). */
    public static List<NetworkEndpointInfo> detectActiveIpv4Endpoints() {
        List<NetworkEndpointInfo> radminList = new ArrayList<>();
        List<NetworkEndpointInfo> otherList = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface ni = ifaces.nextElement();
                if (!ni.isUp() || ni.isLoopback() || ni.isPointToPoint()) {
                    // Radmin VPN có thể là virtual ethernet (không point-to-point), vẫn giữ nếu tên chứa radmin
                    String lowName = Objects.toString(ni.getDisplayName(), "").toLowerCase(Locale.ROOT)
                            + " " + Objects.toString(ni.getName(), "").toLowerCase(Locale.ROOT);
                    if (!lowName.contains("radmin")) continue;
                }
                String disp = Objects.toString(ni.getDisplayName(), ni.getName());
                String low = (disp + " " + Objects.toString(ni.getName(), "")).toLowerCase(Locale.ROOT);

                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (!(addr instanceof Inet4Address) || addr.isLoopbackAddress() || addr.isLinkLocalAddress()) {
                        continue;
                    }
                    String ip = addr.getHostAddress();
                    boolean isRadmin = low.contains("radmin") || ip.startsWith("26.");
                    NetworkEndpointInfo info = new NetworkEndpointInfo(disp, ip, isRadmin);
                    if (isRadmin) radminList.add(info);
                    else otherList.add(info);
                }
            }
        } catch (Exception ignored) { }

        List<NetworkEndpointInfo> merged = new ArrayList<>(radminList.size() + otherList.size());
        merged.addAll(radminList);
        merged.addAll(otherList);
        return merged;
    }

    /** Kiểm tra xem host có phải chính máy này (localhost / 127.0.0.1 / chính IP Radmin hoặc LAN của máy). */
    public static boolean isOwnLocalIp(String host) {
        if (host == null || host.isBlank()) return true;
        String clean = host.strip().toLowerCase(Locale.ROOT);
        if (LocalServerHost.isLocalHost(clean)) return true;
        for (NetworkEndpointInfo info : detectActiveIpv4Endpoints()) {
            if (clean.equalsIgnoreCase(info.ipAddress())) return true;
        }
        return false;
    }

    /**
     * Kiểm tra địa chỉ có thuộc loopback, LAN nội bộ hoặc Radmin VPN / Tailscale / ZeroTier (RFC1918 / 26.x / 100.64.x)
     * để cho phép xác thực theo pinned server.crt mà không bị kẹt SAN chỉ có localhost.
     */
    public static boolean isLanOrVpnHost(String host) {
        if (host == null || host.isBlank()) return false;
        String clean = host.strip().toLowerCase(Locale.ROOT);
        if (clean.equals("localhost") || clean.equals("127.0.0.1") || clean.equals("::1")) return true;
        String[] parts = clean.split("\\.");
        if (parts.length != 4) return false;
        try {
            int a = Integer.parseInt(parts[0]);
            int b = Integer.parseInt(parts[1]);
            int c = Integer.parseInt(parts[2]);
            int d = Integer.parseInt(parts[3]);
            if (a < 0 || a > 255 || b < 0 || b > 255 || c < 0 || c > 255 || d < 0 || d > 255) return false;
            if (a == 127 || a == 10 || a == 26) return true; // Loopback, Private 10/8, Radmin VPN 26/8
            if (a == 192 && b == 168) return true;           // Private 192.168/16
            if (a == 172 && b >= 16 && b <= 31) return true; // Private 172.16/12
            if (a == 100 && b >= 64 && b <= 127) return true;// CGNAT / Tailscale / ZeroTier
        } catch (NumberFormatException ignored) {
            return false;
        }
        return false;
    }

    /** Kiểm tra nhanh Windows Firewall đã có rule cho cổng ZChat chưa (không cần quyền Admin). */
    public static boolean isFirewallRuleConfigured(int webPort) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!os.contains("win")) return true;
        try {
            Process p = new ProcessBuilder("netsh", "advfirewall", "firewall", "show", "rule",
                    "name=ZChat Radmin TCP " + webPort)
                    .redirectErrorStream(true)
                    .start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.contains("ZChat Radmin TCP " + webPort)) {
                        return true;
                    }
                }
            }
            p.waitFor();
        } catch (Exception ignored) { }
        return false;
    }

    /** Mở cửa sổ UAC yêu cầu quyền Admin để mở cổng Firewall 8080/2121/6789 cho bạn bè kết nối qua Radmin VPN. */
    public static boolean launchFirewallRuleInstaller(int webPort) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!os.contains("win")) return false;
        try {
            Path script = findFirewallScript();
            String psCommand;
            if (script != null && Files.isRegularFile(script)) {
                psCommand = "Start-Process powershell -Verb RunAs -Wait -ArgumentList '-NoProfile -ExecutionPolicy Bypass -File \""
                        + script.toAbsolutePath().toString().replace("'", "''") + "\" -Port " + webPort + "'";
            } else {
                String ruleCmd = "netsh advfirewall firewall delete rule name=\"ZChat Radmin TCP " + webPort + "\" | Out-Null; "
                        + "netsh advfirewall firewall add rule name=\"ZChat Radmin TCP " + webPort + "\" dir=in action=allow protocol=TCP localport=" + webPort + " profile=any | Out-Null; "
                        + "netsh advfirewall firewall delete rule name=\"ZChat Radmin UDP 6789\" | Out-Null; "
                        + "netsh advfirewall firewall add rule name=\"ZChat Radmin UDP 6789\" dir=in action=allow protocol=UDP localport=6789 profile=any | Out-Null";
                psCommand = "Start-Process powershell -Verb RunAs -Wait -ArgumentList '-NoProfile -Command \"" + ruleCmd.replace("'", "''") + "\"'";
            }
            Process proc = new ProcessBuilder("powershell", "-NoProfile", "-Command", psCommand).start();
            int code = proc.waitFor();
            return code == 0;
        } catch (Exception e) {
            return false;
        }
    }

    private static Path findFirewallScript() {
        Path p1 = Path.of("open-firewall-radmin.ps1");
        if (Files.isRegularFile(p1)) return p1;
        Path p2 = Path.of("scripts", "open-firewall-radmin.ps1");
        if (Files.isRegularFile(p2)) return p2;
        return null;
    }
}
