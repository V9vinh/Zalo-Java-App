package desktop.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

/**
 * Màn hình Đăng nhập / Đăng ký / Khôi phục phiên (#login-screen & #session-restore-box).
 */
public class LoginPane extends StackPane {
    private final VBox sessionRestoreBox = new VBox(16);
    private final VBox loginFormWrap = new VBox(14);
    private final Label sessionRestoreText = new Label("Đang khôi phục phiên đăng nhập...");

    private final TextField usernameInput = new TextField();
    private final PasswordField passwordInput = new PasswordField();
    private final VBox phoneGroup = new VBox(6);
    private final TextField phoneInput = new TextField();
    private final Button loginBtn = new Button("Đăng nhập");
    private final Button registerBtn = new Button("Tạo tài khoản mới");
    private final Button toggleAuthBtn = new Button("Chưa có tài khoản? Đăng ký");
    private final Label errorLabel = new Label();

    private final TextField hostInput = new TextField("localhost");
    private final TextField portInput = new TextField("8080");
    private final Label serverStatusLabel = new Label("Kết nối mặc định: localhost:8080");
    private final Circle serverDot = new Circle(4.5, Color.web("#94a3b8"));

    private boolean registerMode = false;

    public interface Actions {
        void onLogin(String username, String password, String host, int port);
        void onRegister(String username, String phone, String password, String host, int port);
        void onCancelSessionRestore();
    }

    public LoginPane(Actions actions, String initialHost, int initialPort) {
        getStyleClass().add("login-root");
        setAlignment(Pos.CENTER);

        hostInput.setText(initialHost == null || initialHost.isBlank() ? "localhost" : initialHost);
        portInput.setText(String.valueOf(initialPort > 0 ? initialPort : 8080));

        VBox card = new VBox();
        card.getStyleClass().add("login-card");
        card.setMaxWidth(410);
        card.setPrefWidth(410);
        card.setMaxHeight(Region.USE_PREF_SIZE);

        buildSessionRestoreBox(actions);
        buildLoginForm(actions);

        sessionRestoreBox.setVisible(false);
        sessionRestoreBox.setManaged(false);
        card.getChildren().addAll(sessionRestoreBox, loginFormWrap);
        getChildren().add(card);
    }

    private VBox buildBrandHeader(String subtitleText) {
        StackPane logoWrap = new StackPane();
        logoWrap.getStyleClass().add("login-logo-box");
        logoWrap.getChildren().add(ZaloIcons.createLogoBubbleIcon(36, Color.WHITE));

        Label title = new Label("ZChat");
        title.getStyleClass().add("login-title");
        Label sub = new Label(subtitleText);
        sub.getStyleClass().add("login-subtitle");

        VBox header = new VBox(8, logoWrap, title, sub);
        header.setAlignment(Pos.CENTER);
        VBox.setMargin(header, new Insets(0, 0, 14, 0));
        return header;
    }

    private void buildSessionRestoreBox(Actions actions) {
        sessionRestoreBox.setAlignment(Pos.CENTER);
        VBox hdr = buildBrandHeader("");
        hdr.getChildren().remove(2); // bỏ subtitle mặc định, dùng sessionRestoreText
        sessionRestoreText.getStyleClass().add("login-subtitle");
        hdr.getChildren().add(sessionRestoreText);

        Button cancelRestore = new Button("Đăng nhập tài khoản khác");
        cancelRestore.getStyleClass().add("btn-cancel");
        cancelRestore.setMaxWidth(Double.MAX_VALUE);
        cancelRestore.setOnAction(e -> actions.onCancelSessionRestore());

        sessionRestoreBox.getChildren().addAll(hdr, cancelRestore);
    }

    private void buildLoginForm(Actions actions) {
        VBox hdr = buildBrandHeader("Nhắn tin bảo mật – Nhanh chóng – Tin cậy");

        Label uLbl = new Label("TÊN ĐĂNG NHẬP");
        uLbl.getStyleClass().add("form-label");
        usernameInput.getStyleClass().add("z-input");
        usernameInput.setPromptText("Nhập username...");
        VBox uGroup = new VBox(6, uLbl, usernameInput);

        Label pLbl = new Label("MẬT KHẨU");
        pLbl.getStyleClass().add("form-label");
        passwordInput.getStyleClass().add("z-input");
        passwordInput.setPromptText("••••••••");
        VBox pGroup = new VBox(6, pLbl, passwordInput);

        Label phLbl = new Label("SỐ ĐIỆN THOẠI");
        phLbl.getStyleClass().add("form-label");
        phoneInput.getStyleClass().add("z-input");
        phoneInput.setPromptText("09xxxxxxxx");
        phoneGroup.getChildren().addAll(phLbl, phoneInput);
        phoneGroup.setVisible(false);
        phoneGroup.setManaged(false);

        loginBtn.getStyleClass().add("btn-primary");
        loginBtn.setMaxWidth(Double.MAX_VALUE);
        loginBtn.setPrefHeight(44);
        loginBtn.setOnAction(e -> submitLogin(actions));

        registerBtn.getStyleClass().add("btn-soft-blue");
        registerBtn.setMaxWidth(Double.MAX_VALUE);
        registerBtn.setPrefHeight(44);
        registerBtn.setVisible(false);
        registerBtn.setManaged(false);
        registerBtn.setOnAction(e -> submitRegister(actions));

        toggleAuthBtn.getStyleClass().add("btn-link");
        toggleAuthBtn.setMaxWidth(Double.MAX_VALUE);
        toggleAuthBtn.setOnAction(e -> toggleAuthMode());

        errorLabel.getStyleClass().add("login-error");
        errorLabel.setWrapText(true);
        errorLabel.setAlignment(Pos.CENTER);
        errorLabel.setMaxWidth(Double.MAX_VALUE);
        errorLabel.setMinHeight(18);

        VBox hintBox = new VBox(3);
        hintBox.getStyleClass().add("login-hint");
        Label hintTitle = new Label("Tài khoản demo:");
        hintTitle.setStyle("-fx-font-size: 12px; -fx-font-weight: 700; -fx-text-fill: #0054cc;");
        Label hintBody = new Label("an / binh / tinh — mật khẩu: 123456");
        hintBody.setStyle("-fx-font-size: 12px; -fx-text-fill: #0054cc;");
        hintBox.getChildren().addAll(hintTitle, hintBody);

        // Server host/port row (nhỏ gọn, mặc định localhost:8080)
        TitledPane serverPane = new TitledPane();
        serverPane.setExpanded(false);
        serverPane.setStyle("-fx-background-color: transparent; -fx-font-size: 12px;");
        HBox statusGraphic = new HBox(6, serverDot, serverStatusLabel);
        statusGraphic.setAlignment(Pos.CENTER_LEFT);
        serverStatusLabel.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #64748b;");
        serverPane.setGraphic(statusGraphic);

        HBox serverRow = new HBox(8);
        serverRow.setAlignment(Pos.CENTER_LEFT);
        hostInput.getStyleClass().add("z-input");
        hostInput.setPrefWidth(210);
        hostInput.setStyle("-fx-padding: 6px 10px; -fx-font-size: 12.5px;");
        portInput.getStyleClass().add("z-input");
        portInput.setPrefWidth(80);
        portInput.setStyle("-fx-padding: 6px 10px; -fx-font-size: 12.5px;");
        hostInput.textProperty().addListener((o, a, b) -> updateServerStatusText());
        portInput.textProperty().addListener((o, a, b) -> updateServerStatusText());
        serverRow.getChildren().addAll(new Label("Host:"), hostInput, new Label("Port:"), portInput);
        serverPane.setContent(serverRow);

        usernameInput.setOnAction(e -> passwordInput.requestFocus());
        passwordInput.setOnAction(e -> {
            if (registerMode) phoneInput.requestFocus();
            else submitLogin(actions);
        });
        phoneInput.setOnAction(e -> submitRegister(actions));

        loginFormWrap.getChildren().addAll(
                hdr, uGroup, pGroup, phoneGroup,
                loginBtn, registerBtn, toggleAuthBtn, errorLabel, hintBox, serverPane
        );
    }

    private void updateServerStatusText() {
        serverStatusLabel.setText("Máy chủ: " + getHost() + ":" + getPort());
    }

    private void submitLogin(Actions actions) {
        actions.onLogin(usernameInput.getText().trim(), passwordInput.getText(), getHost(), getPort());
    }

    private void submitRegister(Actions actions) {
        actions.onRegister(usernameInput.getText().trim(), phoneInput.getText().trim(), passwordInput.getText(), getHost(), getPort());
    }

    public void toggleAuthMode() {
        registerMode = !registerMode;
        phoneGroup.setVisible(registerMode);
        phoneGroup.setManaged(registerMode);
        loginBtn.setVisible(!registerMode);
        loginBtn.setManaged(!registerMode);
        registerBtn.setVisible(registerMode);
        registerBtn.setManaged(registerMode);
        toggleAuthBtn.setText(registerMode ? "Đã có tài khoản? Đăng nhập" : "Chưa có tài khoản? Đăng ký");
        errorLabel.setText("");
    }

    public void showSessionRestoreMode(String savedUser) {
        sessionRestoreText.setText(savedUser != null && !savedUser.isBlank()
                ? "Đang khôi phục phiên đăng nhập (" + savedUser + ")..."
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
        serverDot.setFill(ok ? Color.web("#2ecc71") : Color.web("#f59e0b"));
        serverStatusLabel.setText(text);
    }

    public String getHost() {
        String h = hostInput.getText() == null ? "" : hostInput.getText().trim();
        return h.isEmpty() ? "localhost" : h;
    }

    public int getPort() {
        try {
            int p = Integer.parseInt(portInput.getText().trim());
            return p > 0 && p <= 65535 ? p : 8080;
        } catch (Exception e) {
            return 8080;
        }
    }

    public boolean isRegisterMode() {
        return registerMode;
    }
}
