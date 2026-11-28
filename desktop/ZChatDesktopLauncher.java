package desktop;

import javafx.application.Application;

/**
 * Điểm khởi chạy không kế thừa javafx.application.Application để chạy ổn định trên JDK 17–25
 * qua `mvn javafx:run` hoặc `java --enable-native-access=ALL-UNNAMED -cp ... desktop.ZChatDesktopLauncher`.
 * Hỗ trợ tham số: --host=... --port=... --profile=... --no-auto-server
 */
public final class ZChatDesktopLauncher {
    private ZChatDesktopLauncher() {}

    public static void main(String[] args) {
        Application.launch(ZChatApplication.class, args);
    }
}
