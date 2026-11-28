package desktop.ui;

import desktop.net.ZChatNetworkClient;
import desktop.state.AppState;
import desktop.state.Models;
import desktop.state.Models.UserProfileInfo;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Popup;

/**
 * Thanh điều hướng dọc bên trái màu xanh Zalo (#005ae0) kèm UserMenuPopover.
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

    public interface Actions {
        void onShowPanel(String panelName);
        void onShowFriendRequests();
        void onOpenOwnProfile();
        void onOpenSettings();
        void onLogout();
    }

    public LeftSidebarPane(AppState state, ZChatNetworkClient net, Actions actions) {
        this.state = state;
        this.net = net;
        this.actions = actions;

        getStyleClass().add("sidebar-left");
        setAlignment(Pos.TOP_CENTER);
        setSpacing(8);

        // User avatar top button
        avatarHolder.setMinSize(46, 46);
        avatarHolder.setPrefSize(46, 46);
        avatarHolder.setMaxSize(46, 46);
        avatarHolder.setStyle("-fx-background-color: #ffffff; -fx-background-radius: 999px; -fx-border-color: rgba(255,255,255,0.85); -fx-border-width: 2px; -fx-border-radius: 999px; -fx-cursor: hand;");
        VBox.setMargin(avatarHolder, new Insets(0, 0, 10, 0));
        Tooltip.install(avatarHolder, new Tooltip("Tài khoản của bạn"));
        avatarHolder.setOnMouseClicked(e -> toggleUserMenu());

        // Chats nav button + unread badge
        chatsBtn.getStyleClass().add("sidebar-nav-btn-active");
        chatsBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_CHAT, 22, Color.WHITE, 1.9));
        chatsBtn.setTooltip(new Tooltip("Tin nhắn"));
        chatsBtn.setOnAction(e -> actions.onShowPanel("chats"));

        unreadBadge.getStyleClass().add("nav-badge");
        unreadBadge.setVisible(false);
        unreadBadge.setManaged(false);
        unreadBadge.setMouseTransparent(true);
        StackPane.setAlignment(unreadBadge, Pos.TOP_RIGHT);
        StackPane.setMargin(unreadBadge, new Insets(2, 1, 0, 0));
        StackPane chatsWrap = new StackPane(chatsBtn, unreadBadge);

        // Contacts nav button + friend request badge
        contactsBtn.getStyleClass().add("sidebar-nav-btn");
        contactsBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_CONTACTS_BOOK, 22, Color.rgb(255, 255, 255, 0.9), 1.9));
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
        StackPane.setMargin(friendReqBadge, new Insets(2, 1, 0, 0));
        StackPane contactsWrap = new StackPane(contactsBtn, friendReqBadge);

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);

        Button settingsBtn = new Button();
        settingsBtn.getStyleClass().add("sidebar-nav-btn");
        settingsBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_SETTINGS, 22, Color.rgb(255, 255, 255, 0.9), 1.9));
        settingsBtn.setTooltip(new Tooltip("Cài đặt"));
        settingsBtn.setOnAction(e -> actions.onOpenSettings());

        Button logoutBtn = new Button();
        logoutBtn.getStyleClass().add("sidebar-nav-btn");
        logoutBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_LOGOUT, 22, Color.rgb(255, 255, 255, 0.9), 1.9));
        logoutBtn.setTooltip(new Tooltip("Đăng xuất"));
        logoutBtn.setOnAction(e -> actions.onLogout());

        VBox bottomBox = new VBox(4, settingsBtn, logoutBtn);
        bottomBox.setAlignment(Pos.CENTER);

        getChildren().addAll(avatarHolder, chatsWrap, contactsWrap, spacer, bottomBox);
        userMenuPopup.setAutoHide(true);
    }

    public void setActivePanel(String panelName) {
        boolean isContacts = "contacts".equals(panelName);
        chatsBtn.getStyleClass().setAll(isContacts ? "sidebar-nav-btn" : "sidebar-nav-btn-active");
        contactsBtn.getStyleClass().setAll(isContacts ? "sidebar-nav-btn-active" : "sidebar-nav-btn");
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
            avatarHolder.setStyle("-fx-background-color: #ffffff; -fx-background-radius: 999px; -fx-border-color: rgba(255,255,255,0.85); -fx-border-width: 2px; -fx-border-radius: 999px; -fx-cursor: hand;");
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

    private void toggleUserMenu() {
        if (userMenuPopup.isShowing()) {
            userMenuPopup.hide();
            return;
        }
        VBox box = new VBox(2);
        box.getStyleClass().add("popover-card");
        box.setPrefWidth(236);

        Label nameLbl = new Label(state.username != null ? state.username : "Tài khoản");
        nameLbl.setStyle("-fx-padding: 10px 16px; -fx-font-size: 15px; -fx-font-weight: 700; -fx-text-fill: #081c36; -fx-border-color: #eef0f4; -fx-border-width: 0 0 1px 0;");
        nameLbl.setMaxWidth(Double.MAX_VALUE);

        Button profileItem = new Button("Hồ sơ của bạn");
        profileItem.getStyleClass().add("popover-item");
        profileItem.setMaxWidth(Double.MAX_VALUE);
        profileItem.setOnAction(e -> { userMenuPopup.hide(); actions.onOpenOwnProfile(); });

        Button settingsItem = new Button("Cài đặt");
        settingsItem.getStyleClass().add("popover-item");
        settingsItem.setMaxWidth(Double.MAX_VALUE);
        settingsItem.setOnAction(e -> { userMenuPopup.hide(); actions.onOpenSettings(); });

        Region sep = new Region();
        sep.setPrefHeight(1);
        sep.setStyle("-fx-background-color: #eef0f4;");
        VBox.setMargin(sep, new Insets(4, 0, 4, 0));

        Button logoutItem = new Button("Đăng xuất");
        logoutItem.getStyleClass().add("popover-item-danger");
        logoutItem.setMaxWidth(Double.MAX_VALUE);
        logoutItem.setOnAction(e -> { userMenuPopup.hide(); actions.onLogout(); });

        box.getChildren().addAll(nameLbl, profileItem, settingsItem, sep, logoutItem);
        userMenuPopup.getContent().setAll(box);

        javafx.geometry.Bounds b = avatarHolder.localToScreen(avatarHolder.getBoundsInLocal());
        if (b != null) {
            userMenuPopup.show(avatarHolder, b.getMaxX() + 6, b.getMinY());
        }
    }
}
