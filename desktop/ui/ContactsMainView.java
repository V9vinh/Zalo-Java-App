package desktop.ui;

import desktop.net.ZChatNetworkClient;
import desktop.state.AppState;
import desktop.state.ClientPreferencesStore;
import desktop.state.Models;
import desktop.state.Models.FriendInfo;
import desktop.state.Models.FriendRequestInfo;
import desktop.state.Models.GroupInfo;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Popup;

import java.util.*;

/**
 * Màn hình Danh bạ bên phải (#contacts-main-view) chuẩn giao diện Zalo PC:
 * - Danh sách bạn bè (lọc, sắp xếp Tên A-Z / Z-A, phân loại, gom nhóm chữ cái, menu ...)
 * - Danh sách nhóm và cộng đồng
 * - Lời mời kết bạn
 */
public class ContactsMainView extends VBox {
    public static final List<String> FRIEND_CATEGORIES = List.of("Khách hàng", "Gia đình", "Công việc", "Bạn bè");

    private final AppState state;
    private final ZChatNetworkClient net;
    private final ClientPreferencesStore prefs;
    private final Actions actions;

    private final StackPane headerIconWrap = new StackPane();
    private final Label headerTitle = new Label("Danh sách bạn bè");
    private final ScrollPane scrollPane = new ScrollPane();
    private final VBox body = new VBox(14);
    private final Popup activeRowPopup = new Popup();
    private final Popup activeSubPopup = new Popup();
    private final Popup activeDropdownPopup = new Popup();
    private String contactsFilter = "Tất cả";

    public interface Actions {
        void onStartChat(String username);
        void onSelectGroup(String groupId);
        void onOpenProfile(String username);
        void onConfirmUnfriend(String username);
        void onToggleBlockUser(String username, boolean currentlyBlocked);
        void onAcceptFriendRequest(String requestId, String sender);
        void onRejectFriendRequest(String requestId, String sender);
    }

    public ContactsMainView(AppState state, ZChatNetworkClient net, ClientPreferencesStore prefs, Actions actions) {
        this.state = state;
        this.net = net;
        this.prefs = prefs;
        this.actions = actions;

        activeRowPopup.setAutoHide(true);
        activeSubPopup.setAutoHide(true);
        activeDropdownPopup.setAutoHide(true);
        activeRowPopup.setOnHidden(e -> activeSubPopup.hide());

        getStyleClass().add("contacts-main");
        HBox.setHgrow(this, Priority.ALWAYS);

        HBox hdr = new HBox(12);
        hdr.setAlignment(Pos.CENTER_LEFT);
        hdr.setMinHeight(68);
        hdr.setMaxHeight(68);
        hdr.setPadding(new Insets(0, 20, 0, 20));
        hdr.setStyle("-fx-background-color: #FFFFFF; -fx-border-color: #D6DBE1; -fx-border-width: 0 0 1px 0;");

        headerTitle.setStyle("-fx-font-size: 16px; -fx-font-weight: 700; -fx-text-fill: #191B24;");
        hdr.getChildren().addAll(headerIconWrap, headerTitle);

        body.setPadding(new Insets(16, 20, 28, 20));
        body.setFillWidth(true);
        scrollPane.setContent(body);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scrollPane.setStyle("-fx-background-color: #F4F5F7; -fx-background: #F4F5F7;");
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        getChildren().addAll(hdr, scrollPane);
    }

    public void setCompact(boolean compact) {
        body.setPadding(compact ? new Insets(12, 12, 20, 12) : new Insets(16, 20, 28, 20));
    }

    public void render() {
        String sub = state.contactsSubView == null ? "friends" : state.contactsSubView;
        switch (sub) {
            case "groups" -> {
                headerIconWrap.getChildren().setAll(ZaloIcons.strokeIcon(ZaloIcons.P_USERS, 20, Color.web("#191B24"), 1.9));
                headerTitle.setText("Danh sách nhóm và cộng đồng");
                renderGroups();
            }
            case "requests" -> {
                headerIconWrap.getChildren().setAll(ZaloIcons.strokeIcon(ZaloIcons.P_USER_PLUS, 20, Color.web("#191B24"), 1.9));
                headerTitle.setText("Lời mời kết bạn");
                renderRequests();
            }
            default -> {
                headerIconWrap.getChildren().setAll(ZaloIcons.strokeIcon(ZaloIcons.P_USER, 20, Color.web("#191B24"), 1.9));
                headerTitle.setText("Danh sách bạn bè");
                renderFriends();
            }
        }
    }

    private void renderFriends() {
        body.getChildren().clear();
        Label countLbl = new Label("Bạn bè (" + state.friends.size() + ")");
        countLbl.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-text-fill: #191B24;");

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
                .filter(f -> {
                    String disp = displayFriendName(f.username);
                    boolean matchQuery = q.isEmpty()
                            || f.username.toLowerCase(Locale.ROOT).contains(q)
                            || disp.toLowerCase(Locale.ROOT).contains(q);
                    if (!matchQuery) return false;
                    if ("Tất cả".equals(contactsFilter)) return true;
                    if ("Trực tuyến".equals(contactsFilter)) return f.online || state.isOnline(f.username);
                    return contactsFilter.equals(prefs.getFriendCategory(state.username, f.username));
                })
                .sorted((a, b) -> {
                    String da = displayFriendName(a.username);
                    String db = displayFriendName(b.username);
                    return "za".equals(state.contactsSort)
                            ? db.compareToIgnoreCase(da)
                            : da.compareToIgnoreCase(db);
                })
                .toList();

        if (friends.isEmpty()) {
            listWrap.getChildren().add(emptyStateBox(ZaloIcons.P_USER,
                    q.isEmpty() ? "Bạn chưa có bạn bè nào" : "Không tìm thấy bạn bè phù hợp", null));
            return;
        }

        Map<String, List<FriendInfo>> grouped = new LinkedHashMap<>();
        for (FriendInfo f : friends) {
            String letter = Models.getInitials(displayFriendName(f.username));
            grouped.computeIfAbsent(letter, k -> new ArrayList<>()).add(f);
        }

        for (Map.Entry<String, List<FriendInfo>> entry : grouped.entrySet()) {
            Label alpha = new Label(entry.getKey());
            alpha.setStyle("-fx-padding: 14px 20px 6px 20px; -fx-font-size: 13.5px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
            listWrap.getChildren().add(alpha);

            for (FriendInfo f : entry.getValue()) {
                String displayName = displayFriendName(f.username);
                String cat = prefs.getFriendCategory(state.username, f.username);

                HBox row = new HBox(12);
                row.getStyleClass().add("contacts-row");
                row.setAlignment(Pos.CENTER_LEFT);

                Node av = ZaloIcons.createUserAvatar(f.username, 42, state, net, true, false);

                HBox nameRow = new HBox(8);
                nameRow.setAlignment(Pos.CENTER_LEFT);
                HBox.setHgrow(nameRow, Priority.ALWAYS);

                Label nameLbl = new Label(displayName);
                nameLbl.setStyle("-fx-font-size: 14.5px; -fx-font-weight: 600; -fx-text-fill: #081c36;");
                nameRow.getChildren().add(nameLbl);

                if (!displayName.equals(f.username)) {
                    Label rawLbl = new Label("(" + f.username + ")");
                    rawLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: #758398;");
                    nameRow.getChildren().add(rawLbl);
                }

                if (!cat.isBlank()) {
                    Label catTag = new Label(cat);
                    catTag.setStyle("-fx-background-color: " + categoryBgColor(cat) + "; -fx-text-fill: " + categoryFgColor(cat)
                            + "; -fx-font-size: 11px; -fx-font-weight: 600; -fx-background-radius: 4px; -fx-padding: 1px 7px;");
                    nameRow.getChildren().add(catTag);
                }

                Button moreBtn = new Button();
                moreBtn.getStyleClass().add("contacts-more-btn");
                moreBtn.setGraphic(ZaloIcons.fillIcon(ZaloIcons.P_DOTS_FILL, 15, Color.web("#64748b")));
                moreBtn.setTooltip(new Tooltip("Tùy chọn"));
                moreBtn.setOnAction(e -> {
                    e.consume();
                    openFriendRowMenu(moreBtn, f.username, -1, -1);
                });

                row.getChildren().addAll(av, nameRow, moreBtn);
                row.setOnMouseClicked(e -> {
                    if (e.getButton() == MouseButton.SECONDARY) {
                        e.consume();
                        openFriendRowMenu(moreBtn, f.username, e.getScreenX(), e.getScreenY());
                        return;
                    }
                    Node tgt = e.getTarget() instanceof Node n ? n : null;
                    boolean hitBtn = false;
                    while (tgt != null && tgt != row) {
                        if (tgt == moreBtn) {
                            hitBtn = true;
                            break;
                        }
                        tgt = tgt.getParent();
                    }
                    if (!hitBtn) {
                        actions.onStartChat(f.username);
                    }
                });
                listWrap.getChildren().add(row);
            }
        }
    }

    private String displayFriendName(String username) {
        String alias = prefs.getFriendAlias(state.username, username);
        return alias.isBlank() ? username : alias;
    }

    private static String categoryBgColor(String cat) {
        return switch (cat) {
            case "Khách hàng" -> "#fff1e6";
            case "Gia đình" -> "#fde8ef";
            case "Công việc" -> "#e6f4ff";
            default -> "#eafaf1";
        };
    }

    private static String categoryFgColor(String cat) {
        return switch (cat) {
            case "Khách hàng" -> "#d96b14";
            case "Gia đình" -> "#c2185b";
            case "Công việc" -> "#0068ff";
            default -> "#15803d";
        };
    }

    private void openFriendRowMenu(Node anchor, String username, double screenX, double screenY) {
        activeRowPopup.hide();
        activeSubPopup.hide();
        if (anchor.getScene() == null || anchor.getScene().getWindow() == null) return;

        VBox menu = new VBox();
        menu.getStyleClass().add("contacts-popup-menu");
        menu.setMinWidth(196);
        menu.setPrefWidth(196);

        Button infoItem = popupMenuItem("Xem thông tin", false, null);
        infoItem.setOnAction(e -> {
            activeRowPopup.hide();
            actions.onOpenProfile(username);
        });

        HBox catItem = popupMenuRowWithArrow("Phân loại");
        catItem.setOnMouseEntered(e -> showCategorySubmenu(catItem, username));
        catItem.setOnMouseClicked(e -> showCategorySubmenu(catItem, username));

        Button aliasItem = popupMenuItem("Đặt tên gợi nhớ", false, null);
        aliasItem.setOnMouseEntered(e -> activeSubPopup.hide());
        aliasItem.setOnAction(e -> {
            activeRowPopup.hide();
            openAliasDialog(username);
        });

        boolean isBlocked = state.blockedUsers.contains(username);
        Button blockItem = popupMenuItem(isBlocked ? "Bỏ chặn người này" : "Chặn người này", false, null);
        blockItem.setOnMouseEntered(e -> activeSubPopup.hide());
        blockItem.setOnAction(e -> {
            activeRowPopup.hide();
            actions.onToggleBlockUser(username, isBlocked);
        });

        Region sep = new Region();
        sep.setMinHeight(1);
        sep.setPrefHeight(1);
        sep.setMaxHeight(1);
        sep.setStyle("-fx-background-color: #eef0f4;");
        VBox.setMargin(sep, new Insets(4, 12, 4, 12));

        Button unfriendItem = popupMenuItem("Xóa bạn", true, null);
        unfriendItem.setOnMouseEntered(e -> activeSubPopup.hide());
        unfriendItem.setOnAction(e -> {
            activeRowPopup.hide();
            actions.onConfirmUnfriend(username);
        });

        menu.getChildren().addAll(infoItem, catItem, aliasItem, blockItem, sep, unfriendItem);
        activeRowPopup.getContent().setAll(menu);

        if (screenX > 0 && screenY > 0) {
            activeRowPopup.show(anchor.getScene().getWindow(), screenX - 160, screenY + 4);
        } else {
            Bounds b = anchor.localToScreen(anchor.getBoundsInLocal());
            if (b != null) {
                activeRowPopup.show(anchor.getScene().getWindow(), b.getMaxX() - 196, b.getMaxY() + 4);
            }
        }
    }

    private void showCategorySubmenu(Node catItemAnchor, String username) {
        activeSubPopup.hide();
        if (catItemAnchor.getScene() == null || catItemAnchor.getScene().getWindow() == null) return;
        String currentCat = prefs.getFriendCategory(state.username, username);

        VBox sub = new VBox();
        sub.getStyleClass().add("contacts-popup-menu");
        sub.setMinWidth(164);

        for (String cat : FRIEND_CATEGORIES) {
            boolean active = cat.equals(currentCat);
            Button b = popupMenuItem((active ? "✓ " : "   ") + cat, false, categoryFgColor(cat));
            b.setOnAction(e -> {
                prefs.setFriendCategory(state.username, username, active ? "" : cat);
                activeRowPopup.hide();
                render();
            });
            sub.getChildren().add(b);
        }
        if (!currentCat.isBlank()) {
            Region sep = new Region();
            sep.setMinHeight(1);
            sep.setStyle("-fx-background-color: #eef0f4;");
            VBox.setMargin(sep, new Insets(3, 10, 3, 10));
            Button clearBtn = popupMenuItem("   Bỏ phân loại", false, "#758398");
            clearBtn.setOnAction(e -> {
                prefs.setFriendCategory(state.username, username, "");
                activeRowPopup.hide();
                render();
            });
            sub.getChildren().addAll(sep, clearBtn);
        }

        activeSubPopup.getContent().setAll(sub);
        Bounds b = catItemAnchor.localToScreen(catItemAnchor.getBoundsInLocal());
        if (b != null) {
            double x = b.getMinX() - 168;
            if (x < 20) x = b.getMaxX() + 4;
            activeSubPopup.show(catItemAnchor.getScene().getWindow(), x, b.getMinY() - 4);
        }
    }

    private void openAliasDialog(String username) {
        TextInputDialog dlg = new TextInputDialog(prefs.getFriendAlias(state.username, username));
        dlg.setTitle("Đặt tên gợi nhớ");
        dlg.setHeaderText("Đặt tên gợi nhớ cho " + username);
        dlg.setContentText("Tên gợi nhớ (để trống để dùng tên gốc):");
        dlg.showAndWait().ifPresent(val -> {
            prefs.setFriendAlias(state.username, username, val);
            render();
        });
    }

    private Button popupMenuItem(String text, boolean danger, String customColorHex) {
        Button b = new Button(text);
        b.getStyleClass().add("contacts-popup-item");
        b.setMaxWidth(Double.MAX_VALUE);
        if (danger) {
            b.setStyle("-fx-text-fill: #e53935;");
        } else if (customColorHex != null) {
            b.setStyle("-fx-text-fill: " + customColorHex + ";");
        }
        return b;
    }

    private HBox popupMenuRowWithArrow(String text) {
        HBox row = new HBox();
        row.getStyleClass().add("contacts-popup-item");
        row.setAlignment(Pos.CENTER_LEFT);
        Label lbl = new Label(text);
        lbl.setStyle("-fx-font-size: 13.5px; -fx-text-fill: #081c36;");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        Node chevron = ZaloIcons.strokeIcon("M9 6l6 6-6 6", 13, Color.web("#64748b"), 1.8);
        row.getChildren().addAll(lbl, sp, chevron);
        return row;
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
        toolbar.setPadding(new Insets(16, 20, 10, 20));

        HBox searchWrap = new HBox(7);
        searchWrap.setAlignment(Pos.CENTER_LEFT);
        searchWrap.setMinWidth(110);
        searchWrap.setStyle("-fx-background-color: #FFFFFF; -fx-border-color: #D6DBE1; -fx-border-radius: 6px; -fx-background-radius: 6px; -fx-padding: 0 11px; -fx-min-height: 34px; -fx-max-height: 34px;");
        HBox.setHgrow(searchWrap, Priority.ALWAYS);

        TextField tf = new TextField(state.contactsSearch);
        tf.setPromptText(placeholder);
        tf.getStyleClass().add("search-field-input");
        tf.setMinWidth(60);
        HBox.setHgrow(tf, Priority.ALWAYS);
        tf.textProperty().addListener((o, a, b) -> {
            state.contactsSearch = b;
            onChange.run();
        });
        searchWrap.getChildren().addAll(ZaloIcons.strokeIcon(ZaloIcons.P_SEARCH, 15, Color.web("#758398"), 1.9), tf);

        Button sortBtn = buildFilterDropdownButton(
                "M7 4v16 M3 8l4-4 4 4 M17 20V4 M13 16l4 4 4-4",
                "za".equals(state.contactsSort) ? "Tên (Z-A)" : "Tên (A-Z)",
                148);
        sortBtn.setOnAction(e -> showDropdownChoices(
                sortBtn,
                List.of("Tên (A-Z)", "Tên (Z-A)"),
                "za".equals(state.contactsSort) ? "Tên (Z-A)" : "Tên (A-Z)",
                choice -> {
                    state.contactsSort = "Tên (Z-A)".equals(choice) ? "za" : "az";
                    updateDropdownButtonText(sortBtn, choice);
                    onChange.run();
                }));

        Button filterBtn = buildFilterDropdownButton(
                "M22 3H2l8 9.46V19l4 2v-8.54L22 3z",
                contactsFilter,
                148);
        List<String> filterOptions = new ArrayList<>();
        filterOptions.add("Tất cả");
        filterOptions.add("Trực tuyến");
        filterOptions.addAll(FRIEND_CATEGORIES);
        filterBtn.setOnAction(e -> showDropdownChoices(
                filterBtn,
                filterOptions,
                contactsFilter,
                choice -> {
                    contactsFilter = choice;
                    updateDropdownButtonText(filterBtn, choice);
                    onChange.run();
                }));

        boolean isFriends = state.contactsSubView == null || "friends".equals(state.contactsSubView);
        if (isFriends) {
            toolbar.getChildren().addAll(searchWrap, sortBtn, filterBtn);
        } else {
            toolbar.getChildren().addAll(searchWrap, sortBtn);
        }
        return toolbar;
    }

    private Button buildFilterDropdownButton(String iconPath, String text, double width) {
        HBox content = new HBox(7);
        content.setAlignment(Pos.CENTER_LEFT);
        Node ico = ZaloIcons.strokeIcon(iconPath, 14, Color.web("#475569"), 1.8);
        Label lbl = new Label(text);
        lbl.setStyle("-fx-font-size: 13px; -fx-text-fill: #081c36;");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        Node chevron = ZaloIcons.strokeIcon("M6 9l6 6 6-6", 13, Color.web("#475569"), 1.9);
        content.getChildren().addAll(ico, lbl, sp, chevron);

        Button btn = new Button();
        btn.getStyleClass().add("contacts-dropdown-btn");
        btn.setMinWidth(width);
        btn.setPrefWidth(width);
        btn.setMaxWidth(width);
        btn.setGraphic(content);
        return btn;
    }

    private void updateDropdownButtonText(Button btn, String text) {
        if (btn.getGraphic() instanceof HBox h && h.getChildren().size() >= 2 && h.getChildren().get(1) instanceof Label l) {
            l.setText(text);
        }
    }

    private void showDropdownChoices(Button anchor, List<String> choices, String selected,
                                     java.util.function.Consumer<String> onPick) {
        activeDropdownPopup.hide();
        if (anchor.getScene() == null || anchor.getScene().getWindow() == null) return;
        VBox box = new VBox();
        box.getStyleClass().add("contacts-popup-menu");
        box.setMinWidth(anchor.getWidth());
        for (String c : choices) {
            boolean active = c.equals(selected);
            Button item = popupMenuItem((active ? "✓ " : "   ") + c, false, active ? "#0068ff" : null);
            item.setOnAction(ev -> {
                activeDropdownPopup.hide();
                onPick.accept(c);
            });
            box.getChildren().add(item);
        }
        activeDropdownPopup.getContent().setAll(box);
        Bounds b = anchor.localToScreen(anchor.getBoundsInLocal());
        if (b != null) {
            activeDropdownPopup.show(anchor.getScene().getWindow(), b.getMinX(), b.getMaxY() + 4);
        }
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
