package desktop.ui.modals;

import desktop.net.ZChatNetworkClient;
import desktop.state.AppState;
import desktop.state.Models;
import desktop.state.Models.FriendInfo;
import desktop.state.Models.GroupInfo;
import desktop.ui.ZaloIcons;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.FileChooser;

import java.io.File;
import java.util.*;

/**
 * Các hộp thoại nhóm: Tạo nhóm, Xem thành viên, Thêm nhiều thành viên, Chuyển quyền trưởng nhóm, Đổi tên & ảnh nhóm.
 */
public final class GroupDialogs {
    private GroupDialogs() {}

    public interface Actions {
        void onCreateGroup(String groupName, List<String> members);
        void onAddGroupMembers(String groupId, List<String> usernames);
        void onKickGroupMember(String groupId, String username);
        void onTransferGroupOwner(String groupId, String newOwner, boolean leaveAfter);
        void onUploadGroupAvatar(String groupId, File file, Runnable onUploaded);
        void onClearGroupAvatar(String groupId);
        void onRenameGroup(String groupId, String newName);
        void onStartChat(String username);
        void onOpenProfile(String username);
        void onToast(String text, String type);
    }

    public static void openCreateGroupModal(ModalSupport modals, AppState state, ZChatNetworkClient net, Actions actions) {
        VBox body = new VBox(12);
        body.setPadding(new Insets(18, 22, 16, 22));

        HBox nameRow = new HBox(12);
        nameRow.setAlignment(Pos.CENTER_LEFT);
        StackPane camIcon = new StackPane(ZaloIcons.strokeIcon(ZaloIcons.P_CAMERA, 20, Color.web("#5A5E6E"), 1.8));
        camIcon.setMinSize(46, 46);
        camIcon.setMaxSize(46, 46);
        camIcon.setStyle("-fx-background-color: #F4F5F7; -fx-border-color: #D6DBE1; -fx-border-radius: 999px; -fx-background-radius: 999px;");
        TextField groupNameInput = new TextField();
        groupNameInput.getStyleClass().add("z-line-input");
        groupNameInput.setPromptText("Nhập tên nhóm...");
        HBox.setHgrow(groupNameInput, Priority.ALWAYS);
        nameRow.getChildren().addAll(camIcon, groupNameInput);

        HBox searchWrap = buildSearchField("Nhập tên, số điện thoại để tìm bạn bè...");
        TextField searchTf = (TextField) searchWrap.getChildren().get(1);

        FlowPane chipsPane = new FlowPane(6, 6);
        chipsPane.setPadding(new Insets(8, 10, 8, 10));
        chipsPane.setStyle("-fx-background-color: #f5f8fd; -fx-border-color: #e1eaf7; -fx-border-radius: 8px; -fx-background-radius: 8px;");
        chipsPane.setVisible(false);
        chipsPane.setManaged(false);

        Label listLabel = new Label("TRÒ CHUYỆN GẦN ĐÂY / BẠN BÈ");
        listLabel.getStyleClass().add("form-label");

        VBox candidatesBox = new VBox(2);
        candidatesBox.setStyle("-fx-border-color: #dfe1e7; -fx-border-radius: 8px; -fx-padding: 4px;");
        ScrollPane candScroll = new ScrollPane(candidatesBox);
        candScroll.setFitToWidth(true);
        candScroll.setPrefHeight(220);
        candScroll.setMaxHeight(220);

        Set<String> selected = new LinkedHashSet<>();
        List<String> allFriends = state.friends.stream().map(f -> f.username)
                .filter(u -> u != null && !u.equals(state.username)).sorted().toList();

        Runnable[] rebuildRef = new Runnable[1];
        rebuildRef[0] = () -> {
            chipsPane.getChildren().clear();
            if (selected.isEmpty()) {
                chipsPane.setVisible(false);
                chipsPane.setManaged(false);
            } else {
                chipsPane.setVisible(true);
                chipsPane.setManaged(true);
                Label cnt = new Label("Đã chọn (" + selected.size() + "):");
                cnt.setStyle("-fx-font-size: 11px; -fx-font-weight: 700; -fx-text-fill: #52627a;");
                chipsPane.getChildren().add(cnt);
                for (String u : selected) {
                    HBox chip = buildChip(u, () -> {
                        selected.remove(u);
                        rebuildRef[0].run();
                    });
                    chipsPane.getChildren().add(chip);
                }
            }

            candidatesBox.getChildren().clear();
            String q = Objects.toString(searchTf.getText(), "").trim().toLowerCase(Locale.ROOT);
            List<String> filtered = allFriends.stream()
                    .filter(u -> q.isEmpty() || u.toLowerCase(Locale.ROOT).contains(q))
                    .toList();
            if (filtered.isEmpty()) {
                Label empty = new Label(allFriends.isEmpty() ? "Bạn chưa có bạn bè nào để thêm vào nhóm" : "Không tìm thấy bạn bè phù hợp");
                empty.setStyle("-fx-padding: 16px; -fx-text-fill: #94a3b8; -fx-font-size: 13px;");
                candidatesBox.getChildren().add(empty);
            } else {
                for (String u : filtered) {
                    boolean isSel = selected.contains(u);
                    candidatesBox.getChildren().add(buildCheckRow(u, isSel, false, "", state, net, () -> {
                        if (selected.contains(u)) selected.remove(u);
                        else selected.add(u);
                        rebuildRef[0].run();
                    }));
                }
            }
        };

        searchTf.textProperty().addListener((o, a, b) -> rebuildRef[0].run());
        rebuildRef[0].run();

        body.getChildren().addAll(nameRow, searchWrap, chipsPane, listLabel, candScroll);

        HBox footer = new HBox(10);
        Button cancelBtn = new Button("Hủy");
        cancelBtn.getStyleClass().add("btn-cancel");
        Button createBtn = new Button("Tạo nhóm");
        createBtn.getStyleClass().add("btn-primary");
        footer.getChildren().addAll(cancelBtn, createBtn);

        final StackPane[] layerRef = new StackPane[1];
        cancelBtn.setOnAction(e -> modals.closeLayer(layerRef[0]));
        createBtn.setOnAction(e -> {
            String name = groupNameInput.getText().trim();
            if (name.isEmpty()) {
                groupNameInput.requestFocus();
                return;
            }
            actions.onCreateGroup(name, new ArrayList<>(selected));
            modals.closeLayer(layerRef[0]);
        });
        layerRef[0] = modals.showDialog("Tạo nhóm", body, footer, 460, 620);
        javafx.application.Platform.runLater(groupNameInput::requestFocus);
    }

    public static void openShowMembersModal(ModalSupport modals, AppState state, ZChatNetworkClient net,
                                              String groupId, Actions actions) {
        GroupInfo g = state.groups.get(groupId);
        if (g == null) return;
        boolean isOwner = Objects.equals(g.createdBy, state.username);
        List<String> members = new ArrayList<>(g.members);
        members.sort((a, b) -> {
            if (Objects.equals(a, g.createdBy)) return -1;
            if (Objects.equals(b, g.createdBy)) return 1;
            if (Objects.equals(a, state.username)) return -1;
            if (Objects.equals(b, state.username)) return 1;
            return a.compareToIgnoreCase(b);
        });

        VBox body = new VBox(10);
        body.setPadding(new Insets(16, 20, 16, 20));
        HBox searchWrap = buildSearchField("Tìm thành viên trong nhóm...");
        TextField searchTf = (TextField) searchWrap.getChildren().get(1);

        VBox rowsBox = new VBox(4);
        ScrollPane scroll = new ScrollPane(rowsBox);
        scroll.setFitToWidth(true);
        scroll.setPrefHeight(330);

        final StackPane[] layerRef = new StackPane[1];
        Runnable rebuild = () -> {
            rowsBox.getChildren().clear();
            String q = Objects.toString(searchTf.getText(), "").trim().toLowerCase(Locale.ROOT);
            for (String u : members) {
                if (!q.isEmpty() && !u.toLowerCase(Locale.ROOT).contains(q)) continue;
                boolean isMemberOwner = Objects.equals(u, g.createdBy);
                boolean isMe = Objects.equals(u, state.username);
                boolean online = isMe || state.isOnline(u);
                String statusText = isMe ? "● Bạn"
                        : Models.formatPresenceStatus(u, online, state.lastSeenMap.get(u));

                HBox row = new HBox(11);
                row.setAlignment(Pos.CENTER_LEFT);
                row.setPadding(new Insets(8, 10, 8, 10));
                row.setStyle("-fx-border-color: #f1f3f7; -fx-border-width: 0 0 1px 0;");

                Node av = ZaloIcons.createUserAvatar(u, 38, state, net, !isMemberOwner, isMemberOwner);
                VBox info = new VBox(2);
                HBox.setHgrow(info, Priority.ALWAYS);
                HBox nameLine = new HBox(6);
                nameLine.setAlignment(Pos.CENTER_LEFT);
                Label nLbl = new Label(u);
                nLbl.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: #172033;");
                nameLine.getChildren().add(nLbl);
                if (isMemberOwner) {
                    Label ownerTag = new Label("Trưởng nhóm");
                    ownerTag.setStyle("-fx-font-size: 11px; -fx-font-weight: 700; -fx-text-fill: #b76e00; -fx-background-color: #fff4db; -fx-border-color: #ffe09e; -fx-border-radius: 10px; -fx-background-radius: 10px; -fx-padding: 1px 7px;");
                    nameLine.getChildren().add(ownerTag);
                }
                Label sLbl = new Label(statusText);
                sLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: " + (online ? "#2ecc71;" : "#8893a4;"));
                info.getChildren().addAll(nameLine, sLbl);

                HBox btns = new HBox(5);
                btns.setAlignment(Pos.CENTER_RIGHT);
                if (!isMe) {
                    Button chatB = new Button("Nhắn tin");
                    chatB.getStyleClass().add("gm-btn");
                    chatB.setOnAction(e -> { modals.closeLayer(layerRef[0]); actions.onStartChat(u); });
                    btns.getChildren().add(chatB);
                }
                Button profB = new Button("Hồ sơ");
                profB.getStyleClass().add("gm-btn");
                profB.setOnAction(e -> { modals.closeLayer(layerRef[0]); actions.onOpenProfile(u); });
                btns.getChildren().add(profB);

                if (isOwner && !isMe) {
                    Button trB = new Button("Nhượng quyền");
                    trB.getStyleClass().add("gm-btn");
                    trB.setStyle("-fx-text-fill: #0054cc; -fx-border-color: #bfd8ff; -fx-background-color: #f4f8ff;");
                    trB.setOnAction(e -> {
                        modals.closeLayer(layerRef[0]);
                        openTransferOwnerConfirmModal(modals, state, net, groupId, u, false, actions);
                    });
                    Button kickB = new Button("Xóa");
                    kickB.getStyleClass().add("gm-btn-danger");
                    kickB.setOnAction(e -> {
                        if (ModalSupport.confirm("Xóa thành viên", "Bạn có chắc chắn muốn xóa " + u + " khỏi nhóm không?")) {
                            actions.onKickGroupMember(groupId, u);
                            modals.closeLayer(layerRef[0]);
                        }
                    });
                    btns.getChildren().addAll(trB, kickB);
                }
                row.getChildren().addAll(av, info, btns);
                rowsBox.getChildren().add(row);
            }
        };
        searchTf.textProperty().addListener((o, a, b) -> rebuild.run());
        rebuild.run();

        body.getChildren().addAll(searchWrap, scroll);

        HBox footer = new HBox(10);
        Button addBtn = new Button("+ Thêm thành viên");
        addBtn.getStyleClass().add("btn-primary");
        addBtn.setOnAction(e -> {
            modals.closeLayer(layerRef[0]);
            openAddMemberModal(modals, state, net, groupId, actions);
        });
        Button closeBtn = new Button("Đóng");
        closeBtn.getStyleClass().add("btn-cancel");
        closeBtn.setOnAction(e -> modals.closeLayer(layerRef[0]));
        footer.getChildren().addAll(addBtn, closeBtn);

        layerRef[0] = modals.showDialog("Thành viên nhóm · " + g.name + " (" + members.size() + ")", body, footer, 540, 560);
    }

    public static void openAddMemberModal(ModalSupport modals, AppState state, ZChatNetworkClient net,
                                            String groupId, Actions actions) {
        GroupInfo g = state.groups.get(groupId);
        if (g == null) return;
        if (!Objects.equals(g.createdBy, state.username) && g.getSetting("requireApproval", false)) {
            actions.onToast("Nhóm đang bật chế độ phê duyệt thành viên mới — chỉ trưởng nhóm được thêm.", "error");
            return;
        }
        Set<String> currentMembers = new HashSet<>(g.members);
        List<FriendInfo> allFriends = state.friends;
        if (allFriends.isEmpty()) {
            Label empty = new Label("Bạn chưa có bạn bè nào để thêm vào nhóm.");
            empty.setStyle("-fx-padding: 28px; -fx-text-fill: #758398;");
            Button closeBtn = new Button("Đóng");
            closeBtn.getStyleClass().add("btn-cancel");
            final StackPane[] lr = new StackPane[1];
            closeBtn.setOnAction(e -> modals.closeLayer(lr[0]));
            lr[0] = modals.showDialog("Thêm thành viên vào nhóm", empty, closeBtn, 440, 320);
            return;
        }

        VBox body = new VBox(10);
        body.setPadding(new Insets(16, 20, 16, 20));
        HBox searchWrap = buildSearchField("Nhập tên để tìm bạn bè...");
        TextField searchTf = (TextField) searchWrap.getChildren().get(1);

        FlowPane chipsPane = new FlowPane(6, 6);
        chipsPane.setPadding(new Insets(8, 10, 8, 10));
        chipsPane.setStyle("-fx-background-color: #f5f8fd; -fx-border-color: #e1eaf7; -fx-border-radius: 8px; -fx-background-radius: 8px;");
        chipsPane.setVisible(false);
        chipsPane.setManaged(false);

        VBox listBox = new VBox(2);
        listBox.setStyle("-fx-border-color: #dfe4ec; -fx-border-radius: 8px; -fx-padding: 4px;");
        ScrollPane scroll = new ScrollPane(listBox);
        scroll.setFitToWidth(true);
        scroll.setPrefHeight(270);

        Set<String> selected = new LinkedHashSet<>();
        Button submitBtn = new Button("Xác nhận");
        submitBtn.getStyleClass().add("btn-primary");

        Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            submitBtn.setText(selected.isEmpty() ? "Xác nhận" : "Xác nhận (" + selected.size() + ")");
            chipsPane.getChildren().clear();
            if (selected.isEmpty()) {
                chipsPane.setVisible(false);
                chipsPane.setManaged(false);
            } else {
                chipsPane.setVisible(true);
                chipsPane.setManaged(true);
                Label cnt = new Label("Đã chọn (" + selected.size() + "):");
                cnt.setStyle("-fx-font-size: 11px; -fx-font-weight: 700; -fx-text-fill: #52627a;");
                chipsPane.getChildren().add(cnt);
                for (String u : selected) {
                    chipsPane.getChildren().add(buildChip(u, () -> {
                        selected.remove(u);
                        rebuild[0].run();
                    }));
                }
            }

            listBox.getChildren().clear();
            String q = Objects.toString(searchTf.getText(), "").trim().toLowerCase(Locale.ROOT);
            for (FriendInfo f : allFriends) {
                if (!q.isEmpty() && !f.username.toLowerCase(Locale.ROOT).contains(q)) continue;
                boolean already = currentMembers.contains(f.username);
                boolean online = f.online || state.isOnline(f.username);
                String status = Models.formatPresenceStatus(f.username, online, state.lastSeenMap.getOrDefault(f.username, f.lastSeen));
                listBox.getChildren().add(buildCheckRow(f.username, selected.contains(f.username), already, status, state, net, () -> {
                    if (already) return;
                    if (selected.contains(f.username)) selected.remove(f.username);
                    else selected.add(f.username);
                    rebuild[0].run();
                }));
            }
        };
        searchTf.textProperty().addListener((o, a, b) -> rebuild[0].run());
        rebuild[0].run();

        body.getChildren().addAll(searchWrap, chipsPane, scroll);

        HBox footer = new HBox(10);
        Button cancelBtn = new Button("Hủy");
        cancelBtn.getStyleClass().add("btn-cancel");
        footer.getChildren().addAll(cancelBtn, submitBtn);

        final StackPane[] lr = new StackPane[1];
        cancelBtn.setOnAction(e -> modals.closeLayer(lr[0]));
        submitBtn.setOnAction(e -> {
            if (selected.isEmpty()) {
                actions.onToast("Vui lòng chọn ít nhất một người bạn để thêm.", "error");
                return;
            }
            actions.onAddGroupMembers(groupId, new ArrayList<>(selected));
            modals.closeLayer(lr[0]);
        });
        lr[0] = modals.showDialog("Thêm thành viên · " + g.name, body, footer, 480, 580);
    }

    public static void openTransferOwnerModal(ModalSupport modals, AppState state, ZChatNetworkClient net,
                                                String groupId, boolean leaveAfter, Actions actions) {
        GroupInfo g = state.groups.get(groupId);
        if (g == null) return;
        if (!Objects.equals(g.createdBy, state.username)) {
            actions.onToast("Chỉ trưởng nhóm mới có quyền chuyển quyền quản trị.", "error");
            return;
        }
        List<String> others = g.members.stream().filter(u -> !Objects.equals(u, state.username)).toList();
        if (others.isEmpty()) {
            Label empty = new Label("Nhóm chưa có thành viên nào khác để nhượng quyền.");
            empty.setStyle("-fx-padding: 24px; -fx-text-fill: #758398;");
            Button closeBtn = new Button("Đóng");
            closeBtn.getStyleClass().add("btn-cancel");
            final StackPane[] lr = new StackPane[1];
            closeBtn.setOnAction(e -> modals.closeLayer(lr[0]));
            lr[0] = modals.showDialog("Chuyển quyền trưởng nhóm", empty, closeBtn, 440, 300);
            return;
        }

        VBox body = new VBox(10);
        body.setPadding(new Insets(16, 20, 16, 20));
        Label sub = new Label(leaveAfter
                ? "Bạn đang là Trưởng nhóm. Hãy chọn một thành viên nhận quyền quản trị để có thể rời nhóm:"
                : "Chọn một thành viên trong nhóm để nhận quyền Trưởng nhóm:");
        sub.setWrapText(true);
        sub.setStyle("-fx-font-size: 13px; -fx-text-fill: #536176;");

        HBox searchWrap = buildSearchField("Tìm thành viên...");
        TextField searchTf = (TextField) searchWrap.getChildren().get(1);

        ToggleGroup tg = new ToggleGroup();
        VBox listBox = new VBox(4);
        listBox.setPadding(new Insets(6));
        listBox.setStyle("-fx-border-color: #dfe4ec; -fx-border-radius: 10px;");
        ScrollPane scroll = new ScrollPane(listBox);
        scroll.setFitToWidth(true);
        scroll.setPrefHeight(260);

        final String[] selectedUser = {others.get(0)};
        Runnable rebuild = () -> {
            listBox.getChildren().clear();
            String q = Objects.toString(searchTf.getText(), "").trim().toLowerCase(Locale.ROOT);
            for (String u : others) {
                if (!q.isEmpty() && !u.toLowerCase(Locale.ROOT).contains(q)) continue;
                boolean isSel = u.equals(selectedUser[0]);
                HBox row = new HBox(11);
                row.setAlignment(Pos.CENTER_LEFT);
                row.setPadding(new Insets(9, 12, 9, 12));
                row.setStyle(isSel
                        ? "-fx-background-color: #e8f2ff; -fx-border-color: #7fb4ff; -fx-border-radius: 9px; -fx-background-radius: 9px; -fx-cursor: hand;"
                        : "-fx-background-color: #ffffff; -fx-border-color: transparent; -fx-border-radius: 9px; -fx-background-radius: 9px; -fx-cursor: hand;");
                RadioButton rb = new RadioButton();
                rb.setToggleGroup(tg);
                rb.setSelected(isSel);
                Node av = ZaloIcons.createUserAvatar(u, 38, state, net, false, false);
                VBox info = new VBox(2);
                Label nLbl = new Label(u);
                nLbl.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: #172033;");
                boolean online = state.isOnline(u);
                Label sLbl = new Label(Models.formatPresenceStatus(u, online, state.lastSeenMap.get(u)));
                sLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: " + (online ? "#2ecc71;" : "#8893a4;"));
                info.getChildren().addAll(nLbl, sLbl);
                row.getChildren().addAll(rb, av, info);
                Runnable pick = () -> {
                    selectedUser[0] = u;
                    rb.setSelected(true);
                };
                row.setOnMouseClicked(e -> { pick.run(); });
                rb.setOnAction(e -> pick.run());
                listBox.getChildren().add(row);
            }
        };
        searchTf.textProperty().addListener((o, a, b) -> rebuild.run());
        rebuild.run();

        body.getChildren().addAll(sub, searchWrap, scroll);

        HBox footer = new HBox(10);
        Button cancel = new Button("Hủy");
        cancel.getStyleClass().add("btn-cancel");
        Button next = new Button("Tiếp tục");
        next.getStyleClass().add("btn-primary");
        footer.getChildren().addAll(cancel, next);

        final StackPane[] lr = new StackPane[1];
        cancel.setOnAction(e -> modals.closeLayer(lr[0]));
        next.setOnAction(e -> {
            modals.closeLayer(lr[0]);
            openTransferOwnerConfirmModal(modals, state, net, groupId, selectedUser[0], leaveAfter, actions);
        });
        lr[0] = modals.showDialog(leaveAfter ? "Chọn trưởng nhóm mới trước khi rời nhóm" : "Chuyển quyền trưởng nhóm",
                body, footer, 500, 540);
    }

    public static void openTransferOwnerConfirmModal(ModalSupport modals, AppState state, ZChatNetworkClient net,
                                                       String groupId, String targetUser, boolean leaveAfter, Actions actions) {
        GroupInfo g = state.groups.get(groupId);
        if (g == null) return;

        VBox body = new VBox(12);
        body.setAlignment(Pos.CENTER);
        body.setPadding(new Insets(18, 22, 18, 22));
        Node av = ZaloIcons.createUserAvatar(targetUser, 60, state, net, false, false);
        Label ask = new Label("Nhượng quyền Trưởng nhóm \"" + g.name + "\" cho " + targetUser + "?");
        ask.setWrapText(true);
        ask.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: #172033; -fx-text-alignment: center;");

        Label warn = new Label(leaveAfter
                ? "• " + targetUser + " sẽ trở thành Trưởng nhóm mới của \"" + g.name + "\".\n• Bạn sẽ rời khỏi nhóm ngay sau khi chuyển quyền."
                : "• " + targetUser + " sẽ có toàn quyền quản lý thành viên, thu hồi tin nhắn và giải tán nhóm.\n• Bạn sẽ trở thành thành viên thường của nhóm.");
        warn.setWrapText(true);
        warn.setMaxWidth(Double.MAX_VALUE);
        warn.setStyle("-fx-padding: 10px 12px; -fx-background-color: #fff8e6; -fx-border-color: #ffe09e; -fx-border-radius: 9px; -fx-background-radius: 9px; -fx-text-fill: #7a4f00; -fx-font-size: 12px;");

        body.getChildren().addAll(av, ask, warn);

        HBox footer = new HBox(10);
        Button backBtn = new Button("Quay lại");
        backBtn.getStyleClass().add("btn-cancel");
        Button confirmBtn = new Button(leaveAfter ? "Chuyển quyền & Rời nhóm" : "Xác nhận nhượng quyền");
        confirmBtn.getStyleClass().add(leaveAfter ? "btn-danger" : "btn-primary");
        footer.getChildren().addAll(backBtn, confirmBtn);

        final StackPane[] lr = new StackPane[1];
        backBtn.setOnAction(e -> {
            modals.closeLayer(lr[0]);
            openTransferOwnerModal(modals, state, net, groupId, leaveAfter, actions);
        });
        confirmBtn.setOnAction(e -> {
            actions.onTransferGroupOwner(groupId, targetUser, leaveAfter);
            modals.closeLayer(lr[0]);
        });
        lr[0] = modals.showDialog(leaveAfter ? "Xác nhận chuyển quyền & rời nhóm" : "Xác nhận nhượng quyền trưởng nhóm",
                body, footer, 470, 420);
    }

    public static void openEditGroupInfoModal(ModalSupport modals, AppState state, ZChatNetworkClient net,
                                                String groupId, Actions actions) {
        GroupInfo g = state.groups.get(groupId);
        if (g == null) return;
        if (!Objects.equals(g.createdBy, state.username) && !g.getSetting("allowEditInfo", true)) {
            actions.onToast("Chỉ trưởng nhóm mới được thay đổi tên & ảnh đại diện nhóm.", "error");
            return;
        }

        VBox body = new VBox(12);
        body.setPadding(new Insets(18, 22, 18, 22));

        StackPane avBox = new StackPane(ZaloIcons.createGroupAvatar(g, 76, net));
        avBox.setAlignment(Pos.CENTER);

        HBox avBtns = new HBox(8);
        avBtns.setAlignment(Pos.CENTER);
        Button pickAvBtn = new Button("Chọn ảnh đại diện mới");
        pickAvBtn.getStyleClass().add("gm-btn");
        final StackPane[] lr = new StackPane[1];

        pickAvBtn.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("Chọn ảnh đại diện nhóm");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Ảnh", "*.png", "*.jpg", "*.jpeg", "*.gif", "*.webp"));
            File f = fc.showOpenDialog(avBox.getScene().getWindow());
            if (f != null) {
                actions.onUploadGroupAvatar(groupId, f, () ->
                        avBox.getChildren().setAll(ZaloIcons.createGroupAvatar(state.groups.get(groupId), 76, net)));
            }
        });
        avBtns.getChildren().add(pickAvBtn);
        if (g.avatarPath != null && !g.avatarPath.isBlank()) {
            Button clearAv = new Button("Xóa ảnh nhóm");
            clearAv.getStyleClass().add("gm-btn-danger");
            clearAv.setOnAction(e -> {
                if (ModalSupport.confirm("Xóa ảnh nhóm", "Xóa ảnh đại diện hiện tại của nhóm?")) {
                    actions.onClearGroupAvatar(groupId);
                    modals.closeLayer(lr[0]);
                }
            });
            avBtns.getChildren().add(clearAv);
        }

        Label nameLbl = new Label("TÊN NHÓM");
        nameLbl.getStyleClass().add("form-label");
        TextField nameTf = new TextField(Objects.toString(g.name, ""));
        nameTf.getStyleClass().add("z-input");

        body.getChildren().addAll(avBox, avBtns, nameLbl, nameTf);

        HBox footer = new HBox(10);
        Button cancel = new Button("Hủy");
        cancel.getStyleClass().add("btn-cancel");
        Button save = new Button("Lưu thay đổi");
        save.getStyleClass().add("btn-primary");
        footer.getChildren().addAll(cancel, save);

        cancel.setOnAction(e -> modals.closeLayer(lr[0]));
        save.setOnAction(e -> {
            String nextName = nameTf.getText().trim();
            if (nextName.isEmpty()) {
                actions.onToast("Tên nhóm không được để trống.", "error");
                return;
            }
            if (!nextName.equals(g.name)) actions.onRenameGroup(groupId, nextName);
            modals.closeLayer(lr[0]);
        });
        lr[0] = modals.showDialog("Đổi tên & Ảnh đại diện nhóm", body, footer, 450, 460);
    }

    private static HBox buildSearchField(String placeholder) {
        HBox wrap = new HBox(8);
        wrap.setAlignment(Pos.CENTER_LEFT);
        wrap.setStyle("-fx-background-color: #f8fafd; -fx-border-color: #d7dfec; -fx-border-radius: 18px; -fx-background-radius: 18px; -fx-padding: 4px 12px;");
        TextField tf = new TextField();
        tf.setPromptText(placeholder);
        tf.getStyleClass().add("search-field-input");
        HBox.setHgrow(tf, Priority.ALWAYS);
        wrap.getChildren().addAll(ZaloIcons.strokeIcon(ZaloIcons.P_SEARCH, 15, Color.web("#758398"), 2.0), tf);
        return wrap;
    }

    private static HBox buildChip(String username, Runnable onRemove) {
        HBox chip = new HBox(6);
        chip.setAlignment(Pos.CENTER);
        chip.setPadding(new Insets(3, 8, 3, 8));
        chip.setStyle("-fx-background-color: #e5efff; -fx-background-radius: 14px;");
        Label l = new Label(username);
        l.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: #0054cc;");
        Button x = new Button("×");
        x.setStyle("-fx-background-color: transparent; -fx-text-fill: #0054cc; -fx-font-weight: 700; -fx-padding: 0 2px; -fx-cursor: hand;");
        x.setOnAction(e -> onRemove.run());
        chip.getChildren().addAll(l, x);
        return chip;
    }

    private static HBox buildCheckRow(String username, boolean selected, boolean alreadyIn, String subText,
                                      AppState state, ZChatNetworkClient net, Runnable onToggle) {
        HBox row = new HBox(10);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(8, 12, 8, 12));
        row.setStyle(alreadyIn
                ? "-fx-background-color: #f7f8fa; -fx-opacity: 0.6;"
                : (selected ? "-fx-background-color: #e8f3ff; -fx-background-radius: 6px; -fx-cursor: hand;"
                            : "-fx-background-color: #ffffff; -fx-cursor: hand;"));

        Label chk = new Label(selected || alreadyIn ? "✓" : "");
        chk.setMinSize(20, 20);
        chk.setMaxSize(20, 20);
        chk.setAlignment(Pos.CENTER);
        chk.setStyle(selected || alreadyIn
                ? "-fx-background-color: #0068ff; -fx-border-color: #0068ff; -fx-border-radius: 4px; -fx-background-radius: 4px; -fx-text-fill: #fff; -fx-font-size: 12px;"
                : "-fx-background-color: #fff; -fx-border-color: #dfe1e7; -fx-border-width: 1.5px; -fx-border-radius: 4px;");

        Node av = ZaloIcons.createUserAvatar(username, 32, state, net, false, false);
        VBox info = new VBox(1);
        HBox.setHgrow(info, Priority.ALWAYS);
        Label uLbl = new Label(username);
        uLbl.setStyle("-fx-font-size: 14px; -fx-font-weight: 600; -fx-text-fill: #081c36;");
        info.getChildren().add(uLbl);
        if (subText != null && !subText.isEmpty()) {
            Label sLbl = new Label(subText);
            sLbl.setStyle("-fx-font-size: 11px; -fx-text-fill: #8893a4;");
            info.getChildren().add(sLbl);
        }
        row.getChildren().addAll(chk, av, info);
        if (alreadyIn) {
            Label tag = new Label("Đã tham gia");
            tag.setStyle("-fx-font-size: 11px; -fx-text-fill: #758398; -fx-background-color: #eef0f4; -fx-background-radius: 10px; -fx-padding: 2px 8px;");
            row.getChildren().add(tag);
        } else {
            row.setOnMouseClicked(e -> onToggle.run());
        }
        return row;
    }
}
