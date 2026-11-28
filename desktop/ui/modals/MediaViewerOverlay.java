package desktop.ui.modals;

import desktop.net.ZChatNetworkClient;
import desktop.state.Models;
import desktop.state.Models.MediaItem;
import desktop.ui.ZaloIcons;
import desktop.util.LocalMediaTranscoder;
import javafx.beans.binding.Bindings;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.*;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.scene.paint.Color;

import java.awt.Desktop;
import java.nio.file.Path;
import java.util.*;

/**
 * Trình xem Ảnh / Video toàn màn hình (#image-viewer) kèm điều hướng trái/phải, phím mũi tên/ESC và tải xuống.
 */
public class MediaViewerOverlay extends StackPane {
    private final ZChatNetworkClient net;
    private final Actions actions;

    private final Button prevBtn = new Button();
    private final Button nextBtn = new Button();
    private final StackPane mediaStage = new StackPane();
    private final Label captionLbl = new Label("");

    private List<MediaItem> mediaList = List.of();
    private int currentIndex = 0;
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
        setStyle("-fx-background-color: rgba(0, 0, 0, 0.93);");

        BorderPane layout = new BorderPane();
        layout.setPadding(new Insets(16, 20, 20, 20));

        // Top-right toolbar (Open System App + Save As + Download + Close)
        Button openExtTopBtn = circleOverlayBtn(ZaloIcons.strokeIcon(ZaloIcons.P_EYE, 20, Color.WHITE, 2.0), "Mở bằng ứng dụng mặc định");
        openExtTopBtn.setOnAction(e -> {
            if (currentIndex >= 0 && currentIndex < mediaList.size()) {
                actions.onOpenExternalMedia(mediaList.get(currentIndex));
            }
        });
        Button saveAsBtn = circleOverlayBtn(ZaloIcons.strokeIcon(ZaloIcons.P_FOLDER_SAVE, 20, Color.WHITE, 2.0), "Lưu vào...");
        saveAsBtn.setOnAction(e -> {
            if (currentIndex >= 0 && currentIndex < mediaList.size()) {
                actions.onSaveAsMedia(mediaList.get(currentIndex));
            }
        });
        Button dlBtn = circleOverlayBtn(ZaloIcons.strokeIcon(ZaloIcons.P_DOWNLOAD, 20, Color.WHITE, 2.0), "Tải về Downloads");
        dlBtn.setOnAction(e -> {
            if (currentIndex >= 0 && currentIndex < mediaList.size()) {
                actions.onSaveMedia(mediaList.get(currentIndex));
            }
        });
        Button closeBtn = new Button("×");
        closeBtn.setMinSize(44, 44);
        closeBtn.setMaxSize(44, 44);
        closeBtn.setStyle("-fx-background-color: rgba(255,255,255,0.14); -fx-background-radius: 999px; -fx-text-fill: #fff; -fx-font-size: 26px; -fx-cursor: hand; -fx-padding: 0;");
        closeBtn.setOnAction(e -> close());

        HBox topRight = new HBox(10, openExtTopBtn, saveAsBtn, dlBtn, closeBtn);
        topRight.setAlignment(Pos.CENTER_RIGHT);
        layout.setTop(topRight);

        // Prev / Next buttons
        prevBtn.setMinSize(48, 48);
        prevBtn.setMaxSize(48, 48);
        prevBtn.setStyle("-fx-background-color: rgba(20,30,48,0.62); -fx-border-color: rgba(255,255,255,0.25); -fx-border-radius: 999px; -fx-background-radius: 999px; -fx-cursor: hand;");
        prevBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_CHEVRON_LEFT, 24, Color.WHITE, 2.4));
        prevBtn.setOnAction(e -> step(-1));

        nextBtn.setMinSize(48, 48);
        nextBtn.setMaxSize(48, 48);
        nextBtn.setStyle("-fx-background-color: rgba(20,30,48,0.62); -fx-border-color: rgba(255,255,255,0.25); -fx-border-radius: 999px; -fx-background-radius: 999px; -fx-cursor: hand;");
        nextBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_CHEVRON_RIGHT, 24, Color.WHITE, 2.4));
        nextBtn.setOnAction(e -> step(1));

        StackPane leftWrap = new StackPane(prevBtn);
        leftWrap.setPadding(new Insets(0, 12, 0, 12));
        StackPane rightWrap = new StackPane(nextBtn);
        rightWrap.setPadding(new Insets(0, 12, 0, 12));
        layout.setLeft(leftWrap);
        layout.setRight(rightWrap);
        layout.setCenter(mediaStage);

        captionLbl.setStyle("-fx-text-fill: #dddddd; -fx-font-size: 13px; -fx-padding: 12px 0 0 0;");
        captionLbl.setAlignment(Pos.CENTER);
        captionLbl.setMaxWidth(Double.MAX_VALUE);
        layout.setBottom(captionLbl);

        getChildren().add(layout);
        mediaStage.setOnMouseClicked(e -> {
            if (e.getTarget() == mediaStage) close();
        });

        setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.LEFT) { e.consume(); step(-1); }
            else if (e.getCode() == KeyCode.RIGHT) { e.consume(); step(1); }
            else if (e.getCode() == KeyCode.ESCAPE) { e.consume(); close(); }
        });
    }

    private Button circleOverlayBtn(javafx.scene.Node graphic, String tip) {
        Button b = new Button();
        b.setMinSize(44, 44);
        b.setMaxSize(44, 44);
        b.setStyle("-fx-background-color: rgba(255,255,255,0.14); -fx-background-radius: 999px; -fx-cursor: hand;");
        b.setGraphic(graphic);
        b.setTooltip(new Tooltip(tip));
        return b;
    }

    public void open(List<MediaItem> list, int initialIndex) {
        if (list == null || list.isEmpty()) return;
        this.mediaList = new ArrayList<>(list);
        this.currentIndex = Math.max(0, Math.min(initialIndex, list.size() - 1));
        setVisible(true);
        setManaged(true);
        renderCurrent();
        requestFocus();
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
        if (getScene() != null && getScene().getWindow() instanceof javafx.stage.Stage st && st.isFullScreen()) {
            st.setFullScreen(false);
        }
        mediaStage.getChildren().clear();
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
        if (mediaList.isEmpty()) return;
        MediaItem item = mediaList.get(currentIndex);
        prevBtn.setDisable(currentIndex <= 0);
        nextBtn.setDisable(currentIndex >= mediaList.size() - 1);

        List<String> meta = new ArrayList<>();
        meta.add("[" + (currentIndex + 1) + "/" + mediaList.size() + "]");
        if (item.filename != null && !item.filename.isBlank()) meta.add(item.filename);
        if (item.sender != null && !item.sender.isBlank()) meta.add("Người gửi: " + item.sender);
        String ts = Models.formatDateTimeFull(item.timestamp);
        if (!ts.isEmpty()) meta.add(ts);
        captionLbl.setText(String.join(" · ", meta));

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
                        iv.fitWidthProperty().bind(Bindings.max(460, Bindings.min(1160, mediaStage.widthProperty().subtract(40))));
                        iv.fitHeightProperty().bind(Bindings.max(320, Bindings.min(760, mediaStage.heightProperty().subtract(30))));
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
