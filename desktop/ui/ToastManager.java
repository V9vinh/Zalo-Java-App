package desktop.ui;

import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;

/**
 * Hiển thị thông báo nổi (Toast) phía trên chính giữa màn hình giống #toast-container của bản web.
 */
public class ToastManager {
    private final VBox container = new VBox(8);

    public ToastManager() {
        container.setAlignment(Pos.TOP_CENTER);
        container.setPickOnBounds(false);
        container.setMouseTransparent(true);
        container.setPadding(new Insets(18, 16, 0, 16));
        StackPane.setAlignment(container, Pos.TOP_CENTER);
    }

    public VBox getContainer() {
        return container;
    }

    public void show(String message, String type) {
        if (message == null || message.isBlank()) return;
        String t = type == null ? "info" : type;

        HBox toast = new HBox(10);
        toast.setAlignment(Pos.CENTER_LEFT);
        toast.setMaxWidth(360);
        toast.setMinWidth(230);
        toast.getStyleClass().addAll("toast-box", switch (t) {
            case "success" -> "toast-success";
            case "error" -> "toast-error";
            default -> "toast-info";
        });

        Color icoColor = switch (t) {
            case "success" -> Color.web("#1f9d55");
            case "error" -> Color.web("#e53935");
            default -> Color.web("#0866d6");
        };
        String path = switch (t) {
            case "success" -> ZaloIcons.P_CHECK_CIRCLE;
            case "error" -> ZaloIcons.P_X_CIRCLE;
            default -> ZaloIcons.P_INFO;
        };
        Node ico = ZaloIcons.strokeIcon(path, 19, icoColor, 2.2);

        Label lbl = new Label(message);
        lbl.setWrapText(true);
        lbl.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: #081c36;");

        toast.getChildren().addAll(ico, lbl);
        container.getChildren().add(toast);

        PauseTransition hold = new PauseTransition(Duration.seconds(3.3));
        hold.setOnFinished(ev -> {
            FadeTransition fade = new FadeTransition(Duration.millis(280), toast);
            fade.setFromValue(1.0);
            fade.setToValue(0.0);
            fade.setOnFinished(e2 -> container.getChildren().remove(toast));
            fade.play();
        });
        hold.play();
    }
}
