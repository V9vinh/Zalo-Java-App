package desktop.ui;

import desktop.net.VoiceRecorder;
import desktop.net.ZChatNetworkClient;
import desktop.state.AppState;
import desktop.state.ClientPreferencesStore;
import desktop.state.Models;
import desktop.state.Models.*;
import desktop.util.ColorEmojiManager;
import javafx.animation.PauseTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelReader;
import javafx.scene.input.Clipboard;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;
import javafx.stage.Popup;
import javafx.util.Duration;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Vùng trò chuyện chính (#chat-main):
 * - Empty State
 * - Chat Header, Stranger Banner, Inline Message Search Bar, Pinned Banner
 * - Message ScrollPane + Multi-select bar
 * - Composer (Emoji Picker, @Mention autocomplete, Reply preview + chip, Image/File upload progress, Voice Recorder)
 */
public class ChatAreaPane extends StackPane {
    private final AppState state;
    private final ZChatNetworkClient net;
    private final ClientPreferencesStore prefs;
    private final Actions actions;
    private final MessageBubbleFactory bubbleFactory;

    // Empty state vs Chat area
    private final VBox emptyState = new VBox(12);
    private final VBox chatArea = new VBox();

    // Header
    private final StackPane headerAvatarWrap = new StackPane();
    private final Label headerNameLbl = new Label("-");
    private final HBox headerStatusWrap = new HBox(4);
    private final Button hdrAddMemberBtn = new Button();
    private final Button hdrMsgSearchBtn = new Button();
    private final Button hdrRightPanelBtn = new Button();

    // Stranger banner
    private final HBox strangerBanner = new HBox(10);
    private final Label strangerText = new Label("Người lạ · Kết bạn để gửi tệp và trò chuyện đầy đủ hơn");
    private final HBox strangerActions = new HBox(6);

    // Inline message search bar
    private final HBox msgSearchBar = new HBox(8);
    private final TextField msgSearchInput = new TextField();
    private final Label msgSearchCountLbl = new Label("");
    private final PauseTransition msgSearchDebounce = new PauseTransition(Duration.millis(200));

    // Pinned message bar
    private final HBox pinnedMsgBar = new HBox(10);

    // Messages scroll
    private final ScrollPane messagesScroll = new ScrollPane();
    private final VBox messagesBox = new VBox(2);
    private final Button scrollToBottomBtn = new Button();
    private final Map<String, Node> messageNodeIndex = new HashMap<>();

    // Input bar
    private final VBox inputBar = new VBox(5);
    private final Label typingIndicator = new Label("");
    private final HBox uploadProgressBar = new HBox(10);
    private final ProgressBar uploadProgress = new ProgressBar(0);
    private final HBox recordingBar = new HBox(10);
    private final Label recTimeLbl = new Label("0:00");
    private final HBox multiSelectBar = new HBox(10);
    private final VBox composerShell = new VBox(3);
    private final HBox replyPreviewBar = new HBox(10);
    private final StackPane composerInputStack = new StackPane();
    private final ScrollPane richComposerScroll = new ScrollPane();
    private final javafx.scene.text.TextFlow richComposerFlow = new javafx.scene.text.TextFlow();
    private final Region richCaretBar = new Region();
    private final javafx.animation.Timeline richCaretBlink = new javafx.animation.Timeline();
    private final HBox composerToolbar = new HBox(5);
    private final Button attachBtn = new Button();
    private final Button micBtn = new Button();
    private final HBox replyMentionChip = new HBox();
    private final Label replyMentionLbl = new Label();
    private final TextArea messageInput = new TextArea();
    private final Button quickLikeBtn = new Button();
    private final Button sendBtn = new Button();

    // Popups
    private final Popup emojiPopup = new Popup();
    private final Popup mentionPopup = new Popup();
    private final HBox emojiTopTabs = new HBox();
    private final VBox emojiContentPane = new VBox(10);
    private final ScrollPane emojiBodyScroll = new ScrollPane();
    private final HBox emojiCatsBar = new HBox(2);
    private VBox emojiPopupRoot;
    private String activeEmojiMainTab = "EMOJI"; // STICKER | EMOJI | GIF
    private String currentEmojiCat = "Cảm xúc";
    private boolean emojiPickerExpanded = false;

    // Recording & typing state
    private final VoiceRecorder voiceRecorder = new VoiceRecorder();
    private long lastTypingSentMs = 0L;
    private final PauseTransition typingClearTimer = new PauseTransition(Duration.seconds(3));
    private String lastRenderedConvId = null;

    public interface Actions {
        void onToggleRightPanel();
        void onOpenRightPanelMembers();
        void onOpenAddGroupMember();
        void onSendPrivateMessage(String to, String content, MessageItem replyTo);
        void onSendGroupMessage(String groupId, String content, MessageItem replyTo);
        void onSendTyping();
        void onUploadFiles(List<File> files);
        void onUploadVoiceBytes(String filename, byte[] wavBytes);
        void onSendFriendRequest(String username);
        void onAcceptFriendRequest(String requestId, String sender);
        void onCancelFriendRequest(String requestId, String receiver);
        void onUnpinMessage();
        void onMultiSelectCopy();
        void onMultiSelectForward();
        void onMultiSelectDeleteForMe();
        void onToast(String text, String type);
    }

    public ChatAreaPane(AppState state, ZChatNetworkClient net, ClientPreferencesStore prefs,
                        Actions actions, MessageBubbleFactory.Actions bubbleActions) {
        this.state = state;
        this.net = net;
        this.prefs = prefs;
        this.actions = actions;
        this.bubbleFactory = new MessageBubbleFactory(state, net, prefs, bubbleActions);
        this.bubbleFactory.bindContainerWidth(chatArea.widthProperty());

        getStyleClass().add("chat-main");
        HBox.setHgrow(this, Priority.ALWAYS);
        setMinWidth(320);

        buildEmptyState();
        buildChatArea();

        getChildren().addAll(emptyState, chatArea);
        chatArea.setVisible(false);
        chatArea.setManaged(false);

        typingClearTimer.setOnFinished(e -> clearTypingIndicator());
        emojiPopup.setAutoHide(true);
        mentionPopup.setAutoHide(true);
        buildEmojiPickerContent();
    }

    public void setCompact(boolean compact) {
        messagesBox.setPadding(compact ? new Insets(12, 12, 18, 12) : new Insets(18, 22, 24, 22));
        inputBar.setPadding(Insets.EMPTY);
    }

    private void buildEmptyState() {
        emptyState.setAlignment(Pos.CENTER);
        emptyState.setPadding(new Insets(28));
        emptyState.setStyle("-fx-background-color: #FFFFFF;");

        Label h = new Label("Chào mừng đến với ZChat PC!");
        h.setStyle("-fx-font-size: 20px; -fx-font-weight: 700; -fx-text-fill: #191B24;");
        h.setWrapText(true);
        h.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);

        Label p = new Label("Khám phá những tiện ích hỗ trợ làm việc và trò chuyện cùng người thân, bạn bè được tối ưu hoá cho máy tính của bạn.");
        p.setStyle("-fx-font-size: 13.5px; -fx-text-fill: #5A5E6E;");
        p.setWrapText(true);
        p.setMaxWidth(490);
        p.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        VBox.setMargin(p, new Insets(0, 0, 18, 0));

        String[][] slides = {
                { "Nhắn tin P2P trực tiếp & siêu tốc", "Kết nối Peer-to-Peer trực tiếp kết hợp SQLite giúp phản hồi mượt mà ngay cả khi ngoại tuyến.", ZaloIcons.P_CHAT },
                { "Chia sẻ tệp & tài liệu qua FTP 2121", "Gửi PDF, Office, nhạc và video giữ nguyên định dạng, tải về và mở nhanh bằng ứng dụng mặc định.", ZaloIcons.P_FOLDER },
                { "Chat nhóm qua UDP Multicast 6789", "Mỗi nhóm sở hữu kênh Multicast riêng biệt, đồng bộ thành viên và thông báo ghim tức thì.", ZaloIcons.P_USERS },
                { "Trình xem ảnh & âm thanh tích hợp", "Phóng to, xoay ảnh, phát sóng âm tin nhắn thoại trực tiếp ngay trong cuộc trò chuyện.", ZaloIcons.P_IMAGE }
        };
        final int[] idx = { 0 };

        StackPane cardHolder = new StackPane();
        cardHolder.setMinHeight(210);
        cardHolder.setPrefWidth(380);
        cardHolder.setMaxWidth(420);

        Label slideTitle = new Label();
        slideTitle.setStyle("-fx-font-size: 16px; -fx-font-weight: 700; -fx-text-fill: #0068ff;");
        slideTitle.setWrapText(true);
        slideTitle.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);

        Label slideDesc = new Label();
        slideDesc.setStyle("-fx-font-size: 13px; -fx-text-fill: #475569;");
        slideDesc.setWrapText(true);
        slideDesc.setMaxWidth(420);
        slideDesc.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);

        HBox dotsBox = new HBox(7);
        dotsBox.setAlignment(Pos.CENTER);

        final Runnable[] renderSlideRef = new Runnable[1];
        renderSlideRef[0] = () -> {
            String[] s = slides[idx[0]];
            StackPane heroCard = new StackPane();
            heroCard.setPrefSize(320, 175);
            heroCard.setMaxSize(320, 175);
            heroCard.setStyle("-fx-background-color: linear-gradient(to bottom right, #eef5ff, #dfeeff); -fx-background-radius: 16px; -fx-border-color: #cfe2ff; -fx-border-radius: 16px;");
            StackPane iconBadge = new StackPane(ZaloIcons.strokeIcon(s[2], 54, Color.web("#0068ff"), 1.7));
            iconBadge.setPrefSize(98, 98);
            iconBadge.setMaxSize(98, 98);
            iconBadge.setStyle("-fx-background-color: #ffffff; -fx-background-radius: 24px; -fx-effect: dropshadow(gaussian, rgba(0,104,255,0.16), 16, 0, 0, 4);");
            heroCard.getChildren().add(iconBadge);
            cardHolder.getChildren().setAll(heroCard);

            slideTitle.setText(s[0]);
            slideDesc.setText(s[1]);

            dotsBox.getChildren().clear();
            for (int i = 0; i < slides.length; i++) {
                javafx.scene.shape.Circle c = new javafx.scene.shape.Circle(i == idx[0] ? 4.5 : 3.5);
                c.setFill(Color.web(i == idx[0] ? "#0068ff" : "#cbd5e1"));
                int target = i;
                c.setStyle("-fx-cursor: hand;");
                c.setOnMouseClicked(ev -> {
                    idx[0] = target;
                    renderSlideRef[0].run();
                });
                dotsBox.getChildren().add(c);
            }
        };
        renderSlideRef[0].run();

        Button prevBtn = new Button();
        prevBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_CHEVRON_LEFT, 22, Color.web("#0068ff"), 2.0));
        prevBtn.setStyle("-fx-background-color: transparent; -fx-min-width: 38px; -fx-min-height: 38px; -fx-background-radius: 999px; -fx-cursor: hand;");
        prevBtn.setOnAction(e -> {
            idx[0] = (idx[0] - 1 + slides.length) % slides.length;
            renderSlideRef[0].run();
        });

        Button nextBtn = new Button();
        nextBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_CHEVRON_RIGHT, 22, Color.web("#0068ff"), 2.0));
        nextBtn.setStyle("-fx-background-color: transparent; -fx-min-width: 38px; -fx-min-height: 38px; -fx-background-radius: 999px; -fx-cursor: hand;");
        nextBtn.setOnAction(e -> {
            idx[0] = (idx[0] + 1) % slides.length;
            renderSlideRef[0].run();
        });

        HBox carouselRow = new HBox(18, prevBtn, cardHolder, nextBtn);
        carouselRow.setAlignment(Pos.CENTER);

        emptyState.getChildren().addAll(h, p, carouselRow, slideTitle, slideDesc, dotsBox);
        VBox.setMargin(slideTitle, new Insets(12, 0, 2, 0));
        VBox.setMargin(dotsBox, new Insets(12, 0, 0, 0));
    }

    private void buildChatArea() {
        // 1. Header
        HBox header = new HBox(12);
        header.getStyleClass().add("chat-header");
        header.setAlignment(Pos.CENTER_LEFT);

        VBox hdrInfo = new VBox(2);
        HBox.setHgrow(hdrInfo, Priority.ALWAYS);
        hdrInfo.setMinWidth(0);
        headerNameLbl.setStyle("-fx-font-size: 16px; -fx-font-weight: 700; -fx-text-fill: #191B24;");
        headerNameLbl.setMinWidth(0);
        headerNameLbl.setMaxWidth(Double.MAX_VALUE);
        headerStatusWrap.setAlignment(Pos.CENTER_LEFT);
        hdrInfo.getChildren().addAll(headerNameLbl, headerStatusWrap);

        hdrAddMemberBtn.getStyleClass().add("hdr-btn");
        hdrAddMemberBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_USER_PLUS, 19, Color.web("#5A5E6E"), 2.0));
        hdrAddMemberBtn.setTooltip(new Tooltip("Thêm thành viên vào nhóm"));
        hdrAddMemberBtn.setVisible(false);
        hdrAddMemberBtn.setManaged(false);
        hdrAddMemberBtn.setOnAction(e -> actions.onOpenAddGroupMember());

        hdrMsgSearchBtn.getStyleClass().add("hdr-btn");
        hdrMsgSearchBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_SEARCH, 19, Color.web("#5A5E6E"), 2.0));
        hdrMsgSearchBtn.setTooltip(new Tooltip("Tìm kiếm tin nhắn"));
        hdrMsgSearchBtn.setOnAction(e -> toggleMsgSearch());

        hdrRightPanelBtn.getStyleClass().add("hdr-btn");
        hdrRightPanelBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_PANEL_RIGHT, 19, Color.web("#5A5E6E"), 2.0));
        hdrRightPanelBtn.setTooltip(new Tooltip("Thông tin hội thoại"));
        hdrRightPanelBtn.setOnAction(e -> actions.onToggleRightPanel());

        HBox hdrActions = new HBox(6, hdrAddMemberBtn, hdrMsgSearchBtn, hdrRightPanelBtn);
        hdrActions.setAlignment(Pos.CENTER_RIGHT);
        header.getChildren().addAll(headerAvatarWrap, hdrInfo, hdrActions);

        // 2. Stranger banner
        strangerBanner.getStyleClass().add("stranger-banner");
        strangerBanner.setAlignment(Pos.CENTER_LEFT);
        strangerText.setStyle("-fx-font-size: 13px; -fx-text-fill: #7A4E00;");
        Region sbSpacer = new Region();
        HBox.setHgrow(sbSpacer, Priority.ALWAYS);
        strangerBanner.getChildren().addAll(strangerText, sbSpacer, strangerActions);
        strangerBanner.setVisible(false);
        strangerBanner.setManaged(false);

        // 3. Inline message search bar
        msgSearchBar.getStyleClass().add("msg-search-bar");
        msgSearchBar.setAlignment(Pos.CENTER_LEFT);
        msgSearchInput.setPromptText("Tìm kiếm trong đoạn chat (Enter: tiếp, Shift+Enter: trước)...");
        msgSearchInput.setStyle("-fx-background-color: #eaf3ff; -fx-border-color: #cfe2ff; -fx-border-radius: 20px; -fx-background-radius: 20px; -fx-padding: 6px 14px; -fx-font-size: 13px;");
        HBox.setHgrow(msgSearchInput, Priority.ALWAYS);
        msgSearchCountLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: #758094; -fx-min-width: 74px; -fx-alignment: center-right;");
        Button prevMatchBtn = smallSquareBtn(ZaloIcons.P_CHEVRON_UP, "Kết quả trước");
        prevMatchBtn.setOnAction(e -> stepMsgSearch(-1));
        Button nextMatchBtn = smallSquareBtn(ZaloIcons.P_CHEVRON_DOWN, "Kết quả tiếp theo");
        nextMatchBtn.setOnAction(e -> stepMsgSearch(1));
        Button closeSearchBtn = new Button("×");
        closeSearchBtn.setStyle("-fx-background-color: transparent; -fx-font-size: 20px; -fx-text-fill: #65676b; -fx-cursor: hand; -fx-padding: 0 4px;");
        closeSearchBtn.setOnAction(e -> closeMsgSearch());
        msgSearchBar.getChildren().addAll(ZaloIcons.strokeIcon(ZaloIcons.P_SEARCH, 16, Color.web("#758094"), 2.0),
                msgSearchInput, msgSearchCountLbl, prevMatchBtn, nextMatchBtn, closeSearchBtn);
        msgSearchBar.setVisible(false);
        msgSearchBar.setManaged(false);

        msgSearchDebounce.setOnFinished(e -> performMsgSearch(msgSearchInput.getText(), true));
        msgSearchInput.textProperty().addListener((o, a, b) -> msgSearchDebounce.playFromStart());
        msgSearchInput.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                e.consume();
                stepMsgSearch(e.isShiftDown() ? -1 : 1);
            } else if (e.getCode() == KeyCode.ESCAPE) {
                closeMsgSearch();
            }
        });

        // 4. Pinned message banner
        pinnedMsgBar.getStyleClass().add("pinned-bar");
        pinnedMsgBar.setAlignment(Pos.CENTER_LEFT);
        pinnedMsgBar.setVisible(false);
        pinnedMsgBar.setManaged(false);

        // 5. Messages container + Floating scroll-to-bottom button
        messagesBox.setPadding(new Insets(18, 22, 24, 22));
        messagesBox.setFillWidth(true);
        messagesBox.setStyle("-fx-background-color: #EBECF0;");
        messagesScroll.getStyleClass().add("messages-scroll");
        messagesScroll.setContent(messagesBox);
        messagesScroll.setFitToWidth(true);
        messagesScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        messagesScroll.addEventFilter(ScrollEvent.SCROLL, ev -> {
            if (ev.getDeltaY() != 0 && messagesBox.getHeight() > messagesScroll.getViewportBounds().getHeight()) {
                double contentH = messagesBox.getHeight() - messagesScroll.getViewportBounds().getHeight();
                if (contentH > 0) {
                    double step = (-ev.getDeltaY() * 2.6) / contentH;
                    messagesScroll.setVvalue(Math.max(0.0, Math.min(1.0, messagesScroll.getVvalue() + step)));
                    ev.consume();
                }
            }
        });

        scrollToBottomBtn.getStyleClass().add("scroll-bottom-fab");
        scrollToBottomBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_DOUBLE_CHEVRON_DOWN, 17, Color.web("#334155"), 2.1));
        scrollToBottomBtn.setTooltip(new Tooltip("Xuống tin nhắn mới nhất"));
        scrollToBottomBtn.setVisible(false);
        scrollToBottomBtn.setManaged(false);
        scrollToBottomBtn.setOnAction(e -> scrollToBottom());
        StackPane.setAlignment(scrollToBottomBtn, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(scrollToBottomBtn, new Insets(0, 18, 14, 0));

        messagesScroll.vvalueProperty().addListener((o, ov, nv) -> {
            boolean show = nv != null && nv.doubleValue() < 0.94 && !messagesBox.getChildren().isEmpty();
            scrollToBottomBtn.setVisible(show);
            scrollToBottomBtn.setManaged(show);
        });

        StackPane messagesViewport = new StackPane(messagesScroll, scrollToBottomBtn);
        VBox.setVgrow(messagesViewport, Priority.ALWAYS);

        // 6. Input bar
        buildInputBar();

        chatArea.getChildren().addAll(header, strangerBanner, msgSearchBar, pinnedMsgBar, messagesViewport, inputBar);

        // [CHAT - File] [CHAT - Image] [CHAT - Video] Hỗ trợ Kéo & Thả tệp/ảnh/video trực tiếp vào khung chat
        chatArea.setOnDragOver(ev -> {
            Dragboard db = ev.getDragboard();
            if (state.currentConvId != null && !messageInput.isDisabled() && db.hasFiles()) {
                ev.acceptTransferModes(TransferMode.COPY);
                if (!chatArea.getStyle().contains("#0068ff")) {
                    chatArea.setStyle("-fx-border-color: #0068ff; -fx-border-width: 2px; -fx-border-style: dashed;");
                }
            }
            ev.consume();
        });
        chatArea.setOnDragExited(ev -> {
            chatArea.setStyle("");
            ev.consume();
        });
        chatArea.setOnDragDropped(ev -> {
            chatArea.setStyle("");
            Dragboard db = ev.getDragboard();
            boolean success = false;
            if (db.hasFiles() && !db.getFiles().isEmpty() && state.currentConvId != null && !messageInput.isDisabled()) {
                Conversation conv = state.conversations.get(state.currentConvId);
                if (conv != null && "dm".equals(conv.type) && !state.isFriend(conv.name)) {
                    actions.onToast("Bạn cần kết bạn trước khi gửi tệp hoặc hình ảnh.", "error");
                } else {
                    actions.onUploadFiles(new ArrayList<>(db.getFiles()));
                    success = true;
                }
            }
            ev.setDropCompleted(success);
            ev.consume();
        });
    }

    private Button smallSquareBtn(String iconPath, String tip) {
        Button b = new Button();
        b.setMinSize(28, 28);
        b.setPrefSize(28, 28);
        b.setStyle("-fx-background-color: #fff; -fx-border-color: #d6deeb; -fx-border-radius: 6px; -fx-background-radius: 6px; -fx-cursor: hand;");
        b.setGraphic(ZaloIcons.strokeIcon(iconPath, 14, Color.web("#4a586e"), 2.2));
        b.setTooltip(new Tooltip(tip));
        return b;
    }

    private void buildInputBar() {
        inputBar.getStyleClass().add("input-bar");

        typingIndicator.setStyle("-fx-font-size: 11px; -fx-text-fill: #7c899c; -fx-font-style: italic; -fx-padding: 2px 4px 0 4px;");
        typingIndicator.setVisible(false);
        typingIndicator.setManaged(false);

        // Upload progress
        uploadProgressBar.setAlignment(Pos.CENTER_LEFT);
        uploadProgressBar.setPadding(new Insets(5, 12, 5, 12));
        uploadProgressBar.setStyle("-fx-background-color: #e8f3ff; -fx-background-radius: 8px;");
        Label upLbl = new Label("Đang tải file...");
        upLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: #0068ff; -fx-font-weight: 600;");
        uploadProgress.setPrefWidth(220);
        HBox.setHgrow(uploadProgress, Priority.ALWAYS);
        uploadProgressBar.getChildren().addAll(upLbl, uploadProgress);
        uploadProgressBar.setVisible(false);
        uploadProgressBar.setManaged(false);

        // Recording bar
        recordingBar.setAlignment(Pos.CENTER_LEFT);
        recordingBar.setPadding(new Insets(8, 14, 8, 14));
        recordingBar.setStyle("-fx-background-color: #ffe0e0; -fx-background-radius: 8px; -fx-border-color: #ffb3b3; -fx-border-radius: 8px;");
        Region recDot = new Region();
        recDot.setMinSize(10, 10);
        recDot.setMaxSize(10, 10);
        recDot.setStyle("-fx-background-color: #e53935; -fx-background-radius: 999px;");
        recTimeLbl.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: #e53935;");
        Region recSp = new Region();
        HBox.setHgrow(recSp, Priority.ALWAYS);
        Button recCancel = new Button("Hủy");
        recCancel.setStyle("-fx-background-color: transparent; -fx-text-fill: #e53935; -fx-font-weight: 700; -fx-cursor: hand;");
        recCancel.setOnAction(e -> cancelRecording());
        Button recSend = new Button("Gửi");
        recSend.getStyleClass().add("btn-danger");
        recSend.setStyle("-fx-padding: 6px 16px;");
        recSend.setOnAction(e -> stopAndSendRecording());
        recordingBar.getChildren().addAll(recDot, recTimeLbl, recSp, recCancel, recSend);
        recordingBar.setVisible(false);
        recordingBar.setManaged(false);

        // Multi-select bottom bar
        multiSelectBar.setAlignment(Pos.CENTER_LEFT);
        multiSelectBar.setMinHeight(54);
        multiSelectBar.setPadding(new Insets(8, 4, 4, 4));
        multiSelectBar.setVisible(false);
        multiSelectBar.setManaged(false);

        // [CHAT - Emoji] [CHAT - Image] [CHAT - File] [CHAT - Sound] Thanh công cụ nhập tin nhắn
        composerToolbar.getStyleClass().add("composer-toolbar");
        composerToolbar.setAlignment(Pos.CENTER_LEFT);

        Button emojiBtn = composerToolBtn(ZaloIcons.P_EMOJI, "Gửi Emoji");
        emojiBtn.setOnAction(e -> toggleEmojiPicker(emojiBtn));

        Button quickImgBtn = composerToolBtn(ZaloIcons.P_IMAGE, "Gửi hình ảnh");
        quickImgBtn.setOnAction(e -> chooseAndUploadFiles(UploadPickerKind.IMAGE));

        Button quickVideoBtn = composerToolBtn(ZaloIcons.P_VIDEO, "Gửi video");
        quickVideoBtn.setOnAction(e -> chooseAndUploadFiles(UploadPickerKind.VIDEO));

        Button quickAudioBtn = composerToolBtn(ZaloIcons.P_MUSIC, "Gửi file âm thanh");
        quickAudioBtn.setOnAction(e -> chooseAndUploadFiles(UploadPickerKind.AUDIO));

        attachBtn.getStyleClass().add("inp-btn");
        attachBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_PAPERCLIP, 19, Color.web("#5A5E6E"), 2.0));
        attachBtn.setTooltip(new Tooltip("Đính kèm file"));
        attachBtn.setOnAction(e -> chooseAndUploadFiles(UploadPickerKind.ALL));

        micBtn.getStyleClass().add("inp-btn");
        micBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_MIC, 19, Color.web("#5A5E6E"), 2.0));
        micBtn.setTooltip(new Tooltip("Gửi tin nhắn thoại"));
        micBtn.setOnAction(e -> toggleRecording());

        composerToolbar.getChildren().addAll(emojiBtn, quickImgBtn, quickVideoBtn, quickAudioBtn, attachBtn, micBtn);

        // Reply preview bar
        replyPreviewBar.getStyleClass().add("reply-preview-box");
        replyPreviewBar.setAlignment(Pos.CENTER_LEFT);
        replyPreviewBar.setVisible(false);
        replyPreviewBar.setManaged(false);

        // Input row (single-row inline color-emoji composer overlay)
        HBox inputRow = new HBox(8);
        inputRow.setAlignment(Pos.CENTER_LEFT);
        inputRow.setPadding(new Insets(10, 16, 10, 16));

        replyMentionChip.setAlignment(Pos.CENTER);
        replyMentionChip.setStyle("-fx-background-color: #E5EFFA; -fx-background-radius: 6px; -fx-padding: 3px 8px;");
        replyMentionLbl.setStyle("-fx-text-fill: #0052CC; -fx-font-size: 13.5px; -fx-font-weight: 600; -fx-cursor: hand;");
        Tooltip.install(replyMentionLbl, new Tooltip("Bấm để bỏ @nhắc tên"));
        replyMentionChip.getChildren().add(replyMentionLbl);
        replyMentionChip.setOnMouseClicked(e -> clearReplyMention());
        replyMentionChip.setVisible(false);
        replyMentionChip.setManaged(false);

        messageInput.getStyleClass().add("composer-textarea");
        messageInput.setPromptText("Nhập @, tin nhắn...");
        messageInput.setWrapText(true);
        messageInput.setPrefRowCount(1);
        messageInput.setMinHeight(36);
        messageInput.setPrefHeight(36);
        messageInput.setMaxHeight(110);

        richCaretBar.setMinSize(1.5, 18);
        richCaretBar.setPrefSize(1.5, 18);
        richCaretBar.setMaxSize(1.5, 18);
        richCaretBar.setTranslateY(2);
        richCaretBar.setStyle("-fx-background-color: #191B24;");
        richCaretBlink.getKeyFrames().setAll(new javafx.animation.KeyFrame(
                Duration.millis(530),
                ev -> richCaretBar.setVisible(!richCaretBar.isVisible())
        ));
        richCaretBlink.setCycleCount(javafx.animation.Animation.INDEFINITE);

        richComposerFlow.setLineSpacing(3);
        richComposerFlow.setPadding(new Insets(6, 4, 4, 2));
        richComposerFlow.prefWidthProperty().bind(composerInputStack.widthProperty().subtract(10));

        richComposerScroll.setContent(richComposerFlow);
        richComposerScroll.setFitToWidth(true);
        richComposerScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        richComposerScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        richComposerScroll.setMouseTransparent(true);
        richComposerScroll.setFocusTraversable(false);
        richComposerScroll.setMinHeight(36);
        richComposerScroll.setPrefHeight(36);
        richComposerScroll.setMaxHeight(110);
        richComposerScroll.setStyle("-fx-background-color: transparent; -fx-background: transparent; -fx-border-width: 0; -fx-padding: 0;");
        richComposerScroll.setVisible(false);

        composerInputStack.setAlignment(Pos.CENTER_LEFT);
        composerInputStack.getChildren().addAll(messageInput, richComposerScroll);
        HBox.setHgrow(composerInputStack, Priority.ALWAYS);

        Button inlineEmojiBtn = composerToolBtn(ZaloIcons.P_EMOJI, "Biểu cảm");
        inlineEmojiBtn.setOnAction(e -> toggleEmojiPicker(inlineEmojiBtn));

        quickLikeBtn.setGraphic(ColorEmojiManager.createEmojiNode("👍", 20));
        quickLikeBtn.setStyle("-fx-background-color: transparent; -fx-min-width: 36px; -fx-min-height: 36px; -fx-cursor: hand; -fx-padding: 0;");
        quickLikeBtn.setTooltip(new Tooltip("Gửi thích (👍)"));
        quickLikeBtn.setOnAction(e -> sendQuickLike());

        sendBtn.getStyleClass().add("composer-send-btn");
        sendBtn.setGraphic(ZaloIcons.fillIcon(ZaloIcons.P_SEND_FILL, 17, Color.WHITE));
        sendBtn.setTooltip(new Tooltip("Gửi"));
        sendBtn.setVisible(false);
        sendBtn.setManaged(false);
        sendBtn.setOnAction(e -> sendMessage());

        inputRow.getChildren().addAll(replyMentionChip, composerInputStack, inlineEmojiBtn, quickLikeBtn, sendBtn);
        composerShell.getChildren().addAll(composerToolbar, replyPreviewBar, inputRow);

        inputBar.getChildren().addAll(typingIndicator, uploadProgressBar, recordingBar, multiSelectBar, composerShell);

        // Input events
        messageInput.textProperty().addListener((o, oldVal, newVal) -> {
            updateComposerHeight();
            updateComposerActionBtn();
            renderInlineEmojiOverlay();
            handleTypingNotify();
            handleMentionAutocomplete();
        });
        messageInput.caretPositionProperty().addListener((o, ov, nv) -> renderInlineEmojiOverlay());
        messageInput.focusedProperty().addListener((o, ov, nv) -> renderInlineEmojiOverlay());
        messageInput.selectionProperty().addListener((o, ov, nv) -> renderInlineEmojiOverlay());

        messageInput.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            // [CHAT - Image] [CHAT - File] Dán ảnh chụp màn hình hoặc tệp bằng Ctrl+V
            if (e.isControlDown() && e.getCode() == KeyCode.V) {
                if (tryHandleClipboardMediaPaste()) {
                    e.consume();
                    return;
                }
            }
            if (e.getCode() == KeyCode.BACK_SPACE && state.replyMention != null
                    && messageInput.getCaretPosition() == 0 && messageInput.getSelectedText().isEmpty()) {
                e.consume();
                clearReplyMention();
                return;
            }
            if (e.getCode() == KeyCode.ESCAPE && mentionPopup.isShowing()) {
                e.consume();
                mentionPopup.hide();
                return;
            }
            if (e.getCode() == KeyCode.ENTER && !e.isShiftDown()) {
                if (mentionPopup.isShowing() && mentionPopup.getContent().get(0) instanceof VBox box && !box.getChildren().isEmpty()) {
                    if (box.getChildren().get(0) instanceof Button firstOpt) {
                        e.consume();
                        firstOpt.fire();
                        return;
                    }
                }
                e.consume();
                sendMessage();
            }
        });
    }

    private boolean tryHandleClipboardMediaPaste() {
        Conversation conv = state.currentConvId != null ? state.conversations.get(state.currentConvId) : null;
        if (conv == null || messageInput.isDisabled()) return false;

        Clipboard cb = Clipboard.getSystemClipboard();
        if (cb.hasFiles() && !cb.getFiles().isEmpty()) {
            if ("dm".equals(conv.type) && !state.isFriend(conv.name)) {
                actions.onToast("Bạn cần kết bạn trước khi gửi tệp hoặc ảnh.", "error");
                return true;
            }
            actions.onUploadFiles(new ArrayList<>(cb.getFiles()));
            return true;
        }
        if (cb.hasImage()) {
            Image img = cb.getImage();
            if (img == null || img.getWidth() <= 0 || img.getHeight() <= 0) return false;
            if ("dm".equals(conv.type) && !state.isFriend(conv.name)) {
                actions.onToast("Bạn cần kết bạn trước khi gửi hình ảnh.", "error");
                return true;
            }
            try {
                int w = (int) Math.round(img.getWidth());
                int h = (int) Math.round(img.getHeight());
                BufferedImage bi = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                PixelReader pr = img.getPixelReader();
                if (pr == null) return false;
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        bi.setRGB(x, y, pr.getArgb(x, y));
                    }
                }
                File tmp = Files.createTempFile("zchat_paste_", ".png").toFile();
                tmp.deleteOnExit();
                ImageIO.write(bi, "png", tmp);
                actions.onUploadFiles(List.of(tmp));
                return true;
            } catch (Exception ex) {
                actions.onToast("Không thể đọc ảnh từ Clipboard: " + ex.getMessage(), "error");
                return true;
            }
        }
        return false;
    }

    private Button composerToolBtn(String iconPath, String tip) {
        Button b = new Button();
        b.getStyleClass().add("inp-btn");
        b.setGraphic(ZaloIcons.strokeIcon(iconPath, 19, Color.web("#52627a"), 2.0));
        b.setTooltip(new Tooltip(tip));
        return b;
    }

    private void updateComposerHeight() {
        String txt = Objects.toString(messageInput.getText(), "");
        int lines = Math.max(1, txt.split("\n", -1).length);
        int estWrap = (int) Math.ceil(txt.length() / 56.0);
        int totalLines = Math.min(4, Math.max(lines, estWrap));
        double h = Math.max(36, 36 + (totalLines - 1) * 20);
        messageInput.setPrefHeight(h);
        richComposerScroll.setPrefHeight(h);
    }

    private void renderInlineEmojiOverlay() {
        String text = Objects.toString(messageInput.getText(), "");
        if (text.isEmpty() || !ColorEmojiManager.containsEmoji(text)) {
            messageInput.getStyleClass().remove("composer-textarea-hidden-text");
            richComposerFlow.getChildren().clear();
            richComposerScroll.setVisible(false);
            richCaretBlink.stop();
            return;
        }
        if (!messageInput.getStyleClass().contains("composer-textarea-hidden-text")) {
            messageInput.getStyleClass().add("composer-textarea-hidden-text");
        }
        int caretPos = Math.max(0, Math.min(messageInput.getCaretPosition(), text.length()));
        if (caretPos > 0 && caretPos < text.length() && Character.isLowSurrogate(text.charAt(caretPos))) {
            caretPos++;
        }

        richComposerFlow.getChildren().clear();
        String style = "-fx-fill: #191B24; -fx-font-size: 14px;";
        if (caretPos > 0) {
            ColorEmojiManager.appendTextWithColorEmojis(richComposerFlow, text.substring(0, caretPos), style, 21);
        }
        if (messageInput.isFocused()) {
            richCaretBar.setVisible(true);
            richComposerFlow.getChildren().add(richCaretBar);
            richCaretBlink.playFromStart();
        } else {
            richCaretBlink.stop();
        }
        if (caretPos < text.length()) {
            ColorEmojiManager.appendTextWithColorEmojis(richComposerFlow, text.substring(caretPos), style, 21);
        }

        richComposerScroll.setPrefHeight(messageInput.getPrefHeight());
        richComposerScroll.setVisible(true);
        if (caretPos >= Math.max(0, text.length() - 2)) {
            richComposerScroll.setVvalue(1.0);
        }
    }

    public void showEmptyState() {
        emptyState.setVisible(true);
        emptyState.setManaged(true);
        chatArea.setVisible(false);
        chatArea.setManaged(false);
    }

    public void showChatForConversation(Conversation conv) {
        bubbleFactory.stopAllActiveMedia();
        emptyState.setVisible(false);
        emptyState.setManaged(false);
        chatArea.setVisible(true);
        chatArea.setManaged(true);

        boolean isGroup = "group".equals(conv.type);
        boolean isMyDocs = !isGroup && ("My Documents".equalsIgnoreCase(conv.name) || Objects.equals(state.username, conv.name));
        GroupInfo g = isGroup ? state.groups.get(conv.id.replace("group:", "")) : null;

        if (isGroup) {
            headerAvatarWrap.getChildren().setAll(ZaloIcons.createGroupAvatar(g, 48, net));
        } else if (isMyDocs) {
            StackPane docAva = new StackPane(ZaloIcons.fillIcon(ZaloIcons.P_FOLDER, 22, Color.WHITE));
            docAva.setMinSize(48, 48);
            docAva.setPrefSize(48, 48);
            docAva.setMaxSize(48, 48);
            docAva.setStyle("-fx-background-color: #0068FF; -fx-background-radius: 9999px;");
            headerAvatarWrap.getChildren().setAll(docAva);
        } else {
            headerAvatarWrap.getChildren().setAll(ZaloIcons.createUserAvatar(conv.name, 48, state, net, false, false));
        }
        headerNameLbl.setText(Objects.toString(conv.name, "-"));

        boolean canAddMember = isGroup && (g == null || Objects.equals(g.createdBy, state.username) || !g.getSetting("requireApproval", false));
        hdrAddMemberBtn.setVisible(canAddMember);
        hdrAddMemberBtn.setManaged(canAddMember);

        updateHeaderStatus();
        updateStrangerBanner();
        updateComposerPermissions();
        updateComposerActionBtn();
        renderPinnedBanner();
        renderMessages(true);
        renderMultiSelectBar();
        messageInput.requestFocus();
    }

    public void updateHeaderStatus() {
        Conversation conv = state.conversations.get(state.currentConvId);
        if (conv == null) return;
        headerStatusWrap.getChildren().clear();
        if ("dm".equals(conv.type)) {
            boolean isMyDocs = "My Documents".equalsIgnoreCase(conv.name) || Objects.equals(state.username, conv.name);
            if (isMyDocs) {
                Label lbl = new Label("Lưu và đồng bộ dữ liệu giữa các thiết bị");
                lbl.setStyle("-fx-font-size: 12px; -fx-font-weight: 500; -fx-text-fill: #5A5E6E;");
                headerStatusWrap.getChildren().add(lbl);
                return;
            }
            boolean online = state.isOnline(conv.name);
            String lastSeen = state.lastSeenMap.get(conv.name);
            if (lastSeen == null && state.userProfiles.get(conv.name) != null) {
                lastSeen = state.userProfiles.get(conv.name).lastSeen;
            }
            Label lbl = new Label(Models.formatPresenceStatus(conv.name, online, lastSeen));
            lbl.setStyle("-fx-font-size: 12px; -fx-font-weight: 500; -fx-text-fill: " + (online ? "#1F9D55;" : "#5A5E6E;"));
            headerStatusWrap.getChildren().add(lbl);
        } else if ("group".equals(conv.type)) {
            GroupInfo g = state.groups.get(conv.id.replace("group:", ""));
            int cnt = g != null ? g.members.size() : 0;
            HBox link = new HBox(5, ZaloIcons.strokeIcon(ZaloIcons.P_USER, 13, Color.web("#5A5E6E"), 2.0),
                    new Label(cnt + " thành viên"));
            link.setAlignment(Pos.CENTER_LEFT);
            link.setStyle("-fx-cursor: hand;");
            if (link.getChildren().get(1) instanceof Label l) {
                l.setStyle("-fx-font-size: 12.5px; -fx-font-weight: 500; -fx-text-fill: #5A5E6E;");
            }
            link.setOnMouseClicked(e -> actions.onOpenRightPanelMembers());
            headerStatusWrap.getChildren().add(link);
        }
    }

    public void updateStrangerBanner() {
        Conversation conv = state.conversations.get(state.currentConvId);
        if (conv == null || !"dm".equals(conv.type)) {
            strangerBanner.setVisible(false);
            strangerBanner.setManaged(false);
            attachBtn.setVisible(true);
            attachBtn.setManaged(true);
            micBtn.setVisible(true);
            micBtn.setManaged(true);
            return;
        }
        String other = conv.name;
        boolean isMyDocs = "My Documents".equalsIgnoreCase(other) || Objects.equals(state.username, other);
        boolean isFriend = isMyDocs || state.isFriend(other);
        attachBtn.setVisible(isFriend);
        attachBtn.setManaged(isFriend);
        micBtn.setVisible(isFriend);
        micBtn.setManaged(isFriend);

        if (isFriend) {
            strangerBanner.setVisible(false);
            strangerBanner.setManaged(false);
            return;
        }
        strangerBanner.setVisible(true);
        strangerBanner.setManaged(true);
        strangerActions.getChildren().clear();

        AppState.RelationshipInfo relInfo = state.getRelationshipWith(other);
        Button act = new Button();
        switch (relInfo.rel()) {
            case "pending_sent" -> {
                act.setText("Hủy lời mời");
                act.getStyleClass().add("gm-btn");
                act.setOnAction(e -> actions.onCancelFriendRequest(relInfo.requestId(), other));
            }
            case "pending_received" -> {
                act.setText("Đồng ý kết bạn");
                act.getStyleClass().add("btn-primary");
                act.setStyle("-fx-font-size: 12px; -fx-padding: 5px 12px;");
                act.setOnAction(e -> actions.onAcceptFriendRequest(relInfo.requestId(), other));
            }
            default -> {
                act.setText("+ Kết bạn");
                act.getStyleClass().add("btn-primary");
                act.setStyle("-fx-font-size: 12px; -fx-padding: 5px 12px;");
                act.setOnAction(e -> actions.onSendFriendRequest(other));
            }
        }
        strangerActions.getChildren().add(act);
    }

    public void updateComposerPermissions() {
        Conversation conv = state.conversations.get(state.currentConvId);
        if (conv == null) return;
        if ("group".equals(conv.type)) {
            GroupInfo g = state.groups.get(conv.id.replace("group:", ""));
            boolean isOwner = g != null && Objects.equals(g.createdBy, state.username);
            boolean allowSend = isOwner || g == null || g.getSetting("allowSendMessage", true);
            boolean canAddMember = isOwner || g == null || !g.getSetting("requireApproval", false);
            hdrAddMemberBtn.setVisible(canAddMember);
            hdrAddMemberBtn.setManaged(canAddMember);
            messageInput.setDisable(!allowSend);
            composerToolbar.setDisable(!allowSend);
            quickLikeBtn.setDisable(!allowSend);
            sendBtn.setDisable(!allowSend);
            messageInput.setPromptText(allowSend
                    ? "Nhập @, tin nhắn tới " + conv.name
                    : "Trưởng nhóm đã tạm khóa quyền gửi tin nhắn");
        } else {
            messageInput.setDisable(false);
            composerToolbar.setDisable(false);
            quickLikeBtn.setDisable(false);
            sendBtn.setDisable(false);
            messageInput.setPromptText(state.isFriend(conv.name)
                    ? "Nhập @, tin nhắn tới " + conv.name
                    : "Nhắn tin cho người lạ...");
        }
    }

    public void renderPinnedBanner() {
        Conversation conv = state.conversations.get(state.currentConvId);
        PinnedMessageInfo pin = conv != null ? conv.pinnedMessage : null;
        if (pin == null || pin.messageId == null || pin.messageId.isBlank()) {
            pinnedMsgBar.setVisible(false);
            pinnedMsgBar.setManaged(false);
            pinnedMsgBar.getChildren().clear();
            return;
        }
        pinnedMsgBar.getChildren().clear();
        StackPane icoWrap = new StackPane(ZaloIcons.strokeIcon(ZaloIcons.P_PIN, 14, Color.web("#0068ff"), 2.0));
        icoWrap.setMinSize(26, 26);
        icoWrap.setMaxSize(26, 26);
        icoWrap.setStyle("-fx-background-color: #e5efff; -fx-background-radius: 999px;");

        String preview = (pin.content != null && !pin.content.isBlank())
                ? pin.content
                : (pin.filename != null ? "[Tệp] " + pin.filename : "Tin nhắn đã ghim");
        VBox textCol = new VBox(1);
        HBox.setHgrow(textCol, Priority.ALWAYS);
        Label t1 = new Label("Tin nhắn đã ghim");
        t1.setStyle("-fx-font-size: 12px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
        Label t2 = new Label(Objects.toString(pin.sender, "") + ": " + preview);
        t2.setStyle("-fx-font-size: 12.5px; -fx-text-fill: #52627a;");
        textCol.getChildren().addAll(t1, t2);

        Button unpinBtn = new Button("Bỏ ghim");
        unpinBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: #758398; -fx-font-size: 13px; -fx-cursor: hand; -fx-padding: 4px 8px;");
        unpinBtn.setOnAction(e -> {
            e.consume();
            actions.onUnpinMessage();
        });

        pinnedMsgBar.getChildren().addAll(icoWrap, textCol, unpinBtn);
        pinnedMsgBar.setOnMouseClicked(e -> {
            if (!(e.getTarget() instanceof Button)) jumpToMessage(pin.messageId);
        });
        pinnedMsgBar.setVisible(true);
        pinnedMsgBar.setManaged(true);
    }

    public void renderMessages(boolean forceBottom) {
        Conversation conv = state.conversations.get(state.currentConvId);
        if (conv == null) return;

        double prevV = messagesScroll.getVvalue();
        boolean nearBottom = prevV > 0.92 || messagesBox.getChildren().isEmpty();
        boolean sameConv = Objects.equals(lastRenderedConvId, state.currentConvId);
        lastRenderedConvId = state.currentConvId;

        messagesBox.getChildren().clear();
        messageNodeIndex.clear();

        if (conv.messages.isEmpty()) {
            VBox wm = new VBox(6);
            wm.setAlignment(Pos.CENTER);
            wm.setPadding(new Insets(120, 24, 120, 24));
            Label t = new Label("Hãy bắt đầu cuộc trò chuyện");
            t.setStyle("-fx-font-size: 26px; -fx-font-weight: 800; -fx-text-fill: rgba(105,120,145,0.28);");
            Label s = new Label("Gửi tin nhắn hoặc chia sẻ tệp với " + conv.name);
            s.setStyle("-fx-font-size: 13px; -fx-font-weight: 500; -fx-text-fill: rgba(105,120,145,0.48);");
            wm.getChildren().addAll(t, s);
            messagesBox.getChildren().add(wm);
            return;
        }

        Set<String> matchedSet = state.msgSearchActive ? new HashSet<>(state.msgSearchMatchedMsgIds) : Set.of();
        String targetMatchId = (state.msgSearchActive && !state.msgSearchMatchedMsgIds.isEmpty()
                && state.msgSearchIndex >= 0 && state.msgSearchIndex < state.msgSearchMatchedMsgIds.size())
                ? state.msgSearchMatchedMsgIds.get(state.msgSearchIndex)
                : null;
        String activeSearchQ = state.msgSearchActive ? state.msgSearchQuery : null;

        String lastDay = "";
        MessageItem previous = null;
        List<MessageItem> msgs = conv.messages;

        for (int i = 0; i < msgs.size(); i++) {
            MessageItem msg = msgs.get(i);
            boolean isSys = "system".equalsIgnoreCase(msg.type)
                    || "system".equalsIgnoreCase(msg.messageType)
                    || "SYSTEM".equals(msg.from);
            // [CHAT - Time] Dải phân cách lịch sử kiểu Zalo PC (vd: "15:25 Hôm nay", "T2 09/11/2026", "22:10 23/11/2026")
            String day = Models.getDayLabel(msg.timestamp);
            boolean showedDayBreak = false;

            if (!day.isEmpty() && !day.equals(lastDay)) {
                String labelTxt = ("Hôm nay".equals(day) || "Hôm qua".equals(day))
                        ? Models.formatTimeOnly(msg.timestamp) + " " + day
                        : day;
                messagesBox.getChildren().add(centeredPill(labelTxt));
                lastDay = day;
                previous = null;
                showedDayBreak = true;
            }

            if (isSys) {
                messagesBox.getChildren().add(bubbleFactory.createMessageNode(
                        msg, false, true, false, messageNodeIndex, matchedSet, targetMatchId, activeSearchQ));
                previous = null;
                continue;
            }

            Instant curInst = Models.parseInstantSafe(msg.timestamp);
            Instant prevInst = previous != null ? Models.parseInstantSafe(previous.timestamp) : null;
            long gapMs = (curInst != null && prevInst != null)
                    ? ChronoUnit.MILLIS.between(prevInst, curInst)
                    : Long.MAX_VALUE;

            boolean startsNewGroup = previous == null || !Objects.equals(previous.from, msg.from) || gapMs >= 300_000L;
            if (!showedDayBreak && gapMs >= 600_000L) {
                String gapPill = ("Hôm nay".equals(day) || "Hôm qua".equals(day))
                        ? Models.formatTimeOnly(msg.timestamp) + " " + day
                        : Models.formatTimeOnly(msg.timestamp) + " " + Models.formatDateShort(msg.timestamp);
                messagesBox.getChildren().add(centeredPill(gapPill));
            }

            MessageItem next = (i + 1 < msgs.size()) ? msgs.get(i + 1) : null;
            boolean nextIsSys = next != null && ("system".equalsIgnoreCase(next.type)
                    || "system".equalsIgnoreCase(next.messageType)
                    || "SYSTEM".equals(next.from));
            Instant nextInst = next != null ? Models.parseInstantSafe(next.timestamp) : null;
            long nextGap = (nextInst != null && curInst != null)
                    ? ChronoUnit.MILLIS.between(curInst, nextInst)
                    : Long.MAX_VALUE;
            boolean nextSameDay = next != null && Models.getDayLabel(next.timestamp).equals(day);
            boolean isLastInGroup = next == null || nextIsSys || !nextSameDay
                    || !Objects.equals(next.from, msg.from) || nextGap >= 300_000L;
            boolean isVeryLastMine = (i == msgs.size() - 1)
                    && Objects.equals(msg.from, state.username)
                    && !"revoked".equalsIgnoreCase(msg.type);

            messagesBox.getChildren().add(bubbleFactory.createMessageNode(
                    msg, !startsNewGroup, isLastInGroup, isVeryLastMine,
                    messageNodeIndex, matchedSet, targetMatchId, activeSearchQ));
            previous = msg;
        }

        if (forceBottom || !sameConv || nearBottom) {
            scrollToBottom();
        } else {
            javafx.application.Platform.runLater(() -> messagesScroll.setVvalue(prevV));
        }
    }

    /** Chèn nhanh 1 tin nhắn mới vào cuối danh sách (O(1)) thay vì dựng lại toàn bộ bong bóng chat. */
    public void appendSingleMessage(MessageItem msg) {
        if (msg == null || state.msgSearchActive || state.multiSelectMode) {
            renderMessages(true);
            return;
        }
        Conversation conv = state.conversations.get(state.currentConvId);
        if (conv == null || conv.messages.isEmpty() || !Objects.equals(lastRenderedConvId, state.currentConvId)
                || conv.messages.size() == 1 || messagesBox.getChildren().isEmpty()) {
            renderMessages(true);
            return;
        }

        // Xóa pill trạng thái cũ trên tin nhắn trước đó
        Node prevNode = messagesBox.getChildren().get(messagesBox.getChildren().size() - 1);
        Node oldPill = prevNode.lookup("#delivery-status-pill");
        if (oldPill != null && oldPill.getParent() instanceof Pane p) {
            p.getChildren().remove(oldPill);
        }

        int size = conv.messages.size();
        MessageItem prevMsg = conv.messages.get(size - 2);
        String prevDay = Models.getDayLabel(prevMsg.timestamp);
        String curDay = Models.getDayLabel(msg.timestamp);

        boolean prevIsSys = "system".equalsIgnoreCase(prevMsg.type)
                || "system".equalsIgnoreCase(prevMsg.messageType)
                || "SYSTEM".equals(prevMsg.from);
        boolean curIsSys = "system".equalsIgnoreCase(msg.type)
                || "system".equalsIgnoreCase(msg.messageType)
                || "SYSTEM".equals(msg.from);

        Instant curInst = Models.parseInstantSafe(msg.timestamp);
        Instant prevInst = Models.parseInstantSafe(prevMsg.timestamp);
        long gapMs = (curInst != null && prevInst != null)
                ? ChronoUnit.MILLIS.between(prevInst, curInst)
                : Long.MAX_VALUE;

        boolean showedDayBreak = false;
        if (!curDay.isEmpty() && !curDay.equals(prevDay)) {
            String labelTxt = ("Hôm nay".equals(curDay) || "Hôm qua".equals(curDay))
                    ? Models.formatTimeOnly(msg.timestamp) + " " + curDay
                    : curDay;
            messagesBox.getChildren().add(centeredPill(labelTxt));
            showedDayBreak = true;
        }

        boolean startsNewGroup = prevIsSys || showedDayBreak || !Objects.equals(prevMsg.from, msg.from) || gapMs >= 300_000L;
        if (!curIsSys && !showedDayBreak && gapMs >= 600_000L) {
            String gapPill = ("Hôm nay".equals(curDay) || "Hôm qua".equals(curDay))
                    ? Models.formatTimeOnly(msg.timestamp) + " " + curDay
                    : Models.formatTimeOnly(msg.timestamp) + " " + Models.formatDateShort(msg.timestamp);
            messagesBox.getChildren().add(centeredPill(gapPill));
        }

        // Nếu tin trước thuộc cùng cụm sender (< 5 phút), cập nhật riêng node trước để bỏ giờ dư bên trong
        if (!curIsSys && !startsNewGroup && prevMsg.messageId != null) {
            Node existingPrev = messageNodeIndex.get(prevMsg.messageId);
            int idx = existingPrev != null ? messagesBox.getChildren().indexOf(existingPrev) : -1;
            if (idx >= 0) {
                boolean prevGrouped = false;
                if (size >= 3) {
                    MessageItem beforePrev = conv.messages.get(size - 3);
                    Instant bInst = Models.parseInstantSafe(beforePrev.timestamp);
                    long g2 = (prevInst != null && bInst != null) ? ChronoUnit.MILLIS.between(bInst, prevInst) : Long.MAX_VALUE;
                    prevGrouped = Objects.equals(beforePrev.from, prevMsg.from)
                            && g2 < 300_000L
                            && Models.getDayLabel(beforePrev.timestamp).equals(prevDay);
                }
                Node updatedPrev = bubbleFactory.createMessageNode(
                        prevMsg, prevGrouped, false, false, messageNodeIndex, Set.of(), null, null);
                messagesBox.getChildren().set(idx, updatedPrev);
            }
        }

        boolean isVeryLastMine = !curIsSys
                && Objects.equals(msg.from, state.username)
                && !"revoked".equalsIgnoreCase(msg.type);
        Node newNode = curIsSys
                ? bubbleFactory.createMessageNode(msg, false, true, false, messageNodeIndex, Set.of(), null, null)
                : bubbleFactory.createMessageNode(msg, !startsNewGroup, true, isVeryLastMine, messageNodeIndex, Set.of(), null, null);
        messagesBox.getChildren().add(newNode);

        while (messagesBox.getChildren().size() > 140) {
            messagesBox.getChildren().remove(0);
        }
        scrollToBottom();
    }

    /** Cập nhật trực tiếp trạng thái Đã gửi / Đã nhận / Đã xem trên tin cuối cùng (O(1)). */
    public void updateLastDeliveryPill() {
        Conversation conv = state.conversations.get(state.currentConvId);
        if (conv == null || conv.messages.isEmpty() || messagesBox.getChildren().isEmpty()) return;
        MessageItem lastMsg = conv.messages.get(conv.messages.size() - 1);
        if (!Objects.equals(lastMsg.from, state.username)) return;

        Node lastRow = messagesBox.getChildren().get(messagesBox.getChildren().size() - 1);
        Node pillNode = lastRow.lookup("#delivery-status-pill");
        if (!(pillNode instanceof Label delivLbl)) return;

        boolean inDm = "dm".equals(conv.type);
        GroupInfo groupObj = !inDm ? state.groups.get(conv.id.replace("group:", "")) : null;
        boolean peerOnline = inDm
                ? (conv.name != null && state.isOnline(conv.name))
                : (groupObj != null && groupObj.members.stream().anyMatch(u -> !Objects.equals(u, state.username) && state.isOnline(u)));

        boolean isSeen = false;
        if (conv.peerLastReadAt != null && !conv.peerLastReadAt.isBlank()
                && lastMsg.timestamp != null && !lastMsg.timestamp.isBlank()) {
            Instant readInst = Models.parseInstantSafe(conv.peerLastReadAt);
            Instant msgInst = Models.parseInstantSafe(lastMsg.timestamp);
            if (readInst != null && msgInst != null) {
                isSeen = !readInst.isBefore(msgInst);
            } else {
                isSeen = conv.peerLastReadAt.compareTo(lastMsg.timestamp) >= 0;
            }
        }
        delivLbl.setText(isSeen ? "✓✓ Đã xem" : (peerOnline ? "✓✓ Đã nhận" : "✓ Đã gửi"));
        delivLbl.getStyleClass().removeAll("msg-seen-pill", "msg-delivered-pill");
        delivLbl.getStyleClass().add(isSeen ? "msg-seen-pill" : "msg-delivered-pill");
    }

    private HBox centeredPill(String text) {
        HBox wrap = new HBox();
        wrap.setAlignment(Pos.CENTER);
        wrap.setPadding(new Insets(10, 0, 8, 0));
        Label lbl = new Label(text);
        lbl.getStyleClass().add("msg-day-pill");
        wrap.getChildren().add(lbl);
        return wrap;
    }

    public void scrollToBottom() {
        javafx.application.Platform.runLater(() -> {
            messagesScroll.layout();
            messagesScroll.setVvalue(1.0);
        });
    }

    public void jumpToMessage(String messageId) {
        Node target = messageNodeIndex.get(messageId);
        if (target == null) {
            actions.onToast("Tin nhắn này không nằm trong lịch sử hiển thị hiện tại.", "info");
            return;
        }
        javafx.application.Platform.runLater(() -> {
            messagesBox.layout();
            double totalH = messagesBox.getBoundsInLocal().getHeight();
            double viewH = messagesScroll.getViewportBounds().getHeight();
            if (totalH > viewH) {
                double y = target.getBoundsInParent().getMinY();
                double v = Math.max(0.0, Math.min(1.0, (y - viewH * 0.35) / (totalH - viewH)));
                messagesScroll.setVvalue(v);
            }
            String origStyle = target.getStyle();
            target.setStyle("-fx-background-color: rgba(0, 104, 255, 0.14); -fx-background-radius: 10px;");
            PauseTransition pt = new PauseTransition(Duration.millis(1500));
            pt.setOnFinished(e -> target.setStyle(origStyle));
            pt.play();
        });
    }

    // ── Reply & @Mention ───────────────────────────────────────────────────────

    public void startReplyTo(MessageItem msg) {
        state.replyTo = msg;
        boolean inGroup = state.currentConvId != null && state.currentConvId.startsWith("group:");
        state.replyMention = (inGroup && msg.from != null && !msg.from.equals(state.username)) ? msg.from : null;
        renderReplyMentionChip();
        updateComposerActionBtn();

        replyPreviewBar.getChildren().clear();
        VBox info = new VBox(2);
        info.setStyle("-fx-border-color: #0068ff; -fx-border-width: 0 0 0 2.5px; -fx-padding: 0 0 0 10px;");
        HBox.setHgrow(info, Priority.ALWAYS);

        HBox top = new HBox(5, ZaloIcons.fillIcon(ZaloIcons.P_QUOTE_FILL, 12, Color.web("#52627a")),
                new Label("Trả lời " + Objects.toString(msg.from, "")));
        top.setAlignment(Pos.CENTER_LEFT);
        if (top.getChildren().get(1) instanceof Label l) {
            l.setStyle("-fx-font-size: 12.5px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
        }
        String sum = Models.summarizeReplyTarget(msg);
        if (sum.length() > 120) sum = sum.substring(0, 120);
        Label txtLbl = new Label(sum);
        txtLbl.setStyle("-fx-font-size: 12.5px; -fx-text-fill: #52627a;");
        info.getChildren().addAll(top, txtLbl);

        Button close = new Button("×");
        close.setStyle("-fx-background-color: transparent; -fx-font-size: 18px; -fx-text-fill: #52627a; -fx-cursor: hand;");
        close.setOnAction(e -> clearReply());

        replyPreviewBar.getChildren().add(info);
        if (msg.fileId != null && Objects.toString(msg.mimeType, "").startsWith("image/")) {
            ImageView thumb = new ImageView();
            thumb.setFitWidth(34);
            thumb.setFitHeight(34);
            thumb.setPreserveRatio(false);
            net.loadImage(msg.fileId).thenAccept(img -> {
                if (img != null && !img.isError()) javafx.application.Platform.runLater(() -> thumb.setImage(img));
            });
            replyPreviewBar.getChildren().add(thumb);
        }
        replyPreviewBar.getChildren().add(close);
        replyPreviewBar.setVisible(true);
        replyPreviewBar.setManaged(true);
        messageInput.requestFocus();
    }

    public void clearReply() {
        state.replyTo = null;
        state.replyMention = null;
        replyPreviewBar.setVisible(false);
        replyPreviewBar.setManaged(false);
        replyPreviewBar.getChildren().clear();
        renderReplyMentionChip();
        updateComposerActionBtn();
    }

    private void clearReplyMention() {
        state.replyMention = null;
        renderReplyMentionChip();
        updateComposerActionBtn();
        messageInput.requestFocus();
    }

    private void renderReplyMentionChip() {
        if (state.replyMention != null && !state.replyMention.isBlank()) {
            replyMentionLbl.setText("@" + state.replyMention);
            replyMentionChip.setVisible(true);
            replyMentionChip.setManaged(true);
        } else {
            replyMentionLbl.setText("");
            replyMentionChip.setVisible(false);
            replyMentionChip.setManaged(false);
        }
    }

    private void handleMentionAutocomplete() {
        if (state.currentConvId == null || !state.currentConvId.startsWith("group:")) {
            mentionPopup.hide();
            return;
        }
        int pos = messageInput.getCaretPosition();
        String txt = Objects.toString(messageInput.getText(), "");
        String before = txt.substring(0, Math.min(pos, txt.length()));
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?:^|\\s)@([^\\s@]*)$").matcher(before);
        if (!m.find()) {
            mentionPopup.hide();
            return;
        }
        String q = m.group(1).toLowerCase(Locale.ROOT);
        GroupInfo g = state.groups.get(state.currentConvId.substring(6));
        if (g == null) {
            mentionPopup.hide();
            return;
        }
        List<String> candidates = g.members.stream()
                .filter(u -> u != null && !u.equals(state.username) && u.toLowerCase(Locale.ROOT).contains(q))
                .limit(8).toList();
        if (candidates.isEmpty()) {
            mentionPopup.hide();
            return;
        }
        VBox box = new VBox(2);
        box.getStyleClass().add("popover-card");
        box.setPrefWidth(250);
        for (String u : candidates) {
            HBox row = new HBox(9, ZaloIcons.createUserAvatar(u, 26, state, net, false, false), new Label(u));
            row.setAlignment(Pos.CENTER_LEFT);
            Button btn = new Button();
            btn.setGraphic(row);
            btn.setMaxWidth(Double.MAX_VALUE);
            btn.getStyleClass().add("popover-item");
            btn.setOnAction(e -> selectMentionCandidate(u));
            box.getChildren().add(btn);
        }
        mentionPopup.getContent().setAll(box);
        javafx.geometry.Bounds b = messageInput.localToScreen(messageInput.getBoundsInLocal());
        if (b != null) {
            double popH = Math.min(220, candidates.size() * 38 + 14);
            mentionPopup.show(messageInput, b.getMinX(), b.getMinY() - popH - 6);
        }
    }

    private void selectMentionCandidate(String username) {
        String txt = Objects.toString(messageInput.getText(), "");
        int pos = Math.min(messageInput.getCaretPosition(), txt.length());
        String before = txt.substring(0, pos).replaceFirst("(^|\\s)@[^\\s@]*$", "$1@" + username + " ");
        String after = txt.substring(pos);
        messageInput.setText(before + after);
        messageInput.positionCaret(before.length());
        mentionPopup.hide();
        messageInput.requestFocus();
    }

    // ── Sending messages / Quick Like / Files / Voice ──────────────────────────

    private void sendMessage() {
        if (state.currentConvId == null || messageInput.isDisabled()) return;
        String raw = Objects.toString(messageInput.getText(), "").trim();
        String mentionPrefix = (state.replyMention != null && !state.replyMention.isBlank()) ? "@" + state.replyMention : "";
        if (raw.isEmpty() && mentionPrefix.isEmpty()) return;

        String content = raw;
        if (!mentionPrefix.isEmpty() && !raw.toLowerCase(Locale.ROOT).startsWith(mentionPrefix.toLowerCase(Locale.ROOT))) {
            content = raw.isEmpty() ? mentionPrefix : mentionPrefix + " " + raw;
        }

        MessageItem replyTo = state.replyTo;
        clearReply();
        mentionPopup.hide();
        emojiPopup.hide();
        messageInput.clear();
        updateComposerHeight();
        updateComposerActionBtn();

        Conversation conv = state.conversations.get(state.currentConvId);
        if (conv == null) return;
        if ("dm".equals(conv.type)) {
            actions.onSendPrivateMessage(conv.name, content, replyTo);
        } else if ("group".equals(conv.type)) {
            actions.onSendGroupMessage(conv.id.replace("group:", ""), content, replyTo);
        }
    }

    private void sendQuickLike() {
        if (state.currentConvId == null || messageInput.isDisabled()) return;
        Conversation conv = state.conversations.get(state.currentConvId);
        if (conv == null) return;
        if ("dm".equals(conv.type)) actions.onSendPrivateMessage(conv.name, "👍", null);
        else if ("group".equals(conv.type)) actions.onSendGroupMessage(conv.id.replace("group:", ""), "👍", null);
    }

    private void updateComposerActionBtn() {
        boolean hasText = !Objects.toString(messageInput.getText(), "").trim().isEmpty()
                || (state.replyMention != null && !state.replyMention.isBlank());
        quickLikeBtn.setVisible(!hasText);
        quickLikeBtn.setManaged(!hasText);
        sendBtn.setVisible(hasText);
        sendBtn.setManaged(hasText);
    }

    private void handleTypingNotify() {
        if (state.currentConvId == null) return;
        long now = System.currentTimeMillis();
        if (now - lastTypingSentMs < 2000) return;
        lastTypingSentMs = now;
        actions.onSendTyping();
    }

    public void showTypingIndicator(String username) {
        typingIndicator.setText(username + " đang gõ...");
        typingIndicator.setVisible(true);
        typingIndicator.setManaged(true);
        typingClearTimer.playFromStart();
    }

    public void clearTypingIndicator() {
        typingClearTimer.stop();
        typingIndicator.setText("");
        typingIndicator.setVisible(false);
        typingIndicator.setManaged(false);
    }

    public void setUploadProgress(boolean visible, double progress) {
        uploadProgressBar.setVisible(visible);
        uploadProgressBar.setManaged(visible);
        uploadProgress.setProgress(progress);
    }

    private enum UploadPickerKind { IMAGE, VIDEO, AUDIO, ALL }

    private void chooseAndUploadFiles(UploadPickerKind kind) {
        Conversation conv = state.conversations.get(state.currentConvId);
        if (conv == null) return;
        if ("dm".equals(conv.type) && !state.isFriend(conv.name)) {
            actions.onToast("Bạn cần kết bạn trước khi gửi tệp, ảnh, video hoặc âm thanh.", "error");
            return;
        }
        FileChooser fc = new FileChooser();
        switch (kind) {
            case IMAGE -> {
                fc.setTitle("Chọn hình ảnh để gửi");
                fc.getExtensionFilters().addAll(
                        new FileChooser.ExtensionFilter("Hình ảnh", "*.png", "*.jpg", "*.jpeg", "*.gif", "*.webp", "*.bmp"),
                        new FileChooser.ExtensionFilter("Tất cả tệp", "*.*")
                );
            }
            case VIDEO -> {
                fc.setTitle("Chọn video để gửi");
                fc.getExtensionFilters().addAll(
                        new FileChooser.ExtensionFilter("Video", "*.mp4", "*.mov", "*.webm", "*.mkv", "*.avi", "*.m4v", "*.wmv"),
                        new FileChooser.ExtensionFilter("Tất cả tệp", "*.*")
                );
            }
            case AUDIO -> {
                fc.setTitle("Chọn tệp âm thanh để gửi");
                fc.getExtensionFilters().addAll(
                        new FileChooser.ExtensionFilter("Tệp âm thanh", "*.mp3", "*.wav", "*.m4a", "*.ogg", "*.oga", "*.flac", "*.aac", "*.wma"),
                        new FileChooser.ExtensionFilter("Tất cả tệp", "*.*")
                );
            }
            default -> {
                fc.setTitle("Chọn tệp đính kèm");
                fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Tất cả tệp", "*.*"));
            }
        }
        List<File> files = fc.showOpenMultipleDialog(getScene() != null ? getScene().getWindow() : null);
        if (files != null && !files.isEmpty()) {
            actions.onUploadFiles(files);
        }
    }

    private void toggleRecording() {
        if (voiceRecorder.isRecording()) {
            stopAndSendRecording();
            return;
        }
        Conversation conv = state.conversations.get(state.currentConvId);
        if (conv == null) {
            actions.onToast("Chọn cuộc trò chuyện trước.", "error");
            return;
        }
        if ("dm".equals(conv.type) && !state.isFriend(conv.name)) {
            actions.onToast("Bạn cần kết bạn trước khi gửi tệp hoặc audio.", "error");
            return;
        }
        try {
            voiceRecorder.start(sec -> recTimeLbl.setText((sec / 60) + ":" + String.format("%02d", sec % 60)));
            recordingBar.setVisible(true);
            recordingBar.setManaged(true);
            micBtn.setStyle("-fx-background-color: #ffe0e0;");
        } catch (Exception ex) {
            actions.onToast("Không thể truy cập microphone: " + ex.getMessage(), "error");
        }
    }

    private void stopAndSendRecording() {
        byte[] wav = voiceRecorder.stopAndGetWavBytes();
        recordingBar.setVisible(false);
        recordingBar.setManaged(false);
        micBtn.setStyle("");
        if (wav.length > 0) {
            actions.onUploadVoiceBytes("voice_" + System.currentTimeMillis() + ".wav", wav);
        }
    }

    private void cancelRecording() {
        voiceRecorder.cancel();
        recordingBar.setVisible(false);
        recordingBar.setManaged(false);
        micBtn.setStyle("");
    }

    // ── Zalo PC Emoji / Sticker / GIF Picker ──────────────────────────────────

    private void buildEmojiPickerContent() {
        emojiPopupRoot = new VBox(0);
        emojiPopupRoot.setPrefWidth(356);
        emojiPopupRoot.setPrefHeight(416);
        emojiPopupRoot.setStyle("-fx-background-color: #ffffff; -fx-border-color: #dde3ec; -fx-border-radius: 12px; -fx-background-radius: 12px; -fx-effect: dropshadow(gaussian, rgba(15,23,42,0.18), 24, 0.08, 0, 6);");

        // 1. Thanh tab trên cùng: STICKER | EMOJI | GIF | ⤢
        emojiTopTabs.setAlignment(Pos.CENTER);
        emojiTopTabs.setMinHeight(42);
        emojiTopTabs.setPrefHeight(42);
        emojiTopTabs.setPadding(new Insets(0, 10, 0, 12));
        emojiTopTabs.setStyle("-fx-border-color: #edf0f5; -fx-border-width: 0 0 1px 0;");

        // 2. Vùng cuộn giữa
        emojiContentPane.setPadding(new Insets(10, 12, 12, 12));
        emojiContentPane.setStyle("-fx-background-color: #ffffff;");
        emojiBodyScroll.setContent(emojiContentPane);
        emojiBodyScroll.setFitToWidth(true);
        emojiBodyScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        emojiBodyScroll.setStyle("-fx-background: #ffffff; -fx-background-color: #ffffff; -fx-border-color: transparent;");
        VBox.setVgrow(emojiBodyScroll, Priority.ALWAYS);

        // 3. Thanh danh mục dưới cùng: Z | ☺ | ⚙ | 🍔 | ⚽ | ✈ | 💡 | ♥ | >
        emojiCatsBar.setAlignment(Pos.CENTER_LEFT);
        emojiCatsBar.setMinHeight(38);
        emojiCatsBar.setPrefHeight(38);
        emojiCatsBar.setPadding(new Insets(0, 8, 0, 8));
        emojiCatsBar.setStyle("-fx-background-color: #ffffff; -fx-border-color: #edf0f5; -fx-border-width: 1px 0 0 0; -fx-background-radius: 0 0 12px 12px;");

        emojiPopupRoot.getChildren().addAll(emojiTopTabs, emojiBodyScroll, emojiCatsBar);
        emojiPopup.getContent().setAll(emojiPopupRoot);
        renderEmojiPickerState();
    }

    private void renderEmojiPickerState() {
        renderEmojiTopTabs();
        renderEmojiBody();
        renderEmojiCats();
    }

    private void renderEmojiTopTabs() {
        emojiTopTabs.getChildren().clear();
        for (String tabName : List.of("STICKER", "EMOJI", "GIF")) {
            boolean active = tabName.equals(activeEmojiMainTab);
            Button tb = new Button(tabName);
            HBox.setHgrow(tb, Priority.ALWAYS);
            tb.setMaxWidth(Double.MAX_VALUE);
            tb.setMinHeight(40);
            tb.setStyle(active
                    ? "-fx-background-color: transparent; -fx-text-fill: #0068ff; -fx-font-size: 13px; -fx-font-weight: 800; -fx-border-color: #0068ff; -fx-border-width: 0 0 2.5px 0; -fx-cursor: hand; -fx-padding: 0;"
                    : "-fx-background-color: transparent; -fx-text-fill: #64748b; -fx-font-size: 13px; -fx-font-weight: 700; -fx-border-color: transparent; -fx-border-width: 0 0 2.5px 0; -fx-cursor: hand; -fx-padding: 0;");
            tb.setOnAction(e -> {
                activeEmojiMainTab = tabName;
                renderEmojiPickerState();
            });
            emojiTopTabs.getChildren().add(tb);
        }

        Button expandBtn = new Button();
        expandBtn.setMinSize(28, 28);
        expandBtn.setPrefSize(28, 28);
        expandBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 0;");
        expandBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_EXPAND, 14, Color.web("#64748b"), 2.0));
        expandBtn.setTooltip(new Tooltip(emojiPickerExpanded ? "Thu gọn bảng" : "Mở rộng bảng"));
        expandBtn.setOnAction(e -> {
            emojiPickerExpanded = !emojiPickerExpanded;
            emojiPopupRoot.setPrefHeight(emojiPickerExpanded ? 510 : 416);
        });
        emojiTopTabs.getChildren().add(expandBtn);
    }

    private void renderEmojiCats() {
        boolean showBottomCats = "EMOJI".equals(activeEmojiMainTab);
        emojiCatsBar.setVisible(showBottomCats);
        emojiCatsBar.setManaged(showBottomCats);
        if (!showBottomCats) return;

        emojiCatsBar.getChildren().clear();
        record CatTab(String catKey, String glyph, String tip, boolean isZaloZ) {}
        List<CatTab> tabs = List.of(
                new CatTab("Cảm xúc", "Z", "Cảm xúc Zalo", true),
                new CatTab("Mặt cười & Cử chỉ", "☺", "Mặt cười & Cử chỉ", false),
                new CatTab("Công cụ & Ký hiệu", "⚙", "Công cụ & Ký hiệu", false),
                new CatTab("Đồ ăn & Đồ uống", "🍔", "Đồ ăn & Đồ uống", false),
                new CatTab("Thể thao & Giải trí", "⚽", "Thể thao & Giải trí", false),
                new CatTab("Du lịch & Địa điểm", "✈", "Du lịch & Địa điểm", false),
                new CatTab("Đồ vật & Ý tưởng", "💡", "Đồ vật & Ý tưởng", false),
                new CatTab("Trái tim & Thiên nhiên", "♥", "Trái tim & Thiên nhiên", false)
        );

        for (CatTab ct : tabs) {
            boolean active = ct.catKey().equals(currentEmojiCat);
            Button b = new Button();
            b.setMinSize(35, 34);
            b.setPrefSize(35, 34);
            if (ct.isZaloZ()) {
                b.setText("Z");
                b.setStyle(active
                        ? "-fx-background-color: transparent; -fx-text-fill: #0068ff; -fx-font-size: 18px; -fx-font-weight: 900; -fx-border-color: #0068ff; -fx-border-width: 2.5px 0 0 0; -fx-cursor: hand; -fx-padding: 0;"
                        : "-fx-background-color: transparent; -fx-text-fill: #64748b; -fx-font-size: 18px; -fx-font-weight: 900; -fx-cursor: hand; -fx-padding: 0;");
            } else {
                b.setText(ct.glyph());
                b.setStyle(active
                        ? "-fx-background-color: #edf4ff; -fx-text-fill: #0068ff; -fx-font-size: 16px; -fx-background-radius: 6px; -fx-border-color: #0068ff; -fx-border-width: 2.5px 0 0 0; -fx-cursor: hand; -fx-padding: 0;"
                        : "-fx-background-color: transparent; -fx-text-fill: #64748b; -fx-font-size: 16px; -fx-background-radius: 6px; -fx-cursor: hand; -fx-padding: 0;");
            }
            b.setTooltip(new Tooltip(ct.tip()));
            b.setOnAction(e -> {
                currentEmojiCat = ct.catKey();
                renderEmojiCats();
                renderEmojiBody();
                emojiBodyScroll.setVvalue(0);
            });
            emojiCatsBar.getChildren().add(b);
        }

        Button nextCatBtn = new Button();
        nextCatBtn.setMinSize(28, 32);
        nextCatBtn.setPrefSize(28, 32);
        nextCatBtn.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 0;");
        nextCatBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_CHEVRON_RIGHT, 14, Color.web("#64748b"), 2.1));
        nextCatBtn.setTooltip(new Tooltip("Danh mục tiếp theo"));
        nextCatBtn.setOnAction(e -> {
            int idx = -1;
            for (int i = 0; i < tabs.size(); i++) {
                if (tabs.get(i).catKey().equals(currentEmojiCat)) { idx = i; break; }
            }
            currentEmojiCat = tabs.get((idx + 1) % tabs.size()).catKey();
            renderEmojiCats();
            renderEmojiBody();
            emojiBodyScroll.setVvalue(0);
        });
        emojiCatsBar.getChildren().add(nextCatBtn);
    }

    private void renderEmojiBody() {
        emojiContentPane.getChildren().clear();

        if ("STICKER".equals(activeEmojiMainTab)) {
            Label hdr = new Label("Bộ Sticker Cảm Xúc Zalo");
            hdr.setStyle("-fx-font-size: 13px; -fx-font-weight: 700; -fx-text-fill: #1e293b;");
            GridPane stGrid = new GridPane();
            stGrid.setHgap(8);
            stGrid.setVgap(8);
            List<String[]> stickers = List.of(
                    new String[]{"😂", "Cười xỉu"}, new String[]{"😍", "Yêu quá"}, new String[]{"👍", "Tuyệt vời"}, new String[]{"😭", "Huhu"},
                    new String[]{"🥳", "Chúc mừng"}, new String[]{"🔥", "Cháy quá"}, new String[]{"🙏", "Cảm ơn"}, new String[]{"😎", "Quá ngầu"},
                    new String[]{"🥺", "Năn nỉ"}, new String[]{"😡", "Giận đó"}, new String[]{"💪", "Cố lên"}, new String[]{"☕", "Cà phê"}
            );
            int c = 0, r = 0;
            for (String[] st : stickers) {
                VBox cell = new VBox(4, ColorEmojiManager.createEmojiNode(st[0], 42));
                Label lbl = new Label(st[1]);
                lbl.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: #475569;");
                cell.getChildren().add(lbl);
                cell.setAlignment(Pos.CENTER);
                cell.setMinSize(76, 74);
                cell.setPrefSize(76, 74);
                cell.setStyle("-fx-background-color: #f8fafc; -fx-background-radius: 10px; -fx-cursor: hand;");
                cell.setOnMouseEntered(ev -> cell.setStyle("-fx-background-color: #edf4ff; -fx-background-radius: 10px; -fx-cursor: hand;"));
                cell.setOnMouseExited(ev -> cell.setStyle("-fx-background-color: #f8fafc; -fx-background-radius: 10px; -fx-cursor: hand;"));
                cell.setOnMouseClicked(ev -> sendInstantEmojiOrSticker(st[0]));
                stGrid.add(cell, c++, r);
                if (c >= 4) { c = 0; r++; }
            }
            emojiContentPane.getChildren().addAll(hdr, stGrid);
            return;
        }

        if ("GIF".equals(activeEmojiMainTab)) {
            Label hdr = new Label("Phản ứng nhanh GIF / Biểu cảm");
            hdr.setStyle("-fx-font-size: 13px; -fx-font-weight: 700; -fx-text-fill: #1e293b;");
            GridPane gifGrid = new GridPane();
            gifGrid.setHgap(8);
            gifGrid.setVgap(8);
            List<String[]> gifs = List.of(
                    new String[]{"🎉", "CHÚC MỪNG! 🎉"}, new String[]{"😂", "HAHAHA 😂😂"},
                    new String[]{"❤️", "MÃI YÊU ❤️"}, new String[]{"👍", "CHUẨN BÀI 👍"},
                    new String[]{"🔥", "QUÁ ĐỈNH 🔥"}, new String[]{"😭", "TOANG RỒI 😭"}
            );
            int c = 0, r = 0;
            for (String[] g : gifs) {
                HBox pill = new HBox(10, ColorEmojiManager.createEmojiNode(g[0], 30));
                Label txt = new Label(g[1]);
                txt.setStyle("-fx-font-size: 12.5px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
                pill.getChildren().add(txt);
                pill.setAlignment(Pos.CENTER_LEFT);
                pill.setPadding(new Insets(10, 12, 10, 12));
                pill.setPrefWidth(160);
                pill.setStyle("-fx-background-color: #f1f5f9; -fx-background-radius: 10px; -fx-cursor: hand;");
                pill.setOnMouseEntered(ev -> pill.setStyle("-fx-background-color: #e4efff; -fx-background-radius: 10px; -fx-cursor: hand;"));
                pill.setOnMouseExited(ev -> pill.setStyle("-fx-background-color: #f1f5f9; -fx-background-radius: 10px; -fx-cursor: hand;"));
                pill.setOnMouseClicked(ev -> sendInstantEmojiOrSticker(g[1]));
                gifGrid.add(pill, c++, r);
                if (c >= 2) { c = 0; r++; }
            }
            emojiContentPane.getChildren().addAll(hdr, gifGrid);
            return;
        }

        // Tab EMOJI: Gần đây + Danh mục hiện tại (8 cột icon màu thật Twemoji)
        List<String> recents = prefs.getRecentEmojis();
        if (!recents.isEmpty() && "Cảm xúc".equals(currentEmojiCat)) {
            Label recLbl = new Label("Gần đây");
            recLbl.setStyle("-fx-font-size: 12.5px; -fx-font-weight: 700; -fx-text-fill: #475569;");
            emojiContentPane.getChildren().addAll(recLbl, buildColorEmojiGridPane(recents.subList(0, Math.min(8, recents.size()))));
        }

        Label catHdr = new Label(currentEmojiCat);
        catHdr.setStyle("-fx-font-size: 13px; -fx-font-weight: 700; -fx-text-fill: #1e293b;");
        List<String> list = Models.EMOJI_CATEGORIES.getOrDefault(currentEmojiCat, List.of());
        emojiContentPane.getChildren().addAll(catHdr, buildColorEmojiGridPane(list));
    }

    private GridPane buildColorEmojiGridPane(List<String> emojis) {
        GridPane grid = new GridPane();
        grid.setHgap(2);
        grid.setVgap(2);
        int col = 0, row = 0;
        for (String em : emojis) {
            Button b = new Button();
            b.setMinSize(39, 36);
            b.setPrefSize(39, 36);
            b.setMaxSize(39, 36);
            b.setGraphic(ColorEmojiManager.createEmojiNode(em, 25));
            b.setStyle("-fx-background-color: transparent; -fx-background-radius: 8px; -fx-padding: 0; -fx-cursor: hand;");
            b.setOnMouseEntered(e -> b.setStyle("-fx-background-color: #eef4ff; -fx-background-radius: 8px; -fx-padding: 0; -fx-cursor: hand;"));
            b.setOnMouseExited(e -> b.setStyle("-fx-background-color: transparent; -fx-background-radius: 8px; -fx-padding: 0; -fx-cursor: hand;"));
            b.setOnAction(e -> insertEmoji(em));
            grid.add(b, col, row);
            col++;
            if (col >= 8) {
                col = 0;
                row++;
            }
        }
        return grid;
    }

    private void sendInstantEmojiOrSticker(String content) {
        emojiPopup.hide();
        if (state.currentConvId == null || content == null || content.isBlank()) return;
        Conversation conv = state.conversations.get(state.currentConvId);
        if (conv == null) return;
        MessageItem replyTarget = state.replyTo;
        clearReply();
        if ("group".equals(conv.type)) {
            actions.onSendGroupMessage(conv.id.replace("group:", ""), content, replyTarget);
        } else {
            actions.onSendPrivateMessage(conv.name, content, replyTarget);
        }
    }

    private void insertEmoji(String emoji) {
        int pos = messageInput.getCaretPosition();
        String txt = Objects.toString(messageInput.getText(), "");
        String next = txt.substring(0, pos) + emoji + txt.substring(pos);
        messageInput.setText(next);
        messageInput.positionCaret(pos + emoji.length());
        prefs.addRecentEmoji(emoji);
        if ("EMOJI".equals(activeEmojiMainTab) && "Cảm xúc".equals(currentEmojiCat)) {
            renderEmojiBody();
        }
        messageInput.requestFocus();
    }

    private void toggleEmojiPicker(Node anchor) {
        if (emojiPopup.isShowing()) {
            emojiPopup.hide();
            return;
        }
        renderEmojiPickerState();
        javafx.geometry.Bounds b = anchor.localToScreen(anchor.getBoundsInLocal());
        if (b != null) {
            double popH = emojiPickerExpanded ? 516 : 422;
            emojiPopup.show(anchor, Math.max(8, b.getMinX() - 12), Math.max(8, b.getMinY() - popH));
        }
    }

    // ── Inline Message Search ──────────────────────────────────────────────────

    public void toggleMsgSearch() {
        if (state.msgSearchActive) closeMsgSearch();
        else {
            state.msgSearchActive = true;
            msgSearchBar.setVisible(true);
            msgSearchBar.setManaged(true);
            hdrMsgSearchBtn.getStyleClass().setAll("button", "hdr-btn-active");
            hdrMsgSearchBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_SEARCH, 19, Color.web("#0052CC"), 2.0));
            msgSearchInput.requestFocus();
        }
    }

    public void closeMsgSearch() {
        msgSearchDebounce.stop();
        state.msgSearchActive = false;
        state.msgSearchQuery = "";
        state.msgSearchMatchedMsgIds.clear();
        state.msgSearchIndex = 0;
        msgSearchInput.clear();
        msgSearchCountLbl.setText("");
        msgSearchBar.setVisible(false);
        msgSearchBar.setManaged(false);
        hdrMsgSearchBtn.getStyleClass().setAll("button", "hdr-btn");
        hdrMsgSearchBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_SEARCH, 19, Color.web("#5A5E6E"), 2.0));
        renderMessages(false);
    }

    private void performMsgSearch(String query, boolean scrollToFirst) {
        String clean = Objects.toString(query, "").trim();
        state.msgSearchQuery = clean;
        state.msgSearchMatchedMsgIds.clear();
        state.msgSearchIndex = 0;

        if (clean.isEmpty()) {
            msgSearchCountLbl.setText("");
            renderMessages(false);
            return;
        }

        Conversation conv = state.conversations.get(state.currentConvId);
        if (conv != null) {
            String lowerQ = clean.toLowerCase(Locale.ROOT);
            for (MessageItem m : conv.messages) {
                if ("revoked".equalsIgnoreCase(m.type)) continue;
                String txt = Objects.toString(m.content, "");
                if (!txt.isEmpty() && txt.toLowerCase(Locale.ROOT).contains(lowerQ) && m.messageId != null) {
                    state.msgSearchMatchedMsgIds.add(m.messageId);
                }
            }
        }
        if (state.msgSearchMatchedMsgIds.isEmpty()) {
            msgSearchCountLbl.setText("0 kết quả");
            renderMessages(false);
            return;
        }
        focusMsgSearchMatch(0, scrollToFirst);
    }

    private void stepMsgSearch(int delta) {
        if (state.msgSearchMatchedMsgIds.isEmpty()) return;
        int total = state.msgSearchMatchedMsgIds.size();
        int next = ((state.msgSearchIndex + delta) % total + total) % total;
        focusMsgSearchMatch(next, true);
    }

    private void focusMsgSearchMatch(int idx, boolean scroll) {
        state.msgSearchIndex = idx;
        msgSearchCountLbl.setText((idx + 1) + "/" + state.msgSearchMatchedMsgIds.size() + " kết quả");
        renderMessages(false);
        if (scroll) {
            String msgId = state.msgSearchMatchedMsgIds.get(idx);
            jumpToMessage(msgId);
        }
    }

    // ── Multi-Select Mode ──────────────────────────────────────────────────────

    public void enterMultiSelectMode(String initialMsgId) {
        state.multiSelectMode = true;
        state.selectedMsgIds.clear();
        if (initialMsgId != null) state.selectedMsgIds.add(initialMsgId);
        renderMessages(false);
        renderMultiSelectBar();
    }

    public void exitMultiSelectMode() {
        if (!state.multiSelectMode && state.selectedMsgIds.isEmpty()) return;
        state.multiSelectMode = false;
        state.selectedMsgIds.clear();
        renderMessages(false);
        renderMultiSelectBar();
    }

    public void toggleSelectMessage(String msgId) {
        if (msgId == null) return;
        if (state.selectedMsgIds.contains(msgId)) state.selectedMsgIds.remove(msgId);
        else state.selectedMsgIds.add(msgId);
        renderMessages(false);
        renderMultiSelectBar();
    }

    public void renderMultiSelectBar() {
        if (!state.multiSelectMode) {
            multiSelectBar.setVisible(false);
            multiSelectBar.setManaged(false);
            composerShell.setVisible(true);
            composerShell.setManaged(true);
            return;
        }
        composerShell.setVisible(false);
        composerShell.setManaged(false);
        multiSelectBar.getChildren().clear();

        int count = state.selectedMsgIds.size();
        Label countLbl = new Label("Đã chọn " + count + " tin nhắn");
        countLbl.setStyle("-fx-font-size: 13.5px; -fx-font-weight: 600; -fx-text-fill: #081c36;");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);

        Button copyBtn = new Button("Copy");
        copyBtn.getStyleClass().add("gm-btn");
        copyBtn.setDisable(count == 0);
        copyBtn.setOnAction(e -> actions.onMultiSelectCopy());

        Button fwdBtn = new Button("Chuyển tiếp");
        fwdBtn.getStyleClass().add("btn-primary");
        fwdBtn.setStyle("-fx-padding: 6px 13px; -fx-font-size: 13px;");
        fwdBtn.setDisable(count == 0);
        fwdBtn.setOnAction(e -> actions.onMultiSelectForward());

        Button delBtn = new Button("Xóa ở phía tôi");
        delBtn.getStyleClass().add("gm-btn-danger");
        delBtn.setDisable(count == 0);
        delBtn.setOnAction(e -> actions.onMultiSelectDeleteForMe());

        Button cancelBtn = new Button("Hủy");
        cancelBtn.getStyleClass().add("gm-btn");
        cancelBtn.setOnAction(e -> exitMultiSelectMode());

        multiSelectBar.getChildren().addAll(countLbl, sp, copyBtn, fwdBtn, delBtn, cancelBtn);
        multiSelectBar.setVisible(true);
        multiSelectBar.setManaged(true);
    }

    public void setRightPanelBtnActive(boolean active) {
        hdrRightPanelBtn.getStyleClass().setAll("button", active ? "hdr-btn-active" : "hdr-btn");
        hdrRightPanelBtn.setGraphic(ZaloIcons.strokeIcon(
                ZaloIcons.P_PANEL_RIGHT, 19, Color.web(active ? "#0052CC" : "#5A5E6E"), 2.0));
    }

    public MessageBubbleFactory getBubbleFactory() {
        return bubbleFactory;
    }

    public void closeFloatingMenus() {
        bubbleFactory.closeAllPopups();
        emojiPopup.hide();
        mentionPopup.hide();
    }

    public void shutdown() {
        richCaretBlink.stop();
        voiceRecorder.cancel();
        bubbleFactory.stopAllActiveMedia();
    }
}
