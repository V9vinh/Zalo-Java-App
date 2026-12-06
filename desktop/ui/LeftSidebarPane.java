package desktop.ui;

import desktop.net.ZChatNetworkClient;
import desktop.state.AppState;
import desktop.state.Models;
import desktop.state.Models.UserProfileInfo;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Popup;

/**
 * Thanh điều hướng dọc bên trái chuẩn Zalo PC (#0068ff) gồm:
 * - Trên: Avatar tài khoản, Tin nhắn, Danh bạ
 * - Dưới: zCloud, Quản lý file, Tiện ích, Công việc, Cài đặt (kèm menu Đăng xuất)
 */
public class LeftSidebarPane extends VBox {
    private final AppState state;
    private final ZChatNetworkClient net;
    private final Actions actions;

    private final StackPane avatarHolder = new StackPane();
    private final Button chatsBtn = new Button();
    private final Button contactsBtn = new Button();
    private final Label unreadBadge = new Label("0");
    private final Label friendReqBadge = new Label("0");
    private final Popup userMenuPopup = new Popup();
    private final Popup settingsMenuPopup = new Popup();
    private boolean compactMode = false;

    public interface Actions {
        void onShowPanel(String panelName);
        void onShowFriendRequests();
        void onOpenOwnProfile();
        void onOpenSettings();
        void onOpenRadminInfo();
        void onLogout();
        void onOpenCloud();
        void onOpenFilesTool();
        void onOpenCaptureTool();
        void onOpenWorkTool();
    }

    public LeftSidebarPane(AppState state, ZChatNetworkClient net, Actions actions) {
        this.state = state;
        this.net = net;
        this.actions = actions;

        getStyleClass().add("sidebar-left");
        setAlignment(Pos.TOP_CENTER);
        setSpacing(6);

        // User avatar top button
        avatarHolder.setMinSize(46, 46);
        avatarHolder.setPrefSize(46, 46);
        avatarHolder.setMaxSize(46, 46);
        avatarHolder.setStyle("-fx-background-color: #ffffff; -fx-background-radius: 999px; -fx-border-color: rgba(255,255,255,0.92); -fx-border-width: 1.5px; -fx-border-radius: 999px; -fx-cursor: hand;");
        VBox.setMargin(avatarHolder, new Insets(4, 0, 10, 0));
        Tooltip.install(avatarHolder, new Tooltip("Tài khoản của bạn"));
        avatarHolder.setOnMouseClicked(e -> toggleUserMenu(avatarHolder));

        // Chats nav button + unread badge
        chatsBtn.getStyleClass().setAll("button", "sidebar-nav-btn-active");
        chatsBtn.setAlignment(Pos.CENTER);
        chatsBtn.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        chatsBtn.setPadding(Insets.EMPTY);
        chatsBtn.setGraphic(centeredGraphic(ZaloIcons.zaloChatActiveIcon(23)));
        chatsBtn.setTooltip(new Tooltip("Tin nhắn"));
        chatsBtn.setOnAction(e -> actions.onShowPanel("chats"));

        unreadBadge.getStyleClass().add("nav-badge");
        unreadBadge.setVisible(false);
        unreadBadge.setManaged(false);
        unreadBadge.setMouseTransparent(true);
        StackPane.setAlignment(unreadBadge, Pos.TOP_RIGHT);
        StackPane.setMargin(unreadBadge, new Insets(3, 3, 0, 0));
        StackPane chatsWrap = new StackPane(chatsBtn, unreadBadge);
        chatsWrap.setAlignment(Pos.CENTER);
        chatsWrap.setMaxWidth(48);

        // Contacts nav button + friend request badge
        contactsBtn.getStyleClass().setAll("button", "sidebar-nav-btn");
        contactsBtn.setAlignment(Pos.CENTER);
        contactsBtn.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        contactsBtn.setPadding(Insets.EMPTY);
        contactsBtn.setGraphic(centeredGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_CONTACTS_BOOK, 22, Color.rgb(255, 255, 255, 0.92), 1.9)));
        contactsBtn.setTooltip(new Tooltip("Danh bạ"));
        contactsBtn.setOnAction(e -> actions.onShowPanel("contacts"));

        friendReqBadge.getStyleClass().add("nav-badge");
        friendReqBadge.setVisible(false);
        friendReqBadge.setManaged(false);
        friendReqBadge.setStyle(friendReqBadge.getStyle() + "; -fx-cursor: hand;");
        friendReqBadge.setOnMouseClicked(e -> {
            e.consume();
            actions.onShowFriendRequests();
        });
        StackPane.setAlignment(friendReqBadge, Pos.TOP_RIGHT);
        StackPane.setMargin(friendReqBadge, new Insets(3, 3, 0, 0));
        StackPane contactsWrap = new StackPane(contactsBtn, friendReqBadge);
        contactsWrap.setAlignment(Pos.CENTER);
        contactsWrap.setMaxWidth(48);

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);

        // Bottom tools matching Zalo PC rail
        Button cloudBtn = navIconBtn(ZaloIcons.zCloudIcon(22, Color.rgb(255, 255, 255, 0.94)), "My Documents / Cloud");
        cloudBtn.setOnAction(e -> actions.onOpenCloud());

        Button filesBtn = navIconBtn(ZaloIcons.folderCloudIcon(22, Color.rgb(255, 255, 255, 0.94)), "Tệp & Kho lưu trữ");
        filesBtn.setOnAction(e -> actions.onOpenFilesTool());

        Button captureBtn = navIconBtn(ZaloIcons.strokeIcon(ZaloIcons.P_CAPTURE_SQUARE, 21, Color.rgb(255, 255, 255, 0.94), 1.9), "Tìm kiếm nhanh / Tiện ích");
        captureBtn.setOnAction(e -> actions.onOpenCaptureTool());

        Button workBtn = navIconBtn(ZaloIcons.strokeIcon(ZaloIcons.P_BRIEFCASE, 21, Color.rgb(255, 255, 255, 0.94), 1.9), "Nhóm & Công việc");
        workBtn.setOnAction(e -> actions.onOpenWorkTool());

        Button settingsBtn = navIconBtn(ZaloIcons.strokeIcon(ZaloIcons.P_SETTINGS, 22, Color.rgb(255, 255, 255, 0.94), 1.9), "Cài đặt");
        settingsBtn.setOnAction(e -> toggleSettingsMenu(settingsBtn));

        VBox bottomBox = new VBox(2, cloudBtn, filesBtn, captureBtn, workBtn, settingsBtn);
        bottomBox.setAlignment(Pos.CENTER);

        getChildren().addAll(avatarHolder, chatsWrap, contactsWrap, spacer, bottomBox);
        userMenuPopup.setAutoHide(true);
        settingsMenuPopup.setAutoHide(true);
    }

    private static Node centeredGraphic(Node icon) {
        StackPane center = new StackPane(icon);
        center.setAlignment(Pos.CENTER);
        center.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        return center;
    }

    private Button navIconBtn(Node graphic, String tooltipText) {
        Button b = new Button();
        b.getStyleClass().setAll("button", "sidebar-nav-btn");
        b.setAlignment(Pos.CENTER);
        b.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        b.setPadding(Insets.EMPTY);
        b.setGraphic(centeredGraphic(graphic));
        b.setTooltip(new Tooltip(tooltipText));
        return b;
    }

    public void setCompact(boolean compact) {
        if (this.compactMode == compact) return;
        this.compactMode = compact;
        getStyleClass().setAll(compact ? "sidebar-left-compact" : "sidebar-left");
        double avSize = compact ? 40 : 46;
        avatarHolder.setMinSize(avSize, avSize);
        avatarHolder.setPrefSize(avSize, avSize);
        avatarHolder.setMaxSize(avSize, avSize);
    }

    public void setActivePanel(String panelName) {
        boolean isContacts = "contacts".equals(panelName);
        chatsBtn.getStyleClass().setAll("button", isContacts ? "sidebar-nav-btn" : "sidebar-nav-btn-active");
        contactsBtn.getStyleClass().setAll("button", isContacts ? "sidebar-nav-btn-active" : "sidebar-nav-btn");
        chatsBtn.setGraphic(centeredGraphic(isContacts
                ? ZaloIcons.strokeIcon(ZaloIcons.P_CHAT, 22, Color.rgb(255, 255, 255, 0.92), 1.9)
                : ZaloIcons.zaloChatActiveIcon(23)));
        contactsBtn.setGraphic(centeredGraphic(ZaloIcons.strokeIcon(
                ZaloIcons.P_CONTACTS_BOOK, 22, Color.WHITE, isContacts ? 2.2 : 1.9)));
    }

    public void refreshOwnAvatar() {
        avatarHolder.getChildren().clear();
        String u = state.username;
        UserProfileInfo prof = u != null ? state.userProfiles.get(u) : null;
        if (prof != null && prof.avatarPath != null && !prof.avatarPath.isBlank()) {
            Label fallback = new Label(Models.getInitials(u));
            fallback.setStyle("-fx-font-size: 16px; -fx-font-weight: 800; -fx-text-fill: #0866d6;");
            avatarHolder.getChildren().add(fallback);
            net.loadImage(prof.avatarPath).thenAccept(img -> {
                if (img != null && !img.isError()) {
                    javafx.application.Platform.runLater(() -> ZaloIcons.applyCircularImage(avatarHolder, img, 42));
                }
            });
        } else {
            Label init = new Label(Models.getInitials(u));
            init.setStyle("-fx-font-size: 16px; -fx-font-weight: 800; -fx-text-fill: #0866d6;");
            avatarHolder.getChildren().add(init);
            avatarHolder.setStyle("-fx-background-color: #ffffff; -fx-background-radius: 999px; -fx-border-color: rgba(255,255,255,0.9); -fx-border-width: 1.8px; -fx-border-radius: 999px; -fx-cursor: hand;");
        }
    }

    public void updateUnreadBadge(int totalMsgs) {
        if (totalMsgs > 0) {
            unreadBadge.setText(totalMsgs > 99 ? "99+" : String.valueOf(totalMsgs));
            unreadBadge.setVisible(true);
            unreadBadge.setManaged(true);
        } else {
            unreadBadge.setVisible(false);
            unreadBadge.setManaged(false);
        }
    }

    public void updateFriendRequestBadge(int count) {
        if (count > 0) {
            friendReqBadge.setText(count > 99 ? "99+" : String.valueOf(count));
            friendReqBadge.setVisible(true);
            friendReqBadge.setManaged(true);
        } else {
            friendReqBadge.setVisible(false);
            friendReqBadge.setManaged(false);
        }
    }

    private void toggleUserMenu(Node anchor) {
        settingsMenuPopup.hide();
        if (userMenuPopup.isShowing()) {
            userMenuPopup.hide();
            return;
        }
        showAccountPopup(userMenuPopup, anchor, true);
    }

    private void toggleSettingsMenu(Node anchor) {
        userMenuPopup.hide();
        if (settingsMenuPopup.isShowing()) {
            settingsMenuPopup.hide();
            return;
        }
        showAccountPopup(settingsMenuPopup, anchor, false);
    }

    private void showAccountPopup(Popup popup, Node anchor, boolean alignTop) {
        if (anchor.getScene() == null || anchor.getScene().getWindow() == null) return;
        VBox box = new VBox(2);
        box.getStyleClass().add("popover-card");
        box.setPrefWidth(226);

        Label nameLbl = new Label(state.username != null ? state.username : "Tài khoản");
        nameLbl.setStyle("-fx-padding: 10px 16px; -fx-font-size: 15px; -fx-font-weight: 700; -fx-text-fill: #081c36; -fx-border-color: #eef0f4; -fx-border-width: 0 0 1px 0;");
        nameLbl.setMaxWidth(Double.MAX_VALUE);

        Button profileItem = new Button("Thông tin tài khoản");
        profileItem.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_USER, 16, Color.web("#5A5E6E"), 1.9));
        profileItem.setGraphicTextGap(10);
        profileItem.getStyleClass().add("popover-item");
        profileItem.setMaxWidth(Double.MAX_VALUE);
        profileItem.setOnAction(e -> { popup.hide(); actions.onOpenOwnProfile(); });

        Button radminItem = new Button("Mạng & Radmin VPN");
        radminItem.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_LINK, 16, Color.web("#0052CC"), 1.9));
        radminItem.setGraphicTextGap(10);
        radminItem.getStyleClass().add("popover-item");
        radminItem.setMaxWidth(Double.MAX_VALUE);
        radminItem.setOnAction(e -> { popup.hide(); actions.onOpenRadminInfo(); });

        Button settingsItem = new Button("Cài đặt");
        settingsItem.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_SETTINGS, 16, Color.web("#5A5E6E"), 1.9));
        settingsItem.setGraphicTextGap(10);
        settingsItem.getStyleClass().add("popover-item");
        settingsItem.setMaxWidth(Double.MAX_VALUE);
        settingsItem.setOnAction(e -> { popup.hide(); actions.onOpenSettings(); });

        Region sep = new Region();
        sep.setPrefHeight(1);
        sep.setStyle("-fx-background-color: #D6DBE1;");
        VBox.setMargin(sep, new Insets(4, 0, 4, 0));

        Button logoutItem = new Button("Đăng xuất");
        logoutItem.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_LOGOUT, 16, Color.web("#BA1A1A"), 1.9));
        logoutItem.setGraphicTextGap(10);
        logoutItem.getStyleClass().add("popover-item-danger");
        logoutItem.setMaxWidth(Double.MAX_VALUE);
        logoutItem.setOnAction(e -> { popup.hide(); actions.onLogout(); });

        box.getChildren().addAll(nameLbl, profileItem, radminItem, settingsItem, sep, logoutItem);
        popup.getContent().setAll(box);

        javafx.geometry.Bounds b = anchor.localToScreen(anchor.getBoundsInLocal());
        if (b != null) {
            double y = alignTop ? b.getMinY() : Math.max(12, b.getMaxY() - 172);
            popup.show(anchor.getScene().getWindow(), b.getMaxX() + 6, y);
        }
    }
}
