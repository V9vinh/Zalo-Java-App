package desktop.ui;

import desktop.net.ZChatNetworkClient;
import desktop.state.AppState;
import desktop.state.ClientPreferencesStore;
import desktop.state.Models;
import desktop.state.Models.*;
import desktop.util.ColorEmojiManager;
import desktop.util.LinkPreviewFetcher;
import desktop.util.LocalMediaTranscoder;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.*;
import javafx.scene.media.Media;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.stage.Popup;

import java.awt.Desktop;
import java.io.File;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tạo node hiển thị từng tin nhắn (bong bóng văn bản, trích dẫn reply, ảnh,
 * video, audio, thẻ tệp, cảm xúc, menu ngữ cảnh)
 * sao chép chính xác giao diện và hành vi của appendMessageDOM +
 * buildFileBubble trong app.js.
 */
public class MessageBubbleFactory {
    private static final Pattern URL_PATTERN = Pattern.compile("((https?://|www\\.)[^\\s<]+)",
            Pattern.CASE_INSENSITIVE);
    private static final Set<String> INLINE_TEXT_EXTS = Set.of(
            "txt", "md", "log", "csv", "tsv", "json", "xml", "yaml", "yml",
            "properties", "ini", "conf", "env", "java", "js", "jsx", "ts", "tsx",
            "py", "c", "cpp", "h", "hpp", "cs", "go", "rs", "php", "rb", "kt", "swift",
            "html", "htm", "css", "scss", "sql", "sh", "bat", "ps1");

    private final AppState state;
    private final ZChatNetworkClient net;
    private final ClientPreferencesStore prefs;
    private final Actions actions;
    private final ConcurrentHashMap<String, Image> videoThumbCache = new ConcurrentHashMap<>();
    private final Set<String> pendingVideoThumbs = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, List<String>> textSnippetCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Double> audioDurationCache = new ConcurrentHashMap<>();
    private final Set<String> pendingAudioProbes = ConcurrentHashMap.newKeySet();

    private MediaPlayer activeAudioPlayer;
    private Button activeAudioPlayBtn;
    private Runnable activeAudioReset;
    private MediaPlayer activeInlineVideoPlayer;
    private Runnable activeInlineVideoReset;
    private final Popup activeMenuPopup = new Popup();
    private final Popup activeAvatarPopup = new Popup();
    private final Popup activeReactionPopup = new Popup();
    private javafx.beans.value.ObservableNumberValue containerWidthProp;

    public void bindContainerWidth(javafx.beans.value.ObservableNumberValue widthProp) {
        this.containerWidthProp = widthProp;
    }

    public interface Actions {
        void onReply(MessageItem msg);

        void onForward(List<MessageItem> messages);

        void onReact(String messageId, String emoji);

        void onShowReactionPeople(MessageItem msg);

        void onRevoke(String messageId);

        void onHideForMe(String messageId);

        void onPinToggle(String messageId);

        void onStarToggle(String messageId);

        void onEnterMultiSelect(String messageId);

        void onToggleSelectMessage(String messageId);

        void onShowMessageDetails(MessageItem msg);

        void onJumpToMessage(String messageId);

        void onCopyMessage(MessageItem msg);

        void onOpenImageViewer(String url, String filename);

        void onOpenVideoViewer(String url, String filename);

        void onOpenFilePreview(MessageItem msg);

        void onSaveFileAs(MessageItem msg);

        void onDownloadFileDirect(MessageItem msg);

        void onDownloadAndOpenFile(MessageItem msg);

        void onOpenExternalFile(MessageItem msg);

        void onOpenFileFolderOrSaveAs(MessageItem msg);

        void onStartChat(String username);

        void onOpenProfile(String username);

        void onTransferGroupOwnerDirect(String groupId, String username);

        void onKickGroupMember(String groupId, String username);

        void onToast(String text, String type);
    }

    public MessageBubbleFactory(AppState state, ZChatNetworkClient net, ClientPreferencesStore prefs, Actions actions) {
        this.state = state;
        this.net = net;
        this.prefs = prefs;
        this.actions = actions;
        activeMenuPopup.setAutoHide(true);
        activeAvatarPopup.setAutoHide(true);
        activeReactionPopup.setAutoHide(true);
    }

    public void closeAllPopups() {
        activeMenuPopup.hide();
        activeAvatarPopup.hide();
        activeReactionPopup.hide();
    }

    public void stopActiveAudio() {
        if (activeAudioPlayer != null) {
            try {
                activeAudioPlayer.stop();
                activeAudioPlayer.dispose();
            } catch (Exception ignored) {
            }
            activeAudioPlayer = null;
        }
        if (activeAudioPlayBtn != null) {
            activeAudioPlayBtn = null;
        }
        if (activeAudioReset != null) {
            activeAudioReset.run();
            activeAudioReset = null;
        }
    }

    public void stopActiveInlineVideo() {
        if (activeInlineVideoPlayer != null) {
            try {
                activeInlineVideoPlayer.stop();
                activeInlineVideoPlayer.dispose();
            } catch (Exception ignored) {
            }
            activeInlineVideoPlayer = null;
        }
        if (activeInlineVideoReset != null) {
            activeInlineVideoReset.run();
            activeInlineVideoReset = null;
        }
    }

    public void stopAllActiveMedia() {
        stopActiveAudio();
        stopActiveInlineVideo();
    }

    public Node createMessageNode(MessageItem msg, boolean grouped, boolean isLastInGroup, boolean isVeryLastMine,
            Map<String, Node> messageRowIndexOut, Set<String> activeSearchMatchedIds,
            String activeSearchTargetMsgId, String searchQuery) {
        String msgType = Objects.toString(msg.type, "").toLowerCase(Locale.ROOT);
        if ("system".equals(msgType) || "system".equalsIgnoreCase(msg.messageType) || "SYSTEM".equals(msg.from)) {
            HBox sysWrap = new HBox();
            sysWrap.setAlignment(Pos.CENTER);
            sysWrap.setPadding(new Insets(6, 0, 6, 0));
            Label sysLbl = new Label(Objects.toString(msg.content, ""));
            sysLbl.getStyleClass().add("msg-system-pill");
            sysLbl.setWrapText(true);
            sysLbl.setMaxWidth(520);
            sysWrap.getChildren().add(sysLbl);
            return sysWrap;
        }

        boolean isMine = Objects.equals(msg.from, state.username);
        boolean isSelected = msg.messageId != null && state.multiSelectMode
                && state.selectedMsgIds.contains(msg.messageId);
        boolean inDm = state.currentConvId != null && state.currentConvId.startsWith("dm:");
        boolean inGroup = state.currentConvId != null && state.currentConvId.startsWith("group:");
        GroupInfo groupObj = inGroup ? state.groups.get(state.currentConvId.substring(6)) : null;

        HBox row = new HBox(8);
        row.setAlignment(isMine ? Pos.TOP_RIGHT : Pos.TOP_LEFT);
        row.setPadding(new Insets(grouped ? 2 : 10, 8, 2, 8));
        if (isSelected) {
            row.setStyle("-fx-background-color: rgba(0, 104, 255, 0.08); -fx-background-radius: 8px;");
        }
        if (msg.messageId != null && !msg.messageId.isBlank()) {
            messageRowIndexOut.put(msg.messageId, row);
        }

        // Checkbox đa chọn
        Button selectChk = null;
        if (state.multiSelectMode && msg.messageId != null) {
            selectChk = new Button(isSelected ? "✓" : "");
            selectChk.setMinSize(20, 20);
            selectChk.setPrefSize(20, 20);
            selectChk.setMaxSize(20, 20);
            selectChk.setStyle(isSelected
                    ? "-fx-background-color: #0068ff; -fx-border-color: #0068ff; -fx-border-radius: 99px; -fx-background-radius: 99px; -fx-text-fill: #fff; -fx-font-size: 11px; -fx-font-weight: 700; -fx-padding: 0; -fx-cursor: hand;"
                    : "-fx-background-color: #ffffff; -fx-border-color: #9aa5b5; -fx-border-width: 1.5px; -fx-border-radius: 99px; -fx-background-radius: 99px; -fx-padding: 0; -fx-cursor: hand;");
            selectChk.setOnAction(e -> actions.onToggleSelectMessage(msg.messageId));
        }

        // Avatar người gửi (chỉ bên đối phương, giống bản Zalo PC web)
        Node avatarNode = null;
        if (!isMine) {
            if (grouped) {
                Region spacer = new Region();
                spacer.setMinSize(34, 34);
                spacer.setPrefSize(34, 34);
                spacer.setMaxSize(34, 34);
                avatarNode = spacer;
            } else {
                boolean isLeader = inGroup && groupObj != null && Objects.equals(groupObj.createdBy, msg.from)
                        && groupObj.getSetting("highlightOwnerMsg", true);
                StackPane av = ZaloIcons.createUserAvatar(msg.from, 34, state, net, false, isLeader);
                if (msg.from != null && !msg.from.isBlank()) {
                    av.setStyle(av.getStyle() + "; -fx-cursor: hand;");
                    av.setOnMouseClicked(e -> {
                        e.consume();
                        if (e.getButton() == MouseButton.SECONDARY && inGroup) {
                            openAvatarPopover(av, msg.from, groupObj != null ? groupObj.id : "");
                        } else if (e.getButton() == MouseButton.PRIMARY) {
                            actions.onOpenProfile(msg.from);
                        }
                    });
                }
                avatarNode = av;
            }
        }

        VBox body = new VBox(4);
        body.setAlignment(isMine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        if (containerWidthProp != null) {
            body.maxWidthProperty().bind(javafx.beans.binding.Bindings.max(260,
                    javafx.beans.binding.Bindings.min(640, javafx.beans.binding.Bindings.multiply(containerWidthProp, 0.80))));
        } else {
            body.setMaxWidth(620);
        }

        if ("revoked".equals(msgType)) {
            Label revLbl = new Label("Tin nhắn đã được thu hồi");
            revLbl.getStyleClass().add("msg-revoked-pill");
            revLbl.setStyle(
                    revLbl.getStyle() + "; -fx-font-size: 13px; -fx-text-fill: #9aa3b2; -fx-font-style: italic;");
            Button delRev = new Button("Xóa chỉ ở phía tôi");
            delRev.setStyle(
                    "-fx-background-color: transparent; -fx-text-fill: #9aa3b2; -fx-font-size: 11px; -fx-underline: true; -fx-padding: 1px 4px; -fx-cursor: hand;");
            delRev.setOnAction(e -> actions.onHideForMe(msg.messageId));
            body.getChildren().addAll(revLbl, delRev);
            if (!isMine && avatarNode != null)
                row.getChildren().add(avatarNode);
            row.getChildren().add(body);
            return row;
        }

        // [CHAT - Sender] Tên người gửi trên tin nhắn nhóm (bên đối phương)
        boolean showSender = !isMine && !inDm && !grouped;
        if (showSender) {
            Label sLbl = new Label(Objects.toString(msg.from, ""));
            sLbl.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: #5c6b80; -fx-padding: 0 0 0 2px;");
            body.getChildren().add(sLbl);
        }

        // Reply card (ngoài bong bóng nếu là file/media, hoặc bên trong nếu là text)
        Node replyCard = buildReplyContextCard(msg);
        if ("file_share".equals(msgType) && replyCard != null) {
            body.getChildren().add(replyCard);
        }

        Node bubbleNode = buildBubbleContent(msg, isMine, isLastInGroup,
                "file_share".equals(msgType) ? null : replyCard,
                activeSearchTargetMsgId != null && activeSearchTargetMsgId.equals(msg.messageId),
                activeSearchMatchedIds != null && activeSearchMatchedIds.contains(msg.messageId) ? searchQuery : null);

        // [CHAT - Time] Tooltip chi tiết Người gửi + Thời gian khi rê chuột vào bất kỳ
        // tin nhắn nào
        String fullAt = Models.formatDateTimeFull(msg.timestamp);
        if (!fullAt.isEmpty()) {
            Tooltip.install(bubbleNode, new Tooltip(Objects.toString(msg.from, "") + " · " + fullAt));
        }

        // Nút cảm xúc & pill số lượng ở góc dưới phải của bong bóng (chuẩn Zalo PC)
        StackPane bubbleWithCornerReaction = new StackPane(bubbleNode);
        bubbleWithCornerReaction.setAlignment(Pos.BOTTOM_RIGHT);
        ReactionInfo myReaction = msg.reactions.stream()
                .filter(r -> Objects.equals(r.username, state.username))
                .findFirst().orElse(null);

        HBox reactionPills = (msg.messageId != null && msg.reactions != null && !msg.reactions.isEmpty())
                ? buildReactionPills(msg)
                : null;

        Button reactTrigger = new Button();
        reactTrigger.getStyleClass().add("reaction-trigger");
        if (myReaction != null && myReaction.emoji != null) {
            reactTrigger.setText(null);
            reactTrigger.setGraphic(ColorEmojiManager.createEmojiNode(myReaction.emoji, 14));
            reactTrigger.setStyle("-fx-padding: 0;");
            reactTrigger.setVisible(true);
            reactTrigger.setTooltip(new Tooltip("Đổi / bỏ cảm xúc"));
        } else {
            reactTrigger.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_THUMB_UP, 13, Color.web("#758398"), 2.0));
            reactTrigger.setVisible(false);
            reactTrigger.setTooltip(new Tooltip("Bày tỏ cảm xúc"));
        }
        reactTrigger.setOnAction(e -> {
            e.consume();
            showReactionPickerPopup(reactTrigger, msg);
        });

        HBox cornerReactionOverlay = new HBox(4);
        cornerReactionOverlay.setAlignment(Pos.CENTER_RIGHT);
        cornerReactionOverlay.setMinWidth(Region.USE_PREF_SIZE);
        cornerReactionOverlay.setMaxWidth(Region.USE_PREF_SIZE);
        cornerReactionOverlay.setMinHeight(Region.USE_PREF_SIZE);
        cornerReactionOverlay.setMaxHeight(Region.USE_PREF_SIZE);
        cornerReactionOverlay.setPickOnBounds(false);
        if (reactionPills != null) {
            cornerReactionOverlay.getChildren().add(reactionPills);
        }
        cornerReactionOverlay.getChildren().add(reactTrigger);
        StackPane.setAlignment(cornerReactionOverlay, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(cornerReactionOverlay, new Insets(0, 8, -12, 0));
        if (msg.messageId != null && !state.multiSelectMode) {
            bubbleWithCornerReaction.getChildren().add(cornerReactionOverlay);
        }

        // Hover action circles (Trả lời, Chuyển tiếp, ... Thêm)
        HBox hoverActions = new HBox(5);
        hoverActions.setAlignment(Pos.CENTER);
        hoverActions.setVisible(false);
        hoverActions.setManaged(true);
        if (msg.messageId != null && !state.multiSelectMode) {
            Button replyBtn = circleActionBtn(ZaloIcons.fillIcon(ZaloIcons.P_QUOTE_FILL, 12, Color.web("#4a586e")),
                    "Trả lời");
            replyBtn.setOnAction(e -> {
                e.consume();
                actions.onReply(msg);
            });

            Button fwdBtn = circleActionBtn(ZaloIcons.fillIcon(ZaloIcons.P_FORWARD_FILL, 12, Color.web("#4a586e")),
                    "Chuyển tiếp");
            fwdBtn.setOnAction(e -> {
                e.consume();
                actions.onForward(List.of(msg));
            });

            Button moreBtn = circleActionBtn(ZaloIcons.fillIcon(ZaloIcons.P_DOTS_FILL, 12, Color.web("#0068ff")),
                    "Thêm");
            moreBtn.setOnAction(e -> {
                e.consume();
                openMessageMenu(moreBtn, msg, -1, -1);
            });

            hoverActions.getChildren().addAll(replyBtn, fwdBtn, moreBtn);
        }

        HBox bubbleRow = new HBox(8);
        bubbleRow.setAlignment(Pos.BOTTOM_LEFT);
        if (isMine) {
            bubbleRow.setAlignment(Pos.BOTTOM_RIGHT);
            bubbleRow.getChildren().addAll(hoverActions, bubbleWithCornerReaction);
        } else {
            bubbleRow.getChildren().addAll(bubbleWithCornerReaction, hoverActions);
        }

        // Right click menu trên bong bóng (dùng addEventHandler để không ghi đè click
        // mở ảnh/video/file)
        if (msg.messageId != null && !state.multiSelectMode) {
            bubbleNode.addEventHandler(MouseEvent.MOUSE_CLICKED, e -> {
                if (e.getButton() == MouseButton.SECONDARY) {
                    e.consume();
                    openMessageMenu(bubbleNode, msg, e.getScreenX(), e.getScreenY());
                }
            });
        }

        // Hover visibility cho action circles và corner trigger
        if (!state.multiSelectMode && msg.messageId != null) {
            row.setOnMouseEntered(e -> {
                hoverActions.setVisible(true);
                reactTrigger.setVisible(true);
            });
            row.setOnMouseExited(e -> {
                hoverActions.setVisible(false);
                if (myReaction == null)
                    reactTrigger.setVisible(false);
            });
        }

        if (reactionPills != null) {
            VBox.setMargin(bubbleRow, new Insets(0, 0, 12, 0));
        }
        body.getChildren().add(bubbleRow);

        // [CHAT - State] [CHAT - P2P] [CHAT - Group] Trạng thái Đã xem / Đã nhận / Đã
        // gửi trên
        // tin nhắn cuối của tôi
        if (isVeryLastMine) {
            Conversation convObj = state.conversations.get(state.currentConvId);
            boolean peerOnline;
            if (inDm) {
                peerOnline = convObj != null && convObj.name != null && state.isOnline(convObj.name);
            } else {
                peerOnline = groupObj != null && groupObj.members.stream()
                        .anyMatch(u -> !Objects.equals(u, state.username) && state.isOnline(u));
            }
            boolean isSeen = false;
            if (convObj != null && convObj.peerLastReadAt != null && !convObj.peerLastReadAt.isBlank()
                    && msg.timestamp != null && !msg.timestamp.isBlank()) {
                java.time.Instant readInst = Models.parseInstantSafe(convObj.peerLastReadAt);
                java.time.Instant msgInst = Models.parseInstantSafe(msg.timestamp);
                if (readInst != null && msgInst != null) {
                    isSeen = !readInst.isBefore(msgInst);
                } else {
                    isSeen = convObj.peerLastReadAt.compareTo(msg.timestamp) >= 0;
                }
            }
            Label delivLbl = new Label();
            delivLbl.setId("delivery-status-pill");
            applyDeliveryPillState(delivLbl, isSeen, peerOnline);
            VBox.setMargin(delivLbl, new Insets(4, 0, 0, 0));
            body.getChildren().add(delivLbl);
        }

        if (state.multiSelectMode && msg.messageId != null) {
            row.setStyle(row.getStyle() + "; -fx-cursor: hand;");
            row.setOnMouseClicked(e -> {
                if (!(e.getTarget() instanceof Button))
                    actions.onToggleSelectMessage(msg.messageId);
            });
        }

        if (isMine) {
            if (selectChk != null) {
                Region sp = new Region();
                HBox.setHgrow(sp, Priority.ALWAYS);
                row.getChildren().addAll(selectChk, sp, body);
            } else {
                row.getChildren().add(body);
            }
        } else {
            if (selectChk != null)
                row.getChildren().add(selectChk);
            if (avatarNode != null)
                row.getChildren().add(avatarNode);
            row.getChildren().add(body);
        }
        if (!Models.isVideoMsg(msg)) {
            row.setCache(true);
            row.setCacheHint(javafx.scene.CacheHint.SPEED);
        }
        return row;
    }

    public static void applyDeliveryPillState(Label delivLbl, boolean isSeen, boolean peerOnline) {
        if (delivLbl == null) return;
        delivLbl.setText(isSeen ? "Đã xem" : (peerOnline ? "Đã nhận" : "Đã gửi"));
        String iconPath = isSeen ? ZaloIcons.P_EYE
                : (peerOnline ? ZaloIcons.P_CHECK_DOUBLE : ZaloIcons.P_CHECK_SINGLE);
        delivLbl.setGraphic(ZaloIcons.strokeIcon(iconPath, 13, Color.WHITE, 2.1));
        delivLbl.setGraphicTextGap(4);
        delivLbl.setContentDisplay(ContentDisplay.LEFT);
        delivLbl.setAlignment(Pos.CENTER);
        delivLbl.getStyleClass().removeAll("msg-seen-pill", "msg-delivered-pill");
        delivLbl.getStyleClass().add(isSeen ? "msg-seen-pill" : "msg-delivered-pill");
    }

    private Button circleActionBtn(Node graphic, String tooltip) {
        Button b = new Button();
        b.getStyleClass().add("msg-act-circle");
        b.setGraphic(graphic);
        b.setTooltip(new Tooltip(tooltip));
        return b;
    }

    private Node buildReplyContextCard(MessageItem msg) {
        if (msg.replyToId == null || msg.replyToId.isBlank())
            return null;
        VBox box = new VBox(2);
        box.getStyleClass().add("msg-reply-quote");
        box.setMaxWidth(340);
        Label uLbl = new Label(Objects.toString(msg.replyToUsername, ""));
        uLbl.setStyle("-fx-font-size: 12px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
        Label cLbl = new Label(Objects.toString(msg.replyToContent, "Tin nhắn được trả lời"));
        cLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: #52627a;");
        box.getChildren().addAll(uLbl, cLbl);
        box.setOnMouseClicked(e -> {
            e.consume();
            actions.onJumpToMessage(msg.replyToId);
        });
        return box;
    }

    private Node buildBubbleContent(MessageItem msg, boolean isMine, boolean isLastInGroup, Node replyCard,
            boolean isActiveSearchMatch, String searchQuery) {
        String msgType = Objects.toString(msg.type, "").toLowerCase(Locale.ROOT);
        if ("file_share".equals(msgType)) {
            return buildFileBubble(msg, isMine, isLastInGroup);
        }

        String rawContent = Objects.toString(msg.content, "");
        boolean pureEmoji = ColorEmojiManager.isPureEmojiMessage(rawContent);

        VBox bubble = new VBox(5);
        bubble.getStyleClass().add(isMine ? "msg-bubble-mine" : "msg-bubble-theirs");
        if (pureEmoji && (searchQuery == null || searchQuery.isBlank())) {
            bubble.getStyleClass().add("msg-bubble-emoji");
            bubble.setMinWidth(Region.USE_COMPUTED_SIZE);
        } else {
            bubble.setMinWidth(48);
        }
        if (isActiveSearchMatch)
            bubble.getStyleClass().add("msg-bubble-search-match");
        if (containerWidthProp != null) {
            bubble.maxWidthProperty().bind(javafx.beans.binding.Bindings.max(210,
                    javafx.beans.binding.Bindings.min(540, javafx.beans.binding.Bindings.multiply(containerWidthProp, 0.68))));
        } else {
            bubble.setMaxWidth(520);
        }

        if (replyCard != null)
            bubble.getChildren().add(replyCard);

        if (pureEmoji && (searchQuery == null || searchQuery.isBlank())) {
            List<String> clusters = ColorEmojiManager.extractEmojiClusters(rawContent);
            HBox emojiRow = new HBox(4);
            emojiRow.setAlignment(Pos.CENTER_LEFT);
            for (String cluster : clusters) {
                emojiRow.getChildren().add(ColorEmojiManager.createEmojiNode(cluster, 28));
            }
            bubble.getChildren().add(emojiRow);
        } else {
            TextFlow tf = buildRichMessageText(rawContent, searchQuery);
            bubble.getChildren().add(tf);
        }

        Matcher firstUrlMatcher = URL_PATTERN.matcher(rawContent);
        if (firstUrlMatcher.find()) {
            String rawUrl = firstUrlMatcher.group(0).replaceAll("[),.!?;:]+$", "");
            String href = rawUrl.toLowerCase(Locale.ROOT).startsWith("www.") ? "https://" + rawUrl : rawUrl;
            bubble.getChildren().add(buildLinkPreviewCard(href, rawUrl));
        }

        if (isLastInGroup || msg.starred) {
            HBox meta = new HBox(6);
            meta.setAlignment(Pos.CENTER_LEFT);
            if (msg.starred) {
                Label star = new Label("★");
                star.setStyle("-fx-text-fill: #f5a623; -fx-font-size: 11px;");
                meta.getChildren().add(star);
            }
            if (isLastInGroup) {
                Label time = new Label(Models.formatTime(msg.timestamp));
                time.setStyle("-fx-text-fill: #5A5E6E; -fx-font-size: 11px;");
                meta.getChildren().add(time);
            }
            bubble.getChildren().add(meta);
        }
        return bubble;
    }

    private TextFlow buildRichMessageText(String rawText, String searchQuery) {
        TextFlow flow = new TextFlow();
        flow.setLineSpacing(2.5);
        Matcher urlMatcher = URL_PATTERN.matcher(rawText);
        int last = 0;
        while (urlMatcher.find()) {
            if (urlMatcher.start() > last) {
                appendPlainWithMentionsAndSearch(flow, rawText.substring(last, urlMatcher.start()), searchQuery);
            }
            String raw = urlMatcher.group(0);
            String clean = raw.replaceAll("[),.!?;:]+$", "");
            String suffix = raw.substring(clean.length());
            String href = clean.toLowerCase(Locale.ROOT).startsWith("www.") ? "https://" + clean : clean;

            Hyperlink link = new Hyperlink(clean);
            link.setStyle(
                    "-fx-text-fill: #0047c7; -fx-font-weight: 600; -fx-underline: true; -fx-padding: 0; -fx-border-width: 0; -fx-font-size: 14px;");
            link.setOnAction(e -> openExternalUrl(href));
            flow.getChildren().add(link);

            if (!suffix.isEmpty())
                appendPlainWithMentionsAndSearch(flow, suffix, searchQuery);
            last = urlMatcher.end();
        }
        if (last < rawText.length()) {
            appendPlainWithMentionsAndSearch(flow, rawText.substring(last), searchQuery);
        }
        if (flow.getChildren().isEmpty()) {
            Text empty = new Text("");
            flow.getChildren().add(empty);
        }
        return flow;
    }

    private void appendPlainWithMentionsAndSearch(TextFlow flow, String segment, String searchQuery) {
        Pattern mentionPat = Pattern.compile("(^|[\\s(\\[])(@[\\p{L}\\p{N}_.-]{1,32})");
        Matcher m = mentionPat.matcher(segment);
        int last = 0;
        while (m.find()) {
            if (m.start(2) > last) {
                appendSearchHighlightedText(flow, segment.substring(last, m.start(2)), searchQuery, false);
            }
            appendSearchHighlightedText(flow, m.group(2), searchQuery, true);
            last = m.end(2);
        }
        if (last < segment.length()) {
            appendSearchHighlightedText(flow, segment.substring(last), searchQuery, false);
        }
    }

    private void appendSearchHighlightedText(TextFlow flow, String text, String query, boolean isMention) {
        String style = isMention
                ? "-fx-fill: #0052CC; -fx-font-weight: 600; -fx-font-size: 14px;"
                : "-fx-fill: #191B24; -fx-font-size: 14px;";
        if (query == null || query.isBlank()) {
            ColorEmojiManager.appendTextWithColorEmojis(flow, text, style, 19);
            return;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        String lowerQ = query.toLowerCase(Locale.ROOT);
        int idx = 0;
        int pos;
        while ((pos = lower.indexOf(lowerQ, idx)) != -1) {
            if (pos > idx) {
                ColorEmojiManager.appendTextWithColorEmojis(flow, text.substring(idx, pos), style, 19);
            }
            Label hl = new Label(text.substring(pos, pos + query.length()));
            hl.setStyle(
                    "-fx-background-color: #ffe58f; -fx-text-fill: #172033; -fx-font-weight: 700; -fx-padding: 0 2px; -fx-background-radius: 3px; -fx-font-size: 14px;");
            flow.getChildren().add(hl);
            idx = pos + query.length();
        }
        if (idx < text.length()) {
            ColorEmojiManager.appendTextWithColorEmojis(flow, text.substring(idx), style, 19);
        }
    }

    private Node buildFileBubble(MessageItem msg, boolean isMine, boolean isLastInGroup) {
        String fileId = Objects.toString(msg.fileId, "");
        String url = net.resolveFileUrl(fileId);
        String filename = Objects.toString(msg.filename, "Tệp đính kèm");
        String mime = Objects.toString(msg.mimeType, "");

        // [CHAT - Image] 1. Ảnh kiểu Zalo PC: bo góc, nhãn HD, nút Cloud/Lưu nhanh & mở
        // toàn màn hình khi bấm
        if (Models.isImageMsg(msg)) {
            StackPane box = new StackPane();
            box.setMinSize(140, 100);
            box.setStyle("-fx-background-color: #e4e9f2; -fx-background-radius: 12px; -fx-cursor: hand;");
            Label loading = new Label("Đang tải ảnh...");
            loading.setStyle("-fx-font-size: 12px; -fx-text-fill: #64748b; -fx-padding: 16px;");
            box.getChildren().add(loading);

            Label hdBadge = new Label("HD");
            hdBadge.setStyle(
                    "-fx-background-color: rgba(15,23,42,0.52); -fx-text-fill: #ffffff; -fx-font-size: 10px; -fx-font-weight: 800; -fx-padding: 1px 6px; -fx-background-radius: 4px;");
            StackPane.setAlignment(hdBadge, Pos.TOP_LEFT);
            StackPane.setMargin(hdBadge, new Insets(7));

            boolean imgLocal = prefs.getDownloadedLocalPath(fileId, filename) != null;
            Button cloudQuickDl = new Button();
            cloudQuickDl.setMinSize(26, 26);
            cloudQuickDl.setPrefSize(26, 26);
            cloudQuickDl.setMaxSize(26, 26);
            cloudQuickDl.setStyle(
                    "-fx-background-color: rgba(255,255,255,0.92); -fx-background-radius: 999px; -fx-border-color: rgba(148,163,184,0.45); -fx-border-radius: 999px; -fx-cursor: hand; -fx-padding: 0;");
            cloudQuickDl.setGraphic(imgLocal
                    ? ZaloIcons.strokeIcon(ZaloIcons.P_CHECK_CIRCLE, 13, Color.web("#16a34a"), 2.0)
                    : ZaloIcons.strokeIcon(ZaloIcons.P_CLOUD, 13, Color.web("#334155"), 1.9));
            cloudQuickDl.setTooltip(new Tooltip(imgLocal ? "Đã tải về máy — mở thư mục" : "Tải ảnh về Downloads"));
            cloudQuickDl.setOnAction(e -> {
                e.consume();
                if (imgLocal)
                    actions.onOpenFileFolderOrSaveAs(msg);
                else
                    actions.onDownloadFileDirect(msg);
            });
            StackPane.setAlignment(cloudQuickDl, Pos.BOTTOM_LEFT);
            StackPane.setMargin(cloudQuickDl, new Insets(7));

            HBox quickBar = new HBox(5);
            quickBar.setAlignment(Pos.TOP_RIGHT);
            quickBar.setPadding(new Insets(6));
            quickBar.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
            quickBar.setPickOnBounds(false);
            quickBar.setVisible(false);
            Button openExtImgBtn = overlayActionBtn(ZaloIcons.P_EYE, "Mở bằng ứng dụng ảnh hệ thống");
            openExtImgBtn.setOnAction(e -> {
                e.consume();
                actions.onOpenExternalFile(msg);
            });
            Button saveAsImgBtn = overlayActionBtn(ZaloIcons.P_FOLDER_SAVE, "Mở thư mục / Lưu ảnh vào...");
            saveAsImgBtn.setOnAction(e -> {
                e.consume();
                actions.onOpenFileFolderOrSaveAs(msg);
            });
            Button dlImgBtn = overlayActionBtn(ZaloIcons.P_DOWNLOAD, "Tải ảnh về Downloads");
            dlImgBtn.setOnAction(e -> {
                e.consume();
                actions.onDownloadFileDirect(msg);
            });
            quickBar.getChildren().addAll(openExtImgBtn, saveAsImgBtn, dlImgBtn);
            StackPane.setAlignment(quickBar, Pos.TOP_RIGHT);

            net.loadImage(fileId).thenAccept(img -> javafx.application.Platform.runLater(() -> {
                if (img != null && !img.isError()) {
                    ImageView iv = new ImageView(img);
                    iv.setPreserveRatio(true);
                    double w = img.getWidth(), h = img.getHeight();
                    double maxW = 360, maxH = 340;
                    double scale = Math.min(1.0, Math.min(maxW / Math.max(1, w), maxH / Math.max(1, h)));
                    double dw = Math.max(80, w * scale);
                    double dh = Math.max(60, h * scale);
                    iv.setFitWidth(dw);
                    iv.setFitHeight(dh);
                    Rectangle clip = new Rectangle(dw, dh);
                    clip.setArcWidth(20);
                    clip.setArcHeight(20);
                    iv.setClip(clip);
                    box.setStyle("-fx-background-color: transparent; -fx-cursor: hand;");
                    box.getChildren().setAll(iv, hdBadge, cloudQuickDl, quickBar);
                } else {
                    VBox fb = new VBox(6);
                    fb.setAlignment(Pos.CENTER);
                    fb.setPadding(new Insets(14, 18, 14, 18));
                    Label nm = new Label(filename);
                    nm.setMaxWidth(220);
                    nm.setStyle("-fx-font-size: 13px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
                    Label hint = new Label("Bấm để mở hoặc tải ảnh");
                    hint.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #52627a;");
                    fb.getChildren().addAll(ZaloIcons.strokeIcon(ZaloIcons.P_IMAGE, 28, Color.web("#0068ff"), 1.8), nm,
                            hint);
                    box.setStyle(
                            "-fx-background-color: #f1f5f9; -fx-border-color: #cbd5e1; -fx-border-radius: 12px; -fx-background-radius: 12px; -fx-cursor: hand;");
                    box.getChildren().setAll(fb, quickBar);
                }
            }));
            box.setOnMouseEntered(e -> quickBar.setVisible(true));
            box.setOnMouseExited(e -> quickBar.setVisible(false));
            box.setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY && !state.multiSelectMode) {
                    actions.onOpenImageViewer(url, filename);
                }
            });
            return wrapMediaWithMeta(box, msg, isMine, isLastInGroup);
        }

        // [CHAT - Video] 2. Video card chuẩn Zalo PC (ảnh 2): khung xem video trực tiếp
        // + thanh điều khiển bên dưới (thời lượng, loa, phóng to), icon tím + ✓ Đã có
        // trên máy / ☁ Cloud + [📁][⬇]
        if (Models.isVideoMsg(msg)) {
            return buildZaloVideoCard(msg, fileId, url, filename, isMine, isLastInGroup);
        }

        // [CHAT - Sound] 3. Tin nhắn ghi âm thoại (waveform Zalo PC) hoặc File âm thanh (nhạc)
        if (Models.isVoiceRecordingMsg(msg)) {
            return buildZaloVoiceBubble(msg, isMine, isLastInGroup);
        }
        if (Models.isAudioMsg(msg)) {
            return buildZaloAudioCard(msg, isMine, isLastInGroup);
        }

        // [CHAT - File] [CHAT - Sender] [CHAT - Time] 4. Thẻ tệp chuẩn Zalo PC (nhấn
        // PDF mở thẳng trình đọc như Edge/TempDownloads, các tệp khác xem trực tiếp
        // trong ZChat)
        VBox bubble = new VBox(8);
        bubble.getStyleClass().add(isMine ? "zalo-media-bubble-mine" : "zalo-media-bubble-theirs");
        bubble.setMinWidth(240);
        bubble.setPrefWidth(350);
        bubble.setMaxWidth(410);

        String ext = Models.getExtension(filename);
        boolean isPdf = "pdf".equals(ext) || "application/pdf".equalsIgnoreCase(mime);
        boolean hasLocal = prefs.getDownloadedLocalPath(fileId, filename) != null;
        Runnable primaryOpenAction = (isPdf || hasLocal)
                ? () -> actions.onOpenExternalFile(msg)
                : () -> actions.onOpenFilePreview(msg);

        if (INLINE_TEXT_EXTS.contains(ext)) {
            VBox previewBox = new VBox(2);
            previewBox.getStyleClass().add("zalo-inline-preview");
            previewBox.setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY) {
                    e.consume();
                    primaryOpenAction.run();
                }
            });
            List<String> cachedLines = textSnippetCache.get(fileId);
            if (cachedLines != null) {
                populateInlineTextPreview(previewBox, cachedLines);
            } else {
                Label preLoading = new Label("Đang tải xem trước nội dung...");
                preLoading.setStyle("-fx-font-size: 11.5px; -fx-text-fill: #64748b;");
                previewBox.getChildren().add(preLoading);
                net.fetchFileBytes(fileId).thenAccept(bytes -> {
                    List<String> lines = extractFirstTextLines(bytes, 7);
                    textSnippetCache.put(fileId, lines);
                    javafx.application.Platform.runLater(() -> populateInlineTextPreview(previewBox, lines));
                }).exceptionally(ex -> null);
            }
            bubble.getChildren().add(previewBox);
        }

        HBox mainRow = new HBox(10);
        mainRow.setAlignment(Pos.CENTER_LEFT);

        Node badge = ZaloIcons.fileTypeBadge(mime, filename, 42, 48);
        badge.setStyle("-fx-cursor: hand;");

        VBox infoCol = new VBox(3);
        HBox.setHgrow(infoCol, Priority.ALWAYS);
        infoCol.setMinWidth(0);
        infoCol.setStyle("-fx-cursor: hand;");

        Label nameLbl = new Label(filename);
        nameLbl.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
        nameLbl.setMinWidth(0);
        nameLbl.setMaxWidth(Double.MAX_VALUE);

        HBox subLine = buildCloudStatusLine(fileId, filename, msg.fileSize);
        infoCol.getChildren().addAll(nameLbl, subLine);

        HBox actBtns = new HBox(5);
        actBtns.setAlignment(Pos.CENTER_RIGHT);
        if (!isPdf) {
            Button eyeBtn = zaloCardSquareBtn(ZaloIcons.P_EYE, "Xem / Mở tệp trực tiếp");
            eyeBtn.setOnAction(e -> actions.onOpenFilePreview(msg));
            actBtns.getChildren().add(eyeBtn);
        }
        Button folderBtn = zaloCardSquareBtn(ZaloIcons.P_FOLDER_SAVE,
                hasLocal ? "Mở thư mục chứa tệp" : "Lưu tệp vào thư mục khác...");
        folderBtn.setOnAction(e -> actions.onOpenFileFolderOrSaveAs(msg));
        Button dlBtn = zaloCardSquareBtn(ZaloIcons.P_DOWNLOAD,
                isPdf || Set.of("doc", "docx", "rtf").contains(ext)
                        ? "Tải về Downloads và tự mở"
                        : "Tải về thư mục Downloads");
        dlBtn.setOnAction(e -> actions.onDownloadFileDirect(msg));
        actBtns.getChildren().addAll(folderBtn, dlBtn);

        mainRow.getChildren().addAll(badge, infoCol, actBtns);
        mainRow.setOnMouseClicked(e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;
            javafx.scene.Node tgt = e.getTarget() instanceof javafx.scene.Node n ? n : null;
            while (tgt != null && tgt != mainRow) {
                if (tgt == actBtns) return;
                tgt = tgt.getParent();
            }
            e.consume();
            primaryOpenAction.run();
        });
        bubble.getChildren().add(mainRow);
        if (isLastInGroup || msg.starred) {
            bubble.getChildren().add(buildInlineBubbleTimeRow(msg, false));
        }
        return bubble;
    }

    private Node buildZaloVideoCard(MessageItem msg, String fileId, String url, String filename,
            boolean isMine, boolean isLastInGroup) {
        VBox bubble = new VBox(8);
        bubble.getStyleClass().add(isMine ? "zalo-media-bubble-mine" : "zalo-media-bubble-theirs");
        bubble.setPrefWidth(372);
        bubble.setMaxWidth(372);

        StackPane viewport = new StackPane();
        viewport.setMinSize(348, 194);
        viewport.setPrefSize(348, 194);
        viewport.setMaxSize(348, 194);
        viewport.setStyle("-fx-background-color: #0b131e; -fx-background-radius: 8px; -fx-cursor: hand;");
        Rectangle viewClip = new Rectangle(348, 194);
        viewClip.setArcWidth(16);
        viewClip.setArcHeight(16);
        viewport.setClip(viewClip);

        Image cachedThumb = videoThumbCache.get(fileId);
        if (cachedThumb != null) {
            viewport.getChildren().add(buildClippedThumbView(cachedThumb, 348, 194));
        } else {
            scheduleVideoThumbnailCapture(fileId, filename, viewport);
        }

        StackPane playCircle = new StackPane(ZaloIcons.fillIcon(ZaloIcons.P_PLAY_FILL, 18, Color.WHITE));
        playCircle.setMinSize(48, 48);
        playCircle.setMaxSize(48, 48);
        playCircle.setStyle("-fx-background-color: rgba(20, 32, 52, 0.85); -fx-background-radius: 999px;");

        // Thanh điều khiển mini phía dưới video giống ảnh Zalo PC
        VBox miniOverlayBar = new VBox(3);
        miniOverlayBar.setPadding(new Insets(6, 8, 5, 8));
        miniOverlayBar
                .setStyle("-fx-background-color: linear-gradient(to top, rgba(8,14,24,0.92), rgba(8,14,24,0.18));");
        StackPane.setAlignment(miniOverlayBar, Pos.BOTTOM_CENTER);
        miniOverlayBar.setMaxHeight(52);
        // Chặn MouseEvent từ thanh điều khiển lọt xuống viewport làm bật/tắt lại video
        miniOverlayBar.setOnMouseClicked(MouseEvent::consume);

        Slider seekBar = new Slider(0, 100, 0);
        seekBar.setMaxWidth(Double.MAX_VALUE);
        seekBar.setStyle("-fx-cursor: hand;");
        Label timeLbl = new Label("00:00 / 00:00");
        timeLbl.setStyle("-fx-text-fill: #f8fafc; -fx-font-size: 11px; -fx-font-weight: 600;");
        Button muteMiniBtn = new Button();
        muteMiniBtn.setMinSize(28, 28);
        muteMiniBtn.setPrefSize(28, 28);
        muteMiniBtn.setMaxSize(28, 28);
        muteMiniBtn.setStyle(
                "-fx-background-color: rgba(255,255,255,0.12); -fx-background-radius: 6px; -fx-cursor: hand; -fx-padding: 0;");
        muteMiniBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_VOLUME_ON, 14, Color.WHITE, 2.0));
        muteMiniBtn.setTooltip(new Tooltip("Bật / Tắt tiếng"));
        Button fullMiniBtn = new Button();
        fullMiniBtn.setMinSize(28, 28);
        fullMiniBtn.setPrefSize(28, 28);
        fullMiniBtn.setMaxSize(28, 28);
        fullMiniBtn.setStyle(
                "-fx-background-color: rgba(255,255,255,0.16); -fx-background-radius: 6px; -fx-cursor: hand; -fx-padding: 0;");
        fullMiniBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_EXPAND, 14, Color.WHITE, 2.0));
        fullMiniBtn.setTooltip(new Tooltip("Phóng to toàn màn hình"));
        Region mSp = new Region();
        HBox.setHgrow(mSp, Priority.ALWAYS);
        HBox miniRow = new HBox(8, timeLbl, mSp, muteMiniBtn, fullMiniBtn);
        miniRow.setAlignment(Pos.CENTER_LEFT);
        miniOverlayBar.getChildren().addAll(miniRow, seekBar);
        miniOverlayBar.setVisible(false);
        miniOverlayBar.setManaged(false);

        viewport.getChildren().addAll(playCircle, miniOverlayBar);

        final MediaPlayer[] inlineMp = { null };
        final MediaView[] inlineMv = { null };
        final boolean[] inlineStarting = { false };
        final boolean[] dragging = { false };

        Runnable resetInlineVisual = () -> {
            inlineMp[0] = null;
            inlineStarting[0] = false;
            if (inlineMv[0] != null) {
                viewport.getChildren().remove(inlineMv[0]);
                inlineMv[0] = null;
            }
            playCircle.setVisible(true);
            miniOverlayBar.setVisible(false);
            miniOverlayBar.setManaged(false);
            seekBar.setValue(0);
        };

        Runnable openFullVideo = () -> {
            stopActiveInlineVideo();
            actions.onOpenVideoViewer(url, filename);
        };
        fullMiniBtn.setOnAction(e -> {
            e.consume();
            openFullVideo.run();
        });

        final java.util.function.BiConsumer<Path, Boolean>[] startInline = new java.util.function.BiConsumer[1];
        java.util.function.Consumer<Path> transcodeInline = rawPath -> {
            javafx.application.Platform.runLater(() -> timeLbl.setText("Đang chuẩn hóa codec..."));
            java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try {
                    return LocalMediaTranscoder.ensureJavaFxPlayableVideo(rawPath);
                } catch (Exception ex) {
                    throw new java.util.concurrent.CompletionException(ex);
                }
            }).thenAccept(fxPath -> javafx.application.Platform.runLater(() -> startInline[0].accept(fxPath, false)))
                    .exceptionally(ex -> {
                        javafx.application.Platform.runLater(() -> {
                            inlineStarting[0] = false;
                            resetInlineVisual.run();
                            actions.onOpenVideoViewer(url, filename);
                        });
                        return null;
                    });
        };

        startInline[0] = (vidPath, allowFallback) -> {
            try {
                stopAllActiveMedia();
                Media media = new Media(vidPath.toUri().toString());
                MediaPlayer mp = new MediaPlayer(media);
                MediaView mv = new MediaView(mp);
                mv.setFitWidth(348);
                mv.setFitHeight(194);
                mv.setPreserveRatio(true);
                inlineMp[0] = mp;
                inlineMv[0] = mv;
                activeInlineVideoPlayer = mp;
                activeInlineVideoReset = resetInlineVisual;

                final boolean[] handledErr = { false };
                Runnable onErr = () -> {
                    if (handledErr[0])
                        return;
                    handledErr[0] = true;
                    try {
                        mp.dispose();
                    } catch (Exception ignored) {
                    }
                    if (activeInlineVideoPlayer == mp)
                        activeInlineVideoPlayer = null;
                    viewport.getChildren().remove(mv);
                    if (allowFallback)
                        transcodeInline.accept(vidPath);
                    else {
                        inlineStarting[0] = false;
                        resetInlineVisual.run();
                    }
                };

                muteMiniBtn.setOnAction(ev -> {
                    ev.consume();
                    boolean m = !mp.isMute();
                    mp.setMute(m);
                    muteMiniBtn.setGraphic(ZaloIcons.strokeIcon(m ? ZaloIcons.P_VOLUME_OFF : ZaloIcons.P_VOLUME_ON, 13,
                            Color.WHITE, 2.0));
                });
                seekBar.setOnMousePressed(ev -> dragging[0] = true);
                seekBar.setOnMouseReleased(ev -> {
                    dragging[0] = false;
                    if (mp.getTotalDuration() != null) {
                        mp.seek(javafx.util.Duration
                                .millis((seekBar.getValue() / 100.0) * mp.getTotalDuration().toMillis()));
                    }
                });
                mp.currentTimeProperty().addListener((o, ov, nv) -> {
                    if (mp.getTotalDuration() == null)
                        return;
                    double tot = mp.getTotalDuration().toSeconds();
                    double cur = nv.toSeconds();
                    if (!dragging[0] && tot > 0)
                        seekBar.setValue((cur / tot) * 100.0);
                    timeLbl.setText(fmtSecPadded(cur) + "/" + fmtSecPadded(tot));
                });
                mp.setOnEndOfMedia(() -> {
                    mp.stop();
                    seekBar.setValue(0);
                    playCircle.setVisible(true);
                });
                mp.setOnReady(() -> {
                    inlineStarting[0] = false;
                    int insertIdx = Math.max(0, viewport.getChildren().indexOf(playCircle));
                    viewport.getChildren().add(insertIdx, mv);
                    playCircle.setVisible(false);
                    miniOverlayBar.setVisible(true);
                    miniOverlayBar.setManaged(true);
                    double tot = mp.getTotalDuration() != null ? mp.getTotalDuration().toSeconds() : 0;
                    timeLbl.setText("00:00/" + fmtSecPadded(tot));
                    mp.play();
                });
                media.setOnError(onErr);
                mp.setOnError(onErr);
            } catch (Exception ex) {
                if (allowFallback)
                    transcodeInline.accept(vidPath);
                else
                    inlineStarting[0] = false;
            }
        };

        viewport.setOnMouseClicked(e -> {
            if (e.getButton() != MouseButton.PRIMARY || state.multiSelectMode)
                return;
            if (inlineMp[0] != null) {
                if (inlineMp[0].getStatus() == MediaPlayer.Status.PLAYING) {
                    inlineMp[0].pause();
                    playCircle.setVisible(true);
                } else {
                    inlineMp[0].play();
                    playCircle.setVisible(false);
                }
                return;
            }
            if (inlineStarting[0])
                return;
            inlineStarting[0] = true;
            miniOverlayBar.setVisible(true);
            miniOverlayBar.setManaged(true);
            timeLbl.setText("Đang tải video...");
            net.fetchToTempFile(fileId, filename).thenAccept(path -> javafx.application.Platform.runLater(() -> {
                if (LocalMediaTranscoder.needsProactiveVideoTranscode(filename)) {
                    transcodeInline.accept(path);
                } else {
                    startInline[0].accept(path, true);
                }
            })).exceptionally(ex -> {
                javafx.application.Platform.runLater(() -> {
                    inlineStarting[0] = false;
                    resetInlineVisual.run();
                    actions.onToast("Không tải được video: " + ex.getMessage(), "error");
                });
                return null;
            });
        });

        HBox metaRow = new HBox(10);
        metaRow.setAlignment(Pos.CENTER_LEFT);
        Node vBadge = ZaloIcons.mediaTypeSquareBadge(true);
        vBadge.setStyle("-fx-cursor: hand;");
        vBadge.setOnMouseClicked(e -> {
            stopActiveInlineVideo();
            actions.onOpenVideoViewer(url, filename);
        });

        VBox infoCol = new VBox(3);
        HBox.setHgrow(infoCol, Priority.ALWAYS);
        infoCol.setStyle("-fx-cursor: hand;");
        infoCol.setOnMouseClicked(e -> {
            stopActiveInlineVideo();
            actions.onOpenVideoViewer(url, filename);
        });
        Label nameLbl = new Label(filename);
        nameLbl.setStyle("-fx-font-size: 13.5px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
        nameLbl.setMaxWidth(210);
        HBox subLine = buildCloudStatusLine(fileId, filename, msg.fileSize);
        infoCol.getChildren().addAll(nameLbl, subLine);

        HBox actBtns = new HBox(6);
        actBtns.setAlignment(Pos.CENTER_RIGHT);
        boolean vidLocal = prefs.getDownloadedLocalPath(fileId, filename) != null;
        Button folderVidBtn = zaloCardSquareBtn(ZaloIcons.P_FOLDER_SAVE,
                vidLocal ? "Mở thư mục chứa video" : "Lưu video vào...");
        folderVidBtn.setOnAction(e -> actions.onOpenFileFolderOrSaveAs(msg));
        Button dlVidBtn = zaloCardSquareBtn(ZaloIcons.P_DOWNLOAD, "Tải video về Downloads");
        dlVidBtn.setOnAction(e -> actions.onDownloadFileDirect(msg));
        actBtns.getChildren().addAll(folderVidBtn, dlVidBtn);

        metaRow.getChildren().addAll(vBadge, infoCol, actBtns);
        bubble.getChildren().addAll(viewport, metaRow);
        if (isLastInGroup || msg.starred) {
            bubble.getChildren().add(buildInlineBubbleTimeRow(msg, false));
        }
        return bubble;
    }

    private Node buildLinkPreviewCard(String href, String displayUrl) {
        String host = displayUrl;
        try {
            URI u = URI.create(href);
            if (u.getHost() != null && !u.getHost().isBlank())
                host = u.getHost().replaceFirst("^www\\.", "");
        } catch (Exception ignored) {
        }

        VBox card = new VBox(8);
        card.getStyleClass().add("zalo-link-card");
        card.setMaxWidth(360);
        card.setPrefWidth(340);

        // Mặc định ban đầu: icon + domain; khi tải xong OpenGraph -> ảnh banner + tiêu
        // đề đậm + mô tả + domain giống ảnh Zalo PC
        StackPane previewImgWrap = new StackPane();
        previewImgWrap.setVisible(false);
        previewImgWrap.setManaged(false);
        previewImgWrap.setStyle("-fx-background-color: #ffffff; -fx-background-radius: 6px;");

        HBox compactHeader = new HBox(10);
        compactHeader.setAlignment(Pos.CENTER_LEFT);
        StackPane icoBox = new StackPane(ZaloIcons.strokeIcon(ZaloIcons.P_LINK, 18, Color.web("#0068ff"), 2.0));
        icoBox.setMinSize(36, 36);
        icoBox.setPrefSize(36, 36);
        icoBox.setMaxSize(36, 36);
        icoBox.setStyle("-fx-background-color: #eaf3ff; -fx-background-radius: 8px;");

        VBox textCol = new VBox(3);
        HBox.setHgrow(textCol, Priority.ALWAYS);
        Label titleLbl = new Label(host.toUpperCase(Locale.ROOT));
        titleLbl.setWrapText(true);
        titleLbl.setStyle("-fx-font-size: 13.5px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
        Label descLbl = new Label("");
        descLbl.setWrapText(true);
        descLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: #52627a;");
        descLbl.setVisible(false);
        descLbl.setManaged(false);
        Label domainLbl = new Label(host);
        domainLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: #0068ff; -fx-font-weight: 600;");
        textCol.getChildren().addAll(titleLbl, descLbl, domainLbl);

        compactHeader.getChildren().addAll(icoBox, textCol);
        card.getChildren().addAll(previewImgWrap, compactHeader);

        card.setOnMouseClicked(e -> {
            e.consume();
            openExternalUrl(href);
        });

        LinkPreviewFetcher.fetchAsync(href).thenAccept(data -> {
            if (data == null)
                return;
            javafx.application.Platform.runLater(() -> {
                if (data.title() != null && !data.title().isBlank()) {
                    titleLbl.setText(data.title());
                }
                if (data.description() != null && !data.description().isBlank()) {
                    descLbl.setText(data.description());
                    descLbl.setVisible(true);
                    descLbl.setManaged(true);
                }
                if (data.host() != null && !data.host().isBlank()) {
                    domainLbl.setText(data.host());
                }
                if (data.previewImage() != null && !data.previewImage().isError()
                        && data.previewImage().getWidth() > 0) {
                    Image img = data.previewImage();
                    ImageView iv = new ImageView(img);
                    iv.setPreserveRatio(true);
                    double targetW = 328;
                    double scale = targetW / Math.max(1.0, img.getWidth());
                    double targetH = Math.min(185.0, Math.max(70.0, img.getHeight() * scale));
                    iv.setFitWidth(targetW);
                    iv.setFitHeight(targetH);
                    Rectangle clip = new Rectangle(targetW, targetH);
                    clip.setArcWidth(12);
                    clip.setArcHeight(12);
                    iv.setClip(clip);
                    previewImgWrap.getChildren().setAll(iv);
                    previewImgWrap.setVisible(true);
                    previewImgWrap.setManaged(true);

                    icoBox.setVisible(false);
                    icoBox.setManaged(false);
                }
            });
        });
        return card;
    }

    private String fmtSecPadded(double s) {
        if (Double.isNaN(s) || Double.isInfinite(s) || s < 0)
            return "00:00";
        int total = (int) Math.floor(s);
        return String.format("%02d:%02d", total / 60, total % 60);
    }

    private HBox buildCloudStatusLine(String fileId, String filename, String fileSize) {
        HBox row = new HBox(6);
        row.setAlignment(Pos.CENTER_LEFT);
        if (fileSize != null && !fileSize.isBlank()) {
            Label s = new Label(fileSize);
            s.setStyle("-fx-font-size: 12px; -fx-text-fill: #5c6b80;");
            row.getChildren().add(s);
        }
        if (fileId != null && state.downloadingFileIds.contains(fileId)) {
            Label st = new Label("Đang tải về máy...");
            st.setStyle("-fx-font-size: 12px; -fx-text-fill: #0068ff; -fx-font-weight: 600;");
            row.getChildren().add(st);
        } else if (prefs.getDownloadedLocalPath(fileId, filename) != null) {
            row.getChildren().add(ZaloIcons.strokeIcon(ZaloIcons.P_CHECK_CIRCLE, 13, Color.web("#16a34a"), 2.0));
            Label st = new Label("Đã có trên máy");
            st.setStyle("-fx-font-size: 12px; -fx-text-fill: #16a34a; -fx-font-weight: 600;");
            row.getChildren().add(st);
        } else {
            row.getChildren().add(ZaloIcons.strokeIcon(ZaloIcons.P_CLOUD, 13, Color.web("#5c6b80"), 1.9));
            Label st = new Label("Đã có trên Cloud");
            st.setStyle("-fx-font-size: 12px; -fx-text-fill: #5c6b80;");
            row.getChildren().add(st);
        }
        return row;
    }

    private HBox buildInlineBubbleTimeRow(MessageItem msg, boolean alignRight) {
        HBox meta = new HBox(5);
        meta.setAlignment(alignRight ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        if (msg.starred) {
            Label star = new Label("★");
            star.setStyle("-fx-text-fill: #f5a623; -fx-font-size: 11px;");
            meta.getChildren().add(star);
        }
        Label t = new Label(Models.formatTime(msg.timestamp));
        t.setStyle("-fx-text-fill: #64748b; -fx-font-size: 11px;");
        meta.getChildren().add(t);
        return meta;
    }

    private Button zaloCardSquareBtn(String iconPath, String tip) {
        Button b = new Button();
        b.getStyleClass().add("zalo-card-sq-btn");
        b.setGraphic(ZaloIcons.strokeIcon(iconPath, 15, Color.web("#334155"), 1.9));
        b.setTooltip(new Tooltip(tip));
        return b;
    }

    private List<String> extractFirstTextLines(byte[] raw, int maxLines) {
        if (raw == null || raw.length == 0)
            return List.of("(Tệp trống)");
        int sample = Math.min(raw.length, 4096);
        int nulls = 0;
        for (int i = 0; i < sample; i++)
            if (raw[i] == 0)
                nulls++;
        if (nulls > 2)
            return List.of("(Tệp nhị phân)");
        int cap = Math.min(raw.length, 8192);
        String text = new String(raw, 0, cap, StandardCharsets.UTF_8);
        String[] split = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", maxLines + 1);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < Math.min(maxLines, split.length); i++) {
            String line = split[i].replace("\t", "  ");
            if (line.length() > 80)
                line = line.substring(0, 80) + "...";
            out.add(line);
        }
        return out.isEmpty() ? List.of("(Tệp trống)") : out;
    }

    private void populateInlineTextPreview(VBox previewBox, List<String> lines) {
        previewBox.getChildren().clear();
        for (int i = 0; i < lines.size(); i++) {
            HBox row = new HBox(8);
            row.setAlignment(Pos.TOP_LEFT);
            Label ln = new Label(String.valueOf(i + 1));
            ln.setMinWidth(18);
            ln.setAlignment(Pos.CENTER_RIGHT);
            ln.setStyle("-fx-font-family: 'Consolas', monospace; -fx-font-size: 11.5px; -fx-text-fill: #94a3b8;");
            Label txt = new Label(lines.get(i).isEmpty() ? " " : lines.get(i));
            txt.setWrapText(true);
            txt.setMaxWidth(315);
            txt.setStyle("-fx-font-family: 'Consolas', monospace; -fx-font-size: 12px; -fx-text-fill: #1e293b;");
            row.getChildren().addAll(ln, txt);
            previewBox.getChildren().add(row);
        }
    }

    private ImageView buildClippedThumbView(Image img, double w, double h) {
        ImageView tv = new ImageView(img);
        tv.setFitWidth(w);
        tv.setFitHeight(h);
        tv.setPreserveRatio(false);
        Rectangle clip = new Rectangle(w, h);
        clip.setArcWidth(16);
        clip.setArcHeight(16);
        tv.setClip(clip);
        return tv;
    }

    private void scheduleVideoThumbnailCapture(String fileId, String filename, StackPane thumbWrap) {
        if (fileId == null || fileId.isBlank() || !pendingVideoThumbs.add(fileId))
            return;
        net.fetchToTempFile(fileId, filename)
                .thenApply(LocalMediaTranscoder::extractVideoPosterJpg)
                .thenAccept(posterPath -> {
                    if (posterPath == null)
                        return;
                    Image img = new Image(posterPath.toUri().toString());
                    if (img.isError() || img.getWidth() <= 0)
                        return;
                    videoThumbCache.put(fileId, img);
                    javafx.application.Platform.runLater(() -> {
                        ImageView tv = buildClippedThumbView(img, 348, 194);
                        thumbWrap.getChildren().add(0, tv);
                    });
                });
    }

    private Button overlayActionBtn(String iconPath, String tip) {
        Button b = new Button();
        b.setMinSize(28, 28);
        b.setPrefSize(28, 28);
        b.setMaxSize(28, 28);
        b.setStyle(
                "-fx-background-color: rgba(15,23,42,0.72); -fx-border-color: rgba(255,255,255,0.35); -fx-border-radius: 999px; -fx-background-radius: 999px; -fx-cursor: hand; -fx-padding: 0;");
        b.setGraphic(ZaloIcons.strokeIcon(iconPath, 14, Color.WHITE, 2.0));
        b.setTooltip(new Tooltip(tip));
        return b;
    }

    private Button fileCardIconBtn(String iconPath, String tip) {
        Button b = new Button();
        b.setMinSize(32, 32);
        b.setPrefSize(32, 32);
        b.setMaxSize(32, 32);
        b.setStyle(
                "-fx-background-color: #ffffff; -fx-border-color: #d5dbe5; -fx-border-radius: 7px; -fx-background-radius: 7px; -fx-cursor: hand;");
        b.setGraphic(ZaloIcons.strokeIcon(iconPath, 16, Color.web("#2c3a50"), 2.0));
        b.setTooltip(new Tooltip(tip));
        b.setOnMouseEntered(e -> b.setStyle(
                "-fx-background-color: #edf4ff; -fx-border-color: #8dbbff; -fx-border-radius: 7px; -fx-background-radius: 7px; -fx-cursor: hand;"));
        b.setOnMouseExited(e -> b.setStyle(
                "-fx-background-color: #ffffff; -fx-border-color: #d5dbe5; -fx-border-radius: 7px; -fx-background-radius: 7px; -fx-cursor: hand;"));
        return b;
    }

    private Node buildZaloVoiceBubble(MessageItem msg, boolean isMine, boolean isLastInGroup) {
        VBox bubble = new VBox(5);
        bubble.getStyleClass().add(isMine ? "msg-bubble-mine" : "msg-bubble-theirs");
        bubble.setMinWidth(262);
        bubble.setPrefWidth(276);
        bubble.setMaxWidth(308);
        bubble.setStyle("-fx-padding: 10px 12px 9px 12px;");

        String fileId = Objects.toString(msg.fileId, "");
        String filename = Objects.toString(msg.filename, "voice.wav");

        Button playBtn = new Button();
        playBtn.setMinSize(38, 38);
        playBtn.setPrefSize(38, 38);
        playBtn.setMaxSize(38, 38);
        playBtn.setStyle("-fx-background-color: #0068ff; -fx-background-radius: 999px; -fx-cursor: hand; -fx-padding: 0 0 0 2;");
        playBtn.setGraphic(ZaloIcons.fillIcon(ZaloIcons.P_PLAY_FILL, 14, Color.WHITE));

        // 32 thanh sóng âm kiểu Zalo PC thật (từ chấm nhỏ hai đầu tới cao dần ở giữa)
        int[] baseHeights = {
                3, 3, 3, 4, 3, 4, 6, 8, 5, 11, 14, 10, 16, 18, 13, 17,
                20, 15, 18, 12, 16, 14, 10, 13, 9, 11, 7, 9, 5, 4, 3, 3
        };
        int seed = Math.abs(fileId.hashCode());
        HBox waveBars = new HBox(2.5);
        waveBars.setAlignment(Pos.CENTER_LEFT);
        List<Region> barNodes = new ArrayList<>(baseHeights.length);
        for (int i = 0; i < baseHeights.length; i++) {
            int h = baseHeights[i];
            if (i >= 7 && i <= 24) {
                int delta = ((seed >> (i % 16)) & 3) - 1;
                h = Math.max(4, Math.min(20, h + delta));
            }
            Region bar = new Region();
            bar.setMinSize(2.4, h);
            bar.setPrefSize(2.4, h);
            bar.setMaxSize(2.4, h);
            bar.setStyle("-fx-background-color: #b4becb; -fx-background-radius: 2px;");
            barNodes.add(bar);
            waveBars.getChildren().add(bar);
        }

        Region playhead = new Region();
        playhead.setManaged(false);
        playhead.resizeRelocate(0, 0, 2.5, 22);
        playhead.setStyle("-fx-background-color: #081c36; -fx-background-radius: 2px;");

        StackPane waveTrack = new StackPane(waveBars, playhead);
        waveTrack.setAlignment(Pos.CENTER_LEFT);
        waveTrack.setMinHeight(22);
        waveTrack.setPrefHeight(22);
        waveTrack.setMaxHeight(22);
        waveTrack.setStyle("-fx-cursor: hand;");
        waveTrack.widthProperty().addListener((o, ov, nv) -> {
            double hOff = Math.max(0, (waveTrack.getHeight() - 22) / 2.0);
            playhead.resizeRelocate(playhead.getLayoutX(), hOff, 2.5, 22);
        });

        Double cachedDur = audioDurationCache.get(fileId);
        Label durLbl = new Label(cachedDur != null ? fmtMmSs(cachedDur) : "00:00");
        durLbl.setStyle("-fx-font-size: 12px; -fx-font-weight: 500; -fx-text-fill: #52627a;");

        Label dotLbl = new Label("•");
        dotLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: #64748b;");

        Node cloudCheckIco = ZaloIcons.strokeIcon(
                "M18 10h-1.26A8 8 0 1 0 9 20h9a5 5 0 0 0 0-10z M9 15l2 2 4-4",
                13, Color.web("#52627a"), 1.65);

        HBox subRow = new HBox(5, durLbl, dotLbl, cloudCheckIco);
        subRow.setAlignment(Pos.CENTER_LEFT);

        VBox waveCol = new VBox(3, waveTrack, subRow);
        waveCol.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(waveCol, Priority.ALWAYS);

        Button sttBtn = new Button();
        sttBtn.setMinSize(30, 30);
        sttBtn.setPrefSize(30, 30);
        sttBtn.setMaxSize(30, 30);
        sttBtn.setStyle("-fx-background-color: #cfe2ff; -fx-background-radius: 7px; -fx-cursor: hand; -fx-padding: 0;");
        sttBtn.setGraphic(ZaloIcons.strokeIcon(
                "M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z M9.5 13.5 L12 7.5 L14.5 13.5 M10.3 11.8 L13.7 11.8",
                16, Color.web("#004fc4"), 1.75));
        sttBtn.setTooltip(new Tooltip("Thông tin đoạn ghi âm (chuột phải để tải về)"));
        sttBtn.setOnAction(e -> {
            e.consume();
            actions.onToast("Tin nhắn thoại (" + durLbl.getText() + ") · Nhấn chuột phải để lưu về máy.", "info");
        });

        HBox mainRow = new HBox(10, playBtn, waveCol, sttBtn);
        mainRow.setAlignment(Pos.CENTER_LEFT);

        final MediaPlayer[] localHolder = { null };
        final double[] durHolder = { cachedDur != null ? cachedDur : 0.0 };

        java.util.function.DoubleConsumer updateWaveUi = frac -> {
            double clamped = Math.max(0.0, Math.min(1.0, frac));
            int litCount = (int) Math.round(clamped * barNodes.size());
            for (int i = 0; i < barNodes.size(); i++) {
                barNodes.get(i).setStyle(i < litCount
                        ? "-fx-background-color: #0068ff; -fx-background-radius: 2px;"
                        : "-fx-background-color: #b4becb; -fx-background-radius: 2px;");
            }
            double w = waveTrack.getWidth();
            if (w > 4) {
                playhead.setLayoutX(Math.max(0, Math.min(w - 2.5, clamped * (w - 2.5))));
            } else {
                playhead.setLayoutX(0);
            }
        };

        Runnable resetVoiceUi = () -> {
            localHolder[0] = null;
            playBtn.setGraphic(ZaloIcons.fillIcon(ZaloIcons.P_PLAY_FILL, 14, Color.WHITE));
            updateWaveUi.accept(0.0);
            Double known = audioDurationCache.get(fileId);
            if (known != null && known > 0) {
                durLbl.setText(fmtMmSs(known));
            }
        };

        if (cachedDur == null && !fileId.isBlank() && pendingAudioProbes.add(fileId)) {
            net.fetchToTempFile(fileId, filename).thenAccept(path -> {
                double sec = readWavDurationSeconds(path);
                if (sec > 0) {
                    audioDurationCache.put(fileId, sec);
                    javafx.application.Platform.runLater(() -> {
                        durHolder[0] = sec;
                        if (localHolder[0] == null || localHolder[0].getStatus() != MediaPlayer.Status.PLAYING) {
                            durLbl.setText(fmtMmSs(sec));
                        }
                    });
                }
            }).exceptionally(ex -> null);
        }

        Runnable toggleVoice = () -> startOrToggleAudioClip(
                msg, playBtn, 14, localHolder, resetVoiceUi,
                totSec -> {
                    durHolder[0] = totSec;
                    audioDurationCache.put(fileId, totSec);
                    durLbl.setText(fmtMmSs(totSec));
                },
                (curSec, totSec) -> {
                    if (totSec > 0) {
                        updateWaveUi.accept(curSec / totSec);
                    }
                    durLbl.setText(fmtMmSs(curSec));
                },
                () -> {
                    playBtn.setGraphic(ZaloIcons.fillIcon(ZaloIcons.P_PLAY_FILL, 14, Color.WHITE));
                    updateWaveUi.accept(0.0);
                    durLbl.setText(fmtMmSs(durHolder[0]));
                },
                statusText -> durLbl.setText(statusText),
                durLbl);

        playBtn.setOnAction(e -> toggleVoice.run());
        waveTrack.setOnMouseClicked(e -> {
            if (e.getButton() != MouseButton.PRIMARY) return;
            e.consume();
            double w = waveTrack.getWidth();
            double frac = w > 1 ? Math.max(0.0, Math.min(1.0, e.getX() / w)) : 0.0;
            if (localHolder[0] != null && localHolder[0].getTotalDuration() != null) {
                double totalMs = localHolder[0].getTotalDuration().toMillis();
                if (totalMs > 0) {
                    localHolder[0].seek(javafx.util.Duration.millis(frac * totalMs));
                    updateWaveUi.accept(frac);
                    durLbl.setText(fmtMmSs((frac * totalMs) / 1000.0));
                }
            } else {
                toggleVoice.run();
            }
        });

        bubble.getChildren().add(mainRow);
        if (isLastInGroup || msg.starred) {
            bubble.getChildren().add(buildInlineBubbleTimeRow(msg, false));
        }
        return bubble;
    }

    private Node buildZaloAudioCard(MessageItem msg, boolean isMine, boolean isLastInGroup) {
        VBox bubble = new VBox(8);
        bubble.getStyleClass().add(isMine ? "zalo-media-bubble-mine" : "zalo-media-bubble-theirs");
        bubble.setMinWidth(240);
        bubble.setPrefWidth(350);
        bubble.setMaxWidth(410);

        String fileId = Objects.toString(msg.fileId, "");
        String filename = Objects.toString(msg.filename, "File âm thanh");

        HBox topRow = new HBox(10);
        topRow.setAlignment(Pos.CENTER_LEFT);

        Node aBadge = ZaloIcons.mediaTypeSquareBadge(false);
        aBadge.setStyle("-fx-cursor: hand;");

        VBox infoCol = new VBox(3);
        HBox.setHgrow(infoCol, Priority.ALWAYS);
        infoCol.setMinWidth(0);
        infoCol.setStyle("-fx-cursor: hand;");
        Label titleLbl = new Label(filename);
        titleLbl.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
        titleLbl.setMinWidth(0);
        titleLbl.setMaxWidth(Double.MAX_VALUE);
        HBox subLine = buildCloudStatusLine(fileId, filename, msg.fileSize);
        infoCol.getChildren().addAll(titleLbl, subLine);

        boolean audLocal = prefs.getDownloadedLocalPath(fileId, filename) != null;
        Button saveAsAudBtn = zaloCardSquareBtn(ZaloIcons.P_FOLDER_SAVE,
                audLocal ? "Mở thư mục chứa file âm thanh" : "Lưu file âm thanh vào...");
        saveAsAudBtn.setOnAction(e -> actions.onOpenFileFolderOrSaveAs(msg));
        Button dlBtn = zaloCardSquareBtn(ZaloIcons.P_DOWNLOAD, "Tải xuống Downloads");
        dlBtn.setOnAction(e -> actions.onDownloadFileDirect(msg));
        HBox actBtns = new HBox(5, saveAsAudBtn, dlBtn);
        actBtns.setAlignment(Pos.CENTER_RIGHT);

        topRow.getChildren().addAll(aBadge, infoCol, actBtns);

        Runnable openAudioExternal = () -> actions.onDownloadAndOpenFile(msg);
        aBadge.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY)
                openAudioExternal.run();
        });
        infoCol.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY)
                openAudioExternal.run();
        });

        bubble.getChildren().add(topRow);
        if (isLastInGroup || msg.starred) {
            bubble.getChildren().add(buildInlineBubbleTimeRow(msg, false));
        }
        return bubble;
    }

    @SuppressWarnings("unchecked")
    private void startOrToggleAudioClip(
            MessageItem msg,
            Button playBtn,
            double iconSize,
            MediaPlayer[] localHolder,
            Runnable clearLocal,
            java.util.function.DoubleConsumer onReadyDuration,
            java.util.function.BiConsumer<Double, Double> onProgress,
            Runnable onEnded,
            java.util.function.Consumer<String> onStatusText,
            Label fallbackLbl) {
        if (localHolder[0] != null) {
            if (localHolder[0].getStatus() == MediaPlayer.Status.PLAYING) {
                localHolder[0].pause();
                playBtn.setGraphic(ZaloIcons.fillIcon(ZaloIcons.P_PLAY_FILL, iconSize, Color.WHITE));
            } else {
                if (activeAudioPlayer != null && activeAudioPlayer != localHolder[0])
                    stopActiveAudio();
                activeAudioPlayer = localHolder[0];
                activeAudioPlayBtn = playBtn;
                activeAudioReset = clearLocal;
                localHolder[0].play();
                playBtn.setGraphic(ZaloIcons.fillIcon(ZaloIcons.P_PAUSE_FILL, iconSize, Color.WHITE));
            }
            return;
        }
        onStatusText.accept("Đang tải...");
        final java.util.function.BiConsumer<Path, Boolean>[] startAudio = new java.util.function.BiConsumer[1];
        java.util.function.Consumer<Path> transcodeAndPlayAudio = rawPath -> {
            javafx.application.Platform.runLater(() -> onStatusText.accept("Chuẩn hóa..."));
            java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                try {
                    return LocalMediaTranscoder.ensureJavaFxPlayableAudio(rawPath);
                } catch (Exception ex) {
                    throw new java.util.concurrent.CompletionException(ex);
                }
            }).thenAccept(
                    wavPath -> javafx.application.Platform.runLater(() -> startAudio[0].accept(wavPath, false)))
                    .exceptionally(ex -> {
                        javafx.application.Platform.runLater(() -> openFallbackMedia(rawPath, fallbackLbl));
                        return null;
                    });
        };

        startAudio[0] = (audioPath, allowFallback) -> {
            try {
                stopActiveAudio();
                Media media = new Media(audioPath.toUri().toString());
                MediaPlayer mp = new MediaPlayer(media);
                localHolder[0] = mp;
                activeAudioPlayer = mp;
                activeAudioPlayBtn = playBtn;
                activeAudioReset = clearLocal;
                final boolean[] handledErr = { false };
                Runnable onErr = () -> {
                    if (handledErr[0])
                        return;
                    handledErr[0] = true;
                    try {
                        mp.dispose();
                    } catch (Exception ignored) {
                    }
                    if (localHolder[0] == mp)
                        localHolder[0] = null;
                    if (activeAudioPlayer == mp)
                        activeAudioPlayer = null;
                    if (allowFallback)
                        transcodeAndPlayAudio.accept(audioPath);
                    else
                        openFallbackMedia(audioPath, fallbackLbl);
                };
                mp.setOnReady(() -> {
                    double sec = mp.getTotalDuration().toSeconds();
                    onReadyDuration.accept(sec);
                    mp.play();
                    playBtn.setGraphic(ZaloIcons.fillIcon(ZaloIcons.P_PAUSE_FILL, iconSize, Color.WHITE));
                });
                mp.currentTimeProperty().addListener((o, ov, nv) -> {
                    if (mp.getTotalDuration() == null)
                        return;
                    double tot = mp.getTotalDuration().toSeconds();
                    double cur = nv.toSeconds();
                    onProgress.accept(cur, tot);
                });
                mp.setOnEndOfMedia(() -> {
                    mp.stop();
                    onEnded.run();
                });
                media.setOnError(onErr);
                mp.setOnError(onErr);
            } catch (Exception ex) {
                if (allowFallback)
                    transcodeAndPlayAudio.accept(audioPath);
                else
                    openFallbackMedia(audioPath, fallbackLbl);
            }
        };

        net.fetchToTempFile(msg.fileId, msg.filename)
                .thenAccept(path -> javafx.application.Platform.runLater(() -> {
                    if (LocalMediaTranscoder.needsProactiveAudioTranscode(msg.filename)) {
                        transcodeAndPlayAudio.accept(path);
                    } else {
                        startAudio[0].accept(path, true);
                    }
                })).exceptionally(ex -> {
                    javafx.application.Platform.runLater(() -> {
                        onStatusText.accept("Lỗi tải");
                        actions.onToast("Không phát được audio.", "error");
                    });
                    return null;
                });
    }

    private static double readWavDurationSeconds(Path path) {
        try {
            if (path == null || !java.nio.file.Files.isRegularFile(path)) return 0;
            byte[] hdr = new byte[44];
            try (var in = java.nio.file.Files.newInputStream(path)) {
                int read = in.readNBytes(hdr, 0, 44);
                if (read < 44) return 0;
            }
            if (hdr[0] != 'R' || hdr[1] != 'I' || hdr[2] != 'F' || hdr[3] != 'F') return 0;
            long byteRate = (hdr[28] & 0xFFL)
                    | ((hdr[29] & 0xFFL) << 8)
                    | ((hdr[30] & 0xFFL) << 16)
                    | ((hdr[31] & 0xFFL) << 24);
            if (byteRate <= 0) return 0;
            long size = Math.max(0, java.nio.file.Files.size(path) - 44L);
            return size / (double) byteRate;
        } catch (Exception ignored) {
            return 0;
        }
    }

    private static String fmtMmSs(double s) {
        if (Double.isNaN(s) || Double.isInfinite(s) || s < 0) return "00:00";
        int total = (int) Math.round(s);
        return String.format("%02d:%02d", total / 60, total % 60);
    }

    private Node wrapMediaWithMeta(Node mediaNode, MessageItem msg, boolean isMine, boolean isLastInGroup) {
        if (!isLastInGroup && !msg.starred)
            return mediaNode;
        VBox wrap = new VBox(3, mediaNode);
        wrap.setAlignment(isMine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        HBox meta = new HBox(6);
        meta.setAlignment(isMine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        if (msg.starred) {
            Label star = new Label("★");
            star.setStyle("-fx-text-fill: #f5a623; -fx-font-size: 11px;");
            meta.getChildren().add(star);
        }
        if (isLastInGroup) {
            Label time = new Label(Models.formatTime(msg.timestamp));
            time.setStyle("-fx-text-fill: #758398; -fx-font-size: 11px; -fx-padding: 0 2px;");
            meta.getChildren().add(time);
        }
        wrap.getChildren().add(meta);
        return wrap;
    }

    private void openFallbackMedia(Path path, Label statusLbl) {
        statusLbl.setText("Codec chưa hỗ trợ — bấm vào đây để mở ngoài");
        statusLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: #0068ff; -fx-underline: true; -fx-cursor: hand;");
        statusLbl.setOnMouseClicked(e -> {
            e.consume();
            try {
                if (Desktop.isDesktopSupported())
                    Desktop.getDesktop().open(path.toFile());
            } catch (Exception ex) {
                actions.onToast("Không mở được audio: " + ex.getMessage(), "error");
            }
        });
    }

    private String fmtSec(double s) {
        if (Double.isNaN(s) || Double.isInfinite(s) || s < 0)
            return "0:00";
        int total = (int) Math.floor(s);
        return (total / 60) + ":" + String.format("%02d", total % 60);
    }

    private HBox buildReactionPills(MessageItem msg) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        String myEmoji = null;
        for (ReactionInfo r : msg.reactions) {
            if (r.emoji != null && !r.emoji.isBlank()) {
                counts.merge(r.emoji, 1, Integer::sum);
                if (Objects.equals(r.username, state.username))
                    myEmoji = r.emoji;
            }
        }
        if (counts.isEmpty())
            return null;

        HBox bar = new HBox(4);
        bar.getStyleClass().add("msg-reactions-bar");
        bar.setAlignment(Pos.CENTER);
        bar.setMinWidth(Region.USE_PREF_SIZE);
        bar.setPrefWidth(Region.USE_COMPUTED_SIZE);
        bar.setMaxWidth(Region.USE_PREF_SIZE);
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            boolean isMineR = e.getKey().equals(myEmoji);
            HBox item = new HBox(3);
            item.setAlignment(Pos.CENTER);
            if (isMineR) {
                item.setStyle("-fx-background-color: #edf4ff; -fx-background-radius: 10px; -fx-padding: 1px 4px;");
            } else {
                item.setStyle("-fx-padding: 1px 3px;");
            }
            Node eNode = ColorEmojiManager.createEmojiNode(e.getKey(), 14);
            Label cLbl = new Label(String.valueOf(e.getValue()));
            cLbl.setStyle("-fx-font-size: 11px; -fx-font-weight: 700; -fx-text-fill: #526176;");
            item.getChildren().addAll(eNode, cLbl);
            bar.getChildren().add(item);
        }
        bar.setOnMouseClicked(e -> {
            e.consume();
            actions.onShowReactionPeople(msg);
        });
        return bar;
    }

    private void showReactionPickerPopup(Node anchor, MessageItem msg) {
        activeReactionPopup.hide();
        HBox bar = new HBox(4);
        bar.setPadding(new Insets(6, 8, 6, 8));
        bar.setStyle(
                "-fx-background-color: #ffffff; -fx-border-color: #e2e7ef; -fx-border-radius: 24px; -fx-background-radius: 24px; -fx-effect: dropshadow(gaussian, rgba(20,35,60,0.18), 16, 0.08, 0, 4);");

        String myEmoji = msg.reactions.stream()
                .filter(r -> Objects.equals(r.username, state.username))
                .map(r -> r.emoji).findFirst().orElse(null);

        for (String emoji : Models.REACTION_EMOJIS) {
            Button b = new Button();
            b.setGraphic(ColorEmojiManager.createEmojiNode(emoji, 20));
            boolean sel = emoji.equals(myEmoji);
            b.setStyle("-fx-background-color: " + (sel ? "#edf4ff;" : "transparent;")
                    + " -fx-background-radius: 999px; -fx-min-width: 34px; -fx-min-height: 34px; -fx-padding: 0; -fx-cursor: hand;");
            b.setOnAction(e -> {
                activeReactionPopup.hide();
                actions.onReact(msg.messageId, emoji);
            });
            bar.getChildren().add(b);
        }
        activeReactionPopup.getContent().setAll(bar);
        javafx.geometry.Bounds b = anchor.localToScreen(anchor.getBoundsInLocal());
        if (b != null)
            showPopupAnchored(activeReactionPopup, anchor, b.getMinX() - 90, b.getMinY() - 48);
    }

    private void openMessageMenu(Node anchor, MessageItem msg, double screenX, double screenY) {
        closeAllPopups();
        Conversation conv = state.currentConvId != null ? state.conversations.get(state.currentConvId) : null;

        boolean isMine = Objects.equals(msg.from, state.username);
        boolean inGroup = state.currentConvId != null && state.currentConvId.startsWith("group:");
        GroupInfo g = inGroup ? state.groups.get(state.currentConvId.substring(6)) : null;
        boolean isGroupOwner = inGroup && g != null && Objects.equals(g.createdBy, state.username);
        boolean canRevoke = isMine || isGroupOwner;
        boolean isPinned = conv != null && conv.pinnedMessage != null
                && Objects.equals(conv.pinnedMessage.messageId, msg.messageId);
        boolean isStarred = msg.starred;
        boolean hasFile = msg.fileId != null && !msg.fileId.isBlank();

        VBox menu = new VBox(2);
        menu.getStyleClass().add("popover-card");
        menu.setPrefWidth(226);

        // [CHAT - Emoji] Menu thả cảm xúc & Menu ngữ cảnh tin nhắn
        menu.getChildren().add(menuItem(ZaloIcons.P_COPY, "Copy tin nhắn", false, () -> actions.onCopyMessage(msg)));
        menu.getChildren().add(menuSep());
        boolean allowPin = !inGroup || isGroupOwner || g == null || g.getSetting("allowPin", true);
        if (allowPin) {
            menu.getChildren().add(menuItem(ZaloIcons.P_PIN, isPinned ? "Bỏ ghim tin nhắn" : "Ghim tin nhắn", false,
                    () -> actions.onPinToggle(msg.messageId)));
        }
        menu.getChildren().add(menuItem(ZaloIcons.P_STAR, isStarred ? "Bỏ đánh dấu tin nhắn" : "Đánh dấu tin nhắn",
                false, () -> actions.onStarToggle(msg.messageId)));
        menu.getChildren().add(menuItem(ZaloIcons.P_CHECK_LIST, "Chọn nhiều tin nhắn", false,
                () -> actions.onEnterMultiSelect(msg.messageId)));
        menu.getChildren()
                .add(menuItem(ZaloIcons.P_INFO, "Xem chi tiết", false, () -> actions.onShowMessageDetails(msg)));

        // Tuỳ chọn khác (inline expand / submenu)
        VBox subBox = new VBox(2);
        subBox.setStyle("-fx-background-color: #f8fafd; -fx-border-color: #eef0f4; -fx-border-width: 1px 0 1px 0;");
        subBox.setPadding(new Insets(2, 0, 2, 14));
        subBox.setVisible(false);
        subBox.setManaged(false);
        subBox.getChildren().add(menuItem(ZaloIcons.P_QUOTE_FILL, "Trả lời", false, () -> actions.onReply(msg)));
        subBox.getChildren()
                .add(menuItem(ZaloIcons.P_FORWARD_FILL, "Chuyển tiếp", false, () -> actions.onForward(List.of(msg))));
        if (hasFile) {
            subBox.getChildren()
                    .add(menuItem(ZaloIcons.P_EYE, "Mở bằng ứng dụng mặc định", false,
                            () -> actions.onOpenExternalFile(msg)));
            subBox.getChildren()
                    .add(menuItem(ZaloIcons.P_FOLDER_SAVE, "Lưu vào...", false, () -> actions.onSaveFileAs(msg)));
            subBox.getChildren()
                    .add(menuItem(ZaloIcons.P_DOWNLOAD, "Tải về Downloads", false,
                            () -> actions.onDownloadFileDirect(msg)));
        }

        Button moreRow = menuRowRaw(null, "Tuỳ chọn khác", ZaloIcons.P_CHEVRON_RIGHT, false);
        moreRow.setOnAction(e -> {
            boolean show = !subBox.isVisible();
            subBox.setVisible(show);
            subBox.setManaged(show);
        });
        menu.getChildren().addAll(moreRow, subBox, menuSep());

        if (canRevoke) {
            menu.getChildren().add(menuItem(ZaloIcons.P_UNDO, "Thu hồi", true, () -> actions.onRevoke(msg.messageId)));
        }
        menu.getChildren()
                .add(menuItem(ZaloIcons.P_TRASH, "Xóa chỉ ở phía tôi", true, () -> actions.onHideForMe(msg.messageId)));

        activeMenuPopup.getContent().setAll(menu);
        if (screenX >= 0 && screenY >= 0) {
            showPopupAnchored(activeMenuPopup, anchor, screenX + 4, screenY + 4);
        } else {
            javafx.geometry.Bounds b = anchor.localToScreen(anchor.getBoundsInLocal());
            if (b != null)
                showPopupAnchored(activeMenuPopup, anchor, isMine ? b.getMinX() - 200 : b.getMaxX() + 6, b.getMinY() - 80);
        }
    }

    private Button menuItem(String iconPath, String label, boolean danger, Runnable action) {
        Button btn = menuRowRaw(iconPath, label, null, danger);
        btn.setOnAction(e -> {
            activeMenuPopup.hide();
            action.run();
        });
        return btn;
    }

    private Button menuRowRaw(String iconPath, String label, String rightIconPath, boolean danger) {
        HBox row = new HBox(10);
        row.setAlignment(Pos.CENTER_LEFT);
        Color col = danger ? Color.web("#d92d20") : Color.web("#081c36");
        if (iconPath != null) {
            boolean fill = iconPath.equals(ZaloIcons.P_QUOTE_FILL) || iconPath.equals(ZaloIcons.P_FORWARD_FILL);
            row.getChildren()
                    .add(fill ? ZaloIcons.fillIcon(iconPath, 15, col) : ZaloIcons.strokeIcon(iconPath, 15, col, 1.9));
        } else {
            Region blank = new Region();
            blank.setMinWidth(15);
            row.getChildren().add(blank);
        }
        Label lbl = new Label(label);
        lbl.setStyle("-fx-font-size: 13.5px; -fx-text-fill: " + (danger ? "#d92d20;" : "#081c36;"));
        HBox.setHgrow(lbl, Priority.ALWAYS);
        row.getChildren().add(lbl);
        if (rightIconPath != null) {
            row.getChildren().add(ZaloIcons.strokeIcon(rightIconPath, 14, Color.web("#758398"), 2.0));
        }

        Button btn = new Button();
        btn.setGraphic(row);
        btn.setMaxWidth(Double.MAX_VALUE);
        btn.getStyleClass().add(danger ? "popover-item-danger" : "popover-item");
        return btn;
    }

    private Region menuSep() {
        Region r = new Region();
        r.setPrefHeight(1);
        r.setStyle("-fx-background-color: #eef0f4;");
        VBox.setMargin(r, new Insets(4, 12, 4, 12));
        return r;
    }

    public void openAvatarPopover(Node anchor, String targetUsername, String groupId) {
        closeAllPopups();
        if (targetUsername == null || targetUsername.equals(state.username))
            return;
        GroupInfo g = (groupId != null && !groupId.isBlank()) ? state.groups.get(groupId) : null;
        boolean isOwner = g != null && Objects.equals(g.createdBy, state.username);

        VBox menu = new VBox(2);
        menu.getStyleClass().add("popover-card");
        menu.setPrefWidth(215);

        HBox head = new HBox(8, ZaloIcons.createUserAvatar(targetUsername, 28, state, net, false, false),
                new Label(targetUsername));
        head.setAlignment(Pos.CENTER_LEFT);
        head.setPadding(new Insets(7, 12, 8, 12));
        head.setStyle("-fx-border-color: #edf0f5; -fx-border-width: 0 0 1px 0; -fx-font-weight: 700;");
        menu.getChildren().add(head);

        menu.getChildren().add(popBtn(ZaloIcons.P_CHAT, "Nhắn tin", false, () -> {
            activeAvatarPopup.hide();
            actions.onStartChat(targetUsername);
        }));
        menu.getChildren().add(popBtn(ZaloIcons.P_USER, "Xem trang cá nhân", false, () -> {
            activeAvatarPopup.hide();
            actions.onOpenProfile(targetUsername);
        }));
        if (isOwner) {
            menu.getChildren().add(popBtn(ZaloIcons.P_CROWN, "Nhượng quyền trưởng nhóm", false, () -> {
                activeAvatarPopup.hide();
                actions.onTransferGroupOwnerDirect(groupId, targetUsername);
            }));
            menu.getChildren().add(popBtn(ZaloIcons.P_USER_MINUS, "Xóa khỏi nhóm", true, () -> {
                activeAvatarPopup.hide();
                actions.onKickGroupMember(groupId, targetUsername);
            }));
        }

        activeAvatarPopup.getContent().setAll(menu);
        javafx.geometry.Bounds b = anchor.localToScreen(anchor.getBoundsInLocal());
        if (b != null)
            showPopupAnchored(activeAvatarPopup, anchor, b.getMaxX() + 8, b.getMinY());
    }

    /**
     * Neo Popup vào Window thay vì Node hover tạm thời để tránh JavaFX tự đóng
     * popup khi thanh thao tác nhanh (hoverActions/reactTrigger) bị setVisible(false).
     */
    private void showPopupAnchored(Popup popup, Node anchor, double x, double y) {
        if (anchor == null || anchor.getScene() == null || anchor.getScene().getWindow() == null) {
            return;
        }
        javafx.stage.Window owner = anchor.getScene().getWindow();
        popup.show(owner, x, y);
        var screens = javafx.stage.Screen.getScreensForRectangle(x, y, 1, 1);
        javafx.geometry.Rectangle2D vb = (screens.isEmpty() ? javafx.stage.Screen.getPrimary() : screens.get(0))
                .getVisualBounds();
        double w = popup.getWidth();
        double h = popup.getHeight();
        double nx = popup.getX();
        double ny = popup.getY();
        if (w > 0 && nx + w > vb.getMaxX() - 8)
            nx = vb.getMaxX() - w - 8;
        if (nx < vb.getMinX() + 8)
            nx = vb.getMinX() + 8;
        if (h > 0 && ny + h > vb.getMaxY() - 8)
            ny = vb.getMaxY() - h - 8;
        if (ny < vb.getMinY() + 8)
            ny = vb.getMinY() + 8;
        popup.setX(nx);
        popup.setY(ny);
    }

    private Button popBtn(String iconPath, String text, boolean danger, Runnable onClick) {
        HBox h = new HBox(10,
                ZaloIcons.strokeIcon(iconPath, 16, danger ? Color.web("#d93025") : Color.web("#1d293b"), 2.0),
                new Label(text));
        h.setAlignment(Pos.CENTER_LEFT);
        if (h.getChildren().get(1) instanceof Label l) {
            l.setStyle(
                    "-fx-font-size: 13px; -fx-font-weight: 500; -fx-text-fill: " + (danger ? "#d93025;" : "#1d293b;"));
        }
        Button btn = new Button();
        btn.setGraphic(h);
        btn.setMaxWidth(Double.MAX_VALUE);
        btn.getStyleClass().add(danger ? "popover-item-danger" : "popover-item");
        btn.setOnAction(e -> onClick.run());
        return btn;
    }

    private void openExternalUrl(String url) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(URI.create(url));
            }
        } catch (Exception ex) {
            actions.onToast("Không mở được liên kết: " + url, "error");
        }
    }
}
