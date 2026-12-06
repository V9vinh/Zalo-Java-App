package desktop.ui;

import desktop.net.ZChatNetworkClient;
import desktop.state.AppState;
import desktop.state.Models;
import desktop.state.Models.FileBadgeMeta;
import desktop.state.Models.GroupInfo;
import desktop.state.Models.UserProfileInfo;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.*;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.Objects;

/**
 * Thư viện biểu tượng SVG vector, huy hiệu loại tệp và avatar chuẩn Zalo PC.
 */
public final class ZaloIcons {
    private ZaloIcons() {}

    public static Node strokeIcon(String svgData, double size, Color color) {
        return strokeIcon(svgData, size, color, 2.0);
    }

    public static Node strokeIcon(String svgData, double size, Color color, double strokeWidth) {
        SVGPath path = new SVGPath();
        path.setContent(svgData);
        path.setFill(Color.TRANSPARENT);
        path.setStroke(color);
        path.setStrokeWidth(strokeWidth);
        path.setStrokeLineCap(StrokeLineCap.ROUND);
        path.setStrokeLineJoin(StrokeLineJoin.ROUND);

        // Chuẩn hóa khung viewBox 24x24 và căn giữa tuyệt đối trong StackPane
        StackPane box = new StackPane();
        box.setMinSize(size, size);
        box.setPrefSize(size, size);
        box.setMaxSize(size, size);

        Rectangle clip = new Rectangle(24, 24);
        Group g = new Group(clip, path);
        clip.setFill(Color.TRANSPARENT);
        clip.setStroke(Color.TRANSPARENT);
        double scale = size / 24.0;
        g.setScaleX(scale);
        g.setScaleY(scale);
        box.getChildren().add(g);
        return box;
    }

    public static Node fillIcon(String svgData, double size, Color color) {
        SVGPath path = new SVGPath();
        path.setContent(svgData);
        path.setFill(color);
        path.setStroke(Color.TRANSPARENT);

        StackPane box = new StackPane();
        box.setMinSize(size, size);
        box.setPrefSize(size, size);
        box.setMaxSize(size, size);
        Rectangle anchor = new Rectangle(24, 24);
        anchor.setFill(Color.TRANSPARENT);
        Group g = new Group(anchor, path);
        double scale = size / 24.0;
        g.setScaleX(scale);
        g.setScaleY(scale);
        box.getChildren().add(g);
        return box;
    }

    // Các path chuẩn 24x24 từ Lucide / UI_ICONS trong app.js
    public static final String P_CHAT = "M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z";
    public static final String P_USER = "M20 21v-2a4 4 0 0 0-4-4H8a4 4 0 0 0-4 4v2 M12 3 A4 4 0 1 1 11.99 3 Z";
    public static final String P_USERS = "M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2 M9 3 A4 4 0 1 1 8.99 3 Z M23 21v-2a4 4 0 0 0-3-3.87 M16 3.13a4 4 0 0 1 0 7.75";
    public static final String P_USER_PLUS = "M16 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2 M8.5 3 A4 4 0 1 1 8.49 3 Z M20 8v6 M23 11h-6";
    public static final String P_USER_MINUS = "M16 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2 M8.5 3 A4 4 0 1 1 8.49 3 Z M23 11h-6";
    public static final String P_CONTACTS_BOOK = "M6 3h12a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z M12 7.5 A2.5 2.5 0 1 1 11.99 7.5 Z M8 17c.5-2 2-3 4-3s3.5 1 4 3 M2 7h2 M2 12h2 M2 17h2";
    public static final String P_SETTINGS = "M12 9 A3 3 0 1 1 11.99 9 Z M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 0 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 0 1-4 0v-.09A1.65 1.65 0 0 0 9 19.4a1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 0 1-2.83-2.83l.06-.06A1.65 1.65 0 0 0 4.68 15a1.65 1.65 0 0 0-1.51-1H3a2 2 0 0 1 0-4h.09A1.65 1.65 0 0 0 4.6 9a1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 0 1 2.83-2.83l.06.06A1.65 1.65 0 0 0 9 4.68a1.65 1.65 0 0 0 1-1.51V3a2 2 0 0 1 4 0v.09a1.65 1.65 0 0 0 1 1.51 1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 0 1 2.83 2.83l-.06.06A1.65 1.65 0 0 0 19.4 9a1.65 1.65 0 0 0 1.51 1H21a2 2 0 0 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1z";
    public static final String P_LOGOUT = "M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4 M16 17l5-5-5-5 M21 12H9";
    public static final String P_SEARCH = "M11 3 A8 8 0 1 1 10.99 3 Z M21 21l-4.35-4.35";
    public static final String P_CHECK_SINGLE = "M20 6L9 17l-5-5";
    public static final String P_CHECK_DOUBLE = "M18 6L7 17l-5-5 M22 10l-7.5 7.5L13 16";
    public static final String P_PANEL_RIGHT = "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z M15 3v18";
    public static final String P_EMOJI = "M12 2 A10 10 0 1 1 11.99 2 Z M8 14s1.5 2 4 2 4-2 4-2 M9 9h.01 M15 9h.01";
    public static final String P_IMAGE = "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z M8.5 7 A1.5 1.5 0 1 1 8.49 7 Z M21 15l-5-5L5 21";
    public static final String P_PAPERCLIP = "M21.44 11.05l-9.19 9.19a6 6 0 0 1-8.49-8.49l9.19-9.19a4 4 0 0 1 5.66 5.66l-9.2 9.19a2 2 0 0 1-2.83-2.83l8.49-8.48";
    public static final String P_MIC = "M12 1a3 3 0 0 0-3 3v8a3 3 0 0 0 6 0V4a3 3 0 0 0-3-3z M19 10v2a7 7 0 0 1-14 0v-2 M12 19v4 M8 23h8";
    public static final String P_SEND_FILL = "M2.01 21L23 12 2.01 3 2 10l15 2-15 2z";
    public static final String P_PIN = "M12 17v5 M9 10.76a2 2 0 0 1-1.11 1.79l-1.78.9A2 2 0 0 0 5 15.24V16h14v-.76a2 2 0 0 0-1.11-1.79l-1.78-.9A2 2 0 0 1 15 10.76V6h1a1 1 0 0 0 0-2H8a1 1 0 0 0 0 2h1z";
    public static final String P_BELL = "M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9 M13.73 21a2 2 0 0 1-3.46 0";
    public static final String P_BELL_OFF = "M13.73 21a2 2 0 0 1-3.46 0 M18.63 13A17.89 17.89 0 0 1 18 8 M6.26 6.26A5.86 5.86 0 0 0 6 8c0 7-3 9-3 9h14 M18 8a6 6 0 0 0-9.33-5 M1 1l22 22";
    public static final String P_TRASH = "M3 6h18 M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6m3 0V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2 M10 11v6 M14 11v6";
    public static final String P_BAN = "M12 2 A10 10 0 1 1 11.99 2 Z M4.93 4.93l14.14 14.14";
    public static final String P_UNLOCK = "M5 11h14a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2z M7 11V7a5 5 0 0 1 9.9-1";
    public static final String P_EDIT = "M11 4H4a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7 M18.5 2.5a2.121 2.121 0 0 1 3 3L12 15l-4 1 1-4 9.5-9.5z";
    public static final String P_EYE = "M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8z M12 9 A3 3 0 1 1 11.99 9 Z";
    public static final String P_CAMERA = "M23 19a2 2 0 0 1-2 2H3a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h4l2-3h6l2 3h4a2 2 0 0 1 2 2z M12 9 A4 4 0 1 1 11.99 9 Z";
    public static final String P_DOWNLOAD = "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4 M7 10l5 5 5-5 M12 15V3";
    public static final String P_FOLDER_SAVE = "M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z M12 11v6 M9 14l3 3 3-3";
    public static final String P_MUSIC = "M9 18V5l12-2v13 M6 15 A3 3 0 1 1 5.99 15 Z M18 13 A3 3 0 1 1 17.99 13 Z";
    public static final String P_VIDEO = "M23 7l-7 5 7 5V7z M3 5h12a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H3a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z";
    public static final String P_INFO = "M12 2 A10 10 0 1 1 11.99 2 Z M12 16v-4 M12 8h.01";
    public static final String P_CHECK_CIRCLE = "M22 11.08V12a10 10 0 1 1-5.93-9.14 M22 4L12 14.01l-3-3";
    public static final String P_X_CIRCLE = "M12 2 A10 10 0 1 1 11.99 2 Z M15 9l-6 6 M9 9l6 6";
    public static final String P_CROWN = "M2 4l3 12h14l3-12-6 7-4-7-4 7-6-7z M5 20h14";
    public static final String P_KEY_GOLD = "M7.5 11 A4.5 4.5 0 1 1 7.49 11 Z M10.7 12.3L21 2 M17 6l3 3 M14 9l2.5 2.5";
    public static final String P_QUOTE_FILL = "M10 7H6C4.9 7 4 7.9 4 9v4c0 1.1.9 2 2 2h2v2c0 .6-.4 1-1 1H6c-.6 0-1 .4-1 1s.4 1 1 1h1c1.7 0 3-1.3 3-3V9c0-1.1-.9-2-2-2zm9 0h-4c-1.1 0-2 .9-2 2v4c0 1.1.9 2 2 2h2v2c0 .6-.4 1-1 1h-1c-.6 0-1 .4-1 1s.4 1 1 1h1c1.7 0 3-1.3 3-3V9c0-1.1-.9-2-2-2z";
    public static final String P_FORWARD_FILL = "M14 8V4l8 7-8 7v-4.1c-5 0-8.5 1.6-11 5.1 1-5 4-10 11-11z";
    public static final String P_DOTS_FILL = "M5 9.9 A2.1 2.1 0 1 1 4.99 9.9 Z M12 9.9 A2.1 2.1 0 1 1 11.99 9.9 Z M19 9.9 A2.1 2.1 0 1 1 18.99 9.9 Z";
    public static final String P_THUMB_UP = "M14 9V5a3 3 0 0 0-3-3l-4 9v11h11.28a2 2 0 0 0 2-1.7l1.38-9a2 2 0 0 0-2-2.3H14z M7 22H4a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2h3";
    public static final String P_COPY = "M11 9h7a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2h-7a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2z M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1";
    public static final String P_STAR = "M12 2l3.09 6.26L22 9.27l-5 4.87 1.18 6.88L12 17.77l-6.18 3.25L7 14.14 2 9.27l6.91-1.01L12 2z";
    public static final String P_CHECK_LIST = "M3 7l2 2 3-4 M12 7h9 M3 14l2 2 3-4 M12 14h9 M3 20h18";
    public static final String P_UNDO = "M9 14L4 9l5-5 M4 9h10.5a5.5 5.5 0 0 1 0 11H11";
    public static final String P_CHEVRON_RIGHT = "M9 18l6-6-6-6";
    public static final String P_CHEVRON_LEFT = "M15 18l-6-6 6-6";
    public static final String P_CHEVRON_DOWN = "M6 9l6 6 6-6";
    public static final String P_CHEVRON_UP = "M18 15l-6-6-6 6";
    public static final String P_LOCK_FILL = "M18 8h-1V6a5 5 0 0 0-10 0v2H6a2 2 0 0 0-2 2v10a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V10a2 2 0 0 0-2-2zm-9-2a3 3 0 1 1 6 0v2H9V6zm3 11a1.5 1.5 0 1 1 0-3 1.5 1.5 0 0 1 0 3z";
    public static final String P_PLAY_FILL = "M6 4l14 8-14 8z";
    public static final String P_PAUSE_FILL = "M6 4h4v16H6z M14 4h4v16h-4z";
    public static final String P_CLOUD = "M18 10h-1.26A8 8 0 1 0 9 20h9a5 5 0 0 0 0-10z";
    public static final String P_EXPAND = "M15 3h6v6 M9 21H3v-6 M21 3l-7 7 M3 21l7-7";
    public static final String P_VOLUME_ON = "M11 5L6 9H2v6h4l5 4V5z M15.54 8.46a5 5 0 0 1 0 7.07 M19.07 4.93a10 10 0 0 1 0 14.14";
    public static final String P_VOLUME_OFF = "M11 5L6 9H2v6h4l5 4V5z M23 9l-6 6 M17 9l6 6";
    public static final String P_LINK = "M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71 M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71";
    public static final String P_DOUBLE_CHEVRON_DOWN = "M7 6l5 5 5-5 M7 13l5 5 5-5";
    public static final String P_FOLDER = "M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z";
    public static final String P_MENU = "M3 6h18 M3 12h18 M3 18h18";
    public static final String P_CAPTURE_SQUARE = "M4 8V6a2 2 0 0 1 2-2h2 M10 4h4 M16 4h2a2 2 0 0 1 2 2v2 M4 10v4 M4 16v2a2 2 0 0 0 2 2h2 M10 20h3 M20 10v3 M19 16v6 M16 19h6";
    public static final String P_BRIEFCASE = "M20 7H4a2 2 0 0 0-2 2v10a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V9a2 2 0 0 0-2-2z M16 7V5a2 2 0 0 0-2-2h-4a2 2 0 0 0-2 2v2 M2 13h7 M15 13h7 M9 11.5h6v3H9z";

    public static Node zCloudIcon(double size, Color color) {
        Node cloud = strokeIcon(P_CLOUD, size, color, 1.9);
        Label zMark = new Label("Z");
        zMark.setStyle("-fx-font-size: " + Math.max(8, (int) Math.round(size * 0.36))
                + "px; -fx-font-weight: 800; -fx-text-fill: #ffffff;");
        StackPane wrap = new StackPane(cloud, zMark);
        StackPane.setMargin(zMark, new Insets(3, 0, 0, 0));
        wrap.setMinSize(size, size);
        wrap.setPrefSize(size, size);
        wrap.setMaxSize(size, size);
        return wrap;
    }

    public static Node zaloChatActiveIcon(double size) {
        Node bubble = fillIcon(P_CHAT, size, Color.WHITE);
        Region l1 = new Region();
        l1.setMinSize(size * 0.42, 2.0);
        l1.setPrefSize(size * 0.42, 2.0);
        l1.setMaxSize(size * 0.42, 2.0);
        l1.setStyle("-fx-background-color: #0052cc; -fx-background-radius: 2px;");

        Region l2 = new Region();
        l2.setMinSize(size * 0.28, 2.0);
        l2.setPrefSize(size * 0.28, 2.0);
        l2.setMaxSize(size * 0.28, 2.0);
        l2.setStyle("-fx-background-color: #0052cc; -fx-background-radius: 2px;");

        VBox lines = new VBox(2.5, l1, l2);
        lines.setAlignment(Pos.CENTER_LEFT);
        lines.setMaxSize(size * 0.48, size * 0.36);

        StackPane wrap = new StackPane(bubble, lines);
        StackPane.setMargin(lines, new Insets(0, 0, 3, 0));
        wrap.setMinSize(size, size);
        wrap.setPrefSize(size, size);
        wrap.setMaxSize(size, size);
        return wrap;
    }

    public static Node folderCloudIcon(double size, Color color) {
        String p = "M20 12.5V8a2 2 0 0 0-2-2h-6l-2-2H4a2 2 0 0 0-2 2v11a2 2 0 0 0 2 2h6.5 "
                + "M19 19.5h-4.8a2.3 2.3 0 0 1-.4-4.55 3.1 3.1 0 0 1 6-.55 2.4 2.4 0 0 1-.8 5.1z";
        return strokeIcon(p, size, color, 1.85);
    }

    public static Node mediaTypeSquareBadge(boolean isVideo) {
        StackPane box = new StackPane();
        box.setMinSize(44, 48);
        box.setPrefSize(44, 48);
        box.setMaxSize(44, 48);

        SVGPath bg = new SVGPath();
        bg.setContent("M6 0H28L42 14V44A4 4 0 0 1 38 48H6A4 4 0 0 1 2 44V4A4 4 0 0 1 6 0Z");
        bg.setFill(Color.web("#8b6ff7"));

        SVGPath fold = new SVGPath();
        fold.setContent("M28 0L42 14H32A4 4 0 0 1 28 10Z");
        fold.setFill(Color.rgb(255, 255, 255, 0.45));

        Pane svgLayer = new Pane(bg, fold);
        svgLayer.setPrefSize(44, 48);
        Node ico = isVideo
                ? fillIcon(P_PLAY_FILL, 16, Color.WHITE)
                : strokeIcon(P_MUSIC, 18, Color.WHITE, 2.0);
        StackPane.setMargin(ico, new Insets(4, 0, 0, 0));
        box.getChildren().addAll(svgLayer, ico);
        return box;
    }

    public static Node fileTypeBadge(String mime, String filename, double w, double h) {
        FileBadgeMeta meta = Models.fileTypeBadgeMeta(mime, filename);
        StackPane badge = new StackPane();
        badge.setMinSize(w, h);
        badge.setPrefSize(w, h);
        badge.setMaxSize(w, h);

        SVGPath doc = new SVGPath();
        doc.setContent("M6 0H28L42 14V48A4 4 0 0 1 38 52H6A4 4 0 0 1 2 48V4A4 4 0 0 1 6 0Z");
        doc.setFill(Color.web(meta.colorHex()));

        SVGPath fold = new SVGPath();
        fold.setContent("M28 0L42 14H32A4 4 0 0 1 28 10Z");
        fold.setFill(Color.rgb(255, 255, 255, 0.55));

        Pane svgLayer = new Pane(doc, fold);
        double sx = w / 44.0;
        double sy = h / 52.0;
        svgLayer.setScaleX(sx);
        svgLayer.setScaleY(sy);
        svgLayer.setPrefSize(44, 52);

        String lblText = meta.label();
        double fontSize = lblText.length() <= 1 ? (h * 0.44) : lblText.length() <= 3 ? (h * 0.25) : (h * 0.20);
        Label lbl = new Label(lblText);
        lbl.setTextFill(Color.WHITE);
        lbl.setFont(Font.font("Segoe UI", FontWeight.BOLD, fontSize));
        StackPane.setAlignment(lbl, Pos.BOTTOM_CENTER);
        StackPane.setMargin(lbl, new Insets(0, 0, h * 0.14, 0));

        badge.getChildren().addAll(svgLayer, lbl);
        return badge;
    }

    public static Node vietnamFlagIcon() {
        StackPane flag = new StackPane();
        flag.setMinSize(22, 15);
        flag.setPrefSize(22, 15);
        flag.setMaxSize(22, 15);
        flag.setStyle("-fx-background-color: #da251d; -fx-background-radius: 2px;");

        Polygon star = new Polygon(
                11, 2.5, 12.2, 6.2, 16, 6.2, 13, 8.4, 14.1, 12.1,
                11, 9.9, 7.9, 12.1, 9, 8.4, 6, 6.2, 9.8, 6.2
        );
        star.setFill(Color.web("#ffeb00"));
        flag.getChildren().add(star);
        return flag;
    }

    public static StackPane createUserAvatar(String username, double size, AppState state, ZChatNetworkClient net,
                                             boolean showOnlineDot, boolean showOwnerKey) {
        return createAvatarCore(username, null, size, false, state, net, showOnlineDot, showOwnerKey);
    }

    public static StackPane createGroupAvatar(GroupInfo g, double size, ZChatNetworkClient net) {
        String name = g != null ? g.name : "?";
        String path = g != null ? g.avatarPath : null;
        StackPane wrapper = createAvatarCore(name, path, size, true, null, net, false, false);
        if (g != null && !g.members.isEmpty() && size >= 44) {
            int cnt = g.members.size();
            Label memberPill = new Label(cnt > 99 ? "99+" : String.valueOf(cnt));
            memberPill.setStyle("-fx-background-color: #191B24; -fx-text-fill: #FFFFFF; -fx-font-size: 9.5px; -fx-font-weight: 700; -fx-background-radius: 9999px; -fx-padding: 0.5px 4.5px; -fx-border-color: #FFFFFF; -fx-border-width: 1.5px; -fx-border-radius: 9999px;");
            memberPill.setMouseTransparent(true);
            StackPane.setAlignment(memberPill, Pos.BOTTOM_RIGHT);
            StackPane.setMargin(memberPill, new Insets(0, -2, -2, 0));
            wrapper.getChildren().add(memberPill);
        }
        return wrapper;
    }

    private static final String[][] STITCH_AVATAR_SWATCHES = {
        { "#E5EFFA", "#0052CC" },
        { "#DAE2FF", "#001848" },
        { "#E1E2EE", "#191B24" },
        { "#FFDAD6", "#93000A" },
        { "#FFF3CD", "#7A4E00" }
    };

    private static StackPane createAvatarCore(String name, String explicitPath, double size, boolean isGroup,
                                              AppState state, ZChatNetworkClient net,
                                              boolean showOnlineDot, boolean showOwnerKey) {
        StackPane wrapper = new StackPane();
        wrapper.setMinSize(size, size);
        wrapper.setPrefSize(size, size);
        wrapper.setMaxSize(size, size);

        int idx = Math.floorMod(Objects.toString(name, "").hashCode(), STITCH_AVATAR_SWATCHES.length);
        String bgHex = STITCH_AVATAR_SWATCHES[idx][0];
        String fgHex = STITCH_AVATAR_SWATCHES[idx][1];

        StackPane circle = new StackPane();
        circle.setMinSize(size, size);
        circle.setPrefSize(size, size);
        circle.setMaxSize(size, size);
        circle.setStyle("-fx-background-color: " + bgHex + "; -fx-background-radius: 999px; -fx-border-color: #D6DBE1; -fx-border-radius: 999px; -fx-border-width: 1px;");

        Label initLbl = new Label(Models.getInitials(name));
        initLbl.setTextFill(Color.web(fgHex));
        initLbl.setFont(Font.font("Segoe UI", FontWeight.BOLD, Math.max(10, size * 0.36)));
        circle.getChildren().add(initLbl);

        String avatarPath = explicitPath;
        if (!isGroup && state != null && name != null) {
            UserProfileInfo prof = state.userProfiles.get(name);
            if (prof != null && prof.avatarPath != null && !prof.avatarPath.isBlank()) {
                avatarPath = prof.avatarPath;
            }
        }

        if (avatarPath != null && !avatarPath.isBlank() && net != null) {
            net.loadImage(avatarPath).thenAccept(img -> {
                if (img != null && !img.isError()) {
                    javafx.application.Platform.runLater(() -> applyCircularImage(circle, img, size));
                }
            });
        }

        wrapper.getChildren().add(circle);

        if (showOnlineDot && state != null && name != null && state.isOnline(name)) {
            Region dot = new Region();
            double ds = Math.max(10, size * 0.25);
            dot.setMinSize(ds, ds);
            dot.setPrefSize(ds, ds);
            dot.setMaxSize(ds, ds);
            dot.setStyle("-fx-background-color: #2ecc71; -fx-background-radius: 999px; -fx-border-color: #ffffff; -fx-border-width: 2px; -fx-border-radius: 999px;");
            StackPane.setAlignment(dot, Pos.BOTTOM_RIGHT);
            wrapper.getChildren().add(dot);
        }

        if (showOwnerKey) {
            StackPane keyBadge = new StackPane();
            keyBadge.setMinSize(16, 16);
            keyBadge.setPrefSize(16, 16);
            keyBadge.setMaxSize(16, 16);
            keyBadge.setStyle("-fx-background-color: linear-gradient(to bottom right, #ffd54f, #f59e0b); -fx-background-radius: 999px; -fx-border-color: #ffffff; -fx-border-width: 1.5px; -fx-border-radius: 999px;");
            keyBadge.getChildren().add(strokeIcon(P_KEY_GOLD, 10, Color.WHITE, 2.3));
            StackPane.setAlignment(keyBadge, Pos.BOTTOM_RIGHT);
            StackPane.setMargin(keyBadge, new Insets(0, -2, -2, 0));
            wrapper.getChildren().add(keyBadge);
        }

        return wrapper;
    }

    public static void applyCircularImage(StackPane circleContainer, Image img, double size) {
        ImageView iv = new ImageView(img);
        iv.setFitWidth(size);
        iv.setFitHeight(size);
        iv.setPreserveRatio(false);
        double w = img.getWidth(), h = img.getHeight();
        if (w > 0 && h > 0) {
            double side = Math.min(w, h);
            iv.setViewport(new javafx.geometry.Rectangle2D((w - side) / 2.0, (h - side) / 2.0, side, side));
        }
        Circle clip = new Circle(size / 2.0, size / 2.0, size / 2.0);
        iv.setClip(clip);
        circleContainer.getChildren().setAll(iv);
        circleContainer.setStyle("-fx-background-color: transparent; -fx-background-radius: 999px;");
    }

    public static Node createLogoBubbleIcon(double size, Color strokeColor) {
        return strokeIcon(P_CHAT, size, strokeColor, 2.1);
    }

    public static String escapeCss(String s) {
        return Objects.toString(s, "");
    }
}
