package desktop.ui.modals;

import desktop.net.ZChatNetworkClient;
import desktop.state.Models;
import desktop.state.Models.MediaItem;
import desktop.ui.ZaloIcons;
import desktop.util.LocalMediaTranscoder;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.control.*;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.*;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

import java.awt.Desktop;
import java.nio.file.Path;
import java.util.*;

/**
 * Trình xem Ảnh / Video toàn màn hình chuẩn Zalo PC:
 * - Thanh tiêu đề trên cùng, khu vực xem ảnh/video (Zoom, Xoay 90°, nút ^ / v)
 * - Dải thumbnail bên phải gom theo ngày (ẩn/hiện được)
 * - Thanh công cụ dưới: Người gửi + Giờ | Tải xuống / Lưu / Xoay / Zoom | Toggle sidebar / Thêm
 */
public class MediaViewerOverlay extends StackPane {
    private final ZChatNetworkClient net;
    private final Actions actions;

    private final Label titleLbl = new Label("Xem ảnh & Video");
    private final Button prevBtn = new Button();
    private final Button nextBtn = new Button();
    private final StackPane mediaStage = new StackPane();

    private final ScrollPane filmstripScroll = new ScrollPane();
    private final VBox filmstripBox = new VBox(8);
    private final List<StackPane> thumbWrappers = new ArrayList<>();

    private final StackPane senderAvatarBadge = new StackPane();
    private final Label senderAvatarLbl = new Label("Z");
    private final Label senderNameLbl = new Label("");
    private final Label senderTimeLbl = new Label("");
    private final Button zoomInBtn = viewerBarBtn("M11 3a8 8 0 1 0 0 16 8 8 0 0 0 0-16z M21 21l-4.35-4.35 M11 8v6 M8 11h6", "Phóng to");
    private final Button zoomOutBtn = viewerBarBtn("M11 3a8 8 0 1 0 0 16 8 8 0 0 0 0-16z M21 21l-4.35-4.35 M8 11h6", "Thu nhỏ");
    private final Button rotateBtn = viewerBarBtn("M21 12a9 9 0 1 1-2.64-6.36 M21 3v6h-6", "Xoay ảnh 90°");
    private final Button sidebarToggleBtn = viewerBarBtn("M3 3h18v18H3z M15 3v18", "Ẩn / Hiện danh sách ảnh");

    private List<MediaItem> mediaList = List.of();
    private int currentIndex = 0;
    private double currentZoom = 1.0;
    private double currentRotation = 0.0;
    private boolean filmstripVisible = true;
    private ImageView activeImageView;
    private MediaPlayer activeVideoPlayer;
    private int renderGeneration = 0;

    public interface Actions {
        void onSaveMedia(MediaItem item);
        void onSaveAsMedia(MediaItem item);
        void onOpenExternalMedia(MediaItem item);
        void onToast(String text, String type);
    }

    public MediaViewerOverlay(ZChatNetworkClient net, Actions actions) {
        this.net = net;
        this.actions = actions;

        setVisible(false);
        setManaged(false);
        setStyle("-fx-background-color: rgba(12, 15, 20, 0.90);");
        setPadding(new Insets(18, 28, 18, 28));

        VBox windowShell = new VBox();
        windowShell.setMaxSize(1280, 820);
        windowShell.setStyle("-fx-background-color: #16191e; -fx-background-radius: 6px; -fx-border-color: #2f3540; -fx-border-radius: 6px; -fx-border-width: 1px;");

        // 1. Top title bar
        HBox topBar = new HBox(8);
        topBar.setAlignment(Pos.CENTER);
        topBar.setMinHeight(38);
        topBar.setMaxHeight(38);
        topBar.setPadding(new Insets(0, 10, 0, 14));
        topBar.setStyle("-fx-background-color: #1f2329; -fx-background-radius: 6px 6px 0 0; -fx-border-color: #2d333b; -fx-border-width: 0 0 1px 0;");

        Region topLeftSp = new Region();
        topLeftSp.setPrefWidth(68);
        HBox.setHgrow(topLeftSp, Priority.ALWAYS);
        titleLbl.setStyle("-fx-text-fill: #f1f5f9; -fx-font-size: 13.5px; -fx-font-weight: 700;");
        Region topRightSp = new Region();
        HBox.setHgrow(topRightSp, Priority.ALWAYS);

        Button fsBtn = topWindowBtn("M4 8V4h4 M16 4h4v4 M20 16v4h-4 M8 20H4v-4", "Toàn màn hình");
        fsBtn.setOnAction(e -> {
            if (getScene() != null && getScene().getWindow() instanceof javafx.stage.Stage st) {
                st.setFullScreen(!st.isFullScreen());
            }
        });
        Button closeBtn = new Button("×");
        closeBtn.setMinSize(30, 28);
        closeBtn.setPrefSize(30, 28);
        closeBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: #cbd5e1; -fx-font-size: 18px; -fx-cursor: hand; -fx-padding: 0;");
        closeBtn.setOnAction(e -> close());
        topBar.getChildren().addAll(topLeftSp, titleLbl, topRightSp, fsBtn, closeBtn);

        // 2. Main center canvas + Up/Down chevrons + Right filmstrip
        mediaStage.setStyle("-fx-background-color: #16191e;");
        Rectangle stageClip = new Rectangle();
        stageClip.widthProperty().bind(mediaStage.widthProperty());
        stageClip.heightProperty().bind(mediaStage.heightProperty());
        mediaStage.setClip(stageClip);

        prevBtn.setMinSize(34, 34);
        prevBtn.setMaxSize(34, 34);
        prevBtn.setStyle("-fx-background-color: rgba(44,49,58,0.92); -fx-background-radius: 999px; -fx-cursor: hand; -fx-padding: 0;");
        prevBtn.setGraphic(ZaloIcons.strokeIcon("M18 15l-6-6-6 6", 17, Color.WHITE, 2.2));
        prevBtn.setTooltip(new Tooltip("Ảnh trước (↑ / ←)"));
        prevBtn.setOnAction(e -> step(-1));

        nextBtn.setMinSize(34, 34);
        nextBtn.setMaxSize(34, 34);
        nextBtn.setStyle("-fx-background-color: rgba(44,49,58,0.92); -fx-background-radius: 999px; -fx-cursor: hand; -fx-padding: 0;");
        nextBtn.setGraphic(ZaloIcons.strokeIcon("M6 9l6 6 6-6", 17, Color.WHITE, 2.2));
        nextBtn.setTooltip(new Tooltip("Ảnh tiếp theo (↓ / →)"));
        nextBtn.setOnAction(e -> step(1));

        VBox navCol = new VBox(12, prevBtn, nextBtn);
        navCol.setAlignment(Pos.CENTER);
        navCol.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);

        StackPane centerPane = new StackPane(mediaStage, navCol);
        StackPane.setAlignment(navCol, Pos.CENTER_RIGHT);
        StackPane.setMargin(navCol, new Insets(0, 14, 0, 0));
        HBox.setHgrow(centerPane, Priority.ALWAYS);

        mediaStage.setOnScroll(e -> {
            if (activeImageView != null) {
                e.consume();
                adjustZoom(e.getDeltaY() > 0 ? 0.2 : -0.2);
            }
        });

        // Right vertical thumbnail filmstrip grouped by day
        filmstripBox.setPadding(new Insets(10, 10, 12, 10));
        filmstripBox.setAlignment(Pos.TOP_CENTER);
        filmstripBox.setStyle("-fx-background-color: #1e2228;");
        filmstripScroll.setContent(filmstripBox);
        filmstripScroll.setFitToWidth(true);
        filmstripScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        filmstripScroll.setMinWidth(104);
        filmstripScroll.setPrefWidth(104);
        filmstripScroll.setMaxWidth(104);
        filmstripScroll.setStyle("-fx-background-color: #1e2228; -fx-background: #1e2228; -fx-border-color: #2d333b; -fx-border-width: 0 0 0 1px;");

        HBox middleRow = new HBox(centerPane, filmstripScroll);
        VBox.setVgrow(middleRow, Priority.ALWAYS);

        // 3. Bottom bar
        HBox bottomBar = new HBox(12);
        bottomBar.setAlignment(Pos.CENTER_LEFT);
        bottomBar.setMinHeight(54);
        bottomBar.setMaxHeight(54);
        bottomBar.setPadding(new Insets(0, 16, 0, 14));
        bottomBar.setStyle("-fx-background-color: #1f2329; -fx-background-radius: 0 0 6px 6px; -fx-border-color: #2d333b; -fx-border-width: 1px 0 0 0;");

        senderAvatarBadge.setMinSize(32, 32);
        senderAvatarBadge.setPrefSize(32, 32);
        senderAvatarBadge.setMaxSize(32, 32);
        senderAvatarBadge.setStyle("-fx-background-color: #0068ff; -fx-background-radius: 999px;");
        senderAvatarLbl.setStyle("-fx-text-fill: #ffffff; -fx-font-size: 13px; -fx-font-weight: 700;");
        senderAvatarBadge.getChildren().add(senderAvatarLbl);

        senderNameLbl.setStyle("-fx-text-fill: #f1f5f9; -fx-font-size: 13px; -fx-font-weight: 700;");
        senderTimeLbl.setStyle("-fx-text-fill: #94a3b8; -fx-font-size: 11.5px;");
        VBox senderCol = new VBox(1, senderNameLbl, senderTimeLbl);
        senderCol.setAlignment(Pos.CENTER_LEFT);
        HBox senderMeta = new HBox(9, senderAvatarBadge, senderCol);
        senderMeta.setAlignment(Pos.CENTER_LEFT);
        senderMeta.setMinWidth(180);

        Button dlBtn = viewerBarBtn(ZaloIcons.P_DOWNLOAD, "Tải về Downloads");
        dlBtn.setOnAction(e -> {
            if (currentIndex >= 0 && currentIndex < mediaList.size()) actions.onSaveMedia(mediaList.get(currentIndex));
        });
        Button saveAsBtn = viewerBarBtn(ZaloIcons.P_FOLDER_SAVE, "Lưu vào thư mục khác...");
        saveAsBtn.setOnAction(e -> {
            if (currentIndex >= 0 && currentIndex < mediaList.size()) actions.onSaveAsMedia(mediaList.get(currentIndex));
        });
        rotateBtn.setOnAction(e -> rotateCurrentImage());
        zoomInBtn.setOnAction(e -> adjustZoom(0.25));
        zoomOutBtn.setOnAction(e -> adjustZoom(-0.25));

        HBox centerTools = new HBox(6, dlBtn, saveAsBtn, barSep(), rotateBtn, barSep(), zoomInBtn, zoomOutBtn);
        centerTools.setAlignment(Pos.CENTER);

        sidebarToggleBtn.setOnAction(e -> toggleFilmstrip());
        Button moreBtn = viewerBarBtn(ZaloIcons.P_DOTS_FILL, "Thêm tùy chọn");
        moreBtn.setGraphic(ZaloIcons.fillIcon(ZaloIcons.P_DOTS_FILL, 16, Color.web("#e2e8f0")));
        ContextMenu moreMenu = new ContextMenu();
        MenuItem miExt = new MenuItem("Mở bằng ứng dụng mặc định");
        miExt.setOnAction(e -> {
            if (currentIndex >= 0 && currentIndex < mediaList.size()) actions.onOpenExternalMedia(mediaList.get(currentIndex));
        });
        MenuItem miSaveAs = new MenuItem("Lưu vào...");
        miSaveAs.setOnAction(e -> {
            if (currentIndex >= 0 && currentIndex < mediaList.size()) actions.onSaveAsMedia(mediaList.get(currentIndex));
        });
        MenuItem miDl = new MenuItem("Tải về Downloads");
        miDl.setOnAction(e -> {
            if (currentIndex >= 0 && currentIndex < mediaList.size()) actions.onSaveMedia(mediaList.get(currentIndex));
        });
        moreMenu.getItems().addAll(miExt, miSaveAs, miDl);
        moreBtn.setOnAction(e -> moreMenu.show(moreBtn, Side.TOP, -140, -6));

        HBox rightTools = new HBox(6, sidebarToggleBtn, moreBtn);
        rightTools.setAlignment(Pos.CENTER_RIGHT);
        rightTools.setMinWidth(180);

        Region bSp1 = new Region();
        Region bSp2 = new Region();
        HBox.setHgrow(bSp1, Priority.ALWAYS);
        HBox.setHgrow(bSp2, Priority.ALWAYS);
        bottomBar.getChildren().addAll(senderMeta, bSp1, centerTools, bSp2, rightTools);

        windowShell.getChildren().addAll(topBar, middleRow, bottomBar);
        getChildren().add(windowShell);

        setOnMouseClicked(e -> {
            if (e.getTarget() == this) close();
        });

        setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.LEFT || e.getCode() == KeyCode.UP) { e.consume(); step(-1); }
            else if (e.getCode() == KeyCode.RIGHT || e.getCode() == KeyCode.DOWN) { e.consume(); step(1); }
            else if (e.getCode() == KeyCode.ESCAPE) { e.consume(); close(); }
        });
    }

    private static Region barSep() {
        Region sep = new Region();
        sep.setMinSize(1, 18);
        sep.setPrefSize(1, 18);
        sep.setMaxSize(1, 18);
        sep.setStyle("-fx-background-color: #3a414d;");
        HBox.setMargin(sep, new Insets(0, 4, 0, 4));
        return sep;
    }

    private static Button topWindowBtn(String iconPath, String tip) {
        Button b = new Button();
        b.setMinSize(30, 28);
        b.setPrefSize(30, 28);
        b.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 0;");
        b.setGraphic(ZaloIcons.strokeIcon(iconPath, 13, Color.web("#cbd5e1"), 1.8));
        b.setTooltip(new Tooltip(tip));
        return b;
    }

    private static Button viewerBarBtn(String iconPath, String tip) {
        Button b = new Button();
        b.setMinSize(32, 32);
        b.setPrefSize(32, 32);
        b.setStyle("-fx-background-color: transparent; -fx-background-radius: 6px; -fx-cursor: hand; -fx-padding: 0;");
        b.setGraphic(ZaloIcons.strokeIcon(iconPath, 17, Color.web("#e2e8f0"), 1.9));
        b.setTooltip(new Tooltip(tip));
        b.setOnMouseEntered(e -> b.setStyle("-fx-background-color: rgba(255,255,255,0.10); -fx-background-radius: 6px; -fx-cursor: hand; -fx-padding: 0;"));
        b.setOnMouseExited(e -> b.setStyle("-fx-background-color: transparent; -fx-background-radius: 6px; -fx-cursor: hand; -fx-padding: 0;"));
        return b;
    }

    private void toggleFilmstrip() {
        filmstripVisible = !filmstripVisible;
        filmstripScroll.setVisible(filmstripVisible);
        filmstripScroll.setManaged(filmstripVisible);
    }

    private void adjustZoom(double delta) {
        currentZoom = Math.max(0.25, Math.min(4.0, currentZoom + delta));
        if (activeImageView != null) {
            activeImageView.setScaleX(currentZoom);
            activeImageView.setScaleY(currentZoom);
        }
    }

    private void rotateCurrentImage() {
        currentRotation = (currentRotation + 90.0) % 360.0;
        if (activeImageView != null) {
            activeImageView.setRotate(currentRotation);
        }
    }

    public void open(List<MediaItem> list, int initialIndex) {
        open("Xem ảnh & Video", list, initialIndex);
    }

    public void open(String conversationTitle, List<MediaItem> list, int initialIndex) {
        if (list == null || list.isEmpty()) return;
        titleLbl.setText(conversationTitle != null && !conversationTitle.isBlank() ? conversationTitle : "Xem ảnh & Video");
        this.mediaList = new ArrayList<>(list);
        this.currentIndex = Math.max(0, Math.min(initialIndex, list.size() - 1));
        buildFilmstrip();
        setVisible(true);
        setManaged(true);
        renderCurrent();
        requestFocus();
    }

    private void buildFilmstrip() {
        filmstripBox.getChildren().clear();
        thumbWrappers.clear();
        String lastDay = null;
        for (int i = 0; i < mediaList.size(); i++) {
            final int idx = i;
            MediaItem item = mediaList.get(i);
            String day = item.timestamp != null && !item.timestamp.isBlank()
                    ? Models.getDayLabel(item.timestamp)
                    : "Gần đây";
            if (!day.equals(lastDay)) {
                lastDay = day;
                Label dayLbl = new Label(day);
                dayLbl.setStyle("-fx-text-fill: #cbd5e1; -fx-font-size: 11px; -fx-font-weight: 600; -fx-padding: 4px 0 0 0;");
                filmstripBox.getChildren().add(dayLbl);
            }

            StackPane thumb = new StackPane();
            thumb.setMinSize(72, 72);
            thumb.setPrefSize(72, 72);
            thumb.setMaxSize(72, 72);
            thumb.setStyle(thumbBoxStyle(false));

            if (item.isVideo) {
                thumb.getChildren().add(ZaloIcons.strokeIcon(ZaloIcons.P_VIDEO, 24, Color.web("#94a3b8"), 1.8));
            } else {
                String sourceKey = item.fileId != null ? item.fileId : item.url;
                net.loadImage(sourceKey).thenAccept(img -> javafx.application.Platform.runLater(() -> {
                    if (img != null && !img.isError()) {
                        ImageView iv = new ImageView(img);
                        iv.setFitWidth(66);
                        iv.setFitHeight(66);
                        iv.setPreserveRatio(false);
                        Rectangle c = new Rectangle(66, 66);
                        c.setArcWidth(8);
                        c.setArcHeight(8);
                        iv.setClip(c);
                        thumb.getChildren().setAll(iv);
                    }
                }));
            }

            thumb.setOnMouseClicked(e -> {
                e.consume();
                if (idx != currentIndex) {
                    currentIndex = idx;
                    renderCurrent();
                }
            });
            thumbWrappers.add(thumb);
            filmstripBox.getChildren().add(thumb);
        }
    }

    private static String thumbBoxStyle(boolean active) {
        return active
                ? "-fx-background-color: #0f172a; -fx-border-color: #ffffff; -fx-border-width: 2px; -fx-border-radius: 6px; -fx-background-radius: 6px; -fx-cursor: hand;"
                : "-fx-background-color: #262b33; -fx-border-color: transparent; -fx-border-width: 2px; -fx-border-radius: 6px; -fx-background-radius: 6px; -fx-cursor: hand;";
    }

    private void updateFilmstripHighlight() {
        for (int i = 0; i < thumbWrappers.size(); i++) {
            thumbWrappers.get(i).setStyle(thumbBoxStyle(i == currentIndex));
        }
    }

    public void step(int delta) {
        if (mediaList.isEmpty()) return;
        int next = currentIndex + delta;
        if (next < 0 || next >= mediaList.size()) return;
        currentIndex = next;
        renderCurrent();
    }

    public void close() {
        renderGeneration++;
        disposeVideoPlayer();
        activeImageView = null;
        if (getScene() != null && getScene().getWindow() instanceof javafx.stage.Stage st && st.isFullScreen()) {
            st.setFullScreen(false);
        }
        mediaStage.getChildren().clear();
        filmstripBox.getChildren().clear();
        thumbWrappers.clear();
        mediaList = List.of();
        currentIndex = 0;
        setVisible(false);
        setManaged(false);
    }

    private void disposeVideoPlayer() {
        if (activeVideoPlayer != null) {
            try { activeVideoPlayer.stop(); activeVideoPlayer.dispose(); } catch (Exception ignored) { }
            activeVideoPlayer = null;
        }
    }

    private void renderCurrent() {
        final int gen = ++renderGeneration;
        disposeVideoPlayer();
        activeImageView = null;
        currentZoom = 1.0;
        currentRotation = 0.0;
        if (mediaList.isEmpty()) return;
        MediaItem item = mediaList.get(currentIndex);
        prevBtn.setDisable(currentIndex <= 0);
        nextBtn.setDisable(currentIndex >= mediaList.size() - 1);
        updateFilmstripHighlight();

        String sender = Objects.toString(item.sender, "Người dùng");
        senderAvatarLbl.setText(Models.getInitials(sender));
        senderNameLbl.setText(sender);
        String timeStr = Models.formatTime(item.timestamp);
        String dayStr = item.timestamp != null && !item.timestamp.isBlank() ? Models.getDayLabel(item.timestamp) : "";
        senderTimeLbl.setText((timeStr + " " + dayStr).trim());

        boolean imgToolsEnabled = !item.isVideo;
        rotateBtn.setDisable(!imgToolsEnabled);
        zoomInBtn.setDisable(!imgToolsEnabled);
        zoomOutBtn.setDisable(!imgToolsEnabled);

        Label loading = new Label("Đang tải...");
        loading.setStyle("-fx-text-fill: #e2e8f0; -fx-font-size: 14px;");
        mediaStage.getChildren().setAll(loading);

        String sourceKey = item.fileId != null ? item.fileId : item.url;
        if (item.isVideo) {
            net.fetchToTempFile(sourceKey, item.filename).thenAccept(path ->
                    javafx.application.Platform.runLater(() -> {
                        if (gen != renderGeneration) return;
                        if (LocalMediaTranscoder.needsProactiveVideoTranscode(item.filename)) {
                            transcodeAndPlayVideo(path, item, gen);
                        } else {
                            playVideoFile(path, item, gen, true);
                        }
                    })
            ).exceptionally(ex -> {
                javafx.application.Platform.runLater(() -> {
                    if (gen == renderGeneration) showDownloadErrorFallback(item, ex.getMessage());
                });
                return null;
            });
        } else {
            net.loadImage(sourceKey).thenAccept(img ->
                    javafx.application.Platform.runLater(() -> {
                        if (gen != renderGeneration) return;
                        if (img == null || img.isError()) {
                            showUnsupportedImageFallback(item);
                            return;
                        }
                        ImageView iv = new ImageView(img);
                        iv.setPreserveRatio(true);
                        iv.fitWidthProperty().bind(Bindings.max(360, mediaStage.widthProperty().subtract(56)));
                        iv.fitHeightProperty().bind(Bindings.max(260, mediaStage.heightProperty().subtract(28)));
                        iv.setOnMouseClicked(ev -> {
                            if (ev.getClickCount() == 2) {
                                currentZoom = 1.0;
                                iv.setScaleX(1.0);
                                iv.setScaleY(1.0);
                            }
                        });
                        activeImageView = iv;
                        mediaStage.getChildren().setAll(iv);
                    })
            );
        }
    }

    private void showUnsupportedImageFallback(MediaItem item) {
        VBox box = new VBox(12);
        box.setAlignment(Pos.CENTER);
        box.setMaxWidth(440);
        box.setPadding(new Insets(26));
        box.setStyle("-fx-background-color: #1e293b; -fx-background-radius: 12px;");
        Label msg = new Label("Định dạng ảnh (" + Objects.toString(item.filename, "") + ") không hiển thị trực tiếp trong khung JavaFX.");
        msg.setWrapText(true);
        msg.setStyle("-fx-text-fill: #e2e8f0; -fx-font-size: 13.5px; -fx-text-alignment: center;");
        Button openSys = new Button("Mở bằng ứng dụng ảnh hệ thống");
        openSys.getStyleClass().add("btn-primary");
        openSys.setOnAction(e -> actions.onOpenExternalMedia(item));
        Button saveAsBtn = new Button("Lưu vào...");
        saveAsBtn.getStyleClass().add("gm-btn");
        saveAsBtn.setOnAction(e -> actions.onSaveAsMedia(item));
        Button saveBtn = new Button("Tải về Downloads");
        saveBtn.getStyleClass().add("gm-btn");
        saveBtn.setOnAction(e -> actions.onSaveMedia(item));
        HBox btns = new HBox(10, openSys, saveAsBtn, saveBtn);
        btns.setAlignment(Pos.CENTER);
        box.getChildren().addAll(msg, btns);
        mediaStage.getChildren().setAll(box);
    }

    private void transcodeAndPlayVideo(Path rawPath, MediaItem item, int gen) {
        Label conv = new Label("Đang chuyển đổi định dạng video để phát trực tiếp trong ZChat...");
        conv.setWrapText(true);
        conv.setStyle("-fx-text-fill: #e2e8f0; -fx-font-size: 14px; -fx-text-alignment: center;");
        mediaStage.getChildren().setAll(conv);

        java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                return LocalMediaTranscoder.ensureJavaFxPlayableVideo(rawPath);
            } catch (Exception e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        }).thenAccept(fxPath -> javafx.application.Platform.runLater(() -> {
            if (gen != renderGeneration) return;
            playVideoFile(fxPath, item, gen, false);
        })).exceptionally(ex -> {
            javafx.application.Platform.runLater(() -> {
                if (gen == renderGeneration) showUnsupportedVideoFallback(rawPath, item);
            });
            return null;
        });
    }

    private void playVideoFile(Path path, MediaItem item, int gen, boolean allowTranscodeFallback) {
        if (gen != renderGeneration) return;
        try {
            Media media = new Media(path.toUri().toString());
            MediaPlayer mp = new MediaPlayer(media);
            activeVideoPlayer = mp;

            MediaView mv = new MediaView(mp);
            mv.setPreserveRatio(true);
            mv.fitWidthProperty().bind(Bindings.max(480, Bindings.min(1260, mediaStage.widthProperty().subtract(24))));
            mv.fitHeightProperty().bind(Bindings.max(300, Bindings.min(720, mediaStage.heightProperty().subtract(84))));

            // Thanh điều khiển video kiểu rạp Zalo PC (ảnh 1): Play/Pause + giờ bên trái; Tắt tiếng + Toàn màn hình + Thêm (⋮) bên phải
            Button playBtn = new Button();
            playBtn.setMinSize(32, 32);
            playBtn.setPrefSize(32, 32);
            playBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 0;");
            playBtn.setGraphic(ZaloIcons.fillIcon(ZaloIcons.P_PAUSE_FILL, 16, Color.WHITE));

            Label timeLbl = new Label("0:00 / 0:00");
            timeLbl.setStyle("-fx-text-fill: #f1f5f9; -fx-font-size: 13px; -fx-font-weight: 600;");

            Slider seek = new Slider(0, 100, 0);
            seek.setMaxWidth(Double.MAX_VALUE);
            seek.setStyle("-fx-cursor: hand;");

            Button muteBtn = new Button();
            muteBtn.setMinSize(32, 32);
            muteBtn.setPrefSize(32, 32);
            muteBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 0;");
            muteBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_VOLUME_ON, 17, Color.WHITE, 2.0));
            muteBtn.setTooltip(new Tooltip("Bật / Tắt tiếng"));
            muteBtn.setOnAction(e -> {
                boolean muted = !mp.isMute();
                mp.setMute(muted);
                muteBtn.setGraphic(ZaloIcons.strokeIcon(muted ? ZaloIcons.P_VOLUME_OFF : ZaloIcons.P_VOLUME_ON, 17, Color.WHITE, 2.0));
            });

            Button fitBtn = new Button();
            fitBtn.setMinSize(32, 32);
            fitBtn.setPrefSize(32, 32);
            fitBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 0;");
            fitBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_EXPAND, 16, Color.WHITE, 2.0));
            fitBtn.setTooltip(new Tooltip("Bật / Tắt toàn màn hình"));
            fitBtn.setOnAction(e -> {
                if (getScene() != null && getScene().getWindow() instanceof javafx.stage.Stage st) {
                    st.setFullScreen(!st.isFullScreen());
                } else {
                    close();
                }
            });

            Button moreBtn = new Button("⋮");
            moreBtn.setMinSize(32, 32);
            moreBtn.setPrefSize(32, 32);
            moreBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: #ffffff; -fx-font-size: 18px; -fx-font-weight: 700; -fx-cursor: hand; -fx-padding: 0;");
            ContextMenu moreMenu = new ContextMenu();
            MenuItem miOpenExt = new MenuItem("Mở bằng trình phát mặc định");
            miOpenExt.setOnAction(ev -> {
                try { if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(path.toFile()); }
                catch (Exception ex) { actions.onToast("Không mở được video: " + ex.getMessage(), "error"); }
            });
            MenuItem miSaveAs = new MenuItem("Lưu vào...");
            miSaveAs.setOnAction(ev -> actions.onSaveAsMedia(item));
            MenuItem miDl = new MenuItem("Tải thẳng về Downloads");
            miDl.setOnAction(ev -> actions.onSaveMedia(item));
            moreMenu.getItems().addAll(miOpenExt, miSaveAs, miDl);
            moreBtn.setOnAction(ev -> moreMenu.show(moreBtn, javafx.geometry.Side.TOP, -140, -6));

            final boolean[] dragging = {false};
            final boolean[] handledErr = {false};
            Runnable onPlayerFailure = () -> {
                if (handledErr[0] || gen != renderGeneration) return;
                handledErr[0] = true;
                disposeVideoPlayer();
                if (allowTranscodeFallback) {
                    transcodeAndPlayVideo(path, item, gen);
                } else {
                    showUnsupportedVideoFallback(path, item);
                }
            };

            seek.setOnMousePressed(e -> dragging[0] = true);
            seek.setOnMouseReleased(e -> {
                dragging[0] = false;
                if (mp.getTotalDuration() != null) {
                    mp.seek(javafx.util.Duration.millis((seek.getValue() / 100.0) * mp.getTotalDuration().toMillis()));
                }
            });
            playBtn.setOnAction(e -> {
                if (mp.getStatus() == MediaPlayer.Status.PLAYING) {
                    mp.pause();
                    playBtn.setGraphic(ZaloIcons.fillIcon(ZaloIcons.P_PLAY_FILL, 16, Color.WHITE));
                } else {
                    mp.play();
                    playBtn.setGraphic(ZaloIcons.fillIcon(ZaloIcons.P_PAUSE_FILL, 16, Color.WHITE));
                }
            });

            mp.currentTimeProperty().addListener((o, ov, nv) -> {
                if (mp.getTotalDuration() == null) return;
                double tot = mp.getTotalDuration().toSeconds();
                double cur = nv.toSeconds();
                if (!dragging[0] && tot > 0) seek.setValue((cur / tot) * 100.0);
                timeLbl.setText(fmtSec(cur) + " / " + fmtSec(tot));
            });
            mp.setOnEndOfMedia(() -> {
                mp.stop();
                seek.setValue(0);
                playBtn.setGraphic(ZaloIcons.fillIcon(ZaloIcons.P_PLAY_FILL, 16, Color.WHITE));
            });
            mp.setOnReady(() -> {
                if (gen == renderGeneration) mp.play();
            });
            media.setOnError(onPlayerFailure);
            mp.setOnError(onPlayerFailure);

            Region barSp = new Region();
            HBox.setHgrow(barSp, Priority.ALWAYS);
            HBox btnRow = new HBox(10, playBtn, timeLbl, barSp, muteBtn, fitBtn, moreBtn);
            btnRow.setAlignment(Pos.CENTER_LEFT);

            VBox controls = new VBox(6, seek, btnRow);
            controls.setMaxWidth(980);
            controls.setPadding(new Insets(10, 16, 10, 16));
            controls.setStyle("-fx-background-color: rgba(10,14,22,0.82); -fx-background-radius: 10px;");

            VBox wrap = new VBox(8, mv, controls);
            wrap.setAlignment(Pos.CENTER);
            mediaStage.getChildren().setAll(wrap);
        } catch (Exception ex) {
            if (allowTranscodeFallback && gen == renderGeneration) {
                transcodeAndPlayVideo(path, item, gen);
            } else {
                showUnsupportedVideoFallback(path, item);
            }
        }
    }

    private void showDownloadErrorFallback(MediaItem item, String err) {
        VBox box = new VBox(12);
        box.setAlignment(Pos.CENTER);
        box.setMaxWidth(440);
        box.setPadding(new Insets(26));
        box.setStyle("-fx-background-color: #1e293b; -fx-background-radius: 12px;");
        Label msg = new Label("Không tải được video (" + Objects.toString(item.filename, "") + "): " + Objects.toString(err, "Lỗi mạng"));
        msg.setWrapText(true);
        msg.setStyle("-fx-text-fill: #fca5a5; -fx-font-size: 13.5px; -fx-text-alignment: center;");
        Button retry = new Button("Thử tải lại");
        retry.getStyleClass().add("btn-primary");
        retry.setOnAction(e -> renderCurrent());
        Button saveBtn = new Button("Tải về Downloads");
        saveBtn.getStyleClass().add("gm-btn");
        saveBtn.setOnAction(e -> actions.onSaveMedia(item));
        HBox btns = new HBox(10, retry, saveBtn);
        btns.setAlignment(Pos.CENTER);
        box.getChildren().addAll(msg, btns);
        mediaStage.getChildren().setAll(box);
    }

    private void showUnsupportedVideoFallback(Path path, MediaItem item) {
        VBox box = new VBox(12);
        box.setAlignment(Pos.CENTER);
        box.setMaxWidth(420);
        box.setPadding(new Insets(26));
        box.setStyle("-fx-background-color: #1e293b; -fx-background-radius: 12px;");
        Label msg = new Label("Codec video (" + Objects.toString(item.filename, "") + ") không được JavaFX hỗ trợ trực tiếp.");
        msg.setWrapText(true);
        msg.setStyle("-fx-text-fill: #e2e8f0; -fx-font-size: 13.5px; -fx-text-alignment: center;");
        HBox btns = new HBox(10);
        btns.setAlignment(Pos.CENTER);
        if (path != null) {
            Button openSys = new Button("Mở bằng trình phát hệ thống");
            openSys.getStyleClass().add("btn-primary");
            openSys.setOnAction(e -> {
                try { if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(path.toFile()); }
                catch (Exception ex) { actions.onToast("Không mở được video: " + ex.getMessage(), "error"); }
            });
            btns.getChildren().add(openSys);
        }
        Button saveAsBtn = new Button("Lưu vào...");
        saveAsBtn.getStyleClass().add("gm-btn");
        saveAsBtn.setOnAction(e -> actions.onSaveAsMedia(item));
        Button saveBtn = new Button("Tải về Downloads");
        saveBtn.getStyleClass().add("gm-btn");
        saveBtn.setOnAction(e -> actions.onSaveMedia(item));
        btns.getChildren().addAll(saveAsBtn, saveBtn);
        box.getChildren().addAll(msg, btns);
        mediaStage.getChildren().setAll(box);
    }

    private String fmtSec(double s) {
        if (Double.isNaN(s) || Double.isInfinite(s) || s < 0) return "0:00";
        int tot = (int) Math.floor(s);
        return (tot / 60) + ":" + String.format("%02d", tot % 60);
    }
}
