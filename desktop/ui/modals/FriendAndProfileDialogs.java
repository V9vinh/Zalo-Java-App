package desktop.ui.modals;

import desktop.net.LocalServerHost;
import desktop.net.RadminNetworkHelper;
import desktop.net.ZChatNetworkClient;
import desktop.state.AppState;
import desktop.state.ClientPreferencesStore;
import desktop.state.Models;
import desktop.state.Models.*;
import desktop.ui.ZaloIcons;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.image.ImageView;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;

import java.io.File;
import java.util.*;

/**
 * Các hộp thoại: Thêm bạn theo SĐT, Lời mời kết bạn, Trang cá nhân + Bài viết, Cài đặt, Chuyển tiếp, Cảm xúc, Chi tiết tin nhắn.
 */
public final class FriendAndProfileDialogs {
    private FriendAndProfileDialogs() {}

    public interface Actions {
        void onSearchByPhone(String normalizedPhone);
        void onSendFriendRequest(String username);
        void onAcceptFriendRequest(String requestId, String sender);
        void onRejectFriendRequest(String requestId, String sender);
        void onCancelFriendRequest(String requestId, String receiver);
        void onConfirmUnfriend(String username);
        void onStartChat(String username);
        void onOpenProfile(String username);
        void onToggleBlockUser(String username, boolean currentlyBlocked);
        void onUpdateBio(String bio);
        void onUploadProfileAvatar(File file);
        void onUploadProfileCover(File file);
        void onClearProfileAvatar();
        void onClearProfileCover();
        void onCreatePost(String content);
        void onForwardMessages(List<MessageItem> messages, List<String> targetConvIds, String note);
        void onOpenRadminInfo();
        void onLogout();
        void onToast(String text, String type);
    }

    // Tham chiếu live tới AddFriend modal & Profile modal đang mở để tự cập nhật khi nhận WS callback
    private static VBox activePhoneResultBox;
    private static VBox activeRecentPhoneBox;
    private static TextField activePhoneInput;
    private static StackPane activeAddFriendLayer;

    private static VBox activeProfileContent;
    private static Label activeProfileTitleLbl;
    private static Button activeProfileBackBtn;
    private static StackPane activeProfileLayer;

    public static void openAddFriendModal(ModalSupport modals, AppState state, ZChatNetworkClient net,
                                          ClientPreferencesStore prefs, Actions actions) {
        VBox body = new VBox(12);
        body.setPadding(new Insets(16, 20, 16, 20));

        HBox phoneRow = new HBox(10);
        phoneRow.setAlignment(Pos.CENTER_LEFT);
        phoneRow.setPadding(new Insets(4, 0, 6, 0));
        phoneRow.setStyle("-fx-border-color: #D6DBE1; -fx-border-width: 0 0 1.4px 0;");

        HBox prefix = new HBox(6, ZaloIcons.vietnamFlagIcon(), new Label("(+84)"));
        prefix.setAlignment(Pos.CENTER_LEFT);
        prefix.setPadding(new Insets(0, 8, 0, 0));
        prefix.setStyle("-fx-border-color: #D6DBE1; -fx-border-width: 0 1px 0 0;");
        if (prefix.getChildren().get(1) instanceof Label l) {
            l.setStyle("-fx-font-size: 14px; -fx-font-weight: 600; -fx-text-fill: #191B24;");
        }

        TextField phoneTf = new TextField();
        phoneTf.setPromptText("Số điện thoại");
        phoneTf.getStyleClass().add("search-field-input");
        phoneTf.setStyle("-fx-font-size: 14px;");
        phoneTf.focusedProperty().addListener((o, a, f) ->
                phoneRow.setStyle("-fx-border-color: " + (f ? "#0052CC" : "#D6DBE1")
                        + "; -fx-border-width: 0 0 " + (f ? "1.6px" : "1.4px") + " 0;"));
        HBox.setHgrow(phoneTf, Priority.ALWAYS);
        phoneRow.getChildren().addAll(prefix, phoneTf);

        VBox resultBox = new VBox(8);
        VBox recentBox = new VBox(4);

        activePhoneInput = phoneTf;
        activePhoneResultBox = resultBox;
        activeRecentPhoneBox = recentBox;
        renderRecentPhoneList(state, net, prefs, actions);

        Runnable doSearch = () -> {
            String raw = phoneTf.getText().trim();
            if (raw.isEmpty()) return;
            PhoneParseResult p = Models.normalizeVnPhone(raw);
            Label loading = new Label("Đang tìm...");
            loading.setStyle("-fx-padding: 14px; -fx-text-fill: #888; -fx-alignment: center;");
            resultBox.getChildren().setAll(loading);
            actions.onSearchByPhone(p.normalized());
        };
        phoneTf.setOnAction(e -> doSearch.run());

        body.getChildren().addAll(phoneRow, resultBox, recentBox);

        HBox footer = new HBox(10);
        Button cancel = new Button("Hủy");
        cancel.getStyleClass().add("btn-cancel");
        Button searchBtn = new Button("Tìm kiếm");
        searchBtn.getStyleClass().add("btn-primary");
        footer.getChildren().addAll(cancel, searchBtn);

        cancel.setOnAction(e -> {
            modals.closeLayer(activeAddFriendLayer);
            activeAddFriendLayer = null;
        });
        searchBtn.setOnAction(e -> doSearch.run());

        activeAddFriendLayer = modals.showDialog("Thêm bạn", body, footer, 415, 520);
        javafx.application.Platform.runLater(phoneTf::requestFocus);
    }

    public static void renderRecentPhoneList(AppState state, ZChatNetworkClient net,
                                             ClientPreferencesStore prefs, Actions actions) {
        if (activeRecentPhoneBox == null) return;
        activeRecentPhoneBox.getChildren().clear();
        List<RecentSearchEntry> list = prefs.getRecentPhoneSearches();
        if (list.isEmpty()) return;

        Label hdr = new Label("Kết quả gần nhất");
        hdr.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: #758398; -fx-padding: 4px 0 4px 0;");
        activeRecentPhoneBox.getChildren().add(hdr);

        for (RecentSearchEntry u : list) {
            String phoneDisp = (u.phone != null && !u.phone.isBlank())
                    ? "(+84) " + u.phone.replaceFirst("^0", "")
                    : "";
            HBox row = new HBox(10,
                    ZaloIcons.createUserAvatar(u.name, 36, state, net, false, false),
                    new VBox(1, styledLbl(u.name, "-fx-font-size: 13.5px; -fx-font-weight: 600; -fx-text-fill: #081c36;"),
                            styledLbl(phoneDisp, "-fx-font-size: 11.5px; -fx-text-fill: #758398;")));
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(7, 6, 7, 6));
            row.setStyle("-fx-background-radius: 8px; -fx-cursor: hand;");
            row.setOnMouseEntered(e -> row.setStyle("-fx-background-color: #f5f7fa; -fx-background-radius: 8px; -fx-cursor: hand;"));
            row.setOnMouseExited(e -> row.setStyle("-fx-background-color: transparent; -fx-background-radius: 8px; -fx-cursor: hand;"));
            row.setOnMouseClicked(e -> {
                if (activePhoneInput != null && u.phone != null) {
                    activePhoneInput.setText(u.phone);
                    actions.onSearchByPhone(Models.normalizeVnPhone(u.phone).normalized());
                }
            });
            activeRecentPhoneBox.getChildren().add(row);
        }
    }

    public static void showPhoneNotFound() {
        if (activePhoneResultBox == null) return;
        Label lbl = new Label("Không tìm thấy tài khoản với số này.");
        lbl.setStyle("-fx-padding: 16px; -fx-text-fill: #888; -fx-alignment: center;");
        activePhoneResultBox.getChildren().setAll(lbl);
    }

    public static void renderViewedProfileCardInAddFriend(ModalSupport modals, AppState state,
                                                          ZChatNetworkClient net, Actions actions) {
        if (activePhoneResultBox == null || state.viewedProfile == null) return;
        UserProfileInfo prof = state.viewedProfile;
        VBox card = new VBox(8);
        card.setAlignment(Pos.CENTER);
        card.setPadding(new Insets(14));
        card.setStyle("-fx-background-color: #f0f2f5; -fx-background-radius: 12px;");

        Node av = ZaloIcons.createUserAvatar(prof.username, 68, state, net, false, false);
        Label nameLbl = new Label(prof.username);
        nameLbl.setStyle("-fx-font-size: 18px; -fx-font-weight: 800; -fx-text-fill: #081c36; -fx-cursor: hand;");
        nameLbl.setOnMouseClicked(e -> actions.onOpenProfile(prof.username));

        Label phoneLbl = new Label(Objects.toString(prof.phone, ""));
        phoneLbl.setStyle("-fx-font-size: 13px; -fx-text-fill: #65676b;");

        String lastSeen = state.lastSeenMap.getOrDefault(prof.username, prof.lastSeen);
        Label statusLbl = new Label(Models.formatPresenceStatus(prof.username, prof.online, lastSeen));
        statusLbl.setStyle(prof.online
                ? "-fx-background-color: #e8f8f0; -fx-text-fill: #2ecc71; -fx-font-size: 12px; -fx-font-weight: 600; -fx-background-radius: 12px; -fx-padding: 3px 10px;"
                : "-fx-background-color: #ffffff; -fx-text-fill: #65676b; -fx-font-size: 12px; -fx-font-weight: 600; -fx-background-radius: 12px; -fx-padding: 3px 10px;");

        AppState.RelationshipInfo relInfo = state.getRelationshipWith(prof.username);
        String effRel = prof.relationship != null ? prof.relationship : relInfo.rel();
        String effReqId = prof.requestId != null ? prof.requestId : relInfo.requestId();

        HBox actRow = new HBox(8);
        actRow.setAlignment(Pos.CENTER);
        switch (effRel) {
            case "friend" -> {
                Button unfriend = new Button("Hủy kết bạn");
                unfriend.getStyleClass().add("btn-cancel");
                unfriend.setOnAction(e -> actions.onConfirmUnfriend(prof.username));
                Button chat = new Button("Nhắn tin");
                chat.getStyleClass().add("btn-primary");
                chat.setOnAction(e -> {
                    modals.closeLayer(activeAddFriendLayer);
                    actions.onStartChat(prof.username);
                });
                actRow.getChildren().addAll(unfriend, chat);
            }
            case "pending_sent" -> {
                Button cancel = new Button("Hủy lời mời");
                cancel.getStyleClass().add("btn-cancel");
                cancel.setOnAction(e -> actions.onCancelFriendRequest(effReqId, prof.username));
                actRow.getChildren().add(cancel);
            }
            case "pending_received" -> {
                Button accept = new Button("Đồng ý");
                accept.setStyle("-fx-background-color: #2ecc71; -fx-text-fill: #fff; -fx-font-weight: 700; -fx-background-radius: 8px; -fx-padding: 8px 16px; -fx-cursor: hand;");
                accept.setOnAction(e -> actions.onAcceptFriendRequest(effReqId, prof.username));
                Button reject = new Button("Từ chối");
                reject.getStyleClass().add("btn-cancel");
                reject.setOnAction(e -> actions.onRejectFriendRequest(effReqId, prof.username));
                actRow.getChildren().addAll(accept, reject);
            }
            default -> {
                Button add = new Button("Kết bạn");
                add.getStyleClass().add("btn-primary");
                add.setOnAction(e -> actions.onSendFriendRequest(prof.username));
                actRow.getChildren().add(add);
            }
        }
        Button viewProf = new Button("Trang cá nhân");
        viewProf.getStyleClass().add("btn-cancel");
        viewProf.setOnAction(e -> actions.onOpenProfile(prof.username));
        actRow.getChildren().add(viewProf);

        card.getChildren().addAll(av, nameLbl, phoneLbl, statusLbl, actRow);
        activePhoneResultBox.getChildren().setAll(card);
    }

    // ── Profile Page Modal ─────────────────────────────────────────────────────

    public static void openProfileModal(ModalSupport modals, AppState state, ZChatNetworkClient net,
                                        String username, Actions actions) {
        state.profileTarget = username;
        state.profileEditMode = false;

        VBox content = new VBox();
        content.getChildren().add(styledLbl("Đang tải thông tin tài khoản...", "-fx-padding: 36px; -fx-text-fill: #758398;"));

        Button backBtn = new Button();
        backBtn.setMinSize(28, 28);
        backBtn.setPrefSize(28, 28);
        backBtn.setStyle("-fx-background-color: transparent; -fx-background-radius: 6px; -fx-cursor: hand;");
        backBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_CHEVRON_LEFT, 18, Color.web("#081c36"), 2.2));
        backBtn.setVisible(false);
        backBtn.setManaged(false);
        backBtn.setOnAction(e -> {
            state.profileEditMode = false;
            renderProfileContent(modals, state, net, actions);
        });

        activeProfileContent = content;
        activeProfileBackBtn = backBtn;

        StackPane layer = modals.showCustomHeaderDialog("Thông tin tài khoản", backBtn, content, null, 450, 650);
        activeProfileLayer = layer;
        if (layer.getChildren().get(0) instanceof VBox card
                && card.getChildren().get(0) instanceof HBox hdr
                && hdr.getChildren().get(1) instanceof Label tLbl) {
            activeProfileTitleLbl = tLbl;
        }
    }

    public static void renderProfileContent(ModalSupport modals, AppState state, ZChatNetworkClient net, Actions actions) {
        if (activeProfileContent == null || state.lastProfilePayload == null) return;
        UserProfileInfo p = state.lastProfilePayload;
        List<PostInfo> posts = state.lastProfilePosts != null ? state.lastProfilePosts : List.of();
        boolean own = Objects.equals(p.username, state.username);

        if (own && state.profileEditMode) {
            if (activeProfileBackBtn != null) {
                activeProfileBackBtn.setVisible(true);
                activeProfileBackBtn.setManaged(true);
            }
            if (activeProfileTitleLbl != null) activeProfileTitleLbl.setText("Cập nhật thông tin cá nhân");

            VBox editBox = new VBox(12);
            editBox.setPadding(new Insets(18, 20, 18, 20));

            TextField uTf = new TextField(p.username);
            uTf.getStyleClass().add("z-input");
            uTf.setDisable(true);

            TextArea bioTa = new TextArea(Objects.toString(p.bio, ""));
            bioTa.setPromptText("Nhập tiểu sử của bạn...");
            bioTa.setPrefRowCount(3);
            bioTa.setWrapText(true);

            FlowPane imgBtns = new FlowPane(8, 8);
            Button chgAv = new Button("Đổi ảnh đại diện");
            chgAv.getStyleClass().add("gm-btn");
            chgAv.setOnAction(e -> pickAndSendImage(editBox, actions::onUploadProfileAvatar));
            imgBtns.getChildren().add(chgAv);
            if (p.avatarPath != null && !p.avatarPath.isBlank()) {
                Button clrAv = new Button("Xóa ảnh đại diện");
                clrAv.getStyleClass().add("gm-btn-danger");
                clrAv.setOnAction(e -> {
                    if (ModalSupport.confirm("Xóa ảnh đại diện", "Xóa ảnh đại diện hiện tại và quay về mặc định?")) {
                        actions.onClearProfileAvatar();
                    }
                });
                imgBtns.getChildren().add(clrAv);
            }
            Button chgCov = new Button("Đổi ảnh bìa");
            chgCov.getStyleClass().add("gm-btn");
            chgCov.setOnAction(e -> pickAndSendImage(editBox, actions::onUploadProfileCover));
            imgBtns.getChildren().add(chgCov);
            if (p.coverPath != null && !p.coverPath.isBlank()) {
                Button clrCov = new Button("Xóa ảnh bìa");
                clrCov.getStyleClass().add("gm-btn-danger");
                clrCov.setOnAction(e -> {
                    if (ModalSupport.confirm("Xóa ảnh bìa", "Xóa ảnh bìa hiện tại?")) {
                        actions.onClearProfileCover();
                    }
                });
                imgBtns.getChildren().add(clrCov);
            }

            HBox actRow = new HBox(10);
            actRow.setAlignment(Pos.CENTER_RIGHT);
            actRow.setPadding(new Insets(10, 0, 0, 0));
            actRow.setStyle("-fx-border-color: #eef0f4; -fx-border-width: 1px 0 0 0;");
            Button cancelBtn = new Button("Hủy");
            cancelBtn.getStyleClass().add("btn-cancel");
            cancelBtn.setOnAction(e -> {
                state.profileEditMode = false;
                renderProfileContent(modals, state, net, actions);
            });
            Button saveBtn = new Button("Cập nhật");
            saveBtn.getStyleClass().add("btn-primary");
            saveBtn.setOnAction(e -> {
                state.profileEditMode = false;
                actions.onUpdateBio(bioTa.getText().trim());
            });
            actRow.getChildren().addAll(cancelBtn, saveBtn);

            editBox.getChildren().addAll(
                    styledLbl("TÊN TÀI KHOẢN", "-fx-font-size: 11.5px; -fx-font-weight: 700; -fx-text-fill: #555;"), uTf,
                    styledLbl("TIỂU SỬ / GIỚI THIỆU", "-fx-font-size: 11.5px; -fx-font-weight: 700; -fx-text-fill: #555;"), bioTa,
                    imgBtns, actRow);
            activeProfileContent.getChildren().setAll(editBox);
            return;
        }

        if (activeProfileBackBtn != null) {
            activeProfileBackBtn.setVisible(false);
            activeProfileBackBtn.setManaged(false);
        }
        if (activeProfileTitleLbl != null) {
            activeProfileTitleLbl.setText("Thông tin tài khoản");
        }

        VBox root = new VBox();
        // Cover banner
        StackPane coverPane = new StackPane();
        coverPane.setPrefHeight(155);
        coverPane.setMaxHeight(155);
        coverPane.setStyle("-fx-background-color: linear-gradient(to bottom right, #cce0ff, #e5efff);");
        javafx.scene.shape.Rectangle coverClip = new javafx.scene.shape.Rectangle();
        coverClip.widthProperty().bind(coverPane.widthProperty());
        coverClip.heightProperty().bind(coverPane.heightProperty());
        coverPane.setClip(coverClip);
        if (p.coverPath != null && !p.coverPath.isBlank()) {
            net.loadImage(p.coverPath).thenAccept(img -> {
                if (img != null && !img.isError()) {
                    javafx.application.Platform.runLater(() -> {
                        ImageView iv = new ImageView(img);
                        iv.fitWidthProperty().bind(coverPane.widthProperty());
                        iv.setFitHeight(155);
                        iv.setPreserveRatio(false);
                        coverPane.getChildren().add(0, iv);
                    });
                }
            });
        }
        if (own) {
            Button coverBtn = new Button("Đổi ảnh bìa");
            coverBtn.setStyle("-fx-background-color: rgba(0,0,0,0.55); -fx-text-fill: #fff; -fx-font-size: 11.5px; -fx-font-weight: 600; -fx-background-radius: 14px; -fx-padding: 4px 10px; -fx-cursor: hand;");
            coverBtn.setOnAction(e -> pickAndSendImage(coverPane, actions::onUploadProfileCover));
            StackPane.setAlignment(coverBtn, Pos.BOTTOM_RIGHT);
            StackPane.setMargin(coverBtn, new Insets(0, 10, 10, 0));
            coverPane.getChildren().add(coverBtn);
        }

        // Overlapping avatar + name
        HBox headRow = new HBox(12);
        headRow.setAlignment(Pos.BOTTOM_LEFT);
        headRow.setPadding(new Insets(0, 18, 12, 18));
        VBox.setMargin(headRow, new Insets(-34, 0, 0, 0));

        StackPane avWrap = new StackPane();
        Node avCircle = ZaloIcons.createUserAvatar(p.username, 72, state, net, false, false);
        avCircle.setStyle("-fx-border-color: #ffffff; -fx-border-width: 3px; -fx-border-radius: 999px;");
        avWrap.getChildren().add(avCircle);
        if (own) {
            Button camBtn = new Button();
            camBtn.setMinSize(26, 26);
            camBtn.setMaxSize(26, 26);
            camBtn.setStyle("-fx-background-color: #eaedf0; -fx-border-color: #ffffff; -fx-border-width: 2px; -fx-border-radius: 999px; -fx-background-radius: 999px; -fx-cursor: hand;");
            camBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_CAMERA, 13, Color.web("#081c36"), 2.0));
            camBtn.setOnAction(e -> pickAndSendImage(avWrap, actions::onUploadProfileAvatar));
            StackPane.setAlignment(camBtn, Pos.BOTTOM_RIGHT);
            avWrap.getChildren().add(camBtn);
        }

        HBox nameLine = new HBox(6);
        nameLine.setAlignment(Pos.CENTER_LEFT);
        nameLine.setPadding(new Insets(0, 0, 6, 0));
        Label nLbl = new Label(p.username);
        nLbl.setStyle("-fx-font-size: 17px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
        nameLine.getChildren().add(nLbl);
        if (own) {
            Button editIco = new Button();
            editIco.setStyle("-fx-background-color: transparent; -fx-cursor: hand; -fx-padding: 4px;");
            editIco.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_EDIT, 15, Color.web("#52627a"), 2.0));
            editIco.setOnAction(e -> {
                state.profileEditMode = true;
                renderProfileContent(modals, state, net, actions);
            });
            nameLine.getChildren().add(editIco);
        }
        headRow.getChildren().addAll(avWrap, nameLine);
        root.getChildren().addAll(coverPane, headRow);

        // Actions for another user (Zalo PC 50/50 split buttons)
        if (!own) {
            HBox relRow = new HBox(10);
            relRow.setPadding(new Insets(0, 18, 14, 18));
            AppState.RelationshipInfo relInfo = state.getRelationshipWith(p.username);
            Button relBtn = new Button();
            relBtn.setMaxWidth(Double.MAX_VALUE);
            relBtn.setPrefHeight(36);
            HBox.setHgrow(relBtn, Priority.ALWAYS);
            String grayActionStyle = "-fx-background-color: #EAEDF0; -fx-text-fill: #191B24; -fx-font-size: 13.5px; -fx-font-weight: 700; -fx-background-radius: 6px; -fx-cursor: hand;";
            switch (relInfo.rel()) {
                case "friend" -> {
                    relBtn.setText("Hủy kết bạn");
                    relBtn.setStyle(grayActionStyle);
                    relBtn.setOnAction(e -> actions.onConfirmUnfriend(p.username));
                }
                case "pending_sent" -> {
                    relBtn.setText("Hủy lời mời");
                    relBtn.setStyle(grayActionStyle);
                    relBtn.setOnAction(e -> actions.onCancelFriendRequest(relInfo.requestId(), p.username));
                }
                case "pending_received" -> {
                    relBtn.setText("Chấp nhận");
                    relBtn.setStyle("-fx-background-color: #1F9D55; -fx-text-fill: #FFFFFF; -fx-font-size: 13.5px; -fx-font-weight: 700; -fx-background-radius: 6px; -fx-cursor: hand;");
                    relBtn.setOnAction(e -> actions.onAcceptFriendRequest(relInfo.requestId(), p.username));
                }
                default -> {
                    relBtn.setText("Kết bạn");
                    relBtn.setStyle(grayActionStyle);
                    relBtn.setOnAction(e -> actions.onSendFriendRequest(p.username));
                }
            }
            Button chatBtn = new Button("Nhắn tin");
            chatBtn.setMaxWidth(Double.MAX_VALUE);
            chatBtn.setPrefHeight(36);
            HBox.setHgrow(chatBtn, Priority.ALWAYS);
            chatBtn.setStyle("-fx-background-color: #E5EFFA; -fx-text-fill: #0052CC; -fx-font-size: 13.5px; -fx-font-weight: 700; -fx-background-radius: 6px; -fx-cursor: hand;");
            chatBtn.setOnAction(e -> {
                modals.closeLayer(activeProfileLayer);
                actions.onStartChat(p.username);
            });
            relRow.getChildren().addAll(relBtn, chatBtn);
            root.getChildren().add(relRow);
        }

        // Info section
        VBox infoSec = new VBox(10);
        infoSec.setPadding(new Insets(14, 18, 14, 18));
        infoSec.setStyle("-fx-border-color: #F4F5F7; -fx-border-width: 6px 0 0 0;");
        infoSec.getChildren().add(styledLbl("Thông tin cá nhân", "-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: #081c36;"));

        GridPane kv = new GridPane();
        kv.setHgap(12);
        kv.setVgap(8);
        ColumnConstraints c1 = new ColumnConstraints(104);
        ColumnConstraints c2 = new ColumnConstraints();
        c2.setHgrow(Priority.ALWAYS);
        kv.getColumnConstraints().addAll(c1, c2);

        String phoneStr = (p.phone != null && !p.phone.isBlank())
                ? "(+84) " + p.phone.replaceFirst("^0", "")
                : (state.viewedProfile != null && Objects.equals(state.viewedProfile.username, p.username) && state.viewedProfile.phone != null && !state.viewedProfile.phone.isBlank()
                    ? "(+84) " + state.viewedProfile.phone.replaceFirst("^0", "")
                    : "Chưa cập nhật");
        boolean isOnline = own || state.isOnline(p.username);
        String statusStr = own ? "● Đang hoạt động"
                : Models.formatPresenceStatus(p.username, isOnline, state.lastSeenMap.getOrDefault(p.username, p.lastSeen));

        kv.addRow(0, styledLbl("Tên đăng nhập", "-fx-text-fill: #758398;"),
                styledLbl(p.username, "-fx-text-fill: #081c36; -fx-font-weight: 600;"));
        kv.addRow(1, styledLbl("Tiểu sử", "-fx-text-fill: #758398;"),
                styledLbl(p.bio != null && !p.bio.isBlank() ? p.bio : "Chưa có tiểu sử", "-fx-text-fill: #081c36;"));
        kv.addRow(2, styledLbl("Điện thoại", "-fx-text-fill: #758398;"),
                styledLbl(phoneStr, "-fx-text-fill: #081c36;"));
        kv.addRow(3, styledLbl("Trạng thái", "-fx-text-fill: #758398;"),
                styledLbl(statusStr, "-fx-font-weight: 600; -fx-text-fill: " + (isOnline ? "#1f9d55;" : "#758398;")));
        infoSec.getChildren().add(kv);

        if (own) {
            Button updBtn = new Button("Cập nhật", ZaloIcons.strokeIcon(ZaloIcons.P_EDIT, 15, Color.web("#081c36"), 2.0));
            updBtn.setMaxWidth(Double.MAX_VALUE);
            updBtn.setStyle("-fx-background-color: #ffffff; -fx-border-color: #eef0f4; -fx-border-width: 1px 0 0 0; -fx-padding: 10px; -fx-font-size: 14px; -fx-font-weight: 600; -fx-text-fill: #081c36; -fx-cursor: hand;");
            updBtn.setOnAction(e -> {
                state.profileEditMode = true;
                renderProfileContent(modals, state, net, actions);
            });
            infoSec.getChildren().add(updBtn);
        }

        // Shared photos section (Zalo PC "Hình ảnh")
        VBox photosSec = new VBox(10);
        photosSec.setPadding(new Insets(14, 18, 14, 18));
        photosSec.setStyle("-fx-border-color: #F4F5F7; -fx-border-width: 6px 0 0 0;");
        photosSec.getChildren().add(styledLbl("Hình ảnh", "-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: #081c36;"));

        List<String> sharedImgIds = new ArrayList<>();
        Models.Conversation dmConv = state.conversations.get("dm:" + p.username);
        if (dmConv != null && dmConv.messages != null) {
            for (int idx = dmConv.messages.size() - 1; idx >= 0 && sharedImgIds.size() < 4; idx--) {
                Models.MessageItem m = dmConv.messages.get(idx);
                if (!"revoked".equalsIgnoreCase(m.type) && Models.isImageMsg(m) && m.fileId != null && !m.fileId.isBlank()) {
                    sharedImgIds.add(m.fileId);
                }
            }
        }
        for (PostInfo post : posts) {
            if (sharedImgIds.size() >= 4) break;
            if (post.imageFileId != null && !post.imageFileId.isBlank() && !sharedImgIds.contains(post.imageFileId)) {
                sharedImgIds.add(post.imageFileId);
            }
        }
        if (sharedImgIds.isEmpty()) {
            Label noImgLbl = styledLbl("Chưa có ảnh nào được chia sẻ", "-fx-font-size: 12.5px; -fx-text-fill: #758398;");
            noImgLbl.setMaxWidth(Double.MAX_VALUE);
            noImgLbl.setAlignment(Pos.CENTER);
            noImgLbl.setPadding(new Insets(12, 0, 12, 0));
            photosSec.getChildren().add(noImgLbl);
        } else {
            HBox thumbRow = new HBox(6);
            thumbRow.setAlignment(Pos.CENTER_LEFT);
            for (String fId : sharedImgIds) {
                StackPane thumbBox = new StackPane();
                thumbBox.setMinSize(92, 74);
                thumbBox.setPrefSize(92, 74);
                thumbBox.setMaxSize(92, 74);
                thumbBox.setStyle("-fx-background-color: #EAEDF0; -fx-background-radius: 6px;");
                javafx.scene.shape.Rectangle clipR = new javafx.scene.shape.Rectangle(92, 74);
                clipR.setArcWidth(12);
                clipR.setArcHeight(12);
                thumbBox.setClip(clipR);
                ImageView iv = new ImageView();
                iv.setFitWidth(92);
                iv.setFitHeight(74);
                iv.setPreserveRatio(false);
                thumbBox.getChildren().add(iv);
                net.loadImage(fId).thenAccept(img -> {
                    if (img != null && !img.isError()) javafx.application.Platform.runLater(() -> iv.setImage(img));
                });
                thumbRow.getChildren().add(thumbBox);
            }
            photosSec.getChildren().add(thumbRow);
        }

        // Bottom Zalo PC action list (Nhóm chung & Chặn tin nhắn)
        VBox extraActionsSec = null;
        if (!own) {
            extraActionsSec = new VBox(2);
            extraActionsSec.setPadding(new Insets(8, 18, 8, 18));
            extraActionsSec.setStyle("-fx-border-color: #F4F5F7; -fx-border-width: 6px 0 0 0;");

            long commonCount = state.groups.values().stream()
                    .filter(g -> g.members != null && g.members.contains(p.username))
                    .count();
            HBox commonGroupRow = new HBox(12,
                    ZaloIcons.strokeIcon(ZaloIcons.P_USERS, 17, Color.web("#5A5E6E"), 1.9),
                    styledLbl("Nhóm chung (" + commonCount + ")", "-fx-font-size: 13.5px; -fx-text-fill: #191B24;"));
            commonGroupRow.setAlignment(Pos.CENTER_LEFT);
            commonGroupRow.setPadding(new Insets(9, 4, 9, 4));

            boolean blocked = state.blockedUsers.contains(p.username);
            Button blockRowBtn = new Button();
            HBox blockRow = new HBox(12,
                    ZaloIcons.strokeIcon(ZaloIcons.P_BAN, 17, Color.web(blocked ? "#0052CC" : "#5A5E6E"), 1.9),
                    styledLbl(blocked ? "Bỏ chặn tin nhắn và cuộc gọi" : "Chặn tin nhắn và cuộc gọi",
                            "-fx-font-size: 13.5px; -fx-text-fill: " + (blocked ? "#0052CC;" : "#191B24;")));
            blockRow.setAlignment(Pos.CENTER_LEFT);
            blockRowBtn.setGraphic(blockRow);
            blockRowBtn.setMaxWidth(Double.MAX_VALUE);
            blockRowBtn.setStyle("-fx-background-color: transparent; -fx-padding: 9px 4px; -fx-alignment: center-left; -fx-cursor: hand;");
            blockRowBtn.setOnAction(e -> actions.onToggleBlockUser(p.username, blocked));

            extraActionsSec.getChildren().addAll(commonGroupRow, blockRowBtn);
        }

        // Posts section
        VBox postsSec = new VBox(10);
        postsSec.setPadding(new Insets(14, 18, 18, 18));
        postsSec.setStyle("-fx-border-color: #eef0f4; -fx-border-width: 6px 0 0 0;");
        if (own) {
            TextArea postTa = new TextArea();
            postTa.setPromptText("Bạn đang nghĩ gì?");
            postTa.setPrefRowCount(3);
            postTa.setWrapText(true);
            Button postBtn = new Button("Đăng bài viết");
            postBtn.getStyleClass().add("btn-primary");
            postBtn.setOnAction(e -> {
                String txt = postTa.getText().trim();
                if (!txt.isEmpty()) {
                    actions.onCreatePost(txt);
                    postTa.clear();
                }
            });
            postsSec.getChildren().addAll(postTa, postBtn);
        }
        postsSec.getChildren().add(styledLbl("Bài viết", "-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: #081c36;"));
        if (posts.isEmpty()) {
            postsSec.getChildren().add(styledLbl("Chưa có bài viết nào.", "-fx-text-fill: #758398; -fx-padding: 8px 0;"));
        } else {
            for (PostInfo post : posts) {
                VBox postCard = new VBox(6);
                postCard.setPadding(new Insets(10, 0, 10, 0));
                postCard.setStyle("-fx-border-color: #edf0f5; -fx-border-width: 0 0 1px 0;");
                // [CHAT - Sender] [CHAT - Time] Hiển thị tác giả và thời gian bài viết dòng thời gian
                Label author = styledLbl(post.username, "-fx-font-weight: 700; -fx-text-fill: #081c36;");
                Label time = styledLbl(Models.formatTime(post.timestamp), "-fx-font-size: 11px; -fx-text-fill: #8992a3;");
                Label bodyLbl = new Label(Objects.toString(post.content, ""));
                bodyLbl.setWrapText(true);
                bodyLbl.setStyle("-fx-text-fill: #1c293c; -fx-font-size: 13.5px;");
                postCard.getChildren().addAll(author, time, bodyLbl);

                // [CHAT - Image] Hiển thị ảnh đính kèm trong bài viết dòng thời gian nếu có
                if (post.imageFileId != null && !post.imageFileId.isBlank()) {
                    ImageView postImg = new ImageView();
                    postImg.setPreserveRatio(true);
                    postImg.setFitWidth(360);
                    postImg.setFitHeight(240);
                    postImg.setStyle("-fx-background-radius: 8px;");
                    net.loadImage(post.imageFileId).thenAccept(img -> {
                        if (img != null && !img.isError()) javafx.application.Platform.runLater(() -> postImg.setImage(img));
                    });
                    postCard.getChildren().add(postImg);
                }
                postsSec.getChildren().add(postCard);
            }
        }

        root.getChildren().addAll(infoSec, photosSec);
        if (extraActionsSec != null) root.getChildren().add(extraActionsSec);
        root.getChildren().add(postsSec);
        activeProfileContent.getChildren().setAll(root);
    }

    private static void pickAndSendImage(Node ownerNode, java.util.function.Consumer<File> cb) {
        FileChooser fc = new FileChooser();
        fc.setTitle("Chọn tệp ảnh");
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Ảnh", "*.png", "*.jpg", "*.jpeg", "*.gif", "*.webp"));
        File f = fc.showOpenDialog(ownerNode.getScene().getWindow());
        if (f != null) cb.accept(f);
    }

    // ── Settings Modal ─────────────────────────────────────────────────────────

    public static void openSettingsModal(ModalSupport modals, AppState state, ClientPreferencesStore prefs, Actions actions) {
        VBox body = new VBox(8);
        body.setPadding(new Insets(16, 20, 16, 20));
        final StackPane[] lr = new StackPane[1];

        Button accBtn = settingOptBtn(ZaloIcons.P_USER, "Thông tin tài khoản (" + Objects.toString(state.username, "") + ")", false, () -> {
            modals.closeLayer(lr[0]);
            actions.onOpenProfile(state.username);
        });

        boolean notifOn = prefs.isNotificationsEnabled();
        Button notifBtn = settingOptBtn(ZaloIcons.P_BELL,
                "Thông báo desktop: " + (notifOn ? "Đang bật" : "Đang tắt"), false, null);
        notifBtn.setOnAction(e -> {
            boolean next = !prefs.isNotificationsEnabled();
            prefs.setNotificationsEnabled(next);
            if (notifBtn.getGraphic() instanceof HBox hb && hb.getChildren().get(1) instanceof Label l) {
                l.setText("Thông báo desktop: " + (next ? "Đang bật" : "Đang tắt"));
            }
            actions.onToast(next ? "Đã bật thông báo desktop." : "Đã tắt thông báo desktop.", "info");
        });

        Button radminBtn = settingOptBtn(ZaloIcons.P_LINK, "Mạng & Radmin VPN (Kết nối bạn bè)", false, () -> {
            modals.closeLayer(lr[0]);
            actions.onOpenRadminInfo();
        });

        Button logoutBtn = settingOptBtn(ZaloIcons.P_LOGOUT, "Đăng xuất", true, () -> {
            modals.closeLayer(lr[0]);
            actions.onLogout();
        });

        body.getChildren().addAll(accBtn, notifBtn, radminBtn, logoutBtn);

        Button closeBtn = new Button("Đóng");
        closeBtn.getStyleClass().add("btn-cancel");
        closeBtn.setOnAction(e -> modals.closeLayer(lr[0]));
        lr[0] = modals.showDialog("Cài đặt", body, closeBtn, 430, 390);
    }

    public static void openRadminNetworkModal(ModalSupport modals, AppState state, ZChatNetworkClient net, Actions actions) {
        VBox body = new VBox(12);
        body.setPadding(new Insets(16, 20, 16, 20));
        final StackPane[] lr = new StackPane[1];

        String curHost = net.getHost();
        int curPort = net.getPort();
        boolean isRemote = !RadminNetworkHelper.isOwnLocalIp(curHost);
        String proto = net.isUsingTls() ? "HTTPS / WSS (TLS)" : "HTTP / WS";

        VBox statusCard = new VBox(4);
        statusCard.setPadding(new Insets(10, 12, 10, 12));
        statusCard.setStyle("-fx-background-color: #E5EFFA; -fx-background-radius: 8px; -fx-border-color: #D6DBE1; -fx-border-radius: 8px;");
        Label roleLbl = styledLbl(isRemote ? "Vai trò: Kết nối tới Host bạn bè qua Radmin/LAN" : "Vai trò: Máy này đang chạy Máy chủ (Host)",
                "-fx-font-size: 13px; -fx-font-weight: 700; -fx-text-fill: #0052CC;");
        Label connLbl = styledLbl("Đang kết nối: " + curHost + ":" + curPort + " · " + proto,
                "-fx-font-size: 12.5px; -fx-text-fill: #191B24;");
        statusCard.getChildren().addAll(roleLbl, connLbl);

        RadminNetworkHelper.RadminProfileConfig radminCfg = RadminNetworkHelper.loadRadminConfig();
        String radminIp = RadminNetworkHelper.detectRadminIp();
        VBox myIpBox = new VBox(6);
        myIpBox.setPadding(new Insets(10, 12, 10, 12));
        myIpBox.setStyle("-fx-background-color: #F4F5F7; -fx-background-radius: 8px; -fx-border-color: #D6DBE1; -fx-border-radius: 8px;");

        HBox radminRow = new HBox(8);
        radminRow.setAlignment(Pos.CENTER_LEFT);
        Label radminTitle = styledLbl(
                radminIp.isEmpty()
                        ? "Mạng " + radminCfg.networkName() + " · Chưa phát hiện Radmin VPN (26.x.x.x)"
                        : "Mạng " + radminCfg.networkName() + " · IP máy bạn: " + radminIp,
                "-fx-font-size: 13px; -fx-font-weight: 700; -fx-text-fill: " + (radminIp.isEmpty() ? "#BA1A1A;" : "#191B24;"));
        HBox.setHgrow(radminTitle, Priority.ALWAYS);
        radminRow.getChildren().add(radminTitle);

        if (!radminIp.isEmpty()) {
            Button copyBtn = new Button("Copy IP");
            copyBtn.getStyleClass().add("btn-primary");
            copyBtn.setStyle("-fx-padding: 4px 12px; -fx-font-size: 12px;");
            copyBtn.setOnAction(e -> {
                ClipboardContent cc = new ClipboardContent();
                cc.putString(radminIp);
                Clipboard.getSystemClipboard().setContent(cc);
                actions.onToast("Đã copy IP Radmin: " + radminIp, "success");
            });
            radminRow.getChildren().add(copyBtn);
        }
        myIpBox.getChildren().add(radminRow);

        for (RadminNetworkHelper.RadminPeerPreset peer : radminCfg.peers()) {
            boolean self = RadminNetworkHelper.isOwnLocalIp(peer.ipAddress());
            HBox peerRow = new HBox(8);
            peerRow.setAlignment(Pos.CENTER_LEFT);
            peerRow.setPadding(new Insets(4, 8, 4, 8));
            peerRow.setStyle("-fx-background-color: #FFFFFF; -fx-background-radius: 6px; -fx-border-color: #E2E5EB; -fx-border-radius: 6px;");
            Label peerLbl = styledLbl(
                    peer.machineName() + " · " + peer.ipAddress() + ":" + peer.port()
                            + (peer.isConfiguredHost() ? " (Host)" : "")
                            + (self ? " [Máy này]" : ""),
                    "-fx-font-size: 11.5px; -fx-font-weight: " + (peer.isConfiguredHost() ? "700" : "500") + "; -fx-text-fill: #191B24;");
            HBox.setHgrow(peerLbl, Priority.ALWAYS);
            Button pCopy = new Button("Copy");
            pCopy.getStyleClass().add("btn-soft-blue");
            pCopy.setStyle("-fx-padding: 2px 8px; -fx-font-size: 11px;");
            pCopy.setOnAction(ev -> {
                ClipboardContent cc = new ClipboardContent();
                cc.putString(peer.ipAddress());
                Clipboard.getSystemClipboard().setContent(cc);
                actions.onToast("Đã copy IP " + peer.machineName() + ": " + peer.ipAddress(), "success");
            });
            peerRow.getChildren().addAll(peerLbl, pCopy);
            myIpBox.getChildren().add(peerRow);
        }

        List<RadminNetworkHelper.NetworkEndpointInfo> endpoints = RadminNetworkHelper.detectActiveIpv4Endpoints();
        if (!endpoints.isEmpty()) {
            StringBuilder sb = new StringBuilder("Các địa chỉ IPv4 đang bật: ");
            for (int i = 0; i < endpoints.size(); i++) {
                if (i > 0) sb.append(" · ");
                sb.append(endpoints.get(i).ipAddress()).append(" (").append(endpoints.get(i).interfaceName()).append(")");
            }
            Label allIpsLbl = styledLbl(sb.toString(), "-fx-font-size: 11.5px; -fx-text-fill: #5A5E6E;");
            allIpsLbl.setWrapText(true);
            myIpBox.getChildren().add(allIpsLbl);
        }

        HBox fwRow = new HBox(8);
        fwRow.setAlignment(Pos.CENTER_LEFT);
        fwRow.setPadding(new Insets(10, 12, 10, 12));
        fwRow.setStyle("-fx-background-color: #FFFFFF; -fx-background-radius: 8px; -fx-border-color: #D6DBE1; -fx-border-radius: 8px;");
        boolean fwOk = RadminNetworkHelper.isFirewallRuleConfigured(curPort);
        Label fwLbl = styledLbl(fwOk
                ? "Windows Firewall: Đã mở cổng TCP " + curPort + " cho bạn bè vào qua Radmin."
                : "Windows Firewall: Chưa thấy rule mở cổng " + curPort + " (bạn bè có thể bị chặn).",
                "-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + (fwOk ? "#1F9D55;" : "#B45309;"));
        fwLbl.setWrapText(true);
        HBox.setHgrow(fwLbl, Priority.ALWAYS);
        Button fwBtn = new Button(fwOk ? "Kiểm tra lại" : "Mở Firewall");
        fwBtn.getStyleClass().add("btn-soft-blue");
        fwBtn.setStyle("-fx-padding: 5px 10px; -fx-font-size: 12px;");
        fwBtn.setOnAction(e -> {
            fwBtn.setDisable(true);
            fwBtn.setText("Đang mở...");
            java.util.concurrent.CompletableFuture.supplyAsync(() -> RadminNetworkHelper.launchFirewallRuleInstaller(curPort))
                    .thenAccept(ok -> javafx.application.Platform.runLater(() -> {
                        fwBtn.setDisable(false);
                        boolean nowOk = RadminNetworkHelper.isFirewallRuleConfigured(curPort);
                        fwLbl.setText(nowOk
                                ? "Windows Firewall: Đã mở cổng TCP " + curPort + " cho bạn bè vào qua Radmin."
                                : "Windows Firewall: Chưa xác nhận mở cổng " + curPort + ".");
                        fwLbl.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: " + (nowOk ? "#1F9D55;" : "#B45309;"));
                        fwBtn.setText(nowOk ? "Đã mở" : "Thử lại");
                        if (nowOk) actions.onToast("Đã mở Windows Firewall cổng " + curPort + " cho Radmin VPN!", "success");
                    }));
        });
        fwRow.getChildren().addAll(fwLbl, fwBtn);

        VBox guideBox = new VBox(4);
        guideBox.setPadding(new Insets(10, 12, 10, 12));
        guideBox.setStyle("-fx-background-color: #F4F5F7; -fx-background-radius: 8px;");
        Label gTitle = styledLbl("Hướng dẫn chat với bạn bè qua Radmin VPN:", "-fx-font-size: 12.5px; -fx-font-weight: 700; -fx-text-fill: #191B24;");
        Label gSteps = styledLbl(
                "1. Cả bạn và bạn bè bật Radmin VPN và tham gia chung một Network.\n"
                + "2. Máy làm Host chọn \"Máy này làm Host\", mở Firewall và gửi IP Radmin (" + (radminIp.isEmpty() ? "26.x.x.x" : radminIp) + ") cho bạn bè.\n"
                + "3. Máy bạn bè mở ZChat -> chọn \"Vào IP Radmin bạn bè\" -> nhập IP trên, bấm Kết nối rồi Đăng ký / Đăng nhập để chat & gửi file!",
                "-fx-font-size: 12px; -fx-text-fill: #5A5E6E;");
        gSteps.setWrapText(true);
        guideBox.getChildren().addAll(gTitle, gSteps);

        body.getChildren().addAll(statusCard, myIpBox, fwRow, guideBox);

        Button closeBtn = new Button("Đóng");
        closeBtn.getStyleClass().add("btn-cancel");
        closeBtn.setOnAction(e -> modals.closeLayer(lr[0]));
        lr[0] = modals.showDialog("Kết nối mạng & Radmin VPN", body, closeBtn, 510, 620);
    }

    private static Button settingOptBtn(String iconPath, String label, boolean danger, Runnable onClick) {
        HBox row = new HBox(12,
                ZaloIcons.strokeIcon(iconPath, 18, danger ? Color.web("#d93025") : Color.web("#1d293b"), 1.9),
                styledLbl(label, "-fx-font-size: 14px; -fx-font-weight: 500; -fx-text-fill: " + (danger ? "#d93025;" : "#1d293b;")));
        row.setAlignment(Pos.CENTER_LEFT);
        Button b = new Button();
        b.setGraphic(row);
        b.setMaxWidth(Double.MAX_VALUE);
        b.setStyle("-fx-background-color: #ffffff; -fx-border-color: #edf0f5; -fx-border-width: 0 0 1px 0; -fx-padding: 12px 14px; -fx-alignment: center-left; -fx-cursor: hand;");
        if (onClick != null) b.setOnAction(e -> onClick.run());
        return b;
    }

    // ── Forward Modal ──────────────────────────────────────────────────────────

    public static void openForwardModal(ModalSupport modals, AppState state, ZChatNetworkClient net,
                                        List<MessageItem> messages, Actions actions) {
        if (messages == null || messages.isEmpty()) return;
        VBox body = new VBox(10);
        body.setPadding(new Insets(14, 18, 14, 18));

        TextField searchTf = new TextField();
        searchTf.getStyleClass().add("z-input");
        searchTf.setPromptText("Tìm kiếm cá nhân hoặc nhóm...");

        String previewText = messages.size() > 1
                ? "Đang chia sẻ " + messages.size() + " tin nhắn"
                : Models.summarizeReplyTarget(messages.get(0));
        Label previewLbl = new Label(previewText);
        previewLbl.setMaxWidth(Double.MAX_VALUE);
        previewLbl.setStyle("-fx-background-color: #f5f7fa; -fx-border-color: #0068ff; -fx-border-width: 0 0 0 2.5px; -fx-background-radius: 6px; -fx-padding: 8px 10px; -fx-font-size: 12.5px; -fx-text-fill: #52627a;");

        List<Conversation> targets = state.conversations.values().stream()
                .filter(c -> !Objects.equals(c.id, state.currentConvId) && !"global".equals(c.type))
                .sorted((a, b) -> Objects.toString(b.lastTimestamp, "").compareTo(Objects.toString(a.lastTimestamp, "")))
                .toList();

        VBox listBox = new VBox(2);
        ScrollPane scroll = new ScrollPane(listBox);
        scroll.setFitToWidth(true);
        scroll.setPrefHeight(230);

        Set<String> selectedIds = new LinkedHashSet<>();
        Runnable rebuild = () -> {
            listBox.getChildren().clear();
            String q = Objects.toString(searchTf.getText(), "").trim().toLowerCase(Locale.ROOT);
            for (Conversation c : targets) {
                if (!q.isEmpty() && !Objects.toString(c.name, "").toLowerCase(Locale.ROOT).contains(q)) continue;
                boolean isGroup = "group".equals(c.type);
                GroupInfo g = isGroup ? state.groups.get(c.id.replace("group:", "")) : null;

                HBox row = new HBox(10);
                row.setAlignment(Pos.CENTER_LEFT);
                row.setPadding(new Insets(8, 4, 8, 4));
                row.setStyle("-fx-border-color: #f0f2f6; -fx-border-width: 0 0 1px 0; -fx-cursor: hand;");
                CheckBox cb = new CheckBox();
                cb.setSelected(selectedIds.contains(c.id));
                Node av = isGroup ? ZaloIcons.createGroupAvatar(g, 32, net)
                        : ZaloIcons.createUserAvatar(c.name, 32, state, net, false, false);
                Label nLbl = styledLbl(c.name, "-fx-font-size: 13.5px; -fx-font-weight: 600; -fx-text-fill: #081c36;");
                HBox.setHgrow(nLbl, Priority.ALWAYS);
                Label tag = styledLbl(isGroup ? "Nhóm" : "Cá nhân", "-fx-font-size: 11.5px; -fx-text-fill: #98a2b2;");
                row.getChildren().addAll(cb, av, nLbl, tag);

                Runnable toggle = () -> {
                    if (selectedIds.contains(c.id)) selectedIds.remove(c.id);
                    else selectedIds.add(c.id);
                    cb.setSelected(selectedIds.contains(c.id));
                };
                cb.setOnAction(e -> {
                    if (cb.isSelected()) selectedIds.add(c.id);
                    else selectedIds.remove(c.id);
                });
                row.setOnMouseClicked(e -> {
                    if (!(e.getTarget() instanceof CheckBox)) toggle.run();
                });
                listBox.getChildren().add(row);
            }
            if (listBox.getChildren().isEmpty()) {
                listBox.getChildren().add(styledLbl("Chưa có đoạn chat khác.", "-fx-padding: 16px; -fx-text-fill: #6d7a8c;"));
            }
        };
        searchTf.textProperty().addListener((o, a, b) -> rebuild.run());
        rebuild.run();

        TextField noteTf = new TextField();
        noteTf.getStyleClass().add("z-input");
        noteTf.setPromptText("Nhập tin nhắn kèm theo (tuỳ chọn)...");

        body.getChildren().addAll(searchTf, previewLbl, scroll, noteTf);

        Button shareBtn = new Button("Chia sẻ");
        shareBtn.getStyleClass().add("btn-primary");
        shareBtn.setMaxWidth(Double.MAX_VALUE);

        final StackPane[] lr = new StackPane[1];
        shareBtn.setOnAction(e -> {
            if (selectedIds.isEmpty()) {
                actions.onToast("Hãy chọn ít nhất một đoạn chat.", "error");
                return;
            }
            actions.onForwardMessages(messages, new ArrayList<>(selectedIds), noteTf.getText().trim());
            modals.closeLayer(lr[0]);
        });
        lr[0] = modals.showDialog("Chia sẻ", body, shareBtn, 400, 540);
    }

    // ── Reaction People & Message Details Modals ───────────────────────────────

    public static void openReactionPeopleModal(ModalSupport modals, AppState state, ZChatNetworkClient net, MessageItem msg) {
        VBox list = new VBox(4);
        list.setPadding(new Insets(10, 16, 14, 16));
        if (msg.reactions == null || msg.reactions.isEmpty()) {
            list.getChildren().add(styledLbl("Chưa có ai bày tỏ cảm xúc", "-fx-padding: 20px; -fx-text-fill: #929cac;"));
        } else {
            for (ReactionInfo r : msg.reactions) {
                HBox row = new HBox(10);
                row.setAlignment(Pos.CENTER_LEFT);
                row.setPadding(new Insets(8, 2, 8, 2));
                row.setStyle("-fx-border-color: #f0f2f6; -fx-border-width: 0 0 1px 0;");
                Node av = ZaloIcons.createUserAvatar(r.username, 32, state, net, false, false);
                Label uLbl = styledLbl(Objects.toString(r.username, ""), "-fx-font-size: 13.5px; -fx-font-weight: 600; -fx-text-fill: #081c36;");
                HBox.setHgrow(uLbl, Priority.ALWAYS);
                Label emLbl = styledLbl(Objects.toString(r.emoji, ""), "-fx-font-size: 18px;");
                row.getChildren().addAll(av, uLbl, emLbl);
                list.getChildren().add(row);
            }
        }
        modals.showDialog("Cảm xúc tin nhắn", list, null, 380, 460);
    }

    public static void openMessageDetailsModal(ModalSupport modals, AppState state, MessageItem m) {
        Conversation conv = state.conversations.get(state.currentConvId);
        GridPane kv = new GridPane();
        kv.setPadding(new Insets(16, 20, 18, 20));
        kv.setHgap(12);
        kv.setVgap(10);
        kv.getColumnConstraints().addAll(new ColumnConstraints(95), new ColumnConstraints(320));

        String fullTime = Models.formatDateTimeFull(m.timestamp);
        if (fullTime.isEmpty()) fullTime = Objects.toString(m.timestamp, "");
        String typeLabel = (m.fileId != null && !m.fileId.isBlank())
                ? "Tệp đính kèm (" + Objects.toString(m.mimeType, "file") + ")"
                : "Tin nhắn văn bản";
        String bodyText = (m.content != null && !m.content.isBlank())
                ? m.content
                : (m.filename != null ? m.filename + " (" + Objects.toString(m.fileSize, "") + ")" : "");
        StringBuilder reacts = new StringBuilder();
        if (m.reactions != null && !m.reactions.isEmpty()) {
            for (ReactionInfo r : m.reactions) {
                if (reacts.length() > 0) reacts.append(", ");
                reacts.append(r.username).append(" ").append(r.emoji);
            }
        } else {
            reacts.append("Chưa có");
        }

        kv.addRow(0, styledLbl("Người gửi", "-fx-text-fill: #758398;"), styledLbl(m.from, "-fx-font-weight: 700;"));
        kv.addRow(1, styledLbl("Hội thoại", "-fx-text-fill: #758398;"), styledLbl(conv != null ? conv.name : "", ""));
        kv.addRow(2, styledLbl("Thời gian", "-fx-text-fill: #758398;"), styledLbl(fullTime, ""));
        kv.addRow(3, styledLbl("Loại", "-fx-text-fill: #758398;"), styledLbl(typeLabel, ""));
        kv.addRow(4, styledLbl("Cảm xúc", "-fx-text-fill: #758398;"), wrapLbl(reacts.toString()));
        kv.addRow(5, styledLbl("Nội dung", "-fx-text-fill: #758398;"), wrapLbl(bodyText));

        Button closeBtn = new Button("Đóng");
        closeBtn.getStyleClass().add("btn-primary");
        final StackPane[] lr = new StackPane[1];
        closeBtn.setOnAction(e -> modals.closeLayer(lr[0]));
        lr[0] = modals.showDialog("Chi tiết tin nhắn", kv, closeBtn, 460, 480);
    }

    private static Label styledLbl(String text, String style) {
        Label l = new Label(Objects.toString(text, ""));
        if (style != null && !style.isEmpty()) l.setStyle(style);
        return l;
    }

    private static Label wrapLbl(String text) {
        Label l = new Label(Objects.toString(text, ""));
        l.setWrapText(true);
        l.setMaxWidth(310);
        return l;
    }
}
