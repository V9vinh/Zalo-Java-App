package desktop.ui;

import desktop.net.ZChatNetworkClient;
import desktop.state.AppState;
import desktop.state.Models;
import desktop.state.Models.FriendInfo;
import desktop.state.Models.FriendRequestInfo;
import desktop.state.Models.GroupInfo;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;

import java.util.*;

/**
 * Màn hình Danh bạ bên phải (#contacts-main-view):
 * - Danh sách bạn bè (lọc, sắp xếp A-Z / Z-A, gom nhóm theo chữ cái đầu)
 * - Danh sách nhóm và cộng đồng
 * - Lời mời kết bạn
 */
public class ContactsMainView extends VBox {
    private final AppState state;
    private final ZChatNetworkClient net;
    private final Actions actions;

    private final StackPane headerIconWrap = new StackPane();
    private final Label headerTitle = new Label("Danh sách bạn bè");
    private final ScrollPane scrollPane = new ScrollPane();
    private final VBox body = new VBox(14);

    public interface Actions {
        void onStartChat(String username);
        void onSelectGroup(String groupId);
        void onOpenProfile(String username);
        void onConfirmUnfriend(String username);
        void onAcceptFriendRequest(String requestId, String sender);
        void onRejectFriendRequest(String requestId, String sender);
    }

    public ContactsMainView(AppState state, ZChatNetworkClient net, Actions actions) {
        this.state = state;
        this.net = net;
        this.actions = actions;

        getStyleClass().add("contacts-main");
        HBox.setHgrow(this, Priority.ALWAYS);

        HBox hdr = new HBox(12);
        hdr.setAlignment(Pos.CENTER_LEFT);
        hdr.setMinHeight(62);
        hdr.setMaxHeight(62);
        hdr.setPadding(new Insets(0, 20, 0, 20));
        hdr.setStyle("-fx-background-color: #ffffff; -fx-border-color: #dfe3e9; -fx-border-width: 0 0 1px 0;");

        headerTitle.setStyle("-fx-font-size: 16px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
        hdr.getChildren().addAll(headerIconWrap, headerTitle);

        body.setPadding(new Insets(18, 20, 28, 20));
        body.setFillWidth(true);
        scrollPane.setContent(body);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        getChildren().addAll(hdr, scrollPane);
    }

    public void render() {
        String sub = state.contactsSubView == null ? "friends" : state.contactsSubView;
        switch (sub) {
            case "groups" -> {
                headerIconWrap.getChildren().setAll(ZaloIcons.strokeIcon(ZaloIcons.P_USERS, 20, Color.web("#081c36"), 1.9));
                headerTitle.setText("Danh sách nhóm và cộng đồng");
                renderGroups();
            }
            case "requests" -> {
                headerIconWrap.getChildren().setAll(ZaloIcons.strokeIcon(ZaloIcons.P_USER_PLUS, 20, Color.web("#081c36"), 1.9));
                headerTitle.setText("Lời mời kết bạn");
                renderRequests();
            }
            default -> {
                headerIconWrap.getChildren().setAll(ZaloIcons.strokeIcon(ZaloIcons.P_USER, 20, Color.web("#081c36"), 1.9));
                headerTitle.setText("Danh sách bạn bè");
                renderFriends();
            }
        }
    }

    private void renderFriends() {
        body.getChildren().clear();
        Label countLbl = new Label("Bạn bè (" + state.friends.size() + ")");
        countLbl.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: #081c36;");

        VBox card = new VBox();
        card.getStyleClass().add("contacts-card");

        VBox listWrap = new VBox();
        HBox toolbar = buildToolbar("Tìm bạn", () -> populateFriendRows(listWrap));
        populateFriendRows(listWrap);

        card.getChildren().addAll(toolbar, listWrap);
        body.getChildren().addAll(countLbl, card);
    }

    private void populateFriendRows(VBox listWrap) {
        listWrap.getChildren().clear();
        String q = Objects.toString(state.contactsSearch, "").trim().toLowerCase(Locale.ROOT);
        List<FriendInfo> friends = state.friends.stream()
                .filter(f -> q.isEmpty() || f.username.toLowerCase(Locale.ROOT).contains(q))
                .sorted((a, b) -> "za".equals(state.contactsSort)
                        ? b.username.compareToIgnoreCase(a.username)
                        : a.username.compareToIgnoreCase(b.username))
                .toList();

        if (friends.isEmpty()) {
            listWrap.getChildren().add(emptyStateBox(ZaloIcons.P_USER,
                    q.isEmpty() ? "Bạn chưa có bạn bè nào" : "Không tìm thấy bạn bè phù hợp", null));
            return;
        }

        Map<String, List<FriendInfo>> grouped = new LinkedHashMap<>();
        for (FriendInfo f : friends) {
            String letter = Models.getInitials(f.username);
            grouped.computeIfAbsent(letter, k -> new ArrayList<>()).add(f);
        }

        for (Map.Entry<String, List<FriendInfo>> entry : grouped.entrySet()) {
            Label alpha = new Label(entry.getKey());
            alpha.setStyle("-fx-padding: 12px 18px 6px 18px; -fx-font-size: 13px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
            listWrap.getChildren().add(alpha);

            for (FriendInfo f : entry.getValue()) {
                boolean online = f.online || state.isOnline(f.username);
                HBox row = new HBox(12);
                row.getStyleClass().add("contacts-row");
                row.setAlignment(Pos.CENTER_LEFT);

                Node av = ZaloIcons.createUserAvatar(f.username, 42, state, net, true, false);
                VBox info = new VBox(2);
                HBox.setHgrow(info, Priority.ALWAYS);
                Label nameLbl = new Label(f.username);
                nameLbl.setStyle("-fx-font-size: 14.5px; -fx-font-weight: 600; -fx-text-fill: #081c36;");
                String lastSeen = state.lastSeenMap.getOrDefault(f.username, f.lastSeen);
                Label subLbl = new Label(Models.formatPresenceStatus(f.username, online, lastSeen));
                subLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: " + (online ? "#1f9d55;" : "#758398;"));
                info.getChildren().addAll(nameLbl, subLbl);

                Button profileBtn = new Button("Hồ sơ");
                profileBtn.getStyleClass().add("gm-btn");
                profileBtn.setOnAction(e -> actions.onOpenProfile(f.username));

                Button unfriendBtn = new Button("Hủy kết bạn");
                unfriendBtn.getStyleClass().add("gm-btn-danger");
                unfriendBtn.setOnAction(e -> actions.onConfirmUnfriend(f.username));

                HBox actBox = new HBox(6, profileBtn, unfriendBtn);
                actBox.setAlignment(Pos.CENTER_RIGHT);

                row.getChildren().addAll(av, info, actBox);
                row.setOnMouseClicked(e -> {
                    if (!(e.getTarget() instanceof Button)) actions.onStartChat(f.username);
                });
                listWrap.getChildren().add(row);
            }
        }
    }

    private void renderGroups() {
        body.getChildren().clear();
        Label countLbl = new Label("Nhóm và cộng đồng (" + state.groups.size() + ")");
        countLbl.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: #081c36;");

        VBox card = new VBox();
        card.getStyleClass().add("contacts-card");

        VBox listWrap = new VBox();
        HBox toolbar = buildToolbar("Tìm kiếm...", () -> populateGroupRows(listWrap));
        populateGroupRows(listWrap);

        card.getChildren().addAll(toolbar, listWrap);
        body.getChildren().addAll(countLbl, card);
    }

    private void populateGroupRows(VBox listWrap) {
        listWrap.getChildren().clear();
        String q = Objects.toString(state.contactsSearch, "").trim().toLowerCase(Locale.ROOT);
        List<GroupInfo> list = state.groups.values().stream()
                .filter(g -> q.isEmpty() || Objects.toString(g.name, "").toLowerCase(Locale.ROOT).contains(q))
                .sorted((a, b) -> "za".equals(state.contactsSort)
                        ? Objects.toString(b.name, "").compareToIgnoreCase(Objects.toString(a.name, ""))
                        : Objects.toString(a.name, "").compareToIgnoreCase(Objects.toString(b.name, "")))
                .toList();

        if (list.isEmpty()) {
            listWrap.getChildren().add(emptyStateBox(ZaloIcons.P_USERS,
                    q.isEmpty() ? "Bạn chưa tham gia nhóm nào" : "Không tìm thấy nhóm phù hợp", null));
            return;
        }

        for (GroupInfo g : list) {
            boolean isOwner = Objects.equals(g.createdBy, state.username);
            HBox row = new HBox(12);
            row.getStyleClass().add("contacts-row");
            row.setAlignment(Pos.CENTER_LEFT);

            Node av = ZaloIcons.createGroupAvatar(g, 42, net);
            VBox info = new VBox(2);
            HBox.setHgrow(info, Priority.ALWAYS);

            HBox titleRow = new HBox(6);
            titleRow.setAlignment(Pos.CENTER_LEFT);
            titleRow.getChildren().add(ZaloIcons.strokeIcon(ZaloIcons.P_USERS, 14, Color.web("#758398"), 2.0));
            Label nameLbl = new Label(g.name);
            nameLbl.setStyle("-fx-font-size: 14.5px; -fx-font-weight: 600; -fx-text-fill: #081c36;");
            titleRow.getChildren().add(nameLbl);
            if (isOwner) {
                Label ownerBadge = new Label("Trưởng nhóm");
                ownerBadge.setStyle("-fx-font-size: 11px; -fx-font-weight: 700; -fx-text-fill: #b76e00; -fx-background-color: #fff4db; -fx-border-color: #ffe09e; -fx-border-radius: 10px; -fx-background-radius: 10px; -fx-padding: 1px 8px;");
                titleRow.getChildren().add(ownerBadge);
            }

            Label subLbl = new Label(g.members.size() + " thành viên");
            subLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: #758398;");
            info.getChildren().addAll(titleRow, subLbl);

            Button chatBtn = new Button("Nhắn tin");
            chatBtn.getStyleClass().add("gm-btn");
            chatBtn.setOnAction(e -> actions.onSelectGroup(g.id));

            row.getChildren().addAll(av, info, chatBtn);
            row.setOnMouseClicked(e -> {
                if (!(e.getTarget() instanceof Button)) actions.onSelectGroup(g.id);
            });
            listWrap.getChildren().add(row);
        }
    }

    private void renderRequests() {
        body.getChildren().clear();
        List<FriendRequestInfo> reqs = state.pendingRequests;
        if (reqs.isEmpty()) {
            body.getChildren().add(emptyStateBox(ZaloIcons.P_USER_PLUS,
                    "Không có lời mời kết bạn", "Các lời mời kết bạn mới sẽ hiển thị tại đây"));
            return;
        }
        Label countLbl = new Label("Lời mời kết bạn (" + reqs.size() + ")");
        countLbl.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: #081c36;");

        VBox card = new VBox();
        card.getStyleClass().add("contacts-card");

        for (FriendRequestInfo req : reqs) {
            HBox row = new HBox(12);
            row.getStyleClass().add("contacts-row");
            row.setAlignment(Pos.CENTER_LEFT);
            row.setStyle("-fx-cursor: default;");

            Node av = ZaloIcons.createUserAvatar(req.sender, 44, state, net, false, false);
            VBox info = new VBox(2);
            HBox.setHgrow(info, Priority.ALWAYS);
            Label nameLbl = new Label(req.sender);
            nameLbl.setStyle("-fx-font-size: 14.5px; -fx-font-weight: 600; -fx-text-fill: #081c36;");
            Label subLbl = new Label("Đã gửi lời mời · " + Models.formatTime(req.createdAt));
            subLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: #758398;");
            info.getChildren().addAll(nameLbl, subLbl);

            Button acceptBtn = new Button("Đồng ý");
            acceptBtn.setStyle("-fx-background-color: #0068ff; -fx-text-fill: #fff; -fx-font-size: 12px; -fx-font-weight: 700; -fx-background-radius: 6px; -fx-padding: 6px 14px; -fx-cursor: hand;");
            acceptBtn.setOnAction(e -> actions.onAcceptFriendRequest(req.requestId, req.sender));

            Button rejectBtn = new Button("Từ chối");
            rejectBtn.setStyle("-fx-background-color: #e2e5ea; -fx-text-fill: #52627a; -fx-font-size: 12px; -fx-font-weight: 700; -fx-background-radius: 6px; -fx-padding: 6px 12px; -fx-cursor: hand;");
            rejectBtn.setOnAction(e -> actions.onRejectFriendRequest(req.requestId, req.sender));

            HBox actBox = new HBox(6, acceptBtn, rejectBtn);
            row.getChildren().addAll(av, info, actBox);
            card.getChildren().add(row);
        }
        body.getChildren().addAll(countLbl, card);
    }

    private HBox buildToolbar(String placeholder, Runnable onChange) {
        HBox toolbar = new HBox(10);
        toolbar.setAlignment(Pos.CENTER_LEFT);
        toolbar.setPadding(new Insets(14, 16, 14, 16));
        toolbar.setStyle("-fx-border-color: #eef0f4; -fx-border-width: 0 0 1px 0;");

        HBox searchWrap = new HBox(6);
        searchWrap.setAlignment(Pos.CENTER_LEFT);
        searchWrap.setStyle("-fx-background-color: #ffffff; -fx-border-color: #d9dee6; -fx-border-radius: 6px; -fx-background-radius: 6px; -fx-padding: 0 10px; -fx-min-height: 34px; -fx-max-height: 34px;");
        HBox.setHgrow(searchWrap, Priority.ALWAYS);

        TextField tf = new TextField(state.contactsSearch);
        tf.setPromptText(placeholder);
        tf.getStyleClass().add("search-field-input");
        HBox.setHgrow(tf, Priority.ALWAYS);
        tf.textProperty().addListener((o, a, b) -> {
            state.contactsSearch = b;
            onChange.run();
        });
        searchWrap.getChildren().addAll(ZaloIcons.strokeIcon(ZaloIcons.P_SEARCH, 15, Color.web("#758398"), 2.0), tf);

        ComboBox<String> sortBox = new ComboBox<>();
        sortBox.getItems().addAll("Tên (A-Z)", "Tên (Z-A)");
        sortBox.setValue("za".equals(state.contactsSort) ? "Tên (Z-A)" : "Tên (A-Z)");
        sortBox.setStyle("-fx-background-color: #ffffff; -fx-border-color: #d9dee6; -fx-border-radius: 6px; -fx-font-size: 13px;");
        sortBox.setOnAction(e -> {
            state.contactsSort = "Tên (Z-A)".equals(sortBox.getValue()) ? "za" : "az";
            onChange.run();
        });

        toolbar.getChildren().addAll(searchWrap, sortBox);
        return toolbar;
    }

    private VBox emptyStateBox(String iconPath, String title, String sub) {
        VBox box = new VBox(8);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(46, 20, 46, 20));
        box.getChildren().add(ZaloIcons.strokeIcon(iconPath, 44, Color.web("#b5becd"), 1.6));
        Label t = new Label(title);
        t.setStyle("-fx-font-size: 14px; -fx-font-weight: 600; -fx-text-fill: #081c36;");
        box.getChildren().add(t);
        if (sub != null) {
            Label s = new Label(sub);
            s.setStyle("-fx-font-size: 13px; -fx-text-fill: #758398;");
            box.getChildren().add(s);
        }
        return box;
    }
}
