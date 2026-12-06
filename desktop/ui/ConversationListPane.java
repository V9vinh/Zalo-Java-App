package desktop.ui;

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
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.TextFlow;
import javafx.stage.Popup;
import javafx.util.Duration;

import java.time.Instant;
import java.util.*;

/**
 * Panel bên trái danh sách Đoạn chat, Tìm kiếm (tên / SĐT), và điều hướng Danh bạ (#sidebar-conv).
 */
public class ConversationListPane extends VBox {
    private final AppState state;
    private final ZChatNetworkClient net;
    private final ClientPreferencesStore prefs;
    private final Actions actions;

    private final TextField searchInput = new TextField();
    private final HBox headerActions = new HBox(4);
    private final Button closeSearchBtn = new Button("Đóng");

    private final HBox convTabsBar = new HBox(8);
    private final Button tabAll = new Button("Tất cả");
    private final Button tabUnread = new Button("Chưa đọc");
    private final Label unreadTabBadge = new Label("0");
    private final Button categoryFilterBtn = new Button();
    private final Label categoryFilterLbl = new Label("Phân loại");
    private final Button tabsMoreBtn = new Button();
    private final Popup filterPopup = new Popup();
    private String selectedCategory = "Tất cả";

    private final VBox contactsNavList = new VBox();
    private final HBox cnavFriends = new HBox(12);
    private final HBox cnavGroups = new HBox(12);
    private final HBox cnavRequests = new HBox(12);
    private final Label cnavReqBadge = new Label("0");

    private final ScrollPane scrollPane = new ScrollPane();
    private final VBox listContainer = new VBox();

    private final PauseTransition phoneSearchDebounce = new PauseTransition(Duration.millis(200));
    private String pendingPhoneQuery = "";

    public interface Actions {
        void onSelectConversation(String convId);
        void onStartChat(String username);
        void onOpenAddFriendModal();
        void onOpenCreateGroupModal();
        void onSwitchContactsSubView(String subView);
        void onOpenProfile(String username);
        void onSearchByPhone(String normalizedPhone);
        void onSendFriendRequest(String username);
        void onAcceptFriendRequest(String requestId, String sender);
        void onCancelFriendRequest(String requestId, String receiver);
        void onMarkAllRead();
    }

    public ConversationListPane(AppState state, ZChatNetworkClient net, ClientPreferencesStore prefs, Actions actions) {
        this.state = state;
        this.net = net;
        this.prefs = prefs;
        this.actions = actions;

        getStyleClass().add("sidebar-conv");
        setPanelWidth(336);
        filterPopup.setAutoHide(true);
        buildHeader();
        buildTabs();
        buildContactsNav();

        listContainer.setFillWidth(true);
        scrollPane.setContent(listContainer);
        scrollPane.setFitToWidth(true);
        scrollPane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        VBox.setVgrow(scrollPane, Priority.ALWAYS);

        getChildren().addAll(convTabsBar, contactsNavList, scrollPane);
    }

    private void buildHeader() {
        VBox header = new VBox();
        header.getStyleClass().add("conv-header");

        HBox topBar = new HBox(8);
        topBar.setAlignment(Pos.CENTER_LEFT);

        HBox searchWrap = new HBox(6);
        searchWrap.getStyleClass().add("search-field-box");
        searchWrap.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(searchWrap, Priority.ALWAYS);

        Node searchIco = ZaloIcons.strokeIcon(ZaloIcons.P_SEARCH, 15, Color.web("#5A5E6E"), 2.0);
        searchInput.getStyleClass().add("search-field-input");
        searchInput.setPromptText("Tìm kiếm");
        searchInput.setMinWidth(60);
        HBox.setHgrow(searchInput, Priority.ALWAYS);
        searchWrap.getChildren().addAll(searchIco, searchInput);

        Button addFriendBtn = new Button();
        addFriendBtn.getStyleClass().add("conv-action-btn");
        addFriendBtn.setGraphic(ZaloIcons.strokeIcon(ZaloIcons.P_USER_PLUS, 18, Color.web("#5A5E6E"), 2.0));
        addFriendBtn.setTooltip(new Tooltip("Thêm bạn"));
        addFriendBtn.setOnAction(e -> actions.onOpenAddFriendModal());

        Button createGroupBtn = new Button();
        createGroupBtn.getStyleClass().add("conv-action-btn");
        StackPane groupIcoStack = new StackPane();
        Node usersIco = ZaloIcons.strokeIcon(ZaloIcons.P_USERS, 18, Color.web("#5A5E6E"), 2.0);
        Label plusMark = new Label("+");
        plusMark.setStyle("-fx-font-size: 9px; -fx-font-weight: 900; -fx-text-fill: #0052CC; -fx-background-color: #fff; -fx-background-radius: 99px; -fx-border-color: #0052CC; -fx-border-radius: 99px; -fx-border-width: 1px; -fx-min-width: 12px; -fx-min-height: 12px; -fx-max-width: 12px; -fx-max-height: 12px; -fx-alignment: center;");
        StackPane.setAlignment(plusMark, Pos.BOTTOM_RIGHT);
        groupIcoStack.getChildren().addAll(usersIco, plusMark);
        createGroupBtn.setGraphic(groupIcoStack);
        createGroupBtn.setTooltip(new Tooltip("Tạo nhóm trò chuyện"));
        createGroupBtn.setOnAction(e -> actions.onOpenCreateGroupModal());

        headerActions.setAlignment(Pos.CENTER);
        headerActions.getChildren().addAll(addFriendBtn, createGroupBtn);

        closeSearchBtn.setText("Đóng");
        closeSearchBtn.setStyle("-fx-background-color: transparent; -fx-text-fill: #081c36; -fx-font-weight: 700; -fx-font-size: 13px; -fx-cursor: hand;");
        closeSearchBtn.setVisible(false);
        closeSearchBtn.setManaged(false);
        closeSearchBtn.setOnAction(e -> exitSidebarSearch());

        topBar.getChildren().addAll(searchWrap, headerActions, closeSearchBtn);
        header.getChildren().add(topBar);
        getChildren().add(header);

        searchInput.focusedProperty().addListener((o, wasFocused, isFocused) -> {
            if (isFocused) enterSidebarSearch();
        });
        searchInput.textProperty().addListener((o, oldVal, newVal) -> handleSidebarSearchInput(newVal));
        searchInput.setOnKeyPressed(e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ESCAPE) {
                exitSidebarSearch();
                getParent().requestFocus();
            }
        });
        phoneSearchDebounce.setOnFinished(e -> {
            if (!pendingPhoneQuery.isEmpty()) actions.onSearchByPhone(pendingPhoneQuery);
        });
    }

    private void buildTabs() {
        convTabsBar.getStyleClass().add("conv-tabs");
        convTabsBar.setAlignment(Pos.CENTER_LEFT);
        convTabsBar.setSpacing(14);

        tabAll.getStyleClass().add("conv-tab-active");
        tabAll.setOnAction(e -> switchTab("messages"));

        unreadTabBadge.getStyleClass().add("tab-badge");
        unreadTabBadge.setVisible(false);
        unreadTabBadge.setManaged(false);
        HBox unreadContent = new HBox(5, new Label("Chưa đọc"), unreadTabBadge);
        unreadContent.setAlignment(Pos.CENTER);
        tabUnread.setText(null);
        tabUnread.setGraphic(unreadContent);
        tabUnread.getStyleClass().add("conv-tab");
        tabUnread.setOnAction(e -> switchTab("unread"));

        Region tabSpacer = new Region();
        HBox.setHgrow(tabSpacer, Priority.ALWAYS);

        categoryFilterLbl.setStyle("-fx-font-size: 12px; -fx-font-weight: 600; -fx-text-fill: #5A5E6E;");
        HBox catBtnBox = new HBox(4, categoryFilterLbl,
                ZaloIcons.strokeIcon(ZaloIcons.P_CHEVRON_DOWN, 12, Color.web("#5A5E6E"), 2.0));
        catBtnBox.setAlignment(Pos.CENTER);
        categoryFilterBtn.setGraphic(catBtnBox);
        categoryFilterBtn.getStyleClass().add("conv-filter-btn");
        categoryFilterBtn.setTooltip(new Tooltip("Phân loại cuộc trò chuyện"));
        categoryFilterBtn.setOnAction(e -> showCategoryFilterMenu());

        tabsMoreBtn.setGraphic(ZaloIcons.fillIcon(ZaloIcons.P_DOTS_FILL, 13, Color.web("#5A5E6E")));
        tabsMoreBtn.getStyleClass().add("conv-filter-btn");
        tabsMoreBtn.setTooltip(new Tooltip("Tùy chọn danh sách"));
        tabsMoreBtn.setOnAction(e -> showConvListMoreMenu());

        convTabsBar.getChildren().addAll(tabAll, tabUnread, tabSpacer, categoryFilterBtn, tabsMoreBtn);
    }

    public void setPanelWidth(double width) {
        setMinWidth(width);
        setPrefWidth(width);
        setMaxWidth(width);
    }

    public void focusSearch() {
        searchInput.requestFocus();
    }

    private void showCategoryFilterMenu() {
        filterPopup.hide();
        if (categoryFilterBtn.getScene() == null || categoryFilterBtn.getScene().getWindow() == null) return;
        VBox box = new VBox(2);
        box.getStyleClass().add("popover-card");
        box.setPrefWidth(180);

        List<String> options = new ArrayList<>();
        options.add("Tất cả");
        options.add("Nhóm trò chuyện");
        options.addAll(ContactsMainView.FRIEND_CATEGORIES);
        for (String opt : options) {
            boolean active = opt.equals(selectedCategory);
            Button item = new Button((active ? "✓ " : "   ") + opt);
            item.getStyleClass().add("popover-item");
            item.setMaxWidth(Double.MAX_VALUE);
            if (active) item.setStyle("-fx-text-fill: #0052CC; -fx-font-weight: 700;");
            item.setOnAction(e -> {
                filterPopup.hide();
                selectedCategory = opt;
                boolean filtered = !"Tất cả".equals(opt);
                categoryFilterLbl.setText(filtered ? opt : "Phân loại");
                categoryFilterLbl.setStyle("-fx-font-size: 12px; -fx-font-weight: " + (filtered ? "700" : "600")
                        + "; -fx-text-fill: " + (filtered ? "#0052CC;" : "#5A5E6E;"));
                categoryFilterBtn.getStyleClass().setAll("button", filtered ? "conv-filter-btn-active" : "conv-filter-btn");
                renderConversationList();
            });
            box.getChildren().add(item);
        }
        filterPopup.getContent().setAll(box);
        javafx.geometry.Bounds b = categoryFilterBtn.localToScreen(categoryFilterBtn.getBoundsInLocal());
        if (b != null) {
            filterPopup.show(categoryFilterBtn.getScene().getWindow(), Math.max(8, b.getMaxX() - 180), b.getMaxY() + 4);
        }
    }

    private void showConvListMoreMenu() {
        filterPopup.hide();
        if (tabsMoreBtn.getScene() == null || tabsMoreBtn.getScene().getWindow() == null) return;
        VBox box = new VBox(2);
        box.getStyleClass().add("popover-card");
        box.setPrefWidth(210);

        Button markReadBtn = new Button("Đánh dấu đã đọc tất cả");
        markReadBtn.getStyleClass().add("popover-item");
        markReadBtn.setMaxWidth(Double.MAX_VALUE);
        markReadBtn.setOnAction(e -> {
            filterPopup.hide();
            actions.onMarkAllRead();
        });

        Button resetFilterBtn = new Button("Hiển thị tất cả đoạn chat");
        resetFilterBtn.getStyleClass().add("popover-item");
        resetFilterBtn.setMaxWidth(Double.MAX_VALUE);
        resetFilterBtn.setOnAction(e -> {
            filterPopup.hide();
            selectedCategory = "Tất cả";
            categoryFilterLbl.setText("Phân loại");
            categoryFilterLbl.setStyle("-fx-font-size: 12.5px; -fx-font-weight: 600; -fx-text-fill: #4a586e;");
            categoryFilterBtn.getStyleClass().setAll("button", "conv-filter-btn");
            switchTab("messages");
        });

        box.getChildren().addAll(markReadBtn, resetFilterBtn);
        filterPopup.getContent().setAll(box);
        javafx.geometry.Bounds b = tabsMoreBtn.localToScreen(tabsMoreBtn.getBoundsInLocal());
        if (b != null) {
            filterPopup.show(tabsMoreBtn.getScene().getWindow(), Math.max(8, b.getMaxX() - 210), b.getMaxY() + 4);
        }
    }

    private void buildContactsNav() {
        contactsNavList.setPadding(new Insets(6, 0, 6, 0));
        contactsNavList.setVisible(false);
        contactsNavList.setManaged(false);

        setupContactsNavItem(cnavFriends, ZaloIcons.P_USER, "Danh sách bạn bè", null, "friends", true);
        setupContactsNavItem(cnavGroups, ZaloIcons.P_USERS, "Danh sách nhóm và cộng đồng", null, "groups", false);
        cnavReqBadge.setStyle("-fx-background-color: #e53935; -fx-text-fill: #fff; -fx-font-size: 11px; -fx-font-weight: 700; -fx-background-radius: 10px; -fx-padding: 1px 6px;");
        cnavReqBadge.setVisible(false);
        cnavReqBadge.setManaged(false);
        setupContactsNavItem(cnavRequests, ZaloIcons.P_USER_PLUS, "Lời mời kết bạn", cnavReqBadge, "requests", false);

        contactsNavList.getChildren().addAll(cnavFriends, cnavGroups, cnavRequests);
    }

    private void setupContactsNavItem(HBox row, String iconPath, String text, Label badge, String key, boolean active) {
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add(active ? "cnav-item-active" : "cnav-item");
        Node ico = ZaloIcons.strokeIcon(iconPath, 20, active ? Color.web("#0068ff") : Color.web("#4a586e"), 1.9);
        Label lbl = new Label(text);
        lbl.setStyle("-fx-font-size: 14px; -fx-text-fill: #081c36; -fx-font-weight: " + (active ? "600;" : "500;"));
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        row.getChildren().addAll(ico, lbl, spacer);
        if (badge != null) row.getChildren().add(badge);
        row.setOnMouseClicked(e -> actions.onSwitchContactsSubView(key));
    }

    public void updateContactsNavSelection(String subView) {
        updateNavRowStyle(cnavFriends, ZaloIcons.P_USER, "friends".equals(subView));
        updateNavRowStyle(cnavGroups, ZaloIcons.P_USERS, "groups".equals(subView));
        updateNavRowStyle(cnavRequests, ZaloIcons.P_USER_PLUS, "requests".equals(subView));
    }

    private void updateNavRowStyle(HBox row, String path, boolean active) {
        row.getStyleClass().setAll(active ? "cnav-item-active" : "cnav-item");
        row.getChildren().set(0, ZaloIcons.strokeIcon(path, 20, active ? Color.web("#0068ff") : Color.web("#4a586e"), 1.9));
        if (row.getChildren().get(1) instanceof Label lbl) {
            lbl.setStyle("-fx-font-size: 14px; -fx-text-fill: #081c36; -fx-font-weight: " + (active ? "600;" : "500;"));
        }
    }

    public void setPanelMode(String panelName) {
        boolean isContacts = "contacts".equals(panelName);
        if (!state.sidebarSearchActive) {
            convTabsBar.setVisible(!isContacts);
            convTabsBar.setManaged(!isContacts);
            contactsNavList.setVisible(isContacts);
            contactsNavList.setManaged(isContacts);
            scrollPane.setVisible(!isContacts);
            scrollPane.setManaged(!isContacts);
        }
        if (isContacts) updateContactsNavSelection(state.contactsSubView);
    }

    public void switchTab(String tab) {
        state.activeTab = "unread".equals(tab) ? "unread" : "messages";
        tabAll.getStyleClass().setAll("button", "messages".equals(state.activeTab) ? "conv-tab-active" : "conv-tab");
        tabUnread.getStyleClass().setAll("button", "unread".equals(state.activeTab) ? "conv-tab-active" : "conv-tab");
        if (tabUnread.getGraphic() instanceof HBox hb && hb.getChildren().get(0) instanceof Label l) {
            l.setStyle("-fx-text-fill: " + ("unread".equals(state.activeTab) ? "#0052CC" : "#5A5E6E")
                    + "; -fx-font-weight: " + ("unread".equals(state.activeTab) ? "700;" : "600;"));
        }
        renderConversationList();
    }

    public void updateUnreadBadge(int totalUnreadMsgs) {
        if (totalUnreadMsgs > 0) {
            unreadTabBadge.setText(totalUnreadMsgs > 99 ? "99+" : String.valueOf(totalUnreadMsgs));
            unreadTabBadge.setVisible(true);
            unreadTabBadge.setManaged(true);
        } else {
            unreadTabBadge.setVisible(false);
            unreadTabBadge.setManaged(false);
        }
    }

    public void updateFriendRequestBadge(int count) {
        if (count > 0) {
            cnavReqBadge.setText(count > 99 ? "99+" : String.valueOf(count));
            cnavReqBadge.setVisible(true);
            cnavReqBadge.setManaged(true);
        } else {
            cnavReqBadge.setVisible(false);
            cnavReqBadge.setManaged(false);
        }
    }

    public void enterSidebarSearch() {
        if (state.sidebarSearchActive) return;
        state.sidebarSearchActive = true;
        headerActions.setVisible(false);
        headerActions.setManaged(false);
        closeSearchBtn.setVisible(true);
        closeSearchBtn.setManaged(true);
        convTabsBar.setVisible(false);
        convTabsBar.setManaged(false);
        contactsNavList.setVisible(false);
        contactsNavList.setManaged(false);
        scrollPane.setVisible(true);
        scrollPane.setManaged(true);
        renderSidebarSearchResults();
    }

    public void exitSidebarSearch() {
        phoneSearchDebounce.stop();
        state.sidebarSearchActive = false;
        state.topSearchPhoneQuery = "";
        state.topSearchPhonePending = false;
        state.topSearchPhoneResults = null;
        searchInput.clear();
        headerActions.setVisible(true);
        headerActions.setManaged(true);
        closeSearchBtn.setVisible(false);
        closeSearchBtn.setManaged(false);
        setPanelMode(state.currentPanel);
        renderConversationList();
    }

    private void handleSidebarSearchInput(String raw) {
        if (!state.sidebarSearchActive && searchInput.isFocused()) enterSidebarSearch();
        if (!state.sidebarSearchActive) return;
        PhoneParseResult parsed = Models.normalizeVnPhone(raw);
        phoneSearchDebounce.stop();
        if (parsed.isPhone()) {
            state.topSearchPhoneQuery = parsed.normalized();
            state.topSearchPhonePending = true;
            state.topSearchPhoneResults = null;
            pendingPhoneQuery = parsed.normalized();
            phoneSearchDebounce.playFromStart();
        } else {
            state.topSearchPhoneQuery = "";
            state.topSearchPhonePending = false;
            state.topSearchPhoneResults = null;
            pendingPhoneQuery = "";
        }
        renderSidebarSearchResults();
    }

    public void renderSidebarSearchResults() {
        if (!state.sidebarSearchActive) return;
        listContainer.getChildren().clear();

        String raw = Objects.toString(searchInput.getText(), "").trim();
        String q = raw.toLowerCase(Locale.ROOT);
        PhoneParseResult parsed = Models.normalizeVnPhone(raw);

        if (raw.isEmpty()) {
            List<RecentSearchEntry> recent = prefs.getRecentSearches();
            if (recent.isEmpty()) {
                listContainer.getChildren().add(searchSectionHeader("Tìm gần đây", null, null));
                Label empty = new Label("Chưa có tìm kiếm gần đây.\nNhập tên bạn bè, nhóm hoặc số điện thoại (10 số) để tìm & kết bạn nhanh.");
                empty.setWrapText(true);
                empty.setStyle("-fx-padding: 28px 16px; -fx-text-fill: #7589a3; -fx-font-size: 12.5px; -fx-alignment: center; -fx-text-alignment: center;");
                listContainer.getChildren().add(empty);
                return;
            }
            listContainer.getChildren().add(searchSectionHeader("Tìm gần đây", "Xóa lịch sử", () -> {
                prefs.clearRecentSearches();
                renderSidebarSearchResults();
            }));
            for (RecentSearchEntry r : recent) {
                listContainer.getChildren().add(buildRecentSearchRow(r));
            }
            return;
        }

        if (parsed.isPhone() && !state.topSearchPhoneQuery.isEmpty()) {
            listContainer.getChildren().add(searchSectionHeader("Tìm bạn qua số điện thoại", null, null));
            if (state.topSearchPhonePending) {
                listContainer.getChildren().add(inlineNote("Đang tìm số " + state.topSearchPhoneQuery + "..."));
            } else if (state.topSearchPhoneResults == null || state.topSearchPhoneResults.isEmpty()) {
                listContainer.getChildren().add(inlineNote("Không tìm thấy tài khoản với SĐT " + state.topSearchPhoneQuery + "."));
            } else {
                for (SearchUserItem u : state.topSearchPhoneResults) {
                    listContainer.getChildren().add(buildSearchPhoneUserRow(u));
                }
            }
        } else if (parsed.looksLikePhoneDigits()) {
            listContainer.getChildren().add(searchSectionHeader("Tìm bạn qua số điện thoại", null, null));
            listContainer.getChildren().add(inlineNote("Nhập đủ 10 số (vd: 0332018432) để tìm người lạ kết bạn."));
        }

        List<Conversation> matchedConvs = state.conversations.values().stream()
                .filter(c -> !"global".equals(c.type) && Objects.toString(c.name, "").toLowerCase(Locale.ROOT).contains(q))
                .limit(15).toList();
        List<FriendInfo> matchedFriends = state.friends.stream()
                .filter(f -> f.username.toLowerCase(Locale.ROOT).contains(q)
                        && matchedConvs.stream().noneMatch(c -> "dm".equals(c.type) && f.username.equals(c.name)))
                .limit(10).toList();

        if (!matchedConvs.isEmpty() || !matchedFriends.isEmpty()) {
            listContainer.getChildren().add(searchSectionHeader("Liên hệ & Đoạn chat", null, null));
            for (Conversation c : matchedConvs) {
                boolean isGroup = "group".equals(c.type);
                GroupInfo g = isGroup ? state.groups.get(c.id.replace("group:", "")) : null;
                Node av = isGroup ? ZaloIcons.createGroupAvatar(g, 40, net)
                        : ZaloIcons.createUserAvatar(c.name, 40, state, net, false, false);
                listContainer.getChildren().add(buildTargetSearchRow(av, c.name,
                        isGroup ? "Nhóm trò chuyện" : "Đoạn chat",
                        () -> openSearchConvTarget(c.type, c.id, c.name, "")));
            }
            for (FriendInfo f : matchedFriends) {
                Node av = ZaloIcons.createUserAvatar(f.username, 40, state, net, false, false);
                listContainer.getChildren().add(buildTargetSearchRow(av, f.username, "Bạn bè",
                        () -> openSearchConvTarget("dm", Models.dmConvId(state.username, f.username), f.username, "")));
            }
        } else if (!parsed.isPhone() && !parsed.looksLikePhoneDigits()) {
            listContainer.getChildren().add(inlineNote("Không tìm thấy kết quả phù hợp."));
        }
    }

    private HBox searchSectionHeader(String title, String actionLabel, Runnable onAction) {
        HBox hdr = new HBox();
        hdr.setAlignment(Pos.CENTER_LEFT);
        hdr.setPadding(new Insets(12, 16, 6, 16));
        Label lbl = new Label(title);
        lbl.setStyle("-fx-font-size: 12.5px; -fx-font-weight: 700; -fx-text-fill: #081c36;");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        hdr.getChildren().addAll(lbl, sp);
        if (actionLabel != null && onAction != null) {
            Button btn = new Button(actionLabel);
            btn.setStyle("-fx-background-color: transparent; -fx-text-fill: #0068ff; -fx-font-size: 12px; -fx-font-weight: 600; -fx-cursor: hand;");
            btn.setOnAction(e -> onAction.run());
            hdr.getChildren().add(btn);
        }
        return hdr;
    }

    private Label inlineNote(String text) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.setStyle("-fx-padding: 12px 16px; -fx-text-fill: #7589a3; -fx-font-size: 12.5px;");
        return l;
    }

    private HBox buildRecentSearchRow(RecentSearchEntry r) {
        boolean isGroup = "group".equals(r.kind);
        GroupInfo g = isGroup && r.id != null ? state.groups.get(r.id.replace("group:", "")) : null;
        Node av = isGroup ? ZaloIcons.createGroupAvatar(g, 40, net)
                : ZaloIcons.createUserAvatar(r.name, 40, state, net, false, false);
        String sub = isGroup ? "Nhóm trò chuyện"
                : (r.phone != null && !r.phone.isBlank() ? "(+84) " + r.phone.replaceFirst("^0", "") : "Bạn bè");
        return buildTargetSearchRow(av, r.name, sub, () -> openSearchConvTarget(r.kind, r.id, r.name, r.phone));
    }

    private HBox buildTargetSearchRow(Node av, String title, String sub, Runnable onClick) {
        HBox row = new HBox(11);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(9, 16, 9, 16));
        row.setStyle("-fx-cursor: hand;");
        row.setOnMouseEntered(e -> row.setStyle("-fx-background-color: #f3f5f6; -fx-cursor: hand;"));
        row.setOnMouseExited(e -> row.setStyle("-fx-background-color: transparent; -fx-cursor: hand;"));

        VBox info = new VBox(2);
        HBox.setHgrow(info, Priority.ALWAYS);
        Label tLbl = new Label(title);
        tLbl.setStyle("-fx-font-size: 14px; -fx-font-weight: 600; -fx-text-fill: #081c36;");
        Label sLbl = new Label(sub);
        sLbl.setStyle("-fx-font-size: 12px; -fx-text-fill: #758398;");
        info.getChildren().addAll(tLbl, sLbl);

        row.getChildren().addAll(av, info);
        row.setOnMouseClicked(e -> onClick.run());
        return row;
    }

    private HBox buildSearchPhoneUserRow(SearchUserItem u) {
        String uname = u.username;
        AppState.RelationshipInfo relInfo = state.getRelationshipWith(uname);
        String effRel = !"stranger".equals(relInfo.rel()) ? relInfo.rel()
                : Objects.toString(u.relationship, "stranger");
        String effReqId = relInfo.requestId() != null ? relInfo.requestId() : Objects.toString(u.requestId, "");

        Button actionBtn = new Button();
        switch (effRel) {
            case "friend" -> {
                actionBtn.setText("Nhắn tin");
                actionBtn.setStyle("-fx-background-color: #fff; -fx-border-color: #0068ff; -fx-border-radius: 6px; -fx-background-radius: 6px; -fx-text-fill: #0068ff; -fx-font-size: 12px; -fx-font-weight: 600; -fx-padding: 5px 12px; -fx-cursor: hand;");
                actionBtn.setOnAction(e -> openSearchConvTarget("dm", Models.dmConvId(state.username, uname), uname, u.phone));
            }
            case "pending_sent" -> {
                actionBtn.setText("Hủy lời mời");
                actionBtn.setStyle("-fx-background-color: #f5f7fa; -fx-border-color: #d5dbe5; -fx-border-radius: 6px; -fx-background-radius: 6px; -fx-text-fill: #52627a; -fx-font-size: 12px; -fx-font-weight: 600; -fx-padding: 5px 12px; -fx-cursor: hand;");
                actionBtn.setOnAction(e -> actions.onCancelFriendRequest(effReqId, uname));
            }
            case "pending_received" -> {
                actionBtn.setText("Đồng ý");
                actionBtn.setStyle("-fx-background-color: #0068ff; -fx-background-radius: 6px; -fx-text-fill: #fff; -fx-font-size: 12px; -fx-font-weight: 600; -fx-padding: 5px 12px; -fx-cursor: hand;");
                actionBtn.setOnAction(e -> actions.onAcceptFriendRequest(effReqId, uname));
            }
            default -> {
                actionBtn.setText("Kết bạn");
                actionBtn.setStyle("-fx-background-color: #0068ff; -fx-background-radius: 6px; -fx-text-fill: #fff; -fx-font-size: 12px; -fx-font-weight: 600; -fx-padding: 5px 12px; -fx-cursor: hand;");
                actionBtn.setOnAction(e -> actions.onSendFriendRequest(uname));
            }
        }

        Node av = ZaloIcons.createUserAvatar(uname, 42, state, net, false, false);
        String phoneDisp = u.phone != null && !u.phone.isBlank()
                ? "(+84) " + u.phone.replaceFirst("^0", "")
                : "Người dùng ZChat";
        HBox row = buildTargetSearchRow(av, uname, phoneDisp, () -> {
            RecentSearchEntry rec = new RecentSearchEntry();
            rec.kind = "user";
            rec.id = uname;
            rec.name = uname;
            rec.phone = Objects.toString(u.phone, "");
            prefs.saveRecentSearch(rec);
            actions.onOpenProfile(uname);
        });
        row.getChildren().add(actionBtn);
        return row;
    }

    private void openSearchConvTarget(String kind, String id, String name, String phone) {
        RecentSearchEntry rec = new RecentSearchEntry();
        rec.kind = kind;
        rec.id = id;
        rec.name = name;
        rec.phone = Objects.toString(phone, "");
        prefs.saveRecentSearch(rec);
        exitSidebarSearch();
        if ("group".equals(kind)) actions.onSelectConversation(id);
        else if ("dm".equals(kind)) actions.onStartChat(name);
        else if ("user".equals(kind)) actions.onOpenProfile(name);
    }

    public void renderConversationList() {
        if (state.sidebarSearchActive) {
            renderSidebarSearchResults();
            return;
        }
        listContainer.getChildren().clear();

        List<Conversation> sorted = new ArrayList<>(state.conversations.values());
        sorted.sort((a, b) -> {
            int pinDiff = (state.pinnedConversations.contains(b.id) ? 1 : 0)
                    - (state.pinnedConversations.contains(a.id) ? 1 : 0);
            if (pinDiff != 0) return pinDiff;
            Instant ia = Models.parseInstantSafe(a.lastTimestamp);
            Instant ib = Models.parseInstantSafe(b.lastTimestamp);
            long ta = ia != null ? ia.toEpochMilli() : 0L;
            long tb = ib != null ? ib.toEpochMilli() : 0L;
            return Long.compare(tb, ta);
        });

        for (Conversation conv : sorted) {
            if ("global".equals(conv.type)) continue;
            if ("unread".equals(state.activeTab) && conv.unread <= 0) continue;
            if (!"Tất cả".equals(selectedCategory)) {
                if ("Nhóm trò chuyện".equals(selectedCategory)) {
                    if (!"group".equals(conv.type)) continue;
                } else {
                    if (!"dm".equals(conv.type)) continue;
                    String cat = prefs.getFriendCategory(state.username, conv.name);
                    if (!selectedCategory.equals(cat)) continue;
                }
            }
            listContainer.getChildren().add(buildConversationRow(conv));
        }
    }

    private HBox buildConversationRow(Conversation conv) {
        boolean isActive = conv.id.equals(state.currentConvId);
        boolean isUnread = conv.unread > 0;
        boolean isMuted = state.mutedConversations.contains(conv.id);
        boolean isGroup = "group".equals(conv.type);
        boolean isMyDocs = !isGroup && ("My Documents".equalsIgnoreCase(conv.name) || Objects.equals(state.username, conv.name));
        GroupInfo g = isGroup ? state.groups.get(conv.id.replace("group:", "")) : null;

        HBox row = new HBox(12);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMinHeight(68);
        row.getStyleClass().add(isActive ? "conv-item-active" : "conv-item");

        Node avatar;
        if (isGroup) {
            avatar = ZaloIcons.createGroupAvatar(g, 48, net);
        } else if (isMyDocs) {
            StackPane docAva = new StackPane(ZaloIcons.fillIcon(ZaloIcons.P_FOLDER, 22, Color.WHITE));
            docAva.setMinSize(48, 48);
            docAva.setPrefSize(48, 48);
            docAva.setMaxSize(48, 48);
            docAva.setStyle("-fx-background-color: #0068FF; -fx-background-radius: 9999px;");
            avatar = docAva;
        } else {
            avatar = ZaloIcons.createUserAvatar(conv.name, 48, state, net, true, false);
        }

        VBox info = new VBox(3);
        HBox.setHgrow(info, Priority.ALWAYS);
        info.setMinWidth(0);

        HBox nameLine = new HBox(5);
        nameLine.setAlignment(Pos.CENTER_LEFT);
        if (isGroup) {
            nameLine.getChildren().add(ZaloIcons.strokeIcon(ZaloIcons.P_USERS, 14, Color.web("#5A5E6E"), 1.9));
        }
        Label nameLbl = new Label(Objects.toString(conv.name, ""));
        nameLbl.getStyleClass().add(isUnread ? "conv-name-unread" : "conv-name");
        nameLbl.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(nameLbl, Priority.ALWAYS);
        nameLbl.setMinWidth(0);
        nameLine.getChildren().add(nameLbl);
        if ("dm".equals(conv.type) && !isMyDocs && !state.isFriend(conv.name)) {
            Label strangerChip = new Label("Lạ");
            strangerChip.setStyle("-fx-background-color: #EAEDF0; -fx-text-fill: #5A5E6E; -fx-font-size: 10px; -fx-font-weight: 600; -fx-background-radius: 4px; -fx-padding: 1px 5px;");
            strangerChip.setMinWidth(Region.USE_PREF_SIZE);
            nameLine.getChildren().add(strangerChip);
        }
        if (isMuted) {
            nameLine.getChildren().add(ZaloIcons.strokeIcon(ZaloIcons.P_BELL_OFF, 13, Color.web("#727687"), 2.0));
        }
        String ts = (conv.lastTimestamp != null && !conv.lastTimestamp.isBlank())
                ? Models.formatRelativeShort(conv.lastTimestamp)
                : Objects.toString(conv.lastTime, "");
        Label timeLbl = new Label(ts);
        timeLbl.getStyleClass().add((isUnread && !isMuted) ? "conv-time-unread" : "conv-time");
        timeLbl.setMinWidth(Region.USE_PREF_SIZE);
        nameLine.getChildren().add(timeLbl);
        info.getChildren().add(nameLine);

        HBox previewLine = new HBox(6);
        previewLine.setAlignment(Pos.CENTER_LEFT);
        String previewStr = conv.lastMsg != null && !conv.lastMsg.isEmpty() ? conv.lastMsg : "Chưa có tin nhắn";
        Node previewNode = buildLastMessagePreviewNode(previewStr, isUnread);
        HBox.setHgrow(previewNode, Priority.ALWAYS);
        previewLine.getChildren().add(previewNode);
        if (state.pinnedConversations.contains(conv.id)) {
            Node pinIco = ZaloIcons.strokeIcon(ZaloIcons.P_PIN, 13, Color.web("#727687"), 1.9);
            pinIco.setRotate(35);
            previewLine.getChildren().add(pinIco);
        }
        if (isUnread) {
            Label badge = new Label(conv.unread > 99 ? "99+" : String.valueOf(conv.unread));
            badge.getStyleClass().add(isMuted ? "conv-unread-pill-muted" : "conv-unread-pill");
            badge.setMinWidth(Region.USE_PREF_SIZE);
            previewLine.getChildren().add(badge);
        }
        info.getChildren().add(previewLine);

        row.getChildren().addAll(avatar, info);
        row.setOnMouseClicked(e -> actions.onSelectConversation(conv.id));
        return row;
    }

    private Node buildLastMessagePreviewNode(String previewStr, boolean isUnread) {
        String singleLine = previewStr.replace('\r', ' ').replace('\n', ' ').trim();
        boolean hasEmoji = false;
        for (int i = 0; i < singleLine.length(); ) {
            int cp = singleLine.codePointAt(i);
            if (ColorEmojiManager.isEmojiStartCodePoint(cp)) {
                hasEmoji = true;
                break;
            }
            i += Character.charCount(cp);
        }
        if (!hasEmoji) {
            Label lastLbl = new Label(singleLine);
            lastLbl.getStyleClass().add(isUnread ? "conv-last-unread" : "conv-last");
            lastLbl.setMaxWidth(Double.MAX_VALUE);
            lastLbl.setMinWidth(0);
            return lastLbl;
        }
        TextFlow flow = new TextFlow();
        String textStyle = isUnread
                ? "-fx-fill: #191B24; -fx-font-size: 13px; -fx-font-weight: 600;"
                : "-fx-fill: #5A5E6E; -fx-font-size: 13px;";
        ColorEmojiManager.appendTextWithColorEmojis(flow, singleLine, textStyle, 14);
        HBox clipBox = new HBox(flow);
        clipBox.setAlignment(Pos.CENTER_LEFT);
        clipBox.setMaxWidth(Double.MAX_VALUE);
        clipBox.setMinWidth(0);
        clipBox.setPrefHeight(19);
        clipBox.setMaxHeight(19);
        Rectangle clipRect = new Rectangle(185, 19);
        clipRect.widthProperty().bind(clipBox.widthProperty());
        clipBox.setClip(clipRect);
        return clipBox;
    }
}
