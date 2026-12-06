package desktop.ui;

import desktop.net.RadminNetworkHelper;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.Popup;

import java.util.List;

/**
 * Màn hình Đăng nhập / Đăng ký / Khôi phục phiên chuẩn Google Stitch Zalo PC,
 * hỗ trợ chọn nhanh chế độ làm Host (chia sẻ IP Radmin VPN) hoặc kết nối tới bạn bè qua Radmin VPN.
 */
public class LoginPane extends StackPane {
    private final VBox sessionRestoreBox = new VBox(16);
    private final VBox loginFormWrap = new VBox(13);
    private final Label sessionRestoreText = new Label("Đang khôi phục phiên đăng nhập...");
    private final Label modeSubtitleLabel = new Label("Đăng nhập tài khoản ZChat");

    private final TextField usernameInput = new TextField();
    private final PasswordField passwordInput = new PasswordField();
    private final TextField visiblePasswordInput = new TextField();
    private final VBox phoneGroup = new VBox(4);
    private final TextField phoneInput = new TextField();
    private final Button loginTabBtn = new Button("Đăng nhập");
    private final Button registerTabBtn = new Button("Đăng ký");
    private final Button loginBtn = new Button("Đăng nhập");
    private final Button registerBtn = new Button("Tạo tài khoản mới");
    private final Button switchLinkBtn = new Button("Chưa có tài khoản? Đăng ký ngay");
    private final Label errorLabel = new Label();

    private final Label serverStatusLabel = new Label("localhost:8080");
    private final Circle serverDot = new Circle(4.0, Color.web("#94a3b8"));
    private final Popup cardMenuPopup = new Popup();

    private final String targetHost;
    private final int targetPort;
    private boolean registerMode = false;
    private boolean showPassword = false;
    private String detectedRadminIp = "";
    private Actions actionsRef;

    public interface Actions {
        void onLogin(String username, String password, String host, int port);
        void onRegister(String username, String phone, String password, String host, int port);
        void onCancelSessionRestore();
        void onConnectServer(String host, int port);
    }

    public LoginPane(Actions actions, String initialHost, int initialPort) {
        this.actionsRef = actions;
        getStyleClass().add("login-root");
        setAlignment(Pos.CENTER);
        setPadding(new Insets(18));

        this.targetHost = (initialHost == null || initialHost.isBlank()) ? "localhost" : initialHost.strip();
        this.targetPort = initialPort > 0 ? initialPort : 8080;
        cardMenuPopup.setAutoHide(true);

        VBox card = new VBox();
        card.getStyleClass().add("login-card");
        card.setMaxWidth(452);
        card.setPrefWidth(452);
        card.setMaxHeight(Region.USE_PREF_SIZE);

        buildSessionRestoreBox(actions);
        buildLoginForm(actions);

        sessionRestoreBox.setVisible(false);
        sessionRestoreBox.setManaged(false);
        card.getChildren().addAll(sessionRestoreBox, loginFormWrap);
        getChildren().add(card);

        refreshRadminDetection();
    }

    private void buildSessionRestoreBox(Actions actions) {
        sessionRestoreBox.setAlignment(Pos.CENTER);
        sessionRestoreBox.setPadding(new Insets(14, 0, 6, 0));

        Label brand = new Label("ZChat");
        brand.getStyleClass().add("login-title");

        StackPane avatarPulse = new StackPane(ZaloIcons.strokeIcon(ZaloIcons.P_USER, 26, Color.web("#0052CC"), 1.9));
        avatarPulse.setMinSize(60, 60);
        avatarPulse.setMaxSize(60, 60);
        avatarPulse.setStyle("-fx-background-color: #E5EFFA; -fx-background-radius: 9999px; -fx-border-color: #D6DBE1; -fx-border-radius: 9999px; -fx-border-width: 1px;");

        sessionRestoreText.getStyleClass().add("login-subtitle");
        sessionRestoreText.setWrapText(true);
        sessionRestoreText.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);

        Button cancelRestore = new Button("Đăng nhập tài khoản khác / Đổi IP");
        cancelRestore.getStyleClass().add("btn-soft-blue");
        cancelRestore.setMaxWidth(Double.MAX_VALUE);
        cancelRestore.setOnAction(e -> actions.onCancelSessionRestore());

        sessionRestoreBox.getChildren().addAll(brand, avatarPulse, sessionRestoreText, cancelRestore);
    }

    private void buildLoginForm(Actions actions) {
        // Card top utility bar (Hamburger menu left, Server status chip right) - Stitch style
        HBox topRow = new HBox(8);
        topRow.setAlignment(Pos.CENTER_LEFT);

        Button menuBtn = new Button();
        menuBtn.getStyleClass().add("login-menu-btn");
        menuBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_MENU, 18, Color.web("#191B24"), 2.0));
        menuBtn.setTooltip(new Tooltip("Tùy chọn & Radmin VPN"));
        menuBtn.setOnAction(e -> toggleCardMenu(menuBtn));

        Region topSpacer = new Region();
        HBox.setHgrow(topSpacer, Priority.ALWAYS);

        HBox statusChip = new HBox(6, serverDot, serverStatusLabel);
        statusChip.setAlignment(Pos.CENTER);
        statusChip.setPadding(new Insets(4, 10, 4, 10));
        statusChip.setStyle("-fx-background-color: #F4F5F7; -fx-background-radius: 9999px; -fx-border-color: #D6DBE1; -fx-border-radius: 9999px; -fx-border-width: 1px; -fx-cursor: hand;");
        serverStatusLabel.setStyle("-fx-font-size: 11.5px; -fx-font-weight: 500; -fx-text-fill: #5A5E6E;");
        Tooltip.install(statusChip, new Tooltip("Bấm để kết nối lại tới máy chủ hiện tại"));
        statusChip.setOnMouseClicked(e -> {
            if (actions != null) actions.onConnectServer(getHost(), getPort());
        });

        topRow.getChildren().addAll(menuBtn, topSpacer, statusChip);

        // Centered Stitch brand header
        Label brandTitle = new Label("ZChat");
        brandTitle.getStyleClass().add("login-title");
        modeSubtitleLabel.getStyleClass().add("login-subtitle");
        VBox brandBox = new VBox(4, brandTitle, modeSubtitleLabel);
        brandBox.setAlignment(Pos.CENTER);

        // Segmented switch (Đăng nhập | Đăng ký)
        HBox segBar = new HBox(4, loginTabBtn, registerTabBtn);
        segBar.getStyleClass().add("login-seg-wrap");
        loginTabBtn.setMaxWidth(Double.MAX_VALUE);
        registerTabBtn.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(loginTabBtn, Priority.ALWAYS);
        HBox.setHgrow(registerTabBtn, Priority.ALWAYS);
        loginTabBtn.getStyleClass().setAll("button", "login-seg-tab-active");
        registerTabBtn.getStyleClass().setAll("button", "login-seg-tab");
        loginTabBtn.setOnAction(e -> setRegisterMode(false));
        registerTabBtn.setOnAction(e -> setRegisterMode(true));

        // Stitch underline input: Username
        HBox userRow = new HBox(10);
        userRow.setAlignment(Pos.CENTER_LEFT);
        userRow.setStyle("-fx-border-color: transparent transparent #D6DBE1 transparent; -fx-border-width: 0 0 1.2px 0; -fx-padding: 3px 0;");
        Node userIco = ZaloIcons.strokeIcon(ZaloIcons.P_USER, 17, Color.web("#5A5E6E"), 1.9);
        usernameInput.getStyleClass().add("search-field-input");
        usernameInput.setStyle("-fx-font-size: 14px; -fx-padding: 5px 2px;");
        usernameInput.setPromptText("Tên đăng nhập (vd: an, binh, tinh)");
        HBox.setHgrow(usernameInput, Priority.ALWAYS);
        userRow.getChildren().addAll(userIco, usernameInput);
        usernameInput.focusedProperty().addListener((o, a, f) ->
                userRow.setStyle("-fx-border-color: transparent transparent " + (f ? "#0052CC" : "#D6DBE1")
                        + " transparent; -fx-border-width: 0 0 " + (f ? "1.6px" : "1.2px") + " 0; -fx-padding: 3px 0;"));

        // Stitch underline input: Phone (shown in Register mode, matches Stitch +84 design)
        HBox phoneRow = new HBox(10);
        phoneRow.setAlignment(Pos.CENTER_LEFT);
        phoneRow.setStyle("-fx-border-color: transparent transparent #D6DBE1 transparent; -fx-border-width: 0 0 1.2px 0; -fx-padding: 3px 0;");
        HBox prefixBox = new HBox(6, ZaloIcons.vietnamFlagIcon(), new Label("+84"));
        prefixBox.setAlignment(Pos.CENTER_LEFT);
        prefixBox.setPadding(new Insets(0, 8, 0, 0));
        prefixBox.setStyle("-fx-border-color: transparent #D6DBE1 transparent transparent; -fx-border-width: 0 1px 0 0;");
        if (prefixBox.getChildren().get(1) instanceof Label pfxLbl) {
            pfxLbl.setStyle("-fx-font-size: 13.5px; -fx-font-weight: 600; -fx-text-fill: #191B24;");
        }
        phoneInput.getStyleClass().add("search-field-input");
        phoneInput.setStyle("-fx-font-size: 14px; -fx-padding: 5px 2px;");
        phoneInput.setPromptText("Số điện thoại (09xxxxxxxx)");
        HBox.setHgrow(phoneInput, Priority.ALWAYS);
        phoneRow.getChildren().addAll(prefixBox, phoneInput);
        phoneInput.focusedProperty().addListener((o, a, f) ->
                phoneRow.setStyle("-fx-border-color: transparent transparent " + (f ? "#0052CC" : "#D6DBE1")
                        + " transparent; -fx-border-width: 0 0 " + (f ? "1.6px" : "1.2px") + " 0; -fx-padding: 3px 0;"));
        phoneGroup.getChildren().add(phoneRow);
        phoneGroup.setVisible(false);
        phoneGroup.setManaged(false);

        // Stitch underline input: Password with show/hide eye
        HBox passRow = new HBox(10);
        passRow.setAlignment(Pos.CENTER_LEFT);
        passRow.setStyle("-fx-border-color: transparent transparent #D6DBE1 transparent; -fx-border-width: 0 0 1.2px 0; -fx-padding: 3px 0;");
        Node lockIco = ZaloIcons.strokeIcon(ZaloIcons.P_UNLOCK, 17, Color.web("#5A5E6E"), 1.9);

        passwordInput.getStyleClass().add("search-field-input");
        passwordInput.setStyle("-fx-font-size: 14px; -fx-padding: 5px 2px;");
        passwordInput.setPromptText("Mật khẩu");
        visiblePasswordInput.getStyleClass().add("search-field-input");
        visiblePasswordInput.setStyle("-fx-font-size: 14px; -fx-padding: 5px 2px;");
        visiblePasswordInput.setPromptText("Mật khẩu");
        visiblePasswordInput.setVisible(false);
        visiblePasswordInput.setManaged(false);
        visiblePasswordInput.textProperty().bindBidirectional(passwordInput.textProperty());

        StackPane pwdFields = new StackPane(passwordInput, visiblePasswordInput);
        HBox.setHgrow(pwdFields, Priority.ALWAYS);

        Button toggleEyeBtn = new Button();
        toggleEyeBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_EYE, 16, Color.web("#5A5E6E"), 1.9));
        toggleEyeBtn.setTooltip(new Tooltip("Hiện / ẩn mật khẩu"));
        toggleEyeBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 4px;");
        toggleEyeBtn.setOnAction(e -> {
            showPassword = !showPassword;
            passwordInput.setVisible(!showPassword);
            passwordInput.setManaged(!showPassword);
            visiblePasswordInput.setVisible(showPassword);
            visiblePasswordInput.setManaged(showPassword);
        });
        passRow.getChildren().addAll(lockIco, pwdFields, toggleEyeBtn);

        Runnable refreshPassBorder = () -> {
            boolean f = passwordInput.isFocused() || visiblePasswordInput.isFocused();
            passRow.setStyle("-fx-border-color: transparent transparent " + (f ? "#0052CC" : "#D6DBE1")
                    + " transparent; -fx-border-width: 0 0 " + (f ? "1.6px" : "1.2px") + " 0; -fx-padding: 3px 0;");
        };
        passwordInput.focusedProperty().addListener((o, a, f) -> refreshPassBorder.run());
        visiblePasswordInput.focusedProperty().addListener((o, a, f) -> refreshPassBorder.run());

        VBox fieldsCol = new VBox(10, userRow, phoneGroup, passRow);

        // Primary CTA buttons
        loginBtn.getStyleClass().add("btn-primary");
        loginBtn.setMaxWidth(Double.MAX_VALUE);
        loginBtn.setPrefHeight(42);
        loginBtn.setOnAction(e -> submitLogin(actions));

        registerBtn.getStyleClass().add("btn-primary");
        registerBtn.setMaxWidth(Double.MAX_VALUE);
        registerBtn.setPrefHeight(42);
        registerBtn.setVisible(false);
        registerBtn.setManaged(false);
        registerBtn.setOnAction(e -> submitRegister(actions));

        errorLabel.getStyleClass().add("login-error");
        errorLabel.setWrapText(true);
        errorLabel.setAlignment(Pos.CENTER);
        errorLabel.setMaxWidth(Double.MAX_VALUE);
        errorLabel.setMinHeight(14);

        // Subtle footer switch link matching Stitch bottom link + clean demo hint
        switchLinkBtn.getStyleClass().add("btn-link");
        switchLinkBtn.setMaxWidth(Double.MAX_VALUE);
        switchLinkBtn.setOnAction(e -> toggleAuthMode());

        Label demoCaption = new Label("Tài khoản demo trên máy Host: an / binh / tinh · MK: 123456");
        demoCaption.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #727687; -fx-cursor: hand;");
        demoCaption.setTooltip(new Tooltip("Bấm để điền nhanh tài khoản 'an'"));
        demoCaption.setOnMouseClicked(e -> {
            if (registerMode) setRegisterMode(false);
            usernameInput.setText("an");
            passwordInput.setText("123456");
        });
        VBox footerBox = new VBox(3, switchLinkBtn, demoCaption);
        footerBox.setAlignment(Pos.CENTER);

        usernameInput.setOnAction(e -> {
            if (registerMode) phoneInput.requestFocus();
            else (showPassword ? visiblePasswordInput : passwordInput).requestFocus();
        });
        phoneInput.setOnAction(e -> (showPassword ? visiblePasswordInput : passwordInput).requestFocus());
        passwordInput.setOnAction(e -> {
            if (registerMode) submitRegister(actions);
            else submitLogin(actions);
        });
        visiblePasswordInput.setOnAction(e -> {
            if (registerMode) submitRegister(actions);
            else submitLogin(actions);
        });

        loginFormWrap.getChildren().addAll(
                topRow, brandBox, segBar, fieldsCol,
                loginBtn, registerBtn, errorLabel, footerBox
        );
    }

    public void refreshRadminDetection() {
        this.detectedRadminIp = RadminNetworkHelper.detectRadminIp();
    }

    private void toggleCardMenu(Button anchor) {
        if (cardMenuPopup.isShowing()) {
            cardMenuPopup.hide();
            return;
        }
        if (anchor.getScene() == null || anchor.getScene().getWindow() == null) return;

        VBox menu = new VBox(2);
        menu.getStyleClass().add("popover-card");
        menu.setPrefWidth(245);

        Button switchItem = new Button(registerMode ? "Đăng nhập tài khoản" : "Tạo tài khoản mới");
        switchItem.getStyleClass().add("popover-item");
        switchItem.setMaxWidth(Double.MAX_VALUE);
        switchItem.setOnAction(e -> {
            cardMenuPopup.hide();
            toggleAuthMode();
        });

        Button copyIpItem = new Button(detectedRadminIp != null && !detectedRadminIp.isBlank()
                ? "Copy IP Radmin (" + detectedRadminIp + ")"
                : "Làm mới IP Radmin VPN");
        copyIpItem.getStyleClass().add("popover-item");
        copyIpItem.setMaxWidth(Double.MAX_VALUE);
        copyIpItem.setOnAction(e -> {
            cardMenuPopup.hide();
            refreshRadminDetection();
            if (detectedRadminIp != null && !detectedRadminIp.isBlank()) {
                ClipboardContent cc = new ClipboardContent();
                cc.putString(detectedRadminIp);
                Clipboard.getSystemClipboard().setContent(cc);
                setServerIndicator(true, "Đã copy IP: " + detectedRadminIp);
            }
        });

        Button firewallItem = new Button("Mở Windows Firewall (Host)");
        firewallItem.getStyleClass().add("popover-item");
        firewallItem.setMaxWidth(Double.MAX_VALUE);
        firewallItem.setOnAction(e -> {
            cardMenuPopup.hide();
            java.util.concurrent.CompletableFuture.runAsync(
                    () -> RadminNetworkHelper.launchFirewallRuleInstaller(targetPort));
        });

        Button demoItem = new Button("Điền tài khoản demo (an)");
        demoItem.getStyleClass().add("popover-item");
        demoItem.setMaxWidth(Double.MAX_VALUE);
        demoItem.setOnAction(e -> {
            cardMenuPopup.hide();
            setRegisterMode(false);
            usernameInput.setText("an");
            passwordInput.setText("123456");
        });

        menu.getChildren().addAll(switchItem, copyIpItem, firewallItem, demoItem);
        cardMenuPopup.getContent().setAll(menu);
        Bounds b = anchor.localToScreen(anchor.getBoundsInLocal());
        if (b != null) {
            cardMenuPopup.show(anchor.getScene().getWindow(), b.getMinX(), b.getMaxY() + 4);
        }
    }

    private void submitLogin(Actions actions) {
        actions.onLogin(usernameInput.getText().trim(), passwordInput.getText(), getHost(), getPort());
    }

    private void submitRegister(Actions actions) {
        actions.onRegister(usernameInput.getText().trim(), phoneInput.getText().trim(), passwordInput.getText(), getHost(), getPort());
    }

    public void setRegisterMode(boolean register) {
        this.registerMode = register;
        loginTabBtn.getStyleClass().setAll("button", register ? "login-seg-tab" : "login-seg-tab-active");
        registerTabBtn.getStyleClass().setAll("button", register ? "login-seg-tab-active" : "login-seg-tab");
        modeSubtitleLabel.setText(register ? "Tạo tài khoản ZChat mới" : "Đăng nhập tài khoản ZChat");
        switchLinkBtn.setText(register ? "Đã có tài khoản? Đăng nhập ngay" : "Chưa có tài khoản? Đăng ký ngay");
        phoneGroup.setVisible(register);
        phoneGroup.setManaged(register);
        loginBtn.setVisible(!register);
        loginBtn.setManaged(!register);
        registerBtn.setVisible(register);
        registerBtn.setManaged(register);
        errorLabel.setText("");
    }

    public boolean isRegisterMode() {
        return registerMode;
    }

    public void toggleAuthMode() {
        setRegisterMode(!registerMode);
    }

    public void showSessionRestoreMode(String savedUser) {
        sessionRestoreText.setText(savedUser != null && !savedUser.isBlank()
                ? "Đang khôi phục phiên (" + savedUser + ")..."
                : "Đang khôi phục phiên đăng nhập...");
        sessionRestoreBox.setVisible(true);
        sessionRestoreBox.setManaged(true);
        loginFormWrap.setVisible(false);
        loginFormWrap.setManaged(false);
    }

    public void showLoginFormMode() {
        sessionRestoreBox.setVisible(false);
        sessionRestoreBox.setManaged(false);
        loginFormWrap.setVisible(true);
        loginFormWrap.setManaged(true);
        refreshRadminDetection();
    }

    public void setLoginBusy(boolean busy, String text) {
        loginBtn.setDisable(busy);
        loginBtn.setText(text);
    }

    public void setRegisterBusy(boolean busy, String text) {
        registerBtn.setDisable(busy);
        registerBtn.setText(text);
    }

    public void setError(String msg) {
        errorLabel.setText(msg == null ? "" : msg);
    }

    public void clearPassword() {
        passwordInput.clear();
    }

    public void setServerIndicator(boolean ok, String text) {
        serverDot.setFill(ok ? Color.web("#1F9D55") : Color.web("#F5A623"));
        if (text != null && !text.isBlank()) {
            serverStatusLabel.setText(text);
        } else {
            serverStatusLabel.setText(getHost() + ":" + getPort());
        }
    }

    public String getHost() {
        return targetHost;
    }

    public int getPort() {
        return targetPort;
    }
}
