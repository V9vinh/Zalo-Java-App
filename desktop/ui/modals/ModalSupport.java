package desktop.ui.modals;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;

import java.util.Optional;

/**
 * Lớp phủ Modal chuẩn giống .modal-overlay / .modal-box trong static/index.html.
 */
public class ModalSupport {
    private final StackPane modalHost = new StackPane();

    public ModalSupport() {
        modalHost.setVisible(false);
        modalHost.setManaged(false);
        modalHost.setPickOnBounds(true);
    }

    public StackPane getModalHost() {
        return modalHost;
    }

    public boolean isShowing() {
        return modalHost.isVisible() && !modalHost.getChildren().isEmpty();
    }

    public void closeAll() {
        modalHost.getChildren().clear();
        modalHost.setVisible(false);
        modalHost.setManaged(false);
    }

    public void closeTop() {
        if (modalHost.getChildren().isEmpty()) {
            closeAll();
            return;
        }
        modalHost.getChildren().remove(modalHost.getChildren().size() - 1);
        if (modalHost.getChildren().isEmpty()) {
            modalHost.setVisible(false);
            modalHost.setManaged(false);
        }
    }

    public StackPane showDialog(String title, Node bodyContent, Node footerContent, double width, double maxHeight) {
        return showCustomHeaderDialog(title, null, bodyContent, footerContent, width, maxHeight);
    }

    public StackPane showCustomHeaderDialog(String title, Node leftHeaderBtn, Node bodyContent, Node footerContent,
                                            double width, double maxHeight) {
        StackPane backdrop = new StackPane();
        backdrop.getStyleClass().add("modal-backdrop");
        backdrop.setAlignment(Pos.CENTER);
        backdrop.setPadding(new Insets(18));

        VBox card = new VBox();
        card.getStyleClass().add("modal-card");
        card.setMaxWidth(width);
        card.setPrefWidth(width);
        card.setMaxHeight(maxHeight);

        HBox hdr = new HBox(10);
        hdr.getStyleClass().add("modal-hdr");
        hdr.setAlignment(Pos.CENTER_LEFT);
        if (leftHeaderBtn != null) hdr.getChildren().add(leftHeaderBtn);
        Label titleLbl = new Label(title);
        titleLbl.setStyle("-fx-font-size: 16px; -fx-font-weight: 700; -fx-text-fill: #191B24;");
        HBox.setHgrow(titleLbl, Priority.ALWAYS);
        Button closeBtn = new Button("×");
        closeBtn.setStyle("-fx-background-color: transparent; -fx-font-size: 22px; -fx-text-fill: #5A5E6E; -fx-cursor: hand; -fx-padding: 0 6px;");
        closeBtn.setOnAction(e -> closeLayer(backdrop));
        hdr.getChildren().addAll(titleLbl, closeBtn);

        ScrollPane bodyScroll = new ScrollPane(bodyContent);
        bodyScroll.setFitToWidth(true);
        bodyScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(bodyScroll, Priority.ALWAYS);

        card.getChildren().addAll(hdr, bodyScroll);
        if (footerContent != null) {
            HBox footer = new HBox(10);
            footer.setAlignment(Pos.CENTER_RIGHT);
            footer.setPadding(new Insets(12, 20, 16, 20));
            footer.setStyle("-fx-border-color: #D6DBE1; -fx-border-width: 1px 0 0 0;");
            if (footerContent instanceof Pane p) {
                footer.getChildren().addAll(p.getChildren());
            } else {
                footer.getChildren().add(footerContent);
            }
            card.getChildren().add(footer);
        }

        backdrop.getChildren().add(card);
        backdrop.setOnMouseClicked(e -> {
            if (e.getTarget() == backdrop) closeLayer(backdrop);
        });

        modalHost.getChildren().add(backdrop);
        modalHost.setVisible(true);
        modalHost.setManaged(true);
        return backdrop;
    }

    public void showNodeOverlay(Node overlayNode) {
        modalHost.getChildren().add(overlayNode);
        modalHost.setVisible(true);
        modalHost.setManaged(true);
    }

    public void closeLayer(Node layer) {
        modalHost.getChildren().remove(layer);
        if (modalHost.getChildren().isEmpty()) {
            modalHost.setVisible(false);
            modalHost.setManaged(false);
        }
    }

    public static boolean confirm(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        ButtonType ok = new ButtonType("Xác nhận", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType("Hủy", ButtonBar.ButtonData.CANCEL_CLOSE);
        alert.getButtonTypes().setAll(cancel, ok);
        Optional<ButtonType> res = alert.showAndWait();
        return res.isPresent() && res.get() == ok;
    }
}
