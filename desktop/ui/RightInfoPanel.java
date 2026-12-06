package desktop.ui;

import desktop.net.ZChatNetworkClient;
import desktop.state.AppState;
import desktop.state.Models;
import desktop.state.Models.*;
import desktop.util.LocalMediaTranscoder;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

import java.awt.Desktop;
import java.net.URI;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Panel thông tin hội thoại / nhóm bên phải (#right-panel, rộng 340px):
 * - Chế độ "info": ảnh/tên hội thoại, 4 nút thao tác nhanh, các mục thu gọn (Thành viên, Ảnh/Video, File, Link, Thiết lập bảo mật)
 * - Chế độ "members": danh sách thành viên kèm menu thao tác trưởng nhóm
 * - Chế độ "manage": cài đặt quyền quản trị nhóm (allowEditInfo, allowPin, allowNotes, allowPolls, allowSendMessage, requireApproval, highlightOwnerMsg, allowNewMemberHistory)
 */
public class RightInfoPanel extends VBox {
    private static final Pattern URL_PATTERN = Pattern.compile("((https?://|www\\.)[^\\s<]+)", Pattern.CASE_INSENSITIVE);

    private final AppState state;
    private final ZChatNetworkClient net;
    private final Actions actions;
    private final ConcurrentHashMap<String, Image> videoThumbCache = new ConcurrentHashMap<>();
    private final Set<String> pendingVideoThumbs = ConcurrentHashMap.newKeySet();

    private final Button backBtn = new Button();
    private final Label titleLbl = new Label("Thông tin hội thoại");
    private final VBox summaryBox = new VBox(8);
    private final ScrollPane contentScroll = new ScrollPane();
    private final VBox contentBox = new VBox();

    public interface Actions {
        void onClose();
        void onBackToInfo();
        void onOpenMembersView();
        void onOpenManageView();
        void onToggleMute(boolean muted);
        void onTogglePinConversation(String convId);
        void onOpenAddGroupMember();
        void onOpenCreateGroup();
        void onOpenGroupEditInfo();
        void onToggleGroupSetting(String groupId, String key, boolean value);
        void onToggleMsgSearch();
        void onOpenProfile(String username);
        void onToggleBlockUser(String username, boolean currentlyBlocked);
        void onConfirmUnfriend(String username);
        void onDeleteConversation();
        void onLeaveGroup();
        void onDeleteGroup();
        void onTransferGroupOwner();
        void onOpenImageViewer(String url, String filename);
        void onOpenVideoViewer(String url, String filename);
        void onOpenFilePreview(MessageItem msg);
        void onOpenFileDefaultOrPreview(MessageItem msg);
        void onSaveFileAs(MessageItem msg);
        void onDownloadFileDirect(MessageItem msg);
        void onOpenMemberContextMenu(Node anchor, String groupId, String targetUsername);
    }

    public RightInfoPanel(AppState state, ZChatNetworkClient net, Actions actions) {
        this.state = state;
        this.net = net;
        this.actions = actions;

        getStyleClass().add("right-panel");
        setPanelWidth(320);

        StackPane hdr = new StackPane();
        hdr.getStyleClass().add("rp-header");

        backBtn.setMinSize(28, 28);
        backBtn.setPrefSize(28, 28);
        backBtn.setStyle("-fx-background-color: transparent; -fx-background-radius: 6px; -fx-cursor: hand;");
        backBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_CHEVRON_LEFT, 18, Color.web("#191B24"), 2.2));
        backBtn.setTooltip(new Tooltip("Quay lại"));
        backBtn.setOnAction(e -> actions.onBackToInfo());
        backBtn.setVisible(false);
        backBtn.setManaged(false);
        StackPane.setAlignment(backBtn, Pos.CENTER_LEFT);

        titleLbl.setStyle("-fx-font-size: 16px; -fx-font-weight: 700; -fx-text-fill: #191B24;");
        titleLbl.setAlignment(Pos.CENTER);
        StackPane.setAlignment(titleLbl, Pos.CENTER);

        Button closeBtn = new Button("×");
        closeBtn.setStyle("-fx-background-color: transparent; -fx-font-size: 20px; -fx-text-fill: #5A5E6E; -fx-cursor: hand; -fx-padding: 0 4px;");
        closeBtn.setOnAction(e -> actions.onClose());
        StackPane.setAlignment(closeBtn, Pos.CENTER_RIGHT);

        hdr.getChildren().addAll(titleLbl, backBtn, closeBtn);

        summaryBox.setAlignment(Pos.CENTER);
        summaryBox.setPadding(new Insets(16, 14, 14, 14));
        summaryBox.setStyle("-fx-border-color: #F4F5F7; -fx-border-width: 0 0 8px 0;");

        contentBox.setFillWidth(true);
        contentScroll.setContent(contentBox);
        contentScroll.setFitToWidth(true);
        contentScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(contentScroll, Priority.ALWAYS);

        getChildren().addAll(hdr, summaryBox, contentScroll);
    }

    public void setPanelWidth(double width) {
        setMinWidth(width);
        setPrefWidth(width);
        setMaxWidth(width);
    }

    public void render() {
        Conversation conv = state.conversations.get(state.currentConvId);
        boolean isGroup = conv != null && "group".equals(conv.type);
        boolean showMembers = isGroup && "members".equals(state.rightPanelView);
        boolean showManage = isGroup && "manage".equals(state.rightPanelView);
        boolean inSub = showMembers || showManage;

        backBtn.setVisible(inSub);
        backBtn.setManaged(inSub);
        titleLbl.setText(showManage ? "Quản lý nhóm"
                : (showMembers ? "Thành viên" : (isGroup ? "Thông tin nhóm" : "Thông tin hội thoại")));

        summaryBox.setVisible(!inSub);
        summaryBox.setManaged(!inSub);

        if (conv == null) {
            summaryBox.getChildren().clear();
            contentBox.getChildren().setAll(emptyInline("Chọn một cuộc trò chuyện"));
            return;
        }
        if (showMembers) {
            renderMembersView(conv);
            return;
        }
        if (showManage) {
            renderManageView(conv);
            return;
        }

        renderSummary(conv);
        renderInfoSections(conv);
    }

    private void renderSummary(Conversation conv) {
        summaryBox.getChildren().clear();
        boolean isGroup = "group".equals(conv.type);
        boolean isMyDocs = !isGroup && ("My Documents".equalsIgnoreCase(conv.name) || Objects.equals(state.username, conv.name));
        String gid = isGroup ? conv.id.replace("group:", "") : "";
        GroupInfo g = isGroup ? state.groups.get(gid) : null;
        boolean isOwner = isGroup && g != null && Objects.equals(g.createdBy, state.username);
        boolean allowEdit = !isGroup || isOwner || (g != null && g.getSetting("allowEditInfo", true));

        Node av;
        if (isGroup) {
            av = ZaloIcons.createGroupAvatar(g, 56, net);
        } else if (isMyDocs) {
            StackPane docAva = new StackPane(ZaloIcons.fillIcon(ZaloIcons.P_FOLDER, 26, Color.WHITE));
            docAva.setMinSize(56, 56);
            docAva.setPrefSize(56, 56);
            docAva.setMaxSize(56, 56);
            docAva.setStyle("-fx-background-color: #0068FF; -fx-background-radius: 9999px;");
            av = docAva;
        } else {
            av = ZaloIcons.createUserAvatar(conv.name, 56, state, net, false, false);
        }

        HBox nameRow = new HBox(6);
        nameRow.setAlignment(Pos.CENTER);
        Label nameLbl = new Label(Objects.toString(conv.name, ""));
        nameLbl.setStyle("-fx-font-size: 15px; -fx-font-weight: 700; -fx-text-fill: #191B24;");
        nameLbl.setWrapText(true);
        nameRow.getChildren().add(nameLbl);
        if (isGroup && allowEdit) {
            Button editBtn = new Button();
            editBtn.setMinSize(24, 24);
            editBtn.setMaxSize(24, 24);
            editBtn.setStyle("-fx-background-color: #EAEDF0; -fx-background-radius: 999px; -fx-cursor: hand;");
            editBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_EDIT, 13, Color.web("#5A5E6E"), 2.0));
            editBtn.setTooltip(new Tooltip("Đổi tên & ảnh đại diện nhóm"));
            editBtn.setOnAction(e -> actions.onOpenGroupEditInfo());
            nameRow.getChildren().add(editBtn);
        }

        summaryBox.getChildren().addAll(av, nameRow);
        if (!isGroup) {
            Label sub = new Label(isMyDocs
                    ? "Lưu trữ và truy cập nhanh những nội dung quan trọng của bạn ngay trên ZChat"
                    : "Trò chuyện riêng");
            sub.setWrapText(true);
            sub.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
            sub.setStyle("-fx-font-size: 12px; -fx-text-fill: #5A5E6E;");
            summaryBox.getChildren().add(sub);
        }
        if (isMyDocs) {
            return;
        }

        boolean muted = state.mutedConversations.contains(conv.id);
        boolean pinned = state.pinnedConversations.contains(conv.id);

        HBox qaRow = new HBox(8);
        qaRow.setAlignment(Pos.CENTER);
        VBox.setMargin(qaRow, new Insets(6, 0, 0, 0));

        qaRow.getChildren().add(qaBtn(muted ? ZaloIcons.P_BELL : ZaloIcons.P_BELL_OFF,
                muted ? "Bật thông báo" : "Tắt thông báo", muted, () -> actions.onToggleMute(!muted)));
        qaRow.getChildren().add(qaBtn(ZaloIcons.P_PIN,
                pinned ? "Bỏ ghim" : "Ghim hội thoại", pinned, () -> actions.onTogglePinConversation(conv.id)));

        if (isGroup) {
            // [CHAT - Group] Kiểm tra quyền phê duyệt thành viên mới trước khi hiện nút thêm thành viên
            boolean canAddMember = isOwner || g == null || !g.getSetting("requireApproval", false);
            if (canAddMember) {
                qaRow.getChildren().add(qaBtn(ZaloIcons.P_USER_PLUS, "Thêm thành viên", false, actions::onOpenAddGroupMember));
            }
            qaRow.getChildren().add(qaBtn(ZaloIcons.P_SETTINGS, "Quản lý nhóm", false, actions::onOpenManageView));
        } else {
            qaRow.getChildren().add(qaBtn(ZaloIcons.P_USERS, "Tạo nhóm", false, actions::onOpenCreateGroup));
        }
        summaryBox.getChildren().add(qaRow);
    }

    private VBox qaBtn(String iconPath, String label, boolean active, Runnable onClick) {
        VBox box = new VBox(5);
        box.setAlignment(Pos.TOP_CENTER);
        box.setPrefWidth(72);
        box.setStyle("-fx-cursor: hand;");
        StackPane circle = new StackPane(ZaloIcons.strokeIcon(iconPath, 17,
                active ? Color.web("#0052CC") : Color.web("#191B24"), 2.0));
        circle.getStyleClass().add(active ? "rp-qa-circle-active" : "rp-qa-circle");
        Label lbl = new Label(label);
        lbl.setWrapText(true);
        lbl.setMinHeight(Region.USE_PREF_SIZE);
        lbl.setMaxWidth(Double.MAX_VALUE);
        lbl.setStyle("-fx-font-size: 11px; -fx-text-fill: #5A5E6E; -fx-text-alignment: center; -fx-alignment: center;");
        box.getChildren().addAll(circle, lbl);
        box.setOnMouseClicked(e -> onClick.run());
        return box;
    }

    private void renderInfoSections(Conversation conv) {
        contentBox.getChildren().clear();
        boolean isGroup = "group".equals(conv.type);
        String gid = isGroup ? conv.id.replace("group:", "") : "";
        GroupInfo g = isGroup ? state.groups.get(gid) : null;
        boolean isOwner = isGroup && g != null && Objects.equals(g.createdBy, state.username);
        String other = conv.name;
        boolean blocked = !isGroup && state.blockedUsers.contains(other);

        // 1. Thành viên nhóm
        if (isGroup) {
            int cnt = g != null ? g.members.size() : 0;
            VBox memBody = new VBox();
            memBody.getChildren().add(optRow(ZaloIcons.P_USERS, cnt + " thành viên", false, actions::onOpenMembersView));
            contentBox.getChildren().add(collapsibleSection("members", "Thành viên nhóm", memBody));
        }

        // 2. Ảnh/Video
        List<MessageItem> mediaList = new ArrayList<>();
        for (int i = conv.messages.size() - 1; i >= 0; i--) {
            MessageItem m = conv.messages.get(i);
            if (!"revoked".equalsIgnoreCase(m.type) && (Models.isImageMsg(m) || Models.isVideoMsg(m))) {
                mediaList.add(m);
            }
        }
        VBox mediaBody = new VBox(8);
        if (mediaList.isEmpty()) {
            mediaBody.getChildren().add(emptyInline("Chưa có Ảnh/Video được chia sẻ trong hội thoại này"));
        } else {
            boolean showAll = Boolean.TRUE.equals(state.rpShowAll.get("media"));
            List<MessageItem> visible = showAll ? mediaList : mediaList.subList(0, Math.min(8, mediaList.size()));
            GridPane grid = new GridPane();
            grid.setHgap(6);
            grid.setVgap(6);
            int col = 0, row = 0;
            for (MessageItem m : visible) {
                StackPane tile = buildMediaTile(m);
                tile.setMinSize(66, 66);
                tile.setPrefSize(66, 66);
                tile.setMaxSize(66, 66);
                for (Node child : tile.getChildren()) {
                    if (child instanceof ImageView iv) {
                        iv.setFitWidth(66);
                        iv.setFitHeight(66);
                    }
                }
                grid.add(tile, col, row);
                col++;
                if (col >= 4) {
                    col = 0;
                    row++;
                }
            }
            mediaBody.getChildren().add(grid);
            if (mediaList.size() > 8) {
                mediaBody.getChildren().add(viewAllBtn(showAll ? "Thu gọn" : "Xem tất cả (" + mediaList.size() + ")", "media"));
            }
        }
        contentBox.getChildren().add(collapsibleSection("media", "Ảnh/Video", mediaBody));

        // 3. File
        List<MessageItem> fileList = new ArrayList<>();
        for (int i = conv.messages.size() - 1; i >= 0; i--) {
            MessageItem m = conv.messages.get(i);
            if (!"revoked".equalsIgnoreCase(m.type) && m.fileId != null && !m.fileId.isBlank()
                    && !Models.isImageMsg(m) && !Models.isVideoMsg(m)) {
                fileList.add(m);
            }
        }
        VBox fileBody = new VBox(6);
        if (fileList.isEmpty()) {
            fileBody.getChildren().add(emptyInline("Chưa có File được chia sẻ trong hội thoại này"));
        } else {
            boolean showAll = Boolean.TRUE.equals(state.rpShowAll.get("files"));
            List<MessageItem> visible = showAll ? fileList : fileList.subList(0, Math.min(4, fileList.size()));
            for (MessageItem m : visible) {
                fileBody.getChildren().add(buildSharedFileRow(m));
            }
            if (fileList.size() > 4) {
                fileBody.getChildren().add(viewAllBtn(showAll ? "Thu gọn" : "Xem tất cả (" + fileList.size() + ")", "files"));
            }
        }
        contentBox.getChildren().add(collapsibleSection("files", "File", fileBody));

        // 4. Link
        List<LinkEntry> links = new ArrayList<>();
        for (int i = conv.messages.size() - 1; i >= 0; i--) {
            MessageItem m = conv.messages.get(i);
            if (m.content == null || m.content.isBlank()) continue;
            Matcher mat = URL_PATTERN.matcher(m.content);
            while (mat.find()) {
                String raw = mat.group(0).replaceAll("[),.!?;:]+$", "");
                String href = raw.toLowerCase(Locale.ROOT).startsWith("www.") ? "https://" + raw : raw;
                links.add(new LinkEntry(href, raw, m.from, m.timestamp));
            }
        }
        VBox linkBody = new VBox(6);
        if (links.isEmpty()) {
            linkBody.getChildren().add(emptyInline("Chưa có Link được chia sẻ trong hội thoại này"));
        } else {
            boolean showAll = Boolean.TRUE.equals(state.rpShowAll.get("links"));
            List<LinkEntry> visible = showAll ? links : links.subList(0, Math.min(4, links.size()));
            for (LinkEntry l : visible) {
                VBox item = new VBox(2);
                item.setPadding(new Insets(6, 0, 6, 0));
                item.setStyle("-fx-border-color: #f0f2f5; -fx-border-width: 0 0 1px 0;");
                Hyperlink hl = new Hyperlink(l.display);
                hl.setStyle("-fx-text-fill: #0068ff; -fx-font-size: 13px; -fx-padding: 0;");
                hl.setOnAction(e -> {
                    try {
                        if (Desktop.isDesktopSupported()) Desktop.getDesktop().browse(URI.create(l.url));
                    } catch (Exception ignored) { }
                });
                Label meta = new Label(Objects.toString(l.from, "") + " · " + Models.formatTime(l.timestamp));
                meta.setStyle("-fx-font-size: 11px; -fx-text-fill: #758398;");
                item.getChildren().addAll(hl, meta);
                linkBody.getChildren().add(item);
            }
            if (links.size() > 4) {
                linkBody.getChildren().add(viewAllBtn(showAll ? "Thu gọn" : "Xem tất cả (" + links.size() + ")", "links"));
            }
        }
        contentBox.getChildren().add(collapsibleSection("links", "Link", linkBody));

        // 5. Thiết lập bảo mật
        VBox secBody = new VBox(2);
        secBody.getChildren().add(optRow(ZaloIcons.P_SEARCH, "Tìm trong hội thoại", false, actions::onToggleMsgSearch));
        if (!isGroup) {
            secBody.getChildren().add(optRow(ZaloIcons.P_USER, "Xem trang cá nhân", false, () -> actions.onOpenProfile(other)));
            secBody.getChildren().add(optRow(blocked ? ZaloIcons.P_UNLOCK : ZaloIcons.P_BAN,
                    blocked ? "Gỡ chặn người này" : "Chặn người này", false, () -> actions.onToggleBlockUser(other, blocked)));
            if (state.isFriend(other)) {
                secBody.getChildren().add(optRow(ZaloIcons.P_USER_MINUS, "Hủy kết bạn", true, () -> actions.onConfirmUnfriend(other)));
            }
        }
        secBody.getChildren().add(optRow(ZaloIcons.P_TRASH, "Xóa lịch sử trò chuyện", true, actions::onDeleteConversation));
        if (isGroup) {
            secBody.getChildren().add(optRow(ZaloIcons.P_LOGOUT, "Rời nhóm", true, actions::onLeaveGroup));
        }
        if (isOwner) {
            secBody.getChildren().add(optRow(ZaloIcons.P_TRASH, "Giải tán nhóm", true, actions::onDeleteGroup));
        }
        contentBox.getChildren().add(collapsibleSection("security", "Thiết lập bảo mật", secBody));
    }

    private StackPane buildMediaTile(MessageItem m) {
        StackPane tile = new StackPane();
        tile.setMinSize(66, 66);
        tile.setPrefSize(66, 66);
        tile.setMaxSize(66, 66);
        tile.setStyle("-fx-background-color: #0f172a; -fx-background-radius: 6px; -fx-cursor: hand;");

        boolean isVideo = Models.isVideoMsg(m);
        String url = net.resolveFileUrl(m.fileId);

        if (isVideo) {
            StackPane badge = new StackPane(ZaloIcons.fillIcon(ZaloIcons.P_PLAY_FILL, 14, Color.WHITE));
            badge.setMinSize(28, 28);
            badge.setMaxSize(28, 28);
            badge.setStyle("-fx-background-color: rgba(0,0,0,0.62); -fx-background-radius: 999px; -fx-border-color: rgba(255,255,255,0.85); -fx-border-width: 1.5px; -fx-border-radius: 999px;");
            Image cached = m.fileId != null ? videoThumbCache.get(m.fileId) : null;
            if (cached != null) {
                ImageView iv = new ImageView(cached);
                iv.setFitWidth(66);
                iv.setFitHeight(66);
                iv.setPreserveRatio(false);
                Rectangle clip = new Rectangle(66, 66);
                clip.setArcWidth(10);
                clip.setArcHeight(10);
                iv.setClip(clip);
                tile.getChildren().setAll(iv, badge);
            } else {
                tile.getChildren().add(badge);
                if (m.fileId != null && !m.fileId.isBlank() && pendingVideoThumbs.add(m.fileId)) {
                    net.fetchToTempFile(m.fileId, m.filename)
                            .thenApply(LocalMediaTranscoder::extractVideoPosterJpg)
                            .thenAccept(posterPath -> {
                                if (posterPath == null) return;
                                Image img = new Image(posterPath.toUri().toString());
                                if (img.isError() || img.getWidth() <= 0) return;
                                videoThumbCache.put(m.fileId, img);
                                javafx.application.Platform.runLater(() -> {
                                    ImageView iv = new ImageView(img);
                                    iv.setFitWidth(66);
                                    iv.setFitHeight(66);
                                    iv.setPreserveRatio(false);
                                    Rectangle clip = new Rectangle(66, 66);
                                    clip.setArcWidth(10);
                                    clip.setArcHeight(10);
                                    iv.setClip(clip);
                                    tile.getChildren().setAll(iv, badge);
                                });
                            });
                }
            }
            tile.setOnMouseClicked(e -> actions.onOpenVideoViewer(url, Objects.toString(m.filename, "video.mp4")));
        } else {
            tile.getChildren().add(ZaloIcons.strokeIcon(ZaloIcons.P_IMAGE, 20, Color.web("#94a3b8"), 1.8));
            net.loadImage(m.fileId).thenAccept(img -> javafx.application.Platform.runLater(() -> {
                if (img != null && !img.isError()) {
                    ImageView iv = new ImageView(img);
                    iv.setFitWidth(66);
                    iv.setFitHeight(66);
                    iv.setPreserveRatio(false);
                    Rectangle clip = new Rectangle(66, 66);
                    clip.setArcWidth(10);
                    clip.setArcHeight(10);
                    iv.setClip(clip);
                    tile.getChildren().setAll(iv);
                } else {
                    String ext = Models.getExtension(m.filename).toUpperCase(Locale.ROOT);
                    Label fallbackLbl = new Label(ext.isEmpty() ? "IMG" : ext);
                    fallbackLbl.setStyle("-fx-text-fill: #e2e8f0; -fx-font-size: 11px; -fx-font-weight: 700;");
                    tile.getChildren().setAll(fallbackLbl);
                }
            }));
            tile.setOnMouseClicked(e -> actions.onOpenImageViewer(url, Objects.toString(m.filename, "image")));
        }
        return tile;
    }

    private HBox buildSharedFileRow(MessageItem m) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(6, 0, 6, 0));
        row.setStyle("-fx-border-color: #f0f2f5; -fx-border-width: 0 0 1px 0;");

        boolean isAudio = Models.isAudioMsg(m);
        Node ico;
        if (isAudio) {
            StackPane sp = new StackPane(ZaloIcons.strokeIcon(ZaloIcons.P_MUSIC, 17, Color.web("#0866d6"), 2.0));
            sp.setMinSize(36, 36);
            sp.setMaxSize(36, 36);
            sp.setStyle("-fx-background-color: #eaf3ff; -fx-background-radius: 9px; -fx-cursor: hand;");
            ico = sp;
        } else {
            ico = ZaloIcons.fileTypeBadge(m.mimeType, m.filename, 34, 41);
            ico.setStyle("-fx-cursor: hand;");
        }
        ico.setOnMouseClicked(e -> actions.onOpenFileDefaultOrPreview(m));

        VBox info = new VBox(2);
        HBox.setHgrow(info, Priority.ALWAYS);
        info.setStyle("-fx-cursor: hand;");
        info.setOnMouseClicked(e -> actions.onOpenFileDefaultOrPreview(m));
        Label fn = new Label(Objects.toString(m.filename, "File"));
        fn.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: #081c36;");
        fn.setMaxWidth(155);
        Label meta = new Label(Objects.toString(m.from, "Không rõ") + " · " + Objects.toString(m.fileSize, ""));
        meta.setStyle("-fx-font-size: 11px; -fx-text-fill: #758398;");
        info.getChildren().addAll(fn, meta);

        String ext = Models.getExtension(Objects.toString(m.filename, ""));
        boolean isPdf = "pdf".equals(ext) || "application/pdf".equalsIgnoreCase(Objects.toString(m.mimeType, ""));
        Button eye = smallActBtn(ZaloIcons.P_EYE, "Xem nội dung tệp", () -> actions.onOpenFilePreview(m));
        Button saveAs = smallActBtn(ZaloIcons.P_FOLDER_SAVE, "Chọn vị trí lưu", () -> actions.onSaveFileAs(m));
        Button dl = smallActBtn(ZaloIcons.P_DOWNLOAD, "Tải xuống", () -> actions.onDownloadFileDirect(m));

        HBox acts = new HBox(4);
        if (!isPdf) acts.getChildren().add(eye);
        if (!isAudio) acts.getChildren().add(saveAs);
        acts.getChildren().add(dl);

        row.getChildren().addAll(ico, info, acts);
        return row;
    }

    private Button smallActBtn(String path, String tip, Runnable onClick) {
        Button b = new Button();
        b.setMinSize(28, 28);
        b.setPrefSize(28, 28);
        b.setStyle("-fx-background-color: #fff; -fx-border-color: #d5dbe5; -fx-border-radius: 7px; -fx-background-radius: 7px; -fx-cursor: hand;");
        b.setGraphic(ZaloIcons.strokeIcon(path, 14, Color.web("#2c3a50"), 2.0));
        b.setTooltip(new Tooltip(tip));
        b.setOnAction(e -> onClick.run());
        return b;
    }

    private Button viewAllBtn(String text, String key) {
        Button btn = new Button(text);
        btn.setMaxWidth(Double.MAX_VALUE);
        btn.setStyle("-fx-background-color: #EAEDF0; -fx-text-fill: #191B24; -fx-font-size: 13px; -fx-font-weight: 600; -fx-background-radius: 6px; -fx-padding: 7px; -fx-cursor: hand;");
        btn.setOnAction(e -> {
            state.rpShowAll.put(key, !Boolean.TRUE.equals(state.rpShowAll.get(key)));
            render();
        });
        return btn;
    }

    private VBox collapsibleSection(String key, String title, VBox bodyNode) {
        VBox sec = new VBox();
        sec.getStyleClass().add("rp-section");

        boolean collapsed = state.rpCollapsed.contains(key);
        HBox hdr = new HBox();
        hdr.setAlignment(Pos.CENTER_LEFT);
        hdr.setPadding(new Insets(12, 16, 10, 16));
        hdr.setStyle("-fx-background-color: #FFFFFF; -fx-cursor: hand;");

        Label lbl = new Label(title);
        lbl.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: #191B24;");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        Node chev = ZaloIcons.strokeIcon(collapsed ? ZaloIcons.P_CHEVRON_RIGHT : ZaloIcons.P_CHEVRON_DOWN,
                16, Color.web("#5A5E6E"), 2.0);
        hdr.getChildren().addAll(lbl, sp, chev);

        bodyNode.setPadding(new Insets(0, 16, 12, 16));
        bodyNode.setVisible(!collapsed);
        bodyNode.setManaged(!collapsed);

        hdr.setOnMouseClicked(e -> {
            if (state.rpCollapsed.contains(key)) state.rpCollapsed.remove(key);
            else state.rpCollapsed.add(key);
            render();
        });

        sec.getChildren().addAll(hdr, bodyNode);
        return sec;
    }

    private Button optRow(String iconPath, String label, boolean danger, Runnable onClick) {
        HBox row = new HBox(10,
                ZaloIcons.strokeIcon(iconPath, 17, danger ? Color.web("#BA1A1A") : Color.web("#5A5E6E"), 1.9),
                new Label(label));
        row.setAlignment(Pos.CENTER_LEFT);
        if (row.getChildren().get(1) instanceof Label l) {
            l.setStyle("-fx-font-size: 13.5px; -fx-text-fill: " + (danger ? "#BA1A1A;" : "#191B24;"));
        }
        Button b = new Button();
        b.setGraphic(row);
        b.setMaxWidth(Double.MAX_VALUE);
        b.getStyleClass().add(danger ? "rp-opt-row-danger" : "rp-opt-row");
        b.setOnAction(e -> onClick.run());
        return b;
    }

    private void renderMembersView(Conversation conv) {
        contentBox.getChildren().clear();
        String gid = conv.id.replace("group:", "");
        GroupInfo g = state.groups.get(gid);
        if (g == null) {
            contentBox.getChildren().add(emptyInline("Không có thông tin nhóm"));
            return;
        }
        boolean isOwner = Objects.equals(g.createdBy, state.username);
        List<String> members = new ArrayList<>(g.members);
        members.sort((a, b) -> {
            if (Objects.equals(a, g.createdBy)) return -1;
            if (Objects.equals(b, g.createdBy)) return 1;
            if (Objects.equals(a, state.username)) return 1;
            if (Objects.equals(b, state.username)) return -1;
            return a.compareToIgnoreCase(b);
        });

        VBox wrap = new VBox(10);
        wrap.setPadding(new Insets(14, 16, 16, 16));

        // [CHAT - Group] Thêm thành viên (tôn trọng thiết lập requireApproval) & danh sách thành viên
        boolean canAddMember = isOwner || !g.getSetting("requireApproval", false);
        Button addBtn = new Button("Thêm thành viên",
                ZaloIcons.strokeIcon(ZaloIcons.P_USER_PLUS, 17, Color.web("#081c36"), 2.0));
        addBtn.setMaxWidth(Double.MAX_VALUE);
        addBtn.setStyle("-fx-background-color: #eaedf0; -fx-text-fill: #081c36; -fx-font-size: 13.5px; -fx-font-weight: 600; -fx-background-radius: 6px; -fx-padding: 9px 12px; -fx-cursor: hand;");
        addBtn.setOnAction(e -> actions.onOpenAddGroupMember());
        addBtn.setVisible(canAddMember);
        addBtn.setManaged(canAddMember);

        HBox subHdr = new HBox();
        subHdr.setAlignment(Pos.CENTER_LEFT);
        VBox.setMargin(subHdr, new Insets(6, 0, 2, 0));
        Label subLbl = new Label("Danh sách thành viên (" + members.size() + ")");
        subLbl.setStyle("-fx-font-size: 13.5px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        subHdr.getChildren().addAll(subLbl, sp);
        if (isOwner) {
            Button transferBtn = new Button("•••");
            transferBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: #52627a; -fx-cursor: hand;");
            transferBtn.setTooltip(new Tooltip("Nhượng quyền trưởng nhóm"));
            transferBtn.setOnAction(e -> actions.onTransferGroupOwner());
            subHdr.getChildren().add(transferBtn);
        }

        wrap.getChildren().addAll(addBtn, subHdr);

        for (String u : members) {
            boolean isMe = Objects.equals(u, state.username);
            boolean isLeader = Objects.equals(u, g.createdBy);
            HBox row = new HBox(11);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(8, 6, 8, 6));
            row.setStyle("-fx-background-radius: 8px; -fx-cursor: hand;");
            row.setOnMouseEntered(e -> row.setStyle("-fx-background-color: #f5f7fa; -fx-background-radius: 8px; -fx-cursor: hand;"));
            row.setOnMouseExited(e -> row.setStyle("-fx-background-color: transparent; -fx-background-radius: 8px; -fx-cursor: hand;"));

            Node av = ZaloIcons.createUserAvatar(u, 40, state, net, false, isLeader);
            VBox info = new VBox(2);
            HBox.setHgrow(info, Priority.ALWAYS);
            Label name = new Label(isMe ? "Bạn" : u);
            name.setStyle("-fx-font-size: 14px; -fx-font-weight: 600; -fx-text-fill: #081c36;");
            info.getChildren().add(name);
            if (isLeader) {
                Label role = new Label("Trưởng nhóm");
                role.setStyle("-fx-font-size: 12px; -fx-text-fill: #758398;");
                info.getChildren().add(role);
            }
            row.getChildren().addAll(av, info);

            if (!isMe) {
                Button more = new Button("•••");
                more.setStyle("-fx-background-color: transparent; -fx-text-fill: #52627a; -fx-cursor: hand;");
                more.setOnAction(e -> actions.onOpenMemberContextMenu(more, gid, u));
                row.getChildren().add(more);
                row.setOnMouseClicked(e -> actions.onOpenMemberContextMenu(row, gid, u));
            } else {
                row.setOnMouseClicked(e -> actions.onOpenProfile(state.username));
            }
            wrap.getChildren().add(row);
        }
        contentBox.getChildren().add(wrap);
    }

    private void renderManageView(Conversation conv) {
        contentBox.getChildren().clear();
        String gid = conv.id.replace("group:", "");
        GroupInfo g = state.groups.get(gid);
        if (g == null) {
            contentBox.getChildren().add(emptyInline("Không có thông tin nhóm"));
            return;
        }
        boolean isOwner = Objects.equals(g.createdBy, state.username);

        if (!isOwner) {
            HBox lockBar = new HBox(7, ZaloIcons.fillIcon(ZaloIcons.P_LOCK_FILL, 14, Color.web("#081c36")),
                    new Label("Tính năng chỉ dành cho quản trị viên"));
            lockBar.setAlignment(Pos.CENTER);
            lockBar.setPadding(new Insets(9, 14, 9, 14));
            lockBar.setStyle("-fx-background-color: #f4f5f7; -fx-border-color: #eceff4; -fx-border-width: 0 0 1px 0;");
            if (lockBar.getChildren().get(1) instanceof Label l) {
                l.setStyle("-fx-font-size: 13px; -fx-font-weight: 600; -fx-text-fill: #081c36;");
            }
            contentBox.getChildren().add(lockBar);
        }

        VBox grp1 = new VBox(8);
        grp1.setPadding(new Insets(14, 16, 14, 16));
        grp1.setStyle("-fx-border-color: #f4f5f7; -fx-border-width: 0 0 6px 0;");
        Label g1Title = new Label("Cho phép các thành viên trong nhóm:");
        g1Title.setStyle("-fx-font-size: 13.5px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
        grp1.getChildren().add(g1Title);
        grp1.getChildren().add(settingCheckRow(g, "allowEditInfo", "Thay đổi tên & ảnh đại diện của nhóm", isOwner));
        grp1.getChildren().add(settingCheckRow(g, "allowPin", "Ghim tin nhắn, ghi chú, bình chọn lên đầu hội thoại", isOwner));
        grp1.getChildren().add(settingCheckRow(g, "allowNotes", "Tạo mới ghi chú, nhắc hẹn", isOwner));
        grp1.getChildren().add(settingCheckRow(g, "allowPolls", "Tạo mới bình chọn", isOwner));
        grp1.getChildren().add(settingCheckRow(g, "allowSendMessage", "Gửi tin nhắn", isOwner));

        VBox grp2 = new VBox(8);
        grp2.setPadding(new Insets(14, 16, 14, 16));
        grp2.setStyle("-fx-border-color: #f4f5f7; -fx-border-width: 0 0 6px 0;");
        grp2.getChildren().add(settingSwitchRow(g, "requireApproval", "Chế độ phê duyệt thành viên mới",
                "Khi bật, chỉ trưởng nhóm được phép thêm thành viên mới vào nhóm", isOwner));
        grp2.getChildren().add(settingSwitchRow(g, "highlightOwnerMsg", "Đánh dấu tin nhắn từ trưởng/phó nhóm",
                "Hiển thị biểu tượng chìa khóa vàng trên tin nhắn của trưởng nhóm", isOwner));
        grp2.getChildren().add(settingSwitchRow(g, "allowNewMemberHistory", "Cho phép thành viên mới đọc tin nhắn gần nhất",
                "Thành viên vừa tham gia có thể xem các tin nhắn gần đây trong nhóm", isOwner));

        VBox grp3 = new VBox(4);
        grp3.setPadding(new Insets(10, 12, 14, 12));
        grp3.getChildren().add(optRow(ZaloIcons.P_USERS, "Trưởng nhóm & thành viên (" + g.members.size() + ")", false, actions::onOpenMembersView));
        if (isOwner || g.getSetting("allowEditInfo", true)) {
            grp3.getChildren().add(optRow(ZaloIcons.P_EDIT, "Đổi tên & ảnh đại diện nhóm", false, actions::onOpenGroupEditInfo));
        }
        if (isOwner) {
            grp3.getChildren().add(optRow(ZaloIcons.P_CROWN, "Chuyển quyền trưởng nhóm", false, actions::onTransferGroupOwner));
        }
        grp3.getChildren().add(optRow(ZaloIcons.P_LOGOUT, "Rời nhóm", true, actions::onLeaveGroup));
        if (isOwner) {
            grp3.getChildren().add(optRow(ZaloIcons.P_TRASH, "Giải tán nhóm", true, actions::onDeleteGroup));
        }

        contentBox.getChildren().addAll(grp1, grp2, grp3);
    }

    private HBox settingCheckRow(GroupInfo g, String key, String label, boolean isOwner) {
        HBox row = new HBox(10);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(3, 0, 3, 0));
        Label lbl = new Label(label);
        lbl.setWrapText(true);
        lbl.setStyle("-fx-font-size: 13px; -fx-text-fill: " + (isOwner ? "#1c293c;" : "#7b8798;"));
        HBox.setHgrow(lbl, Priority.ALWAYS);

        CheckBox chk = new CheckBox();
        chk.setSelected(g.getSetting(key, Models.GROUP_DEFAULT_SETTINGS.getOrDefault(key, true)));
        chk.setDisable(!isOwner);
        chk.setOnAction(e -> actions.onToggleGroupSetting(g.id, key, chk.isSelected()));
        row.getChildren().addAll(lbl, chk);
        return row;
    }

    private HBox settingSwitchRow(GroupInfo g, String key, String label, String hint, boolean isOwner) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(3, 0, 3, 0));

        Label lbl = new Label(label);
        lbl.setWrapText(true);
        lbl.setStyle("-fx-font-size: 13px; -fx-text-fill: " + (isOwner ? "#1c293c;" : "#7b8798;"));

        Label help = new Label("?");
        help.setMinSize(16, 16);
        help.setMaxSize(16, 16);
        help.setAlignment(Pos.CENTER);
        help.setStyle("-fx-border-color: #8a96a8; -fx-border-width: 1.3px; -fx-border-radius: 999px; -fx-text-fill: #8a96a8; -fx-font-size: 10px; -fx-font-weight: 700;");
        Tooltip.install(help, new Tooltip(hint));

        HBox leftWrap = new HBox(6, lbl, help);
        leftWrap.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(leftWrap, Priority.ALWAYS);

        ToggleButton sw = new ToggleButton();
        boolean init = g.getSetting(key, Models.GROUP_DEFAULT_SETTINGS.getOrDefault(key, false));
        sw.setSelected(init);
        sw.setDisable(!isOwner);
        styleSwitchButton(sw);
        sw.setOnAction(e -> {
            styleSwitchButton(sw);
            actions.onToggleGroupSetting(g.id, key, sw.isSelected());
        });

        row.getChildren().addAll(leftWrap, sw);
        return row;
    }

    private void styleSwitchButton(ToggleButton sw) {
        boolean on = sw.isSelected();
        sw.setText(on ? "Bật" : "Tắt");
        sw.setStyle(on
                ? "-fx-background-color: #0068ff; -fx-text-fill: #ffffff; -fx-font-size: 11px; -fx-font-weight: 700; -fx-background-radius: 999px; -fx-padding: 3px 10px; -fx-cursor: hand;"
                : "-fx-background-color: #cdd5e0; -fx-text-fill: #334155; -fx-font-size: 11px; -fx-font-weight: 700; -fx-background-radius: 999px; -fx-padding: 3px 10px; -fx-cursor: hand;");
    }

    private Label emptyInline(String text) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.setMaxWidth(Double.MAX_VALUE);
        l.setAlignment(Pos.CENTER);
        l.setStyle("-fx-font-size: 12.5px; -fx-text-fill: #5A5E6E; -fx-text-alignment: center; -fx-padding: 4px 6px 6px 6px;");
        return l;
    }

    private record LinkEntry(String url, String display, String from, String timestamp) {}
}
