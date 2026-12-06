package desktop;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import desktop.net.LocalServerHost;
import desktop.net.RadminNetworkHelper;
import desktop.net.ZChatNetworkClient;
import desktop.state.AppState;
import desktop.state.ClientPreferencesStore;
import desktop.state.Models;
import desktop.state.Models.*;
import desktop.ui.*;
import desktop.ui.modals.*;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.awt.Toolkit;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Bộ điều khiển trung tâm của ZChat JavaFX Desktop Client.
 * Ánh xạ toàn bộ luồng WebSocket/REST, quản lý hội thoại, bạn bè, nhóm, tệp và modal từ web app.js.
 */
public class ZChatController {
    private static final int MAX_RECONNECT_ATTEMPTS = 5;

    private final Stage stage;
    private final AppState state;
    private final ZChatNetworkClient net;
    private final ClientPreferencesStore prefs;
    private final LocalServerHost localServer;
    private final ModalSupport modals;
    private final ToastManager toasts;
    private final boolean autoStartServer;
    private final String defaultHost;
    private final int defaultPort;
    private final Runnable onShowLoginShell;
    private final Runnable onShowChatShell;

    private final LoginPane loginPane;
    private final LeftSidebarPane leftSidebar;
    private final ConversationListPane convList;
    private final ContactsMainView contactsView;
    private final ChatAreaPane chatArea;
    private final RightInfoPanel rightPanel;
    private final MediaViewerOverlay mediaViewer;

    private final FriendAndProfileDialogs.Actions dialogActions;
    private final GroupDialogs.Actions groupDialogActions;

    private int reconnectAttempts = 0;
    private Timeline periodicRefreshTimer;
    private PauseTransition hostWaitRetryTimer;
    private volatile boolean authRequestInFlight = false;
    private final AtomicLong connectEpoch = new AtomicLong(0);

    public ZChatController(Stage stage, AppState state, ZChatNetworkClient net, ClientPreferencesStore prefs,
                           LocalServerHost localServer, ModalSupport modals, ToastManager toasts,
                           boolean autoStartServer, String defaultHost, int defaultPort,
                           Runnable onShowLoginShell, Runnable onShowChatShell) {
        this.stage = stage;
        this.state = state;
        this.net = net;
        this.prefs = prefs;
        this.localServer = localServer;
        this.modals = modals;
        this.toasts = toasts;
        this.autoStartServer = autoStartServer;
        this.defaultHost = defaultHost;
        this.defaultPort = defaultPort;
        this.onShowLoginShell = onShowLoginShell;
        this.onShowChatShell = onShowChatShell;

        this.dialogActions = buildFriendAndProfileActions();
        this.groupDialogActions = buildGroupDialogActions();

        this.loginPane = new LoginPane(buildLoginActions(), defaultHost, defaultPort);
        this.leftSidebar = new LeftSidebarPane(state, net, buildLeftSidebarActions());
        this.convList = new ConversationListPane(state, net, prefs, buildConvListActions());
        this.contactsView = new ContactsMainView(state, net, prefs, buildContactsViewActions());
        this.chatArea = new ChatAreaPane(state, net, prefs, buildChatAreaActions(), buildBubbleActions());
        this.rightPanel = new RightInfoPanel(state, net, buildRightPanelActions());
        this.mediaViewer = new MediaViewerOverlay(net, buildMediaViewerActions());

        net.setHandlers(this::handleWsOpen, this::handleServerMessage, this::handleWsClose);

        periodicRefreshTimer = new Timeline(new KeyFrame(Duration.seconds(30), e -> {
            if (state.username == null) return;
            refreshAvatarAndPresenceUI();
        }));
        periodicRefreshTimer.setCycleCount(Timeline.INDEFINITE);
    }

    public LoginPane getLoginPane() { return loginPane; }
    public LeftSidebarPane getLeftSidebar() { return leftSidebar; }
    public ConversationListPane getConvList() { return convList; }
    public ContactsMainView getContactsView() { return contactsView; }
    public ChatAreaPane getChatArea() { return chatArea; }
    public RightInfoPanel getRightPanel() { return rightPanel; }
    public MediaViewerOverlay getMediaViewer() { return mediaViewer; }

    public void start() {
        String savedToken = prefs.getSessionToken();
        String savedUser = prefs.getSessionUser();
        if (!savedToken.isBlank() && !savedUser.isBlank()) {
            state.resumingSession = true;
            loginPane.showSessionRestoreMode(savedUser);
        } else {
            state.resumingSession = false;
            loginPane.showLoginFormMode();
        }
        onShowLoginShell.run();

        connectToServerAsync(defaultHost, defaultPort, () -> {
            if (state.resumingSession && !prefs.getSessionToken().isBlank()) {
                Map<String, Object> msg = new LinkedHashMap<>();
                msg.put("type", "resume_session");
                msg.put("sessionToken", prefs.getSessionToken());
                net.sendJson(msg);
            }
        }, err -> {
            if (state.resumingSession) {
                state.resumingSession = false;
                loginPane.showLoginFormMode();
            }
            loginPane.setError(err);
        });
    }

    public void applyResponsiveLayout(double sceneWidth) {
        if (sceneWidth <= 0) return;
        boolean compactRail = sceneWidth < 840;
        boolean compactContent = sceneWidth < 940;
        leftSidebar.setCompact(compactRail);

        double convW = sceneWidth < 860 ? 254
                : (sceneWidth < 1120 ? 294 : (sceneWidth >= 1440 ? 360 : 336));
        convList.setPanelWidth(convW);

        double rightW = sceneWidth < 1020 ? 276 : (sceneWidth >= 1440 ? 344 : 320);
        rightPanel.setPanelWidth(rightW);

        chatArea.setCompact(compactContent);
        contactsView.setCompact(compactContent);

        if (sceneWidth < 820 && state.rightPanelOpen) {
            state.rightPanelOpen = false;
            updateRightPanelVisibility();
        }
    }

    public void handleEscapeKey() {
        if (mediaViewer.isVisible()) {
            mediaViewer.close();
            return;
        }
        if (modals.isShowing()) {
            modals.closeTop();
            return;
        }
        chatArea.closeFloatingMenus();
        if (state.multiSelectMode) {
            chatArea.exitMultiSelectMode();
            return;
        }
        if (state.msgSearchActive) {
            chatArea.closeMsgSearch();
            return;
        }
        if (state.sidebarSearchActive) {
            convList.exitSidebarSearch();
        }
    }

    public void shutdown() {
        if (periodicRefreshTimer != null) periodicRefreshTimer.stop();
        if (hostWaitRetryTimer != null) hostWaitRetryTimer.stop();
        chatArea.shutdown();
        net.close(true);
        prefs.close();
        localServer.shutdown();
    }

    // ── Connection & Reconnect ───────────────────────────────────────────────

    private void connectToServerAsync(String host, int port, Runnable onReady,
                                      java.util.function.Consumer<String> onFailure) {
        final long epoch = connectEpoch.incrementAndGet();
        if (hostWaitRetryTimer != null) {
            hostWaitRetryTimer.stop();
        }
        String cleanHost = (host == null || host.isBlank()) ? "localhost" : host.strip();
        int cleanPort = port > 0 ? port : 8080;
        boolean hostIsSelf = RadminNetworkHelper.isOwnLocalIp(cleanHost);
        String radminNetName = RadminNetworkHelper.loadRadminConfig().networkName();

        loginPane.setServerIndicator(false, "Đang kết nối " + cleanHost + ":" + cleanPort + "...");

        CompletableFuture.supplyAsync(() -> {
            if (epoch != connectEpoch.get()) return false;
            if (!hostIsSelf && localServer.isStartedByUs()) {
                localServer.shutdown();
            }
            if (autoStartServer && hostIsSelf
                    && !LocalServerHost.isPortOpen("127.0.0.1", cleanPort, 450)) {
                Platform.runLater(() -> {
                    if (epoch == connectEpoch.get()) {
                        loginPane.setServerIndicator(false, "Đang khởi động Host tại cổng " + cleanPort + "...");
                    }
                });
                boolean started = localServer.ensureLocalServerRunningIfNeeded(cleanHost, cleanPort);
                if (!started) {
                    throw new RuntimeException("Không thể khởi động máy chủ nội bộ tại cổng " + cleanPort);
                }
            }
            if (epoch != connectEpoch.get()) return false;
            net.connect(cleanHost, cleanPort).join();
            return true;
        }).whenComplete((ok, ex) -> Platform.runLater(() -> {
            if (epoch != connectEpoch.get()) return;
            if (ex != null) {
                Throwable root = ex.getCause() != null ? ex.getCause() : ex;
                String msg = Objects.toString(root.getMessage(), "Không thể kết nối máy chủ.");
                if (!hostIsSelf && state.username == null) {
                    loginPane.setServerIndicator(false, "Đang chờ Host " + cleanHost + ":" + cleanPort + "...");
                    if (!authRequestInFlight) {
                        hostWaitRetryTimer = new PauseTransition(Duration.seconds(3));
                        hostWaitRetryTimer.setOnFinished(ev -> {
                            if (epoch == connectEpoch.get() && !authRequestInFlight && state.username == null && !net.isConnected()) {
                                connectToServerAsync(cleanHost, cleanPort, null, null);
                            }
                        });
                        hostWaitRetryTimer.play();
                    }
                } else {
                    loginPane.setServerIndicator(false, "Mất kết nối (" + cleanHost + ":" + cleanPort + ")");
                }
                if (onFailure != null) onFailure.accept(msg);
            } else {
                reconnectAttempts = 0;
                state.currentHost = net.getHost();
                state.currentPort = net.getPort();
                state.currentTls = net.isUsingTls();
                prefs.saveServerAddress(cleanHost, cleanPort);
                String protoLabel = net.isUsingTls() ? "WSS/TLS" : "WS";
                if (hostIsSelf) {
                    String myIp = RadminNetworkHelper.detectRadminIp();
                    loginPane.setServerIndicator(true, "Host · " + radminNetName + " ("
                            + (myIp.isEmpty() ? cleanHost : myIp) + ":" + cleanPort + ")");
                } else {
                    loginPane.setServerIndicator(true, radminNetName + " · " + cleanHost + ":" + cleanPort + " (" + protoLabel + ")");
                }
                if (onReady != null) onReady.run();
            }
        }));
    }

    private void handleWsOpen() {
        reconnectAttempts = 0;
        if (state.username != null && !state.intentionalLogout && !prefs.getSessionToken().isBlank()) {
            Map<String, Object> msg = new LinkedHashMap<>();
            msg.put("type", "resume_session");
            msg.put("sessionToken", prefs.getSessionToken());
            net.sendJson(msg);
        }
    }

    private void handleWsClose(String reason) {
        if (state.intentionalLogout || state.username == null) {
            loginPane.setServerIndicator(false, "Chưa kết nối");
            return;
        }
        if (reconnectAttempts >= MAX_RECONNECT_ATTEMPTS) {
            toasts.show("Mất kết nối máy chủ. Vui lòng đăng nhập lại.", "error");
            performLocalLogoutUIReset();
            return;
        }
        reconnectAttempts++;
        toasts.show("Đang kết nối lại (" + reconnectAttempts + "/" + MAX_RECONNECT_ATTEMPTS + ")...", "info");
        PauseTransition wait = new PauseTransition(Duration.millis(1500));
        wait.setOnFinished(e -> {
            if (state.intentionalLogout || state.username == null) return;
            net.connect(state.currentHost, state.currentPort).whenComplete((ok, ex) -> Platform.runLater(() -> {
                if (ex != null) {
                    handleWsClose(ex.getMessage());
                } else {
                    reconnectAttempts = 0;
                }
            }));
        });
        wait.play();
    }

    // ── Auth & Navigation ────────────────────────────────────────────────────

    private LoginPane.Actions buildLoginActions() {
        return new LoginPane.Actions() {
            @Override
            public void onLogin(String username, String password, String host, int port) {
                loginPane.setError("");
                authRequestInFlight = true;
                loginPane.setLoginBusy(true, "Đang đăng nhập...");
                Runnable sendLogin = () -> {
                    Map<String, Object> req = new LinkedHashMap<>();
                    req.put("type", "login");
                    req.put("username", username);
                    req.put("password", password);
                    net.sendJson(req);
                };
                if (net.isConnected() && Objects.equals(net.getHost(), host) && net.getPort() == port) {
                    sendLogin.run();
                } else {
                    state.resumingSession = false;
                    net.close(true);
                    connectToServerAsync(host, port, sendLogin, err -> {
                        authRequestInFlight = false;
                        loginPane.setLoginBusy(false, "Đăng nhập");
                        loginPane.setError(err);
                    });
                }
            }

            @Override
            public void onRegister(String username, String phone, String password, String host, int port) {
                loginPane.setError("");
                authRequestInFlight = true;
                loginPane.setRegisterBusy(true, "Đang đăng ký...");
                Runnable sendReg = () -> {
                    Map<String, Object> req = new LinkedHashMap<>();
                    req.put("type", "register");
                    req.put("username", username);
                    req.put("phone", phone);
                    req.put("password", password);
                    net.sendJson(req);
                };
                if (net.isConnected() && Objects.equals(net.getHost(), host) && net.getPort() == port) {
                    sendReg.run();
                } else {
                    state.resumingSession = false;
                    net.close(true);
                    connectToServerAsync(host, port, sendReg, err -> {
                        authRequestInFlight = false;
                        loginPane.setRegisterBusy(false, "Tạo tài khoản mới");
                        loginPane.setError(err);
                    });
                }
            }

            @Override
            public void onCancelSessionRestore() {
                state.resumingSession = false;
                prefs.clearSession();
                loginPane.showLoginFormMode();
            }

            @Override
            public void onConnectServer(String host, int port) {
                loginPane.setError("");
                state.resumingSession = false;
                net.close(true);
                connectToServerAsync(host, port, () -> {
                    prefs.saveServerAddress(net.getHost(), net.getPort(), true);
                    loginPane.setError("");
                }, err -> loginPane.setError(err));
            }
        };
    }

    private void performLogout() {
        if (!ModalSupport.confirm("Đăng xuất", "Bạn có chắc muốn đăng xuất khỏi tài khoản " + state.username + "?")) {
            return;
        }
        state.intentionalLogout = true;
        String token = prefs.getSessionToken();
        if (net.isConnected()) {
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("type", "disconnect");
            if (!token.isBlank()) req.put("sessionToken", token);
            net.sendJson(req);
        }
        prefs.clearSession();
        performLocalLogoutUIReset();
    }

    private void performLocalLogoutUIReset() {
        periodicRefreshTimer.stop();
        modals.closeAll();
        mediaViewer.close();
        chatArea.shutdown();
        state.resetForLogout();
        loginPane.clearPassword();
        loginPane.showLoginFormMode();
        loginPane.setLoginBusy(false, "Đăng nhập");
        chatArea.showEmptyState();
        rightPanel.setVisible(false);
        rightPanel.setManaged(false);
        onShowLoginShell.run();
    }

    private void showMainPanel(String panelName) {
        state.currentPanel = "contacts".equals(panelName) ? "contacts" : "chats";
        leftSidebar.setActivePanel(state.currentPanel);
        convList.setPanelMode(state.currentPanel);

        if ("contacts".equals(state.currentPanel)) {
            chatArea.setVisible(false);
            chatArea.setManaged(false);
            rightPanel.setVisible(false);
            rightPanel.setManaged(false);
            contactsView.setVisible(true);
            contactsView.setManaged(true);
            contactsView.render();
        } else {
            contactsView.setVisible(false);
            contactsView.setManaged(false);
            chatArea.setVisible(true);
            chatArea.setManaged(true);
            Conversation cur = state.currentConvId != null ? state.conversations.get(state.currentConvId) : null;
            if (cur != null) {
                chatArea.showChatForConversation(cur);
            } else {
                chatArea.showEmptyState();
            }
            updateRightPanelVisibility();
        }
    }

    private void updateRightPanelVisibility() {
        boolean show = "chats".equals(state.currentPanel)
                && state.rightPanelOpen
                && state.currentConvId != null
                && state.conversations.containsKey(state.currentConvId);
        rightPanel.setVisible(show);
        rightPanel.setManaged(show);
        chatArea.setRightPanelBtnActive(show);
        if (show) rightPanel.render();
    }

    private void selectConversation(String convId) {
        if (convId == null || convId.isBlank()) return;
        Conversation conv = state.conversations.get(convId);
        if (conv == null) return;

        state.currentConvId = convId;
        state.pendingRestoreConvId = null;
        if (state.username != null) {
            prefs.saveActiveConv(state.username, convId);
        }
        conv.unread = 0;
        chatArea.exitMultiSelectMode();
        chatArea.closeMsgSearch();
        chatArea.clearReply();
        chatArea.clearTypingIndicator();

        if (!"chats".equals(state.currentPanel)) {
            showMainPanel("chats");
        }
        chatArea.showChatForConversation(conv);
        convList.renderConversationList();
        updateUnreadTotalBadges();
        updateRightPanelVisibility();

        Map<String, Object> hist = new LinkedHashMap<>();
        hist.put("type", "history");
        hist.put("conversationId", convId);
        net.sendJson(hist);

        Map<String, Object> markRead = new LinkedHashMap<>();
        markRead.put("type", "mark_read");
        markRead.put("conversationId", convId);
        net.sendJson(markRead);

        if ("dm".equals(conv.type) && conv.name != null) {
            requestUserProfile(conv.name);
        }
    }

    private void startDirectChat(String targetUsername) {
        if (targetUsername == null || targetUsername.isBlank() || Objects.equals(targetUsername, state.username)) return;
        String convId = Models.dmConvId(state.username, targetUsername);
        Conversation conv = state.ensureConversation(convId, "dm", targetUsername);
        if (conv.name == null || conv.name.isBlank()) conv.name = targetUsername;
        selectConversation(convId);
    }

    private void tryRestoreActiveConv() {
        if (state.pendingRestoreConvId == null || state.pendingRestoreConvId.isBlank()) return;
        String targetId = state.pendingRestoreConvId;
        if (state.conversations.containsKey(targetId)) {
            state.pendingRestoreConvId = null;
            selectConversation(targetId);
            return;
        }
        // [CHAT - Group] Khôi phục cuộc trò chuyện nhóm đã lưu theo prefix "group:"
        if (targetId.startsWith("group:")) {
            GroupInfo g = state.groups.get(targetId.substring(6));
            if (g != null) {
                state.ensureConversation(targetId, "group", g.name);
                state.pendingRestoreConvId = null;
                selectConversation(targetId);
            }
        }
    }

    private void updateUnreadTotalBadges() {
        int total = 0;
        for (Conversation c : state.conversations.values()) {
            if (!state.mutedConversations.contains(c.id)) {
                total += Math.max(0, c.unread);
            }
        }
        leftSidebar.updateUnreadBadge(total);
        convList.updateUnreadBadge(total);
    }

    private void updateFriendReqBadges() {
        int count = state.pendingRequests.size();
        leftSidebar.updateFriendRequestBadge(count);
        convList.updateFriendRequestBadge(count);
    }

    private void requestUserProfile(String username) {
        if (username == null || username.isBlank()) return;
        if (state.profileRequests.contains(username)) return;
        state.profileRequests.add(username);
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("type", "user_profile");
        req.put("username", username);
        net.sendJson(req);
    }

    private void refreshAvatarAndPresenceUI() {
        if (state.username != null) {
            net.invalidateImageCache("/api/files/avatar?username=" + state.username);
        }
        leftSidebar.refreshOwnAvatar();
        convList.renderConversationList();
        chatArea.updateHeaderStatus();
        if ("contacts".equals(state.currentPanel)) contactsView.render();
        if (rightPanel.isVisible()) rightPanel.render();
    }

    // ── Incoming Server WebSocket Dispatch ───────────────────────────────────

    private void handleServerMessage(JsonObject msg) {
        String type = str(msg, "type");
        switch (type) {
            case "login_result" -> handleLoginResult(msg);
            case "register_result" -> handleRegisterResult(msg);
            case "search_results" -> handleSearchResults(msg);
            case "private_message", "group_message", "file_share" -> handleIncomingChatOrFile(msg);
            case "group_created" -> handleGroupCreated(msg);
            case "group_list" -> handleGroupList(msg);
            case "group_updated" -> handleGroupUpdated(msg);
            case "group_deleted", "group_left" -> handleGroupRemoved(msg);
            case "conversation_list" -> handleConversationList(msg);
            case "blocked_users" -> handleBlockedUsers(msg);
            case "user_list" -> handleUserList(msg);
            case "history" -> handleHistory(msg);
            case "read_receipt" -> handleReadReceipt(msg);
            case "typing" -> handleTyping(msg);
            case "friend_request" -> handleFriendRequestMsg(msg);
            case "friend_accept" -> handleFriendAccept(msg);
            case "friend_reject" -> handleFriendReject(msg);
            case "friend_cancel" -> handleFriendCancel(msg);
            case "unfriend" -> handleUnfriend(msg);
            case "friend_list" -> handleFriendList(msg);
            case "friend_requests_list" -> handleFriendRequestsList(msg);
            case "user_profile" -> handleUserProfile(msg);
            case "posts_result" -> handlePostsResult(msg);
            case "post_created" -> handlePostCreated(msg);
            case "profile_updated" -> handleProfileUpdated(msg);
            case "message_reaction" -> handleMessageReaction(msg);
            case "message_revoked" -> handleMessageRevoked(msg);
            case "message_hidden" -> handleMessageHidden(msg);
            case "message_pinned" -> handleMessagePinned(msg);
            case "message_starred" -> handleMessageStarred(msg);
            case "conversation_deleted" -> handleConversationDeleted(msg);
            case "user_blocked" -> handleUserBlocked(msg, true);
            case "user_unblocked" -> handleUserBlocked(msg, false);
            case "mute_conversation" -> handleMuteConversation(msg);
            case "error" -> {
                String err = firstNonBlank(str(msg, "content"), "Đã xảy ra lỗi từ máy chủ.");
                if (state.username == null) {
                    authRequestInFlight = false;
                    loginPane.setLoginBusy(false, "Đăng nhập");
                    loginPane.setRegisterBusy(false, "Tạo tài khoản mới");
                    loginPane.setError(err);
                } else {
                    toasts.show(err, "error");
                }
            }
            default -> {
                // Bỏ qua thông điệp không dùng tới trên UI
            }
        }
    }

    private void handleLoginResult(JsonObject msg) {
        authRequestInFlight = false;
        boolean success = bool(msg, "success", false);
        loginPane.setLoginBusy(false, "Đăng nhập");
        if (!success) {
            String err = firstNonBlank(str(msg, "content"), "Đăng nhập thất bại.");
            if (state.resumingSession) {
                state.resumingSession = false;
                prefs.clearSession();
                loginPane.showLoginFormMode();
                loginPane.setError("Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.");
            } else {
                loginPane.setError(err);
            }
            return;
        }

        state.username = str(msg, "username");
        state.intentionalLogout = false;
        state.resumingSession = false;
        String token = str(msg, "sessionToken");
        if (!token.isBlank()) {
            prefs.saveSession(state.username, token);
        }
        state.pinnedConversations.clear();
        state.pinnedConversations.addAll(prefs.getPinnedConversations(state.username));
        state.pendingRestoreConvId = prefs.getSavedActiveConv(state.username);

        stage.setTitle("ZChat — " + state.username);
        leftSidebar.refreshOwnAvatar();
        showMainPanel("chats");
        onShowChatShell.run();
        periodicRefreshTimer.playFromStart();

        requestUserProfile(state.username);
    }

    private void handleRegisterResult(JsonObject msg) {
        authRequestInFlight = false;
        boolean success = bool(msg, "success", false);
        loginPane.setRegisterBusy(false, "Tạo tài khoản mới");
        if (success) {
            if (loginPane.isRegisterMode()) loginPane.toggleAuthMode();
            loginPane.setError("");
            toasts.show(firstNonBlank(str(msg, "content"), "Đăng ký thành công! Hãy đăng nhập."), "success");
        } else {
            loginPane.setError(firstNonBlank(str(msg, "content"), "Đăng ký thất bại."));
        }
    }

    private void handleSearchResults(JsonObject msg) {
        List<SearchUserItem> list = new ArrayList<>();
        for (JsonElement el : arr(msg, "searchResults")) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            SearchUserItem item = new SearchUserItem();
            item.username = str(o, "username");
            item.phone = str(o, "phone");
            item.relationship = str(o, "relationship");
            item.requestId = str(o, "requestId");
            if (!item.username.isBlank()) list.add(item);
        }

        // Cập nhật kết quả tìm kiếm sidebar
        if (state.topSearchPhonePending) {
            state.topSearchPhonePending = false;
            state.topSearchPhoneResults = list;
            if (!list.isEmpty()) {
                SearchUserItem first = list.get(0);
                prefs.saveRecentPhoneSearch(first.username, first.phone);
                prefs.saveRecentSearch(makeRecent("user", first.username, first.username, first.phone));
            }
            convList.renderSidebarSearchResults();
        }

        // Cập nhật kết quả tìm trong AddFriendModal nếu đang mở
        if (list.isEmpty()) {
            FriendAndProfileDialogs.showPhoneNotFound();
        } else {
            SearchUserItem first = list.get(0);
            prefs.saveRecentPhoneSearch(first.username, first.phone);
            FriendAndProfileDialogs.renderRecentPhoneList(state, net, prefs, dialogActions);

            UserProfileInfo prof = new UserProfileInfo();
            prof.username = first.username;
            prof.phone = first.phone;
            prof.relationship = first.relationship;
            prof.requestId = first.requestId;
            prof.online = state.isOnline(first.username);
            prof.lastSeen = state.lastSeenMap.getOrDefault(first.username, "");
            state.viewedProfile = prof;
            FriendAndProfileDialogs.renderViewedProfileCardInAddFriend(modals, state, net, dialogActions);
        }
    }

    // [CHAT - P2P] [CHAT - Group] [CHAT - File] Xử lý tin nhắn 1-1 P2P, tin nhắn nhóm Multicast và chia sẻ tệp FTP
    private void handleIncomingChatOrFile(JsonObject msg) {
        String type = str(msg, "type");
        String convId = str(msg, "conversationId");
        String from = firstNonBlank(str(msg, "username"), str(msg, "from"), str(msg, "sender"));
        String to = firstNonBlank(str(msg, "to"), str(msg, "receiver"));
        String groupId = str(msg, "groupId");

        if (convId.isBlank()) {
            if (!groupId.isBlank()) convId = "group:" + groupId;
            else if (!from.isBlank() && !to.isBlank()) convId = Models.dmConvId(from, to);
        }
        if (convId.isBlank()) return;

        boolean isGroup = convId.startsWith("group:") || !groupId.isBlank() || "group_message".equals(type);
        String gid = isGroup ? (groupId.isBlank() ? convId.replace("group:", "") : groupId) : "";
        String convType = isGroup ? "group" : "dm";
        String convName = isGroup
                ? firstNonBlank(str(msg, "groupName"), state.groups.containsKey(gid) ? state.groups.get(gid).name : gid)
                : (Objects.equals(from, state.username) ? to : from);

        Conversation conv = state.ensureConversation(convId, convType, convName);
        if (conv.name == null || conv.name.isBlank()) conv.name = convName;

        MessageItem m = parseMessageItem(msg, convId);
        // Nếu là tin nhắn đang gõ gửi tới cuộc trò chuyện hiện tại -> xóa chỉ báo gõ
        if (!Objects.equals(m.from, state.username) && Objects.equals(convId, state.currentConvId)) {
            chatArea.clearTypingIndicator();
        }

        boolean dup = false;
        if (m.messageId != null && !m.messageId.isBlank()) {
            for (int i = conv.messages.size() - 1; i >= 0; i--) {
                if (Objects.equals(conv.messages.get(i).messageId, m.messageId)) {
                    conv.messages.set(i, m);
                    dup = true;
                    break;
                }
            }
        }
        if (!dup) conv.messages.add(m);

        conv.lastMsg = Models.computeLastMessagePreview(conv, state.username);
        conv.lastTime = Models.formatTime(m.timestamp);
        conv.lastTimestamp = m.timestamp;

        boolean isActiveChat = Objects.equals(convId, state.currentConvId) && "chats".equals(state.currentPanel);
        if (!isActiveChat && !Objects.equals(m.from, state.username) && !"system".equals(m.type)) {
            conv.unread++;
            maybePlayNotification(conv, m);
        } else if (isActiveChat && !Objects.equals(m.from, state.username)) {
            Map<String, Object> markRead = new LinkedHashMap<>();
            markRead.put("type", "mark_read");
            markRead.put("conversationId", convId);
            net.sendJson(markRead);
        }

        convList.renderConversationList();
        updateUnreadTotalBadges();
        if (isActiveChat) {
            if (dup) chatArea.renderMessages(false);
            else chatArea.appendSingleMessage(m);
            if (rightPanel.isVisible()) rightPanel.render();
        }
    }

    // [CHAT - History] Nạp lịch sử tin nhắn & tin nhắn ghim từ SQLite khi chọn cuộc trò chuyện
    private void handleHistory(JsonObject msg) {
        String convId = str(msg, "conversationId");
        if (convId.isBlank()) return;
        boolean isGroup = convId.startsWith("group:");
        String convType = isGroup ? "group" : "dm";
        String convName;
        if (isGroup) {
            String gid = convId.substring(6);
            convName = state.groups.containsKey(gid) ? state.groups.get(gid).name : gid;
        } else {
            convName = extractDmPeer(convId);
        }
        Conversation conv = state.ensureConversation(convId, convType, convName);
        conv.messages.clear();

        for (JsonElement el : arr(msg, "messages")) {
            if (!el.isJsonObject()) continue;
            MessageItem m = parseMessageItem(el.getAsJsonObject(), convId);
            conv.messages.add(m);
        }

        if (msg.has("pinnedMessage") && msg.get("pinnedMessage").isJsonObject()) {
            conv.pinnedMessage = parsePinnedMessage(msg.getAsJsonObject("pinnedMessage"));
        } else {
            conv.pinnedMessage = null;
        }
        String peerRead = str(msg, "peerLastReadAt");
        if (!peerRead.isBlank()) {
            conv.peerLastReadAt = peerRead;
        }

        conv.lastMsg = Models.computeLastMessagePreview(conv, state.username);
        if (!conv.messages.isEmpty()) {
            MessageItem last = conv.messages.get(conv.messages.size() - 1);
            conv.lastTime = Models.formatTime(last.timestamp);
            conv.lastTimestamp = last.timestamp;
        }

        if (Objects.equals(convId, state.currentConvId)) {
            chatArea.renderPinnedBanner();
            chatArea.renderMessages(true);
            if (rightPanel.isVisible()) rightPanel.render();
        }
        convList.renderConversationList();
    }

    private void handleReadReceipt(JsonObject msg) {
        String convId = str(msg, "conversationId");
        String reader = str(msg, "username");
        String readAt = str(msg, "readAt");
        if (convId.isBlank() || reader.isBlank() || Objects.equals(reader, state.username) || readAt.isBlank()) return;
        Conversation conv = state.conversations.get(convId);
        if (conv == null) return;
        if (conv.peerLastReadAt == null || conv.peerLastReadAt.isBlank() || readAt.compareTo(conv.peerLastReadAt) > 0) {
            conv.peerLastReadAt = readAt;
        }
        if (Objects.equals(convId, state.currentConvId)) {
            chatArea.updateLastDeliveryPill();
        }
    }

    // [CHAT - Group] Tạo nhóm mới và tham gia MulticastSocket trên backend
    private void handleGroupCreated(JsonObject msg) {
        String groupId = str(msg, "groupId");
        String groupName = firstNonBlank(str(msg, "groupName"), "Nhóm mới");
        if (groupId.isBlank()) return;

        GroupInfo g = state.groups.computeIfAbsent(groupId, k -> new GroupInfo());
        g.id = groupId;
        g.name = groupName;
        String owner = str(msg, "username");
        if (!owner.isBlank()) g.createdBy = owner;
        String av = str(msg, "avatarPath");
        if (!av.isBlank()) g.avatarPath = av;
        g.members.clear();
        for (JsonElement el : arr(msg, "members")) {
            if (el.isJsonPrimitive()) g.members.add(el.getAsString());
        }

        String convId = "group:" + groupId;
        Conversation conv = state.ensureConversation(convId, "group", g.name);
        conv.name = g.name;
        convList.renderConversationList();
        if ("contacts".equals(state.currentPanel)) contactsView.render();

        if (Objects.equals(owner, state.username)) {
            selectConversation(convId);
            toasts.show("Đã tạo nhóm \"" + g.name + "\"", "success");
        }
    }

    private void handleGroupList(JsonObject msg) {
        Set<String> seen = new HashSet<>();
        for (JsonElement el : arr(msg, "groups")) {
            if (!el.isJsonObject()) continue;
            JsonObject go = el.getAsJsonObject();
            GroupInfo g = parseGroupInfo(go);
            if (g.id == null || g.id.isBlank()) continue;
            seen.add(g.id);
            state.groups.put(g.id, g);
            boolean deleted = bool(go, "conversationDeleted", false);
            if (!deleted) {
                Conversation conv = state.ensureConversation("group:" + g.id, "group", g.name);
                conv.name = g.name;
            }
        }
        state.groups.keySet().removeIf(id -> !seen.contains(id));
        convList.renderConversationList();
        if ("contacts".equals(state.currentPanel)) contactsView.render();
        if (state.currentConvId != null && state.currentConvId.startsWith("group:")) {
            chatArea.updateHeaderStatus();
            chatArea.updateComposerPermissions();
        }
        if (rightPanel.isVisible()) rightPanel.render();
        tryRestoreActiveConv();
    }

    private void handleGroupUpdated(JsonObject msg) {
        GroupInfo g = parseGroupInfo(msg);
        if (g.id == null || g.id.isBlank()) return;
        GroupInfo old = state.groups.get(g.id);
        state.groups.put(g.id, g);

        if (old != null && !Objects.equals(old.avatarPath, g.avatarPath)) {
            if (old.avatarPath != null) net.invalidateImageCache(old.avatarPath);
            if (g.avatarPath != null) net.invalidateImageCache(g.avatarPath);
        }

        String convId = "group:" + g.id;
        Conversation conv = state.conversations.get(convId);
        if (conv != null) {
            conv.name = g.name;
        }
        convList.renderConversationList();
        if ("contacts".equals(state.currentPanel)) contactsView.render();
        if (Objects.equals(state.currentConvId, convId)) {
            chatArea.updateHeaderStatus();
            chatArea.updateComposerPermissions();
            if (rightPanel.isVisible()) rightPanel.render();
        }
    }

    private void handleGroupRemoved(JsonObject msg) {
        String groupId = firstNonBlank(str(msg, "groupId"), str(msg, "id"));
        String kickedBy = str(msg, "kickedBy");
        if (groupId.isBlank()) return;

        GroupInfo removed = state.groups.remove(groupId);
        String convId = "group:" + groupId;
        state.conversations.remove(convId);
        state.pinnedConversations.remove(convId);
        if (state.username != null) prefs.savePinnedConversations(state.username, state.pinnedConversations);

        if (Objects.equals(state.currentConvId, convId)) {
            state.currentConvId = null;
            if (state.username != null) prefs.clearActiveConv(state.username);
            chatArea.showEmptyState();
            updateRightPanelVisibility();
        }
        convList.renderConversationList();
        if ("contacts".equals(state.currentPanel)) contactsView.render();
        updateUnreadTotalBadges();

        if (!kickedBy.isBlank()) {
            toasts.show("Bạn đã bị " + kickedBy + " mời khỏi nhóm" + (removed != null ? " " + removed.name : ""), "info");
        } else if ("group_deleted".equals(str(msg, "type"))) {
            toasts.show("Nhóm " + (removed != null ? removed.name : groupId) + " đã giải tán.", "info");
        }
    }

    private void handleConversationList(JsonObject msg) {
        for (JsonElement el : arr(msg, "conversations")) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            String convId = str(o, "conversationId");
            if (convId.isBlank()) continue;
            boolean isGroup = convId.startsWith("group:");
            String name = convId;
            if (isGroup) {
                String gid = convId.substring(6);
                name = state.groups.containsKey(gid) ? state.groups.get(gid).name : gid;
            } else if (convId.startsWith("dm:") || convId.startsWith("dm_")) {
                name = extractDmPeer(convId);
            }
            Conversation conv = state.ensureConversation(convId, isGroup ? "group" : "dm", name);
            if (!name.isBlank()) conv.name = name;
            String lastMsg = str(o, "lastMessage");
            String lastTs = str(o, "lastTimestamp");
            if (!lastMsg.isBlank() || conv.lastMsg == null || conv.lastMsg.isBlank()) {
                conv.lastMsg = lastMsg;
            }
            conv.lastTimestamp = lastTs;
            conv.lastTime = Models.formatTime(lastTs);
            conv.unread = intVal(o, "unread", 0);
            if (bool(o, "muted", false)) {
                state.mutedConversations.add(convId);
            } else {
                state.mutedConversations.remove(convId);
            }
        }
        convList.renderConversationList();
        updateUnreadTotalBadges();
        tryRestoreActiveConv();
    }

    private String extractDmPeer(String dmConvId) {
        if (dmConvId == null) return "";
        if (dmConvId.startsWith("dm:")) {
            String body = dmConvId.substring(3);
            if (state.username != null) {
                String prefix = state.username + ":";
                String suffix = ":" + state.username;
                if (body.startsWith(prefix)) return body.substring(prefix.length());
                if (body.endsWith(suffix)) return body.substring(0, body.length() - suffix.length());
            }
            int idx = body.indexOf(':');
            return idx > 0 ? body.substring(idx + 1) : body;
        }
        if (dmConvId.startsWith("dm_") && state.username != null) {
            String body = dmConvId.substring(3);
            String prefix = state.username + "_";
            String suffix = "_" + state.username;
            if (body.startsWith(prefix)) return body.substring(prefix.length());
            if (body.endsWith(suffix)) return body.substring(0, body.length() - suffix.length());
            int idx = body.indexOf('_');
            return idx > 0 ? body.substring(idx + 1) : body;
        }
        return dmConvId;
    }

    private void handleBlockedUsers(JsonObject msg) {
        state.blockedUsers.clear();
        for (JsonElement el : arr(msg, "users")) {
            if (el.isJsonPrimitive()) state.blockedUsers.add(el.getAsString());
        }
        if (rightPanel.isVisible()) rightPanel.render();
    }

    private void handleUserList(JsonObject msg) {
        state.onlineUsers.clear();
        for (JsonElement el : arr(msg, "users")) {
            if (el.isJsonPrimitive()) state.onlineUsers.add(el.getAsString());
        }
        if (msg.has("lastSeenMap") && msg.get("lastSeenMap").isJsonObject()) {
            JsonObject lsm = msg.getAsJsonObject("lastSeenMap");
            for (Map.Entry<String, JsonElement> entry : lsm.entrySet()) {
                if (entry.getValue() != null && entry.getValue().isJsonPrimitive()) {
                    state.lastSeenMap.put(entry.getKey(), entry.getValue().getAsString());
                }
            }
        }
        for (FriendInfo f : state.friends) {
            f.online = state.isOnline(f.username);
            if (state.lastSeenMap.containsKey(f.username)) {
                f.lastSeen = state.lastSeenMap.get(f.username);
            }
        }
        convList.renderConversationList();
        chatArea.updateHeaderStatus();
        if ("contacts".equals(state.currentPanel)) contactsView.render();
        if (rightPanel.isVisible()) rightPanel.render();
    }

    // [CHAT - State] Nhận sự kiện đang nhập (typing indicator) cho chat 1-1 và chat nhóm
    private void handleTyping(JsonObject msg) {
        String sender = firstNonBlank(str(msg, "username"), str(msg, "from"));
        String groupId = str(msg, "groupId");
        String to = str(msg, "to");
        if (sender.isBlank() || Objects.equals(sender, state.username)) return;

        String targetConv = !groupId.isBlank() ? ("group:" + groupId) : Models.dmConvId(sender, to);
        if (Objects.equals(targetConv, state.currentConvId)) {
            chatArea.showTypingIndicator(sender);
        }
    }

    private void handleFriendRequestMsg(JsonObject msg) {
        String status = str(msg, "status");
        String requestId = str(msg, "requestId");
        String from = firstNonBlank(str(msg, "username"), str(msg, "from"));
        String to = str(msg, "to");
        String ts = str(msg, "timestamp");

        if ("sent".equals(status)) {
            if (!to.isBlank() && !requestId.isBlank()) {
                state.pendingSentByTarget.put(to, requestId);
            }
            toasts.show("Đã gửi lời mời kết bạn tới " + to, "success");
        } else {
            FriendRequestInfo req = new FriendRequestInfo();
            req.requestId = requestId;
            req.sender = from;
            req.createdAt = ts;
            state.pendingRequests.removeIf(r -> Objects.equals(r.requestId, requestId) || Objects.equals(r.sender, from));
            state.pendingRequests.add(0, req);
            updateFriendReqBadges();
            toasts.show(from + " đã gửi cho bạn lời mời kết bạn", "info");
        }

        refreshRelationshipUIs(from.isBlank() ? to : from);
    }

    private void handleFriendAccept(JsonObject msg) {
        String from = firstNonBlank(str(msg, "username"), str(msg, "from"));
        String to = str(msg, "to");
        String other = Objects.equals(from, state.username) ? to : from;

        state.pendingRequests.removeIf(r -> Objects.equals(r.sender, other));
        state.pendingSentByTarget.remove(other);
        if (!other.isBlank() && !state.isFriend(other)) {
            FriendInfo fi = new FriendInfo();
            fi.username = other;
            fi.online = state.isOnline(other);
            fi.lastSeen = state.lastSeenMap.getOrDefault(other, "");
            state.friends.add(fi);
        }
        updateFriendReqBadges();
        toasts.show("Bạn và " + other + " đã trở thành bạn bè!", "success");
        refreshRelationshipUIs(other);
    }

    private void handleFriendReject(JsonObject msg) {
        String reqId = str(msg, "requestId");
        String from = str(msg, "username");
        String to = str(msg, "to");
        state.pendingRequests.removeIf(r -> Objects.equals(r.requestId, reqId) || Objects.equals(r.sender, from));
        if (!to.isBlank()) state.pendingSentByTarget.remove(to);
        if (!from.isBlank()) state.pendingSentByTarget.remove(from);
        updateFriendReqBadges();
        refreshRelationshipUIs(Objects.equals(from, state.username) ? to : from);
    }

    private void handleFriendCancel(JsonObject msg) {
        String reqId = str(msg, "requestId");
        String from = str(msg, "username");
        String to = str(msg, "to");
        state.pendingRequests.removeIf(r -> Objects.equals(r.requestId, reqId) || Objects.equals(r.sender, from));
        if (!to.isBlank()) state.pendingSentByTarget.remove(to);
        updateFriendReqBadges();
        refreshRelationshipUIs(Objects.equals(from, state.username) ? to : from);
    }

    private void handleUnfriend(JsonObject msg) {
        String other = firstNonBlank(str(msg, "username"), str(msg, "to"));
        state.friends.removeIf(f -> Objects.equals(f.username, other));
        state.pendingSentByTarget.remove(other);
        toasts.show("Đã hủy kết bạn với " + other, "info");
        refreshRelationshipUIs(other);
    }

    private void handleFriendList(JsonObject msg) {
        state.friends.clear();
        for (JsonElement el : arr(msg, "friendList")) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            FriendInfo fi = new FriendInfo();
            fi.username = str(o, "username");
            fi.since = str(o, "since");
            fi.online = bool(o, "online", state.isOnline(fi.username));
            fi.lastSeen = str(o, "lastSeen");
            fi.conversationDeleted = bool(o, "conversationDeleted", false);
            if (!fi.lastSeen.isBlank()) state.lastSeenMap.put(fi.username, fi.lastSeen);
            if (!fi.username.isBlank()) state.friends.add(fi);
            if (!fi.conversationDeleted && state.username != null && state.pendingRestoreConvId != null) {
                String dmId = Models.dmConvId(state.username, fi.username);
                if (dmId.equals(state.pendingRestoreConvId)) {
                    state.ensureConversation(dmId, "dm", fi.username);
                }
            }
        }
        convList.renderConversationList();
        chatArea.updateStrangerBanner();
        if ("contacts".equals(state.currentPanel)) contactsView.render();
        if (rightPanel.isVisible()) rightPanel.render();
        tryRestoreActiveConv();
    }

    private void handleFriendRequestsList(JsonObject msg) {
        state.pendingRequests.clear();
        for (JsonElement el : arr(msg, "pendingRequests")) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            FriendRequestInfo fr = new FriendRequestInfo();
            fr.requestId = str(o, "requestId");
            fr.sender = firstNonBlank(str(o, "sender"), str(o, "username"));
            fr.createdAt = firstNonBlank(str(o, "createdAt"), str(o, "timestamp"));
            if (!fr.sender.isBlank()) state.pendingRequests.add(fr);
        }
        updateFriendReqBadges();
        if ("contacts".equals(state.currentPanel)) contactsView.render();
    }

    private void handleUserProfile(JsonObject msg) {
        String uname = str(msg, "username");
        if (uname.isBlank()) return;
        state.profileRequests.remove(uname);

        UserProfileInfo p = state.userProfiles.computeIfAbsent(uname, k -> new UserProfileInfo());
        p.username = uname;
        if (!str(msg, "phone").isBlank()) p.phone = str(msg, "phone");
        if (!str(msg, "status").isBlank()) p.relationship = str(msg, "status");
        if (!str(msg, "requestId").isBlank()) p.requestId = str(msg, "requestId");
        String contentStatus = str(msg, "content");
        if (!contentStatus.isBlank()) p.online = "online".equalsIgnoreCase(contentStatus);
        if (!str(msg, "lastSeen").isBlank()) {
            p.lastSeen = str(msg, "lastSeen");
            state.lastSeenMap.put(uname, p.lastSeen);
        }
        if (msg.has("avatarPath") && !msg.get("avatarPath").isJsonNull()) {
            String nextAv = str(msg, "avatarPath");
            if (!Objects.equals(p.avatarPath, nextAv)) {
                if (p.avatarPath != null) net.invalidateImageCache(p.avatarPath);
                net.invalidateImageCache("/api/files/avatar?username=" + uname);
            }
            p.avatarPath = nextAv;
        }
        if (Objects.equals(state.viewedProfile != null ? state.viewedProfile.username : null, uname)) {
            state.viewedProfile = p;
            FriendAndProfileDialogs.renderViewedProfileCardInAddFriend(modals, state, net, dialogActions);
        }
        if (Objects.equals(uname, state.username)) leftSidebar.refreshOwnAvatar();
        convList.renderConversationList();
        chatArea.updateHeaderStatus();
        chatArea.updateStrangerBanner();
    }

    private void handlePostsResult(JsonObject msg) {
        String uname = str(msg, "username");
        UserProfileInfo prof = state.userProfiles.computeIfAbsent(uname, k -> new UserProfileInfo());
        prof.username = uname;
        if (msg.has("profile") && msg.get("profile").isJsonObject()) {
            JsonObject po = msg.getAsJsonObject("profile");
            if (po.has("avatarPath") && !po.get("avatarPath").isJsonNull()) {
                prof.avatarPath = str(po, "avatarPath");
            }
            if (po.has("coverPath") && !po.get("coverPath").isJsonNull()) {
                prof.coverPath = str(po, "coverPath");
            }
            if (po.has("bio") && !po.get("bio").isJsonNull()) {
                prof.bio = str(po, "bio");
            }
            if (po.has("phone") && !po.get("phone").isJsonNull()) {
                prof.phone = str(po, "phone");
            }
            if (po.has("lastSeen") && !po.get("lastSeen").isJsonNull()) {
                prof.lastSeen = str(po, "lastSeen");
                state.lastSeenMap.put(uname, prof.lastSeen);
            }
        }
        prof.online = Objects.equals(uname, state.username) || state.isOnline(uname);

        List<PostInfo> posts = new ArrayList<>();
        for (JsonElement el : arr(msg, "posts")) {
            if (!el.isJsonObject()) continue;
            JsonObject o = el.getAsJsonObject();
            PostInfo pi = new PostInfo();
            pi.postId = str(o, "postId");
            pi.username = str(o, "username");
            pi.content = str(o, "content");
            pi.imageFileId = str(o, "imageFileId");
            pi.timestamp = str(o, "timestamp");
            posts.add(pi);
        }

        state.lastProfilePayload = prof;
        state.lastProfilePosts = posts;
        if (Objects.equals(state.profileTarget, uname)) {
            FriendAndProfileDialogs.renderProfileContent(modals, state, net, dialogActions);
        }
    }

    private void handlePostCreated(JsonObject msg) {
        PostInfo pi = new PostInfo();
        pi.postId = str(msg, "postId");
        pi.username = firstNonBlank(str(msg, "username"), state.username);
        pi.content = str(msg, "content");
        pi.imageFileId = str(msg, "imageFileId");
        pi.timestamp = str(msg, "timestamp");
        if (Objects.equals(state.profileTarget, pi.username)) {
            List<PostInfo> updated = new ArrayList<>();
            updated.add(pi);
            if (state.lastProfilePosts != null) updated.addAll(state.lastProfilePosts);
            state.lastProfilePosts = updated;
            FriendAndProfileDialogs.renderProfileContent(modals, state, net, dialogActions);
        }
        toasts.show("Đã đăng bài viết mới.", "success");
    }

    private void handleProfileUpdated(JsonObject msg) {
        String uname = firstNonBlank(str(msg, "username"), state.username);
        if (uname == null || uname.isBlank()) return;
        UserProfileInfo p = state.userProfiles.computeIfAbsent(uname, k -> new UserProfileInfo());
        p.username = uname;
        if (msg.has("bio") && !msg.get("bio").isJsonNull()) p.bio = str(msg, "bio");
        if (msg.has("avatarPath") && !msg.get("avatarPath").isJsonNull()) {
            if (p.avatarPath != null) net.invalidateImageCache(p.avatarPath);
            p.avatarPath = str(msg, "avatarPath");
            net.invalidateImageCache(p.avatarPath);
            net.invalidateImageCache("/api/files/avatar?username=" + uname);
        }
        if (msg.has("coverPath") && !msg.get("coverPath").isJsonNull()) {
            if (p.coverPath != null) net.invalidateImageCache(p.coverPath);
            p.coverPath = str(msg, "coverPath");
            net.invalidateImageCache(p.coverPath);
        }
        if (Objects.equals(uname, state.username)) {
            leftSidebar.refreshOwnAvatar();
            toasts.show("Đã cập nhật hồ sơ cá nhân.", "success");
        }
        if (Objects.equals(state.profileTarget, uname)) {
            state.profileEditMode = false;
            state.lastProfilePayload = p;
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("type", "get_posts");
            req.put("username", uname);
            net.sendJson(req);
        }
        convList.renderConversationList();
        chatArea.updateHeaderStatus();
        chatArea.renderMessages(false);
        if ("contacts".equals(state.currentPanel)) contactsView.render();
        if (rightPanel.isVisible()) rightPanel.render();
    }

    private void handleMessageReaction(JsonObject msg) {
        String convId = str(msg, "conversationId");
        String msgId = str(msg, "messageId");
        Conversation conv = state.conversations.get(convId);
        if (conv == null) return;
        for (MessageItem m : conv.messages) {
            if (Objects.equals(m.messageId, msgId)) {
                m.reactions = parseReactions(msg.get("reactions"));
                break;
            }
        }
        if (Objects.equals(convId, state.currentConvId)) {
            chatArea.renderMessages(false);
        }
    }

    private void handleMessageRevoked(JsonObject msg) {
        String convId = str(msg, "conversationId");
        String msgId = str(msg, "messageId");
        Conversation conv = state.conversations.get(convId);
        if (conv == null) return;
        for (MessageItem m : conv.messages) {
            if (Objects.equals(m.messageId, msgId)) {
                m.type = "revoked";
                m.content = "Tin nhắn đã được thu hồi";
                m.fileId = null;
                m.filename = null;
                m.fileSize = null;
                m.mimeType = null;
                m.reactions.clear();
                break;
            }
        }
        if (conv.pinnedMessage != null && Objects.equals(conv.pinnedMessage.messageId, msgId)) {
            conv.pinnedMessage = null;
        }
        conv.lastMsg = Models.computeLastMessagePreview(conv, state.username);
        convList.renderConversationList();
        if (Objects.equals(convId, state.currentConvId)) {
            chatArea.renderPinnedBanner();
            chatArea.renderMessages(false);
            if (rightPanel.isVisible()) rightPanel.render();
        }
    }

    private void handleMessageHidden(JsonObject msg) {
        String convId = str(msg, "conversationId");
        String msgId = str(msg, "messageId");
        Conversation conv = state.conversations.get(convId);
        if (conv == null) return;
        conv.messages.removeIf(m -> Objects.equals(m.messageId, msgId));
        state.selectedMsgIds.remove(msgId);
        conv.lastMsg = Models.computeLastMessagePreview(conv, state.username);
        convList.renderConversationList();
        if (Objects.equals(convId, state.currentConvId)) {
            chatArea.renderMessages(false);
            chatArea.renderMultiSelectBar();
            if (rightPanel.isVisible()) rightPanel.render();
        }
    }

    private void handleMessagePinned(JsonObject msg) {
        String convId = str(msg, "conversationId");
        Conversation conv = state.conversations.get(convId);
        if (conv == null) return;
        if (msg.has("pinnedMessage") && msg.get("pinnedMessage").isJsonObject()) {
            conv.pinnedMessage = parsePinnedMessage(msg.getAsJsonObject("pinnedMessage"));
        } else {
            conv.pinnedMessage = null;
        }
        if (Objects.equals(convId, state.currentConvId)) {
            chatArea.renderPinnedBanner();
            chatArea.renderMessages(false);
        }
    }

    private void handleMessageStarred(JsonObject msg) {
        String convId = str(msg, "conversationId");
        String msgId = str(msg, "messageId");
        boolean starred = bool(msg, "starred", false);
        Conversation conv = state.conversations.get(convId);
        if (conv == null) return;
        for (MessageItem m : conv.messages) {
            if (Objects.equals(m.messageId, msgId)) {
                m.starred = starred;
                break;
            }
        }
        if (Objects.equals(convId, state.currentConvId)) {
            chatArea.renderMessages(false);
        }
    }

    private void handleConversationDeleted(JsonObject msg) {
        String convId = str(msg, "conversationId");
        if (convId.isBlank()) return;
        state.conversations.remove(convId);
        state.pinnedConversations.remove(convId);
        if (state.username != null) prefs.savePinnedConversations(state.username, state.pinnedConversations);

        if (Objects.equals(state.currentConvId, convId)) {
            state.currentConvId = null;
            if (state.username != null) prefs.clearActiveConv(state.username);
            chatArea.showEmptyState();
            updateRightPanelVisibility();
        }
        convList.renderConversationList();
        updateUnreadTotalBadges();
        toasts.show("Đã xóa cuộc trò chuyện.", "info");
    }

    private void handleUserBlocked(JsonObject msg, boolean blocked) {
        String uname = str(msg, "username");
        if (uname.isBlank()) return;
        if (blocked) {
            state.blockedUsers.add(uname);
            toasts.show("Đã chặn " + uname, "info");
        } else {
            state.blockedUsers.remove(uname);
            toasts.show("Đã bỏ chặn " + uname, "success");
        }
        if (rightPanel.isVisible()) rightPanel.render();
        FriendAndProfileDialogs.renderProfileContent(modals, state, net, dialogActions);
    }

    private void handleMuteConversation(JsonObject msg) {
        String convId = str(msg, "conversationId");
        boolean muted = bool(msg, "muted", false);
        if (convId.isBlank()) return;
        if (muted) state.mutedConversations.add(convId);
        else state.mutedConversations.remove(convId);
        convList.renderConversationList();
        updateUnreadTotalBadges();
        if (rightPanel.isVisible()) rightPanel.render();
    }

    private void refreshRelationshipUIs(String targetUser) {
        convList.renderConversationList();
        convList.renderSidebarSearchResults();
        chatArea.updateStrangerBanner();
        if ("contacts".equals(state.currentPanel)) contactsView.render();
        if (rightPanel.isVisible()) rightPanel.render();

        if (targetUser != null && state.viewedProfile != null && Objects.equals(state.viewedProfile.username, targetUser)) {
            AppState.RelationshipInfo rel = state.getRelationshipWith(targetUser);
            state.viewedProfile.relationship = rel.rel();
            state.viewedProfile.requestId = rel.requestId();
            FriendAndProfileDialogs.renderViewedProfileCardInAddFriend(modals, state, net, dialogActions);
        }
        if (targetUser != null && Objects.equals(state.profileTarget, targetUser)) {
            FriendAndProfileDialogs.renderProfileContent(modals, state, net, dialogActions);
        }
    }

    // [CHAT - Sound] Thông báo âm thanh khi có tin nhắn mới ở hội thoại không tắt tiếng
    private void maybePlayNotification(Conversation conv, MessageItem m) {
        if (!prefs.isNotificationsEnabled() || state.mutedConversations.contains(conv.id)) return;
        playNotificationChimeAsync();
        String preview = Models.summarizeReplyTarget(m);
        if (preview.length() > 60) preview = preview.substring(0, 60) + "...";
        toasts.show(m.from + ": " + preview, "info");
    }

    private void playNotificationChimeAsync() {
        CompletableFuture.runAsync(() -> {
            try {
                float sampleRate = 44100f;
                int totalMs = 210;
                int totalSamples = (int) (sampleRate * totalMs / 1000.0);
                byte[] pcm = new byte[totalSamples * 2];
                for (int i = 0; i < totalSamples; i++) {
                    double t = i / sampleRate;
                    double freq = t < 0.095 ? 880.0 : 1174.66;
                    double localT = t < 0.095 ? t / 0.095 : (t - 0.095) / 0.115;
                    double env = Math.sin(Math.PI * Math.min(1.0, localT)) * 0.28;
                    short val = (short) (Math.sin(2.0 * Math.PI * freq * t) * 32767.0 * env);
                    pcm[i * 2] = (byte) (val & 0xFF);
                    pcm[i * 2 + 1] = (byte) ((val >> 8) & 0xFF);
                }
                AudioFormat fmt = new AudioFormat(sampleRate, 16, 1, true, false);
                try (SourceDataLine line = AudioSystem.getSourceDataLine(fmt)) {
                    line.open(fmt);
                    line.start();
                    line.write(pcm, 0, pcm.length);
                    line.drain();
                }
            } catch (Exception ignored) {
                try { Toolkit.getDefaultToolkit().beep(); } catch (Exception ignored2) {}
            }
        });
    }

    // ── Actions Implementations for UI Components ────────────────────────────

    private LeftSidebarPane.Actions buildLeftSidebarActions() {
        return new LeftSidebarPane.Actions() {
            @Override
            public void onShowPanel(String panelName) {
                showMainPanel(panelName);
            }

            @Override
            public void onShowFriendRequests() {
                state.contactsSubView = "requests";
                convList.updateContactsNavSelection("requests");
                showMainPanel("contacts");
            }

            @Override
            public void onOpenOwnProfile() {
                openProfileModal(state.username);
            }

            @Override
            public void onOpenSettings() {
                FriendAndProfileDialogs.openSettingsModal(modals, state, prefs, dialogActions);
            }

            @Override
            public void onOpenRadminInfo() {
                FriendAndProfileDialogs.openRadminNetworkModal(modals, state, net, dialogActions);
            }

            @Override
            public void onLogout() {
                performLogout();
            }

            @Override
            public void onOpenCloud() {
                Optional<Conversation> cloud = state.conversations.values().stream()
                        .filter(c -> "My Documents".equalsIgnoreCase(c.name)
                                || ("dm".equals(c.type) && Objects.equals(state.username, c.name)))
                        .findFirst();
                if (cloud.isPresent()) {
                    selectConversation(cloud.get().id);
                } else {
                    toasts.show("My Documents sẽ hiển thị khi có tin nhắn lưu trữ", "info");
                }
            }

            @Override
            public void onOpenFilesTool() {
                if (state.currentConvId != null && state.conversations.containsKey(state.currentConvId)) {
                    state.rightPanelOpen = true;
                    state.rightPanelView = "info";
                    showMainPanel("chats");
                } else {
                    onOpenCloud();
                }
            }

            @Override
            public void onOpenCaptureTool() {
                convList.focusSearch();
            }

            @Override
            public void onOpenWorkTool() {
                state.contactsSubView = "groups";
                convList.updateContactsNavSelection("groups");
                showMainPanel("contacts");
            }
        };
    }

    private ConversationListPane.Actions buildConvListActions() {
        return new ConversationListPane.Actions() {
            @Override
            public void onSelectConversation(String convId) {
                selectConversation(convId);
            }

            @Override
            public void onStartChat(String username) {
                startDirectChat(username);
            }

            @Override
            public void onOpenAddFriendModal() {
                FriendAndProfileDialogs.openAddFriendModal(modals, state, net, prefs, dialogActions);
            }

            @Override
            public void onOpenCreateGroupModal() {
                GroupDialogs.openCreateGroupModal(modals, state, net, groupDialogActions);
            }

            @Override
            public void onSwitchContactsSubView(String subView) {
                state.contactsSubView = subView;
                convList.updateContactsNavSelection(subView);
                showMainPanel("contacts");
            }

            @Override
            public void onOpenProfile(String username) {
                openProfileModal(username);
            }

            @Override
            public void onSearchByPhone(String normalizedPhone) {
                sendPhoneSearch(normalizedPhone);
            }

            @Override
            public void onSendFriendRequest(String username) {
                sendFriendRequest(username);
            }

            @Override
            public void onAcceptFriendRequest(String requestId, String sender) {
                acceptFriendRequest(requestId, sender);
            }

            @Override
            public void onCancelFriendRequest(String requestId, String receiver) {
                cancelFriendRequest(requestId, receiver);
            }

            @Override
            public void onMarkAllRead() {
                for (Conversation c : state.conversations.values()) {
                    c.unread = 0;
                }
                updateUnreadTotalBadges();
                convList.renderConversationList();
                toasts.show("Đã đánh dấu tất cả là đã đọc", "success");
            }
        };
    }

    private ContactsMainView.Actions buildContactsViewActions() {
        return new ContactsMainView.Actions() {
            @Override
            public void onStartChat(String username) {
                startDirectChat(username);
            }

            @Override
            public void onSelectGroup(String groupId) {
                if (groupId == null || groupId.isBlank()) return;
                String convId = groupId.startsWith("group:") ? groupId : "group:" + groupId;
                String gid = convId.substring(6);
                GroupInfo g = state.groups.get(gid);
                state.ensureConversation(convId, "group", g != null ? g.name : gid);
                selectConversation(convId);
            }

            @Override
            public void onOpenProfile(String username) {
                openProfileModal(username);
            }

            @Override
            public void onConfirmUnfriend(String username) {
                confirmUnfriend(username);
            }

            @Override
            public void onToggleBlockUser(String username, boolean currentlyBlocked) {
                toggleBlockUser(username, currentlyBlocked);
            }

            @Override
            public void onAcceptFriendRequest(String requestId, String sender) {
                acceptFriendRequest(requestId, sender);
            }

            @Override
            public void onRejectFriendRequest(String requestId, String sender) {
                rejectFriendRequest(requestId, sender);
            }
        };
    }

    private ChatAreaPane.Actions buildChatAreaActions() {
        return new ChatAreaPane.Actions() {
            @Override
            public void onToggleRightPanel() {
                state.rightPanelOpen = !state.rightPanelOpen;
                if (state.rightPanelOpen) state.rightPanelView = "info";
                updateRightPanelVisibility();
            }

            @Override
            public void onOpenRightPanelMembers() {
                state.rightPanelOpen = true;
                state.rightPanelView = "members";
                updateRightPanelVisibility();
            }

            @Override
            public void onOpenAddGroupMember() {
                if (state.currentConvId != null && state.currentConvId.startsWith("group:")) {
                    GroupDialogs.openAddMemberModal(modals, state, net, state.currentConvId.substring(6), groupDialogActions);
                }
            }

            // [CHAT - P2P] Gửi tin nhắn 1-1 qua WebSocket -> ChatWebSocketHandler -> P2P Socket
            @Override
            public void onSendPrivateMessage(String to, String content, MessageItem replyTo) {
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "private_message");
                req.put("to", to);
                req.put("content", content);
                attachReplyFields(req, replyTo);
                net.sendJson(req);
            }

            // [CHAT - Group] Gửi tin nhắn nhóm qua WebSocket -> ChatWebSocketHandler -> UDP Multicast :6789
            @Override
            public void onSendGroupMessage(String groupId, String content, MessageItem replyTo) {
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "group_message");
                req.put("groupId", groupId);
                req.put("content", content);
                attachReplyFields(req, replyTo);
                net.sendJson(req);
            }

            @Override
            public void onSendTyping() {
                if (state.currentConvId == null) return;
                Conversation conv = state.conversations.get(state.currentConvId);
                if (conv == null) return;
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "typing");
                if ("group".equals(conv.type)) req.put("groupId", conv.id.replace("group:", ""));
                else req.put("to", conv.name);
                net.sendJson(req);
            }

            @Override
            public void onUploadFiles(List<File> files) {
                uploadMultipleFiles(files);
            }

            @Override
            public void onUploadVoiceBytes(String filename, byte[] wavBytes) {
                uploadVoiceClip(filename, wavBytes);
            }

            @Override
            public void onSendFriendRequest(String username) {
                sendFriendRequest(username);
            }

            @Override
            public void onAcceptFriendRequest(String requestId, String sender) {
                acceptFriendRequest(requestId, sender);
            }

            @Override
            public void onCancelFriendRequest(String requestId, String receiver) {
                cancelFriendRequest(requestId, receiver);
            }

            @Override
            public void onUnpinMessage() {
                if (state.currentConvId == null) return;
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "unpin_message");
                req.put("conversationId", state.currentConvId);
                net.sendJson(req);
            }

            @Override
            public void onMultiSelectCopy() {
                List<MessageItem> picked = collectSelectedMessagesOrdered();
                if (picked.isEmpty()) return;
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < picked.size(); i++) {
                    MessageItem m = picked.get(i);
                    if (i > 0) sb.append('\n');
                    sb.append(m.from).append(": ").append(Models.summarizeReplyTarget(m));
                }
                copyToClipboard(sb.toString());
                toasts.show("Đã sao chép " + picked.size() + " tin nhắn.", "success");
                chatArea.exitMultiSelectMode();
            }

            @Override
            public void onMultiSelectForward() {
                List<MessageItem> picked = collectSelectedMessagesOrdered();
                if (picked.isEmpty()) return;
                FriendAndProfileDialogs.openForwardModal(modals, state, net, picked, dialogActions);
            }

            @Override
            public void onMultiSelectDeleteForMe() {
                List<MessageItem> picked = collectSelectedMessagesOrdered();
                if (picked.isEmpty() || state.currentConvId == null) return;
                if (!ModalSupport.confirm("Xóa tin nhắn", "Xóa " + picked.size() + " tin nhắn đã chọn chỉ ở phía bạn?")) return;
                for (MessageItem m : picked) {
                    sendDeleteForMe(state.currentConvId, m.messageId);
                }
                chatArea.exitMultiSelectMode();
            }

            @Override
            public void onToast(String text, String type) {
                toasts.show(text, type);
            }
        };
    }

    private MessageBubbleFactory.Actions buildBubbleActions() {
        return new MessageBubbleFactory.Actions() {
            @Override
            public void onReply(MessageItem msg) {
                chatArea.startReplyTo(msg);
            }

            @Override
            public void onForward(List<MessageItem> messages) {
                FriendAndProfileDialogs.openForwardModal(modals, state, net, messages, dialogActions);
            }

            @Override
            public void onReact(String messageId, String emoji) {
                if (state.currentConvId == null || messageId == null) return;
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "react_message");
                req.put("messageId", messageId);
                req.put("conversationId", state.currentConvId);
                req.put("emoji", emoji == null ? "" : emoji);
                net.sendJson(req);
            }

            @Override
            public void onShowReactionPeople(MessageItem msg) {
                FriendAndProfileDialogs.openReactionPeopleModal(modals, state, net, msg);
            }

            @Override
            public void onRevoke(String messageId) {
                if (state.currentConvId == null || messageId == null) return;
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "revoke_message");
                req.put("messageId", messageId);
                req.put("conversationId", state.currentConvId);
                net.sendJson(req);
            }

            @Override
            public void onHideForMe(String messageId) {
                if (state.currentConvId == null || messageId == null) return;
                sendDeleteForMe(state.currentConvId, messageId);
            }

            @Override
            public void onPinToggle(String messageId) {
                if (state.currentConvId == null || messageId == null) return;
                Conversation conv = state.conversations.get(state.currentConvId);
                boolean alreadyPinned = conv != null && conv.pinnedMessage != null
                        && Objects.equals(conv.pinnedMessage.messageId, messageId);
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", alreadyPinned ? "unpin_message" : "pin_message");
                req.put("conversationId", state.currentConvId);
                if (!alreadyPinned) req.put("messageId", messageId);
                net.sendJson(req);
            }

            @Override
            public void onStarToggle(String messageId) {
                if (state.currentConvId == null || messageId == null) return;
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "toggle_star_message");
                req.put("messageId", messageId);
                req.put("conversationId", state.currentConvId);
                net.sendJson(req);
            }

            @Override
            public void onEnterMultiSelect(String messageId) {
                chatArea.enterMultiSelectMode(messageId);
            }

            @Override
            public void onToggleSelectMessage(String messageId) {
                chatArea.toggleSelectMessage(messageId);
            }

            @Override
            public void onShowMessageDetails(MessageItem msg) {
                FriendAndProfileDialogs.openMessageDetailsModal(modals, state, msg);
            }

            @Override
            public void onJumpToMessage(String messageId) {
                chatArea.jumpToMessage(messageId);
            }

            @Override
            public void onCopyMessage(MessageItem msg) {
                if (msg == null) return;
                String text = Models.isFileCardMsg(msg)
                        ? Objects.toString(msg.filename, msg.content)
                        : Objects.toString(msg.content, "");
                copyToClipboard(text);
                toasts.show("Đã sao chép tin nhắn.", "success");
            }

            @Override
            public void onOpenImageViewer(String url, String filename) {
                openConversationMediaViewer(url, false);
            }

            @Override
            public void onOpenVideoViewer(String url, String filename) {
                openConversationMediaViewer(url, true);
            }

            @Override
            public void onOpenFilePreview(MessageItem msg) {
                openFilePreview(msg);
            }

            @Override
            public void onSaveFileAs(MessageItem msg) {
                saveFileAs(msg);
            }

            @Override
            public void onDownloadFileDirect(MessageItem msg) {
                downloadFileDirect(msg);
            }

            @Override
            public void onDownloadAndOpenFile(MessageItem msg) {
                downloadAndOpenWithSystemApp(msg);
            }

            @Override
            public void onOpenExternalFile(MessageItem msg) {
                openExternalFile(msg);
            }

            @Override
            public void onOpenFileFolderOrSaveAs(MessageItem msg) {
                openFileFolderOrSaveAs(msg);
            }

            @Override
            public void onStartChat(String username) {
                startDirectChat(username);
            }

            @Override
            public void onOpenProfile(String username) {
                openProfileModal(username);
            }

            @Override
            public void onTransferGroupOwnerDirect(String groupId, String username) {
                GroupDialogs.openTransferOwnerConfirmModal(modals, state, net, groupId, username, false, groupDialogActions);
            }

            @Override
            public void onKickGroupMember(String groupId, String username) {
                kickGroupMember(groupId, username);
            }

            @Override
            public void onToast(String text, String type) {
                toasts.show(text, type);
            }
        };
    }

    private RightInfoPanel.Actions buildRightPanelActions() {
        return new RightInfoPanel.Actions() {
            @Override
            public void onClose() {
                state.rightPanelOpen = false;
                updateRightPanelVisibility();
            }

            @Override
            public void onBackToInfo() {
                state.rightPanelView = "info";
                rightPanel.render();
            }

            @Override
            public void onOpenMembersView() {
                state.rightPanelView = "members";
                rightPanel.render();
            }

            @Override
            public void onOpenManageView() {
                state.rightPanelView = "manage";
                rightPanel.render();
            }

            @Override
            public void onToggleMute(boolean muted) {
                if (state.currentConvId == null) return;
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "mute_conversation");
                req.put("conversationId", state.currentConvId);
                req.put("muted", muted);
                net.sendJson(req);
            }

            @Override
            public void onTogglePinConversation(String convId) {
                if (convId == null || state.username == null) return;
                if (state.pinnedConversations.contains(convId)) state.pinnedConversations.remove(convId);
                else state.pinnedConversations.add(convId);
                prefs.savePinnedConversations(state.username, state.pinnedConversations);
                convList.renderConversationList();
                rightPanel.render();
            }

            @Override
            public void onOpenAddGroupMember() {
                if (state.currentConvId != null && state.currentConvId.startsWith("group:")) {
                    GroupDialogs.openAddMemberModal(modals, state, net, state.currentConvId.substring(6), groupDialogActions);
                }
            }

            @Override
            public void onOpenCreateGroup() {
                GroupDialogs.openCreateGroupModal(modals, state, net, groupDialogActions);
            }

            @Override
            public void onOpenGroupEditInfo() {
                if (state.currentConvId != null && state.currentConvId.startsWith("group:")) {
                    GroupDialogs.openEditGroupInfoModal(modals, state, net, state.currentConvId.substring(6), groupDialogActions);
                }
            }

            @Override
            public void onToggleGroupSetting(String groupId, String key, boolean value) {
                Map<String, Object> settings = new LinkedHashMap<>();
                settings.put(key, value);
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "group_update_settings");
                req.put("groupId", groupId);
                req.put("settings", settings);
                net.sendJson(req);
            }

            @Override
            public void onToggleMsgSearch() {
                chatArea.toggleMsgSearch();
            }

            @Override
            public void onOpenProfile(String username) {
                openProfileModal(username);
            }

            @Override
            public void onToggleBlockUser(String username, boolean currentlyBlocked) {
                toggleBlockUser(username, currentlyBlocked);
            }

            @Override
            public void onConfirmUnfriend(String username) {
                confirmUnfriend(username);
            }

            @Override
            public void onDeleteConversation() {
                if (state.currentConvId == null) return;
                if (!ModalSupport.confirm("Xóa lịch sử trò chuyện", "Xóa toàn bộ lịch sử trò chuyện này khỏi danh sách của bạn?")) {
                    return;
                }
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "delete_conversation");
                req.put("conversationId", state.currentConvId);
                net.sendJson(req);
            }

            @Override
            public void onLeaveGroup() {
                if (state.currentConvId == null || !state.currentConvId.startsWith("group:")) return;
                String gid = state.currentConvId.substring(6);
                GroupInfo g = state.groups.get(gid);
                if (g == null) return;
                if (Objects.equals(g.createdBy, state.username)) {
                    if (g.members.size() <= 1) {
                        toasts.show("Bạn là thành viên duy nhất. Hãy dùng 'Giải tán nhóm'.", "error");
                        return;
                    }
                    GroupDialogs.openTransferOwnerModal(modals, state, net, g.id, true, groupDialogActions);
                    return;
                }
                if (!ModalSupport.confirm("Rời nhóm", "Bạn có chắc muốn rời khỏi nhóm \"" + g.name + "\"?")) return;
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "group_leave");
                req.put("groupId", g.id);
                net.sendJson(req);
            }

            @Override
            public void onDeleteGroup() {
                if (state.currentConvId == null || !state.currentConvId.startsWith("group:")) return;
                String gid = state.currentConvId.substring(6);
                GroupInfo g = state.groups.get(gid);
                String name = g != null ? g.name : gid;
                if (!ModalSupport.confirm("Giải tán nhóm", "Giải tán vĩnh viễn nhóm \"" + name + "\"? Tất cả thành viên sẽ bị đưa ra ngoài.")) {
                    return;
                }
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "group_delete");
                req.put("groupId", gid);
                net.sendJson(req);
            }

            @Override
            public void onTransferGroupOwner() {
                if (state.currentConvId != null && state.currentConvId.startsWith("group:")) {
                    GroupDialogs.openTransferOwnerModal(modals, state, net, state.currentConvId.substring(6), false, groupDialogActions);
                }
            }

            @Override
            public void onOpenImageViewer(String url, String filename) {
                openConversationMediaViewer(url, false);
            }

            @Override
            public void onOpenVideoViewer(String url, String filename) {
                openConversationMediaViewer(url, true);
            }

            @Override
            public void onOpenFilePreview(MessageItem msg) {
                openFilePreview(msg);
            }

            @Override
            public void onOpenFileDefaultOrPreview(MessageItem msg) {
                openFileDefaultOrPreview(msg);
            }

            @Override
            public void onSaveFileAs(MessageItem msg) {
                saveFileAs(msg);
            }

            @Override
            public void onDownloadFileDirect(MessageItem msg) {
                downloadFileDirect(msg);
            }

            @Override
            public void onOpenMemberContextMenu(Node anchor, String groupId, String targetUsername) {
                chatArea.getBubbleFactory().openAvatarPopover(anchor, targetUsername, groupId);
            }
        };
    }

    private GroupDialogs.Actions buildGroupDialogActions() {
        return new GroupDialogs.Actions() {
            @Override
            public void onCreateGroup(String groupName, List<String> members) {
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "create_group");
                req.put("groupName", groupName);
                req.put("members", members);
                net.sendJson(req);
            }

            @Override
            public void onAddGroupMembers(String groupId, List<String> usernames) {
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "group_add_member");
                req.put("groupId", groupId);
                req.put("usernames", usernames);
                net.sendJson(req);
            }

            @Override
            public void onKickGroupMember(String groupId, String username) {
                kickGroupMember(groupId, username);
            }

            @Override
            public void onTransferGroupOwner(String groupId, String newOwner, boolean leaveAfter) {
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "group_transfer_owner");
                req.put("groupId", groupId);
                req.put("username", newOwner);
                req.put("leaveAfter", leaveAfter);
                net.sendJson(req);
            }

            @Override
            public void onUploadGroupAvatar(String groupId, File file, Runnable onUploaded) {
                net.uploadAvatar(file, state.username, "group", groupId).whenComplete((res, ex) -> Platform.runLater(() -> {
                    if (ex != null) {
                        toasts.show("Tải ảnh nhóm thất bại: " + ex.getMessage(), "error");
                        return;
                    }
                    String avatarPath = firstNonBlank(str(res, "avatarUrl"), str(res, "avatarPath"));
                    if (!avatarPath.isBlank()) {
                        Map<String, Object> req = new LinkedHashMap<>();
                        req.put("type", "group_update_info");
                        req.put("groupId", groupId);
                        req.put("avatarPath", avatarPath);
                        net.sendJson(req);
                    }
                    if (onUploaded != null) onUploaded.run();
                }));
            }

            @Override
            public void onClearGroupAvatar(String groupId) {
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "group_update_info");
                req.put("groupId", groupId);
                req.put("avatarPath", "__CLEAR__");
                net.sendJson(req);
            }

            @Override
            public void onRenameGroup(String groupId, String newName) {
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "group_update_info");
                req.put("groupId", groupId);
                req.put("name", newName);
                net.sendJson(req);
            }

            @Override
            public void onStartChat(String username) {
                startDirectChat(username);
            }

            @Override
            public void onOpenProfile(String username) {
                openProfileModal(username);
            }

            @Override
            public void onToast(String text, String type) {
                toasts.show(text, type);
            }
        };
    }

    private FriendAndProfileDialogs.Actions buildFriendAndProfileActions() {
        return new FriendAndProfileDialogs.Actions() {
            @Override
            public void onSearchByPhone(String normalizedPhone) {
                sendPhoneSearch(normalizedPhone);
            }

            @Override
            public void onSendFriendRequest(String username) {
                sendFriendRequest(username);
            }

            @Override
            public void onAcceptFriendRequest(String requestId, String sender) {
                acceptFriendRequest(requestId, sender);
            }

            @Override
            public void onRejectFriendRequest(String requestId, String sender) {
                rejectFriendRequest(requestId, sender);
            }

            @Override
            public void onCancelFriendRequest(String requestId, String receiver) {
                cancelFriendRequest(requestId, receiver);
            }

            @Override
            public void onConfirmUnfriend(String username) {
                confirmUnfriend(username);
            }

            @Override
            public void onStartChat(String username) {
                startDirectChat(username);
            }

            @Override
            public void onOpenProfile(String username) {
                openProfileModal(username);
            }

            @Override
            public void onToggleBlockUser(String username, boolean currentlyBlocked) {
                toggleBlockUser(username, currentlyBlocked);
            }

            @Override
            public void onUpdateBio(String bio) {
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "profile_update");
                req.put("bio", bio);
                net.sendJson(req);
            }

            @Override
            public void onUploadProfileAvatar(File file) {
                net.uploadAvatar(file, state.username, "avatar", null).whenComplete((res, ex) -> Platform.runLater(() -> {
                    if (ex != null) {
                        toasts.show("Tải ảnh đại diện thất bại: " + ex.getMessage(), "error");
                        return;
                    }
                    String av = firstNonBlank(str(res, "avatarUrl"), str(res, "avatarPath"));
                    if (!av.isBlank()) {
                        Map<String, Object> req = new LinkedHashMap<>();
                        req.put("type", "profile_update");
                        req.put("avatarPath", av);
                        net.sendJson(req);
                    }
                }));
            }

            @Override
            public void onUploadProfileCover(File file) {
                net.uploadAvatar(file, state.username, "cover", null).whenComplete((res, ex) -> Platform.runLater(() -> {
                    if (ex != null) {
                        toasts.show("Tải ảnh bìa thất bại: " + ex.getMessage(), "error");
                        return;
                    }
                    String cp = firstNonBlank(str(res, "coverUrl"), str(res, "avatarUrl"), str(res, "coverPath"));
                    if (!cp.isBlank()) {
                        Map<String, Object> req = new LinkedHashMap<>();
                        req.put("type", "profile_update");
                        req.put("coverPath", cp);
                        net.sendJson(req);
                    }
                }));
            }

            @Override
            public void onClearProfileAvatar() {
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "profile_update");
                req.put("avatarPath", "__CLEAR__");
                net.sendJson(req);
            }

            @Override
            public void onClearProfileCover() {
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "profile_update");
                req.put("coverPath", "__CLEAR__");
                net.sendJson(req);
            }

            @Override
            public void onCreatePost(String content) {
                Map<String, Object> req = new LinkedHashMap<>();
                req.put("type", "create_post");
                req.put("content", content);
                net.sendJson(req);
            }

            @Override
            public void onForwardMessages(List<MessageItem> messages, List<String> targetConvIds, String note) {
                forwardMessages(messages, targetConvIds, note);
            }

            @Override
            public void onOpenRadminInfo() {
                FriendAndProfileDialogs.openRadminNetworkModal(modals, state, net, dialogActions);
            }

            @Override
            public void onLogout() {
                performLogout();
            }

            @Override
            public void onToast(String text, String type) {
                toasts.show(text, type);
            }
        };
    }

    private MediaViewerOverlay.Actions buildMediaViewerActions() {
        return new MediaViewerOverlay.Actions() {
            @Override
            public void onSaveMedia(MediaItem item) {
                if (item == null) return;
                MessageItem fakeMsg = new MessageItem();
                fakeMsg.fileId = (item.fileId != null && !item.fileId.isBlank()) ? item.fileId : item.url;
                fakeMsg.filename = item.filename;
                downloadFileDirect(fakeMsg);
            }

            @Override
            public void onSaveAsMedia(MediaItem item) {
                if (item == null) return;
                MessageItem fakeMsg = new MessageItem();
                fakeMsg.fileId = (item.fileId != null && !item.fileId.isBlank()) ? item.fileId : item.url;
                fakeMsg.filename = item.filename;
                saveFileAs(fakeMsg);
            }

            @Override
            public void onOpenExternalMedia(MediaItem item) {
                if (item == null) return;
                MessageItem fakeMsg = new MessageItem();
                fakeMsg.fileId = (item.fileId != null && !item.fileId.isBlank()) ? item.fileId : item.url;
                fakeMsg.filename = item.filename;
                openExternalFile(fakeMsg);
            }

            @Override
            public void onToast(String text, String type) {
                toasts.show(text, type);
            }
        };
    }

    // ── Domain Operations ────────────────────────────────────────────────────

    private void openProfileModal(String username) {
        if (username == null || username.isBlank()) return;
        FriendAndProfileDialogs.openProfileModal(modals, state, net, username, dialogActions);
        requestUserProfile(username);
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("type", "get_posts");
        req.put("username", username);
        net.sendJson(req);
    }

    private void sendPhoneSearch(String normalizedPhone) {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("type", "search_by_phone");
        req.put("phone", normalizedPhone);
        net.sendJson(req);
    }

    private void sendFriendRequest(String username) {
        if (username == null || username.isBlank()) return;
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("type", "friend_request");
        req.put("to", username);
        net.sendJson(req);
    }

    private void acceptFriendRequest(String requestId, String sender) {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("type", "friend_accept");
        req.put("requestId", requestId);
        req.put("from", sender);
        net.sendJson(req);
    }

    private void rejectFriendRequest(String requestId, String sender) {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("type", "friend_reject");
        req.put("requestId", requestId);
        req.put("from", sender);
        net.sendJson(req);
    }

    private void cancelFriendRequest(String requestId, String receiver) {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("type", "friend_cancel");
        req.put("requestId", requestId);
        req.put("to", receiver);
        net.sendJson(req);
    }

    private void confirmUnfriend(String username) {
        if (!ModalSupport.confirm("Hủy kết bạn", "Bạn có chắc muốn hủy kết bạn với " + username + "?")) return;
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("type", "unfriend");
        req.put("username", username);
        net.sendJson(req);
    }

    private void toggleBlockUser(String username, boolean currentlyBlocked) {
        String title = currentlyBlocked ? "Bỏ chặn người dùng" : "Chặn người dùng";
        String question = currentlyBlocked
                ? "Bỏ chặn tin nhắn từ " + username + "?"
                : "Chặn " + username + "? Người này sẽ không thể gửi tin nhắn cho bạn.";
        if (!ModalSupport.confirm(title, question)) return;
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("type", currentlyBlocked ? "unblock_user" : "block_user");
        req.put("username", username);
        net.sendJson(req);
    }

    private void kickGroupMember(String groupId, String username) {
        if (!ModalSupport.confirm("Xóa thành viên", "Mời " + username + " ra khỏi nhóm?")) return;
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("type", "group_remove_member");
        req.put("groupId", groupId);
        req.put("username", username);
        net.sendJson(req);
    }

    private void sendDeleteForMe(String convId, String messageId) {
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("type", "delete_message_for_me");
        req.put("messageId", messageId);
        req.put("conversationId", convId);
        net.sendJson(req);
    }

    // [CHAT - File] [CHAT - Image] [CHAT - Video] Tải tệp/ảnh/video lên FileController -> FTP Server :2121
    private void uploadMultipleFiles(List<File> files) {
        if (files == null || files.isEmpty() || state.currentConvId == null) return;
        Conversation conv = state.conversations.get(state.currentConvId);
        if (conv == null) return;
        String to = "group".equals(conv.type) ? null : conv.name;
        String groupId = "group".equals(conv.type) ? conv.id.replace("group:", "") : null;

        chatArea.setUploadProgress(true, 0);
        CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
        int total = files.size();
        for (int idx = 0; idx < total; idx++) {
            final int i = idx;
            File f = files.get(idx);
            chain = chain.thenCompose(ignored -> net.uploadFile(f, state.username, to, groupId, conv.id, p -> {
                double overall = (i + p) / total;
                Platform.runLater(() -> chatArea.setUploadProgress(true, overall));
            }).thenAccept(res -> {
                // Server WebSocket sẽ tự phát sự kiện file_share sau khi upload thành công
            }));
        }
        chain.whenComplete((v, ex) -> Platform.runLater(() -> {
            chatArea.setUploadProgress(false, 0);
            if (ex != null) {
                toasts.show("Tải tệp thất bại: " + (ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage()), "error");
            }
        }));
    }

    // [CHAT - Sound] Tải bản ghi âm giọng nói WAV 16kHz lên FTP Server
    private void uploadVoiceClip(String filename, byte[] wavBytes) {
        if (wavBytes == null || wavBytes.length == 0 || state.currentConvId == null) return;
        Conversation conv = state.conversations.get(state.currentConvId);
        if (conv == null) return;
        String to = "group".equals(conv.type) ? null : conv.name;
        String groupId = "group".equals(conv.type) ? conv.id.replace("group:", "") : null;

        chatArea.setUploadProgress(true, 0);
        net.uploadBytes(filename, "audio/wav", wavBytes, state.username, to, groupId, conv.id,
                        p -> Platform.runLater(() -> chatArea.setUploadProgress(true, p)))
                .whenComplete((res, ex) -> Platform.runLater(() -> {
                    chatArea.setUploadProgress(false, 0);
                    if (ex != null) {
                        toasts.show("Gửi tin nhắn thoại thất bại: " + ex.getMessage(), "error");
                    }
                }));
    }

    private void forwardMessages(List<MessageItem> messages, List<String> targetConvIds, String note) {
        if (messages == null || targetConvIds == null || targetConvIds.isEmpty()) return;
        for (String targetId : targetConvIds) {
            boolean isGroup = targetId.startsWith("group:");
            String to = isGroup ? null : extractTargetUsernameForConvId(targetId);
            String groupId = isGroup ? targetId.substring(6) : null;

            for (MessageItem m : messages) {
                if (m.fileId != null && !m.fileId.isBlank()) {
                    Map<String, Object> req = new LinkedHashMap<>();
                    req.put("type", "file_share");
                    req.put("fileId", m.fileId);
                    req.put("filename", m.filename);
                    req.put("fileSize", m.fileSize);
                    req.put("mimeType", m.mimeType);
                    if (isGroup) req.put("groupId", groupId);
                    else req.put("to", to);
                    net.sendJson(req);
                } else if (m.content != null && !m.content.isBlank()) {
                    Map<String, Object> req = new LinkedHashMap<>();
                    req.put("type", isGroup ? "group_message" : "private_message");
                    req.put("content", m.content);
                    if (isGroup) req.put("groupId", groupId);
                    else req.put("to", to);
                    net.sendJson(req);
                }
            }
            if (note != null && !note.isBlank()) {
                Map<String, Object> noteReq = new LinkedHashMap<>();
                noteReq.put("type", isGroup ? "group_message" : "private_message");
                noteReq.put("content", note);
                if (isGroup) noteReq.put("groupId", groupId);
                else noteReq.put("to", to);
                net.sendJson(noteReq);
            }
        }
        toasts.show("Đã chuyển tiếp tới " + targetConvIds.size() + " cuộc trò chuyện.", "success");
        chatArea.exitMultiSelectMode();
    }

    private String extractTargetUsernameForConvId(String convId) {
        Conversation conv = state.conversations.get(convId);
        if (conv != null && conv.name != null && !conv.name.isBlank()) return conv.name;
        return extractDmPeer(convId);
    }

    private void openFileDefaultOrPreview(MessageItem msg) {
        if (msg == null || msg.fileId == null || msg.fileId.isBlank()) return;
        if (Models.isAudioMsg(msg) && !Models.isVoiceRecordingMsg(msg)) {
            downloadAndOpenWithSystemApp(msg);
            return;
        }
        String ext = Models.getExtension(Objects.toString(msg.filename, ""));
        boolean isPdf = "pdf".equals(ext) || "application/pdf".equalsIgnoreCase(Objects.toString(msg.mimeType, ""));
        boolean hasLocal = prefs.getDownloadedLocalPath(msg.fileId, msg.filename) != null;
        if (isPdf || hasLocal) {
            openExternalFile(msg);
        } else {
            openFilePreview(msg);
        }
    }

    private void downloadAndOpenWithSystemApp(MessageItem msg) {
        if (msg == null || msg.fileId == null || msg.fileId.isBlank()) return;
        Path existingLocal = prefs.getDownloadedLocalPath(msg.fileId, msg.filename);
        if (existingLocal != null && Files.isRegularFile(existingLocal)) {
            CompletableFuture.runAsync(() -> openPathWithDefaultApp(existingLocal, msg));
            return;
        }
        downloadFileDirect(msg, true);
    }

    private void openExternalFile(MessageItem msg) {
        if (msg == null || msg.fileId == null || msg.fileId.isBlank()) return;
        Path existingLocal = prefs.getDownloadedLocalPath(msg.fileId, msg.filename);
        if (existingLocal != null && Files.isRegularFile(existingLocal)) {
            CompletableFuture.runAsync(() -> openPathWithDefaultApp(existingLocal, msg));
            return;
        }
        toasts.show("Đang mở \"" + Objects.toString(msg.filename, "tệp") + "\"...", "info");
        net.fetchToNamedTempDownloads(msg.fileId, msg.filename).whenComplete((p, ex) -> {
            if (ex != null) {
                Platform.runLater(() -> toasts.show("Không mở được tệp: " + ex.getMessage(), "error"));
                return;
            }
            openPathWithDefaultApp(p, msg);
        });
    }

    private void openPathWithDefaultApp(Path path, MessageItem fallbackMsg) {
        if (path == null || !Files.isRegularFile(path)) {
            Platform.runLater(() -> toasts.show("Không tìm thấy tệp trên máy.", "error"));
            return;
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            try {
                if (java.awt.Desktop.isDesktopSupported()) {
                    java.awt.Desktop.getDesktop().open(path.toFile());
                    return;
                }
            } catch (Exception ignored) {
                // Nếu HKCR bị trỏ tới app đã gỡ (vd Foxit cũ), dùng explorer.exe để Windows Shell mở đúng UserChoice (Edge/Office...)
            }
            try {
                new ProcessBuilder("explorer.exe", path.toAbsolutePath().toString()).start();
                return;
            } catch (Exception ex) {
                Platform.runLater(() -> toasts.show("Không mở được tệp bằng ứng dụng trên máy: " + ex.getMessage(), "error"));
                return;
            }
        }
        try {
            if (java.awt.Desktop.isDesktopSupported()) {
                java.awt.Desktop.getDesktop().open(path.toFile());
            } else {
                Platform.runLater(() -> toasts.show("Hệ thống không hỗ trợ mở tệp trực tiếp.", "error"));
            }
        } catch (Exception openEx) {
            Platform.runLater(() -> toasts.show("Không mở được tệp bằng ứng dụng mặc định: " + openEx.getMessage(), "error"));
        }
    }

    private void openFileFolderOrSaveAs(MessageItem msg) {
        if (msg == null || msg.fileId == null || msg.fileId.isBlank()) return;
        Path existingLocal = prefs.getDownloadedLocalPath(msg.fileId, msg.filename);
        if (existingLocal != null && Files.isRegularFile(existingLocal)) {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            if (os.contains("win")) {
                try {
                    new ProcessBuilder("explorer.exe", "/select," + existingLocal.toAbsolutePath()).start();
                    return;
                } catch (Exception ignored) { }
            }
            try {
                Path folder = existingLocal.getParent();
                if (folder != null && java.awt.Desktop.isDesktopSupported()) {
                    java.awt.Desktop.getDesktop().open(folder.toFile());
                    return;
                }
            } catch (Exception ex) {
                toasts.show("Không mở được thư mục chứa tệp: " + ex.getMessage(), "error");
            }
        }
        saveFileAs(msg);
    }

    private void openFilePreview(MessageItem msg) {
        FilePreviewDialog.open(modals, net, msg, new FilePreviewDialog.Actions() {
            @Override
            public void onSaveFileAs(MessageItem m) {
                saveFileAs(m);
            }

            @Override
            public void onDownloadFileDirect(MessageItem m) {
                downloadFileDirect(m);
            }

            @Override
            public void onToast(String text, String type) {
                toasts.show(text, type);
            }
        });
    }

    private void saveFileAs(MessageItem msg) {
        if (msg == null || msg.fileId == null || msg.fileId.isBlank()) return;
        FileChooser fc = new FileChooser();
        fc.setTitle("Lưu tệp về máy");
        fc.setInitialFileName(Objects.toString(msg.filename, "download.bin"));
        File dest = fc.showSaveDialog(stage);
        if (dest == null) return;

        state.downloadingFileIds.add(msg.fileId);
        chatArea.renderMessages(false);
        net.downloadToDestination(msg.fileId, dest.toPath()).whenComplete((p, ex) -> Platform.runLater(() -> {
            state.downloadingFileIds.remove(msg.fileId);
            if (ex != null) {
                chatArea.renderMessages(false);
                toasts.show("Lưu tệp thất bại: " + ex.getMessage(), "error");
            } else {
                prefs.markFileDownloaded(msg.fileId, p.toAbsolutePath().toString());
                chatArea.renderMessages(false);
                if (rightPanel.isVisible()) rightPanel.render();
                toasts.show("Đã lưu: " + p.getFileName(), "success");
            }
        }));
    }

    private static Path resolveDownloadsDir() {
        try {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            if (os.contains("win")) {
                Process p = new ProcessBuilder("reg", "query",
                        "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\User Shell Folders",
                        "/v", "{374DE290-123F-4565-9164-39C4925E467B}")
                        .redirectErrorStream(true).start();
                String out = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                if (p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0) {
                    for (String line : out.split("\\r?\\n")) {
                        if (line.contains("REG_EXPAND_SZ") || line.contains("REG_SZ")) {
                            String raw = line.replaceFirst("^.*REG_(EXPAND_)?SZ\\s+", "").trim();
                            String userProfile = System.getenv("USERPROFILE");
                            if (userProfile != null && raw.contains("%USERPROFILE%")) {
                                raw = raw.replace("%USERPROFILE%", userProfile);
                            }
                            if (!raw.isBlank() && !raw.contains("%")) {
                                return Paths.get(raw);
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) { }
        return Paths.get(System.getProperty("user.home"), "Downloads");
    }

    private void downloadFileDirect(MessageItem msg) {
        downloadFileDirect(msg, false);
    }

    private void downloadFileDirect(MessageItem msg, boolean forceOpenAfter) {
        if (msg == null || msg.fileId == null || msg.fileId.isBlank()) return;
        try {
            Path downloadsDir = resolveDownloadsDir();
            Files.createDirectories(downloadsDir);
            String cleanName = Objects.toString(msg.filename, "download.bin").replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").strip();
            if (cleanName.isBlank()) cleanName = "download.bin";
            Path dest = uniqueFilePath(downloadsDir, cleanName);

            state.downloadingFileIds.add(msg.fileId);
            chatArea.renderMessages(false);

            net.downloadToDestination(msg.fileId, dest).whenComplete((p, ex) -> Platform.runLater(() -> {
                state.downloadingFileIds.remove(msg.fileId);
                boolean verifiedOnDisk = ex == null && p != null && Files.isRegularFile(p);
                if (!verifiedOnDisk) {
                    chatArea.renderMessages(false);
                    String reason = ex != null ? ex.getMessage() : "Tệp chưa xuất hiện trong thư mục Downloads.";
                    toasts.show("Tải tệp thất bại: " + reason, "error");
                } else {
                    prefs.markFileDownloaded(msg.fileId, p.toAbsolutePath().toString());
                    chatArea.renderMessages(false);
                    if (rightPanel.isVisible()) rightPanel.render();
                    toasts.show("Đã tải về " + downloadsDir.getFileName() + "/" + p.getFileName(), "success");

                    // Tự động mở bằng app mặc định của máy (khi yêu cầu mở file hoặc với PDF/Word)
                    String ext = Models.getExtension(Objects.toString(msg.filename, p.getFileName().toString()));
                    if (forceOpenAfter || Set.of("pdf", "doc", "docx", "rtf").contains(ext)) {
                        CompletableFuture.runAsync(() -> openPathWithDefaultApp(p, msg));
                    }
                }
            }));
        } catch (Exception ex) {
            state.downloadingFileIds.remove(msg.fileId);
            toasts.show("Không thể tạo đường dẫn tải xuống: " + ex.getMessage(), "error");
        }
    }

    private static Path uniqueFilePath(Path dir, String filename) {
        Path candidate = dir.resolve(filename);
        if (!Files.exists(candidate)) return candidate;
        int dot = filename.lastIndexOf('.');
        String stem = dot > 0 ? filename.substring(0, dot) : filename;
        String ext = dot > 0 ? filename.substring(dot) : "";
        for (int n = 1; n < 1000; n++) {
            Path alt = dir.resolve(stem + " (" + n + ")" + ext);
            if (!Files.exists(alt)) return alt;
        }
        return candidate;
    }

    private void openConversationMediaViewer(String url, boolean isVideoFallback) {
        if (state.currentConvId == null) return;
        Conversation conv = state.conversations.get(state.currentConvId);
        if (conv == null) return;

        List<MediaItem> list = new ArrayList<>();
        int targetIndex = 0;
        for (MessageItem m : conv.messages) {
            if ("revoked".equals(m.type) || m.fileId == null || m.fileId.isBlank()) continue;
            boolean isImg = Models.isImageMsg(m);
            boolean isVid = Models.isVideoMsg(m);
            if (!isImg && !isVid) continue;

            MediaItem item = new MediaItem();
            item.fileId = m.fileId;
            item.url = m.fileId;
            item.filename = m.filename;
            item.isVideo = isVid;
            item.sender = m.from;
            item.timestamp = m.timestamp;

            if (Objects.equals(m.fileId, url) || Objects.equals(net.resolveFileUrl(m.fileId), url)) {
                targetIndex = list.size();
            }
            list.add(item);
        }

        if (list.isEmpty()) {
            MediaItem single = new MediaItem();
            single.fileId = url;
            single.url = url;
            single.filename = "media";
            single.isVideo = isVideoFallback;
            list.add(single);
            targetIndex = 0;
        }
        mediaViewer.open(conv.name, list, targetIndex);
    }

    private List<MessageItem> collectSelectedMessagesOrdered() {
        if (state.currentConvId == null) return List.of();
        Conversation conv = state.conversations.get(state.currentConvId);
        if (conv == null) return List.of();
        List<MessageItem> out = new ArrayList<>();
        for (MessageItem m : conv.messages) {
            if (state.selectedMsgIds.contains(m.messageId)) out.add(m);
        }
        return out;
    }

    private void copyToClipboard(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(Objects.toString(text, ""));
        Clipboard.getSystemClipboard().setContent(content);
    }

    private void attachReplyFields(Map<String, Object> req, MessageItem replyTo) {
        if (replyTo == null) return;
        if (replyTo.messageId != null && !replyTo.messageId.isBlank()) req.put("replyToId", replyTo.messageId);
        if (replyTo.from != null && !replyTo.from.isBlank()) req.put("replyToUsername", replyTo.from);
        req.put("replyToContent", Models.summarizeReplyTarget(replyTo));
    }

    private RecentSearchEntry makeRecent(String kind, String id, String name, String phone) {
        RecentSearchEntry r = new RecentSearchEntry();
        r.kind = kind;
        r.id = id;
        r.name = name;
        r.phone = phone;
        return r;
    }

    // ── JSON Parsing Helpers ─────────────────────────────────────────────────

    private MessageItem parseMessageItem(JsonObject o, String fallbackConvId) {
        MessageItem m = new MessageItem();
        m.type = firstNonBlank(str(o, "type"), "private_message");
        m.messageType = str(o, "messageType");
        if ("SYSTEM".equalsIgnoreCase(m.messageType)) m.type = "system";
        if ("REVOKED".equalsIgnoreCase(m.messageType) || bool(o, "revoked", false)) m.type = "revoked";

        m.from = firstNonBlank(str(o, "username"), str(o, "from"), str(o, "sender"));
        m.to = firstNonBlank(str(o, "to"), str(o, "receiver"));
        m.content = str(o, "content");
        m.timestamp = str(o, "timestamp");
        m.messageId = str(o, "messageId");
        m.conversationId = firstNonBlank(str(o, "conversationId"), fallbackConvId);

        m.fileId = str(o, "fileId");
        if (m.fileId.isBlank()) m.fileId = null;
        m.filename = str(o, "filename");
        if (m.filename.isBlank()) m.filename = null;
        m.fileSize = str(o, "fileSize");
        if (m.fileSize.isBlank()) m.fileSize = null;
        m.mimeType = str(o, "mimeType");
        if (m.mimeType.isBlank()) m.mimeType = null;

        m.replyToId = str(o, "replyToId");
        if (m.replyToId.isBlank()) m.replyToId = null;
        m.replyToUsername = str(o, "replyToUsername");
        if (m.replyToUsername.isBlank()) m.replyToUsername = null;
        m.replyToContent = str(o, "replyToContent");
        if (m.replyToContent.isBlank()) m.replyToContent = null;

        m.starred = bool(o, "starred", false);
        m.reactions = parseReactions(o.get("reactions"));
        if (m.fileId != null && "revoked".equals(m.type)) {
            m.fileId = null;
        }
        return m;
    }

    private List<ReactionInfo> parseReactions(JsonElement el) {
        List<ReactionInfo> list = new ArrayList<>();
        if (el == null || !el.isJsonArray()) return list;
        for (JsonElement item : el.getAsJsonArray()) {
            if (!item.isJsonObject()) continue;
            JsonObject ro = item.getAsJsonObject();
            ReactionInfo ri = new ReactionInfo();
            ri.username = str(ro, "username");
            ri.emoji = str(ro, "emoji");
            ri.avatar = str(ro, "avatar");
            if (!ri.username.isBlank() && !ri.emoji.isBlank()) list.add(ri);
        }
        return list;
    }

    private PinnedMessageInfo parsePinnedMessage(JsonObject o) {
        PinnedMessageInfo p = new PinnedMessageInfo();
        p.messageId = str(o, "messageId");
        p.sender = firstNonBlank(str(o, "sender"), str(o, "username"), str(o, "pinnedBy"));
        p.content = str(o, "content");
        p.filename = str(o, "filename");
        p.mimeType = str(o, "mimeType");
        p.pinnedBy = str(o, "pinnedBy");
        p.pinnedAt = str(o, "pinnedAt");
        return p;
    }

    private GroupInfo parseGroupInfo(JsonObject o) {
        GroupInfo g = new GroupInfo();
        g.id = firstNonBlank(str(o, "id"), str(o, "groupId"));
        g.name = firstNonBlank(str(o, "name"), str(o, "groupName"), g.id);
        g.createdBy = str(o, "createdBy");
        g.avatarPath = str(o, "avatarPath");
        g.multicastIp = str(o, "multicastIp");
        for (JsonElement el : arr(o, "members")) {
            if (el.isJsonPrimitive()) g.members.add(el.getAsString());
        }
        if (o.has("settings") && o.get("settings").isJsonObject()) {
            JsonObject so = o.getAsJsonObject("settings");
            for (Map.Entry<String, JsonElement> entry : so.entrySet()) {
                if (entry.getValue() != null && entry.getValue().isJsonPrimitive()) {
                    g.settings.put(entry.getKey(), entry.getValue().getAsBoolean());
                }
            }
        }
        return g;
    }

    private static String str(JsonObject o, String key) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull()) return "";
        JsonElement el = o.get(key);
        return el.isJsonPrimitive() ? el.getAsString() : "";
    }

    private static boolean bool(JsonObject o, String key, boolean fallback) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull()) return fallback;
        JsonElement el = o.get(key);
        return el.isJsonPrimitive() ? el.getAsBoolean() : fallback;
    }

    private static int intVal(JsonObject o, String key, int fallback) {
        if (o == null || !o.has(key) || o.get(key).isJsonNull()) return fallback;
        try {
            return o.get(key).getAsInt();
        } catch (Exception e) {
            return fallback;
        }
    }

    private static JsonArray arr(JsonObject o, String key) {
        if (o == null || !o.has(key) || !o.get(key).isJsonArray()) return new JsonArray();
        return o.getAsJsonArray(key);
    }

    private static String firstNonBlank(String... values) {
        if (values == null) return "";
        for (String v : values) {
            if (v != null && !v.isBlank()) return v;
        }
        return "";
    }
}
