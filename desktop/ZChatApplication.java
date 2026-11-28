package desktop;

import desktop.net.LocalServerHost;
import desktop.net.ZChatNetworkClient;
import desktop.state.AppState;
import desktop.state.ClientPreferencesStore;
import desktop.ui.ToastManager;
import desktop.ui.modals.ModalSupport;
import javafx.application.Application;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;

import java.net.URL;

/**
 * Ứng dụng JavaFX chính của ZChat Desktop — giữ nguyên bố cục 3 cột chuẩn Zalo PC
 * (Thanh điều hướng trái #005ae0 | Danh sách hội thoại / danh bạ | Vùng chat / danh bạ + Bảng phải).
 */
public class ZChatApplication extends Application {
    private ZChatController controller;

    @Override
    public void start(Stage primaryStage) {
        Parameters params = getParameters();
        String explicitProfile = null;
        String overrideHost = null;
        int overridePort = -1;
        boolean autoStartServer = true;

        for (String arg : params.getRaw()) {
            if (arg.startsWith("--profile=")) {
                explicitProfile = arg.substring("--profile=".length()).strip();
            } else if (arg.startsWith("--host=")) {
                overrideHost = arg.substring("--host=".length()).strip();
            } else if (arg.startsWith("--port=")) {
                try {
                    overridePort = Integer.parseInt(arg.substring("--port=".length()).strip());
                } catch (NumberFormatException ignored) {}
            } else if ("--no-auto-server".equalsIgnoreCase(arg)) {
                autoStartServer = false;
            }
        }

        AppState state = new AppState();
        ClientPreferencesStore prefs = new ClientPreferencesStore(explicitProfile);
        prefs.load();

        String initialHost = (overrideHost != null && !overrideHost.isBlank()) ? overrideHost : prefs.getLastHost();
        int initialPort = overridePort > 0 ? overridePort : prefs.getLastPort();

        ZChatNetworkClient net = new ZChatNetworkClient();
        LocalServerHost localServer = new LocalServerHost();
        ModalSupport modals = new ModalSupport();
        ToastManager toasts = new ToastManager();

        HBox chatShell = new HBox();
        chatShell.setFillHeight(true);
        chatShell.setVisible(false);
        chatShell.setManaged(false);

        StackPane rootStack = new StackPane();

        Runnable showLogin = () -> {
            chatShell.setVisible(false);
            chatShell.setManaged(false);
            if (controller != null) {
                controller.getLoginPane().setVisible(true);
                controller.getLoginPane().setManaged(true);
            }
        };

        Runnable showChat = () -> {
            if (controller != null) {
                controller.getLoginPane().setVisible(false);
                controller.getLoginPane().setManaged(false);
            }
            chatShell.setVisible(true);
            chatShell.setManaged(true);
        };

        this.controller = new ZChatController(
                primaryStage, state, net, prefs, localServer, modals, toasts,
                autoStartServer, initialHost, initialPort, showLogin, showChat
        );

        StackPane centerStack = new StackPane(controller.getChatArea(), controller.getContactsView());
        HBox.setHgrow(centerStack, Priority.ALWAYS);
        controller.getContactsView().setVisible(false);
        controller.getContactsView().setManaged(false);
        controller.getRightPanel().setVisible(false);
        controller.getRightPanel().setManaged(false);

        chatShell.getChildren().addAll(
                controller.getLeftSidebar(),
                controller.getConvList(),
                centerStack,
                controller.getRightPanel()
        );

        StackPane.setAlignment(toasts.getContainer(), Pos.TOP_CENTER);
        toasts.getContainer().setPickOnBounds(false);
        toasts.getContainer().setMouseTransparent(true);

        rootStack.getChildren().addAll(
                controller.getLoginPane(),
                chatShell,
                modals.getModalHost(),
                controller.getMediaViewer(),
                toasts.getContainer()
        );

        Scene scene = new Scene(rootStack, 1280, 820);
        URL cssUrl = getClass().getResource("/desktop/zchat-desktop.css");
        if (cssUrl != null) {
            scene.getStylesheets().add(cssUrl.toExternalForm());
        }

        scene.addEventFilter(KeyEvent.KEY_PRESSED, ev -> {
            if (ev.getCode() == KeyCode.ESCAPE) {
                controller.handleEscapeKey();
                ev.consume();
            } else if (controller.getMediaViewer().isVisible()) {
                if (ev.getCode() == KeyCode.LEFT) {
                    controller.getMediaViewer().step(-1);
                    ev.consume();
                } else if (ev.getCode() == KeyCode.RIGHT) {
                    controller.getMediaViewer().step(1);
                    ev.consume();
                }
            }
        });

        primaryStage.setTitle("ZChat Desktop");
        primaryStage.setMinWidth(900);
        primaryStage.setMinHeight(620);
        primaryStage.setScene(scene);
        primaryStage.setOnCloseRequest(e -> controller.shutdown());
        primaryStage.show();

        controller.start();
    }

    @Override
    public void stop() {
        if (controller != null) {
            controller.shutdown();
        }
    }
}
