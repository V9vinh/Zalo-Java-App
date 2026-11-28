package desktop.state;

import desktop.state.Models.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Trạng thái tập trung của phiên ZChat Desktop (ánh xạ 1-1 với state object trong app.js).
 */
public class AppState {
    public String username;
    public String currentConvId;
    public String currentPanel = "chats"; // "chats" | "contacts"
    public String activeTab = "messages"; // "messages" | "unread"
    public String contactsSubView = "friends"; // "friends" | "groups" | "requests"
    public String contactsSearch = "";
    public String contactsSort = "az"; // "az" | "za"

    public final Map<String, Conversation> conversations = new LinkedHashMap<>();
    public final List<String> onlineUsers = new ArrayList<>();
    public final Map<String, GroupInfo> groups = new LinkedHashMap<>();
    public final List<FriendInfo> friends = new ArrayList<>();
    public final List<FriendRequestInfo> pendingRequests = new ArrayList<>();
    public final Set<String> blockedUsers = new HashSet<>();
    public final Set<String> mutedConversations = new HashSet<>();
    public final Set<String> pinnedConversations = new LinkedHashSet<>();

    public final Map<String, UserProfileInfo> userProfiles = new HashMap<>();
    public final Set<String> profileRequests = new HashSet<>();
    public final Map<String, String> lastSeenMap = new HashMap<>();
    public final Map<String, String> pendingSentByTarget = new HashMap<>();
    public final Set<String> downloadingFileIds = ConcurrentHashMap.newKeySet();

    public boolean rightPanelOpen = false;
    public String rightPanelView = "info"; // "info" | "members" | "manage"
    public final Set<String> rpCollapsed = new HashSet<>();
    public final Map<String, Boolean> rpShowAll = new HashMap<>();

    public boolean msgSearchActive = false;
    public String msgSearchQuery = "";
    public final List<String> msgSearchMatchedMsgIds = new ArrayList<>();
    public int msgSearchIndex = 0;

    public boolean sidebarSearchActive = false;
    public String topSearchPhoneQuery = "";
    public boolean topSearchPhonePending = false;
    public List<SearchUserItem> topSearchPhoneResults;

    public MessageItem replyTo;
    public String replyMention;

    public boolean multiSelectMode = false;
    public final Set<String> selectedMsgIds = new LinkedHashSet<>();

    public boolean resumingSession = false;
    public boolean intentionalLogout = false;
    public String pendingRestoreConvId;

    public UserProfileInfo viewedProfile;
    public String profileTarget;
    public boolean profileEditMode = false;
    public UserProfileInfo lastProfilePayload;
    public List<PostInfo> lastProfilePosts = List.of();

    public String currentHost = "localhost";
    public int currentPort = 8080;
    public boolean currentTls = true;

    public void resetForLogout() {
        username = null;
        currentConvId = null;
        pendingRestoreConvId = null;
        resumingSession = false;
        intentionalLogout = false;
        conversations.clear();
        onlineUsers.clear();
        groups.clear();
        friends.clear();
        pendingRequests.clear();
        blockedUsers.clear();
        mutedConversations.clear();
        pinnedConversations.clear();
        userProfiles.clear();
        profileRequests.clear();
        lastSeenMap.clear();
        pendingSentByTarget.clear();
        downloadingFileIds.clear();
        rightPanelOpen = false;
        rightPanelView = "info";
        replyTo = null;
        replyMention = null;
        multiSelectMode = false;
        selectedMsgIds.clear();
        msgSearchActive = false;
        msgSearchQuery = "";
        msgSearchMatchedMsgIds.clear();
        sidebarSearchActive = false;
        viewedProfile = null;
        profileTarget = null;
        profileEditMode = false;
        lastProfilePayload = null;
        lastProfilePosts = List.of();
    }

    public Conversation ensureConversation(String convId, String type, String name) {
        return conversations.computeIfAbsent(convId, id -> {
            Conversation c = new Conversation();
            c.id = id;
            c.type = type;
            c.name = name;
            return c;
        });
    }

    public record RelationshipInfo(String rel, String requestId) {}

    public RelationshipInfo getRelationshipWith(String targetUsername) {
        if (targetUsername == null) return new RelationshipInfo("stranger", null);
        if (friends.stream().anyMatch(f -> targetUsername.equals(f.username))) {
            return new RelationshipInfo("friend", null);
        }
        Optional<FriendRequestInfo> recv = pendingRequests.stream()
                .filter(r -> targetUsername.equals(r.sender))
                .findFirst();
        if (recv.isPresent()) {
            return new RelationshipInfo("pending_received", recv.get().requestId);
        }
        if (pendingSentByTarget.containsKey(targetUsername)) {
            return new RelationshipInfo("pending_sent", pendingSentByTarget.get(targetUsername));
        }
        if (viewedProfile != null && targetUsername.equals(viewedProfile.username) && viewedProfile.relationship != null) {
            return new RelationshipInfo(viewedProfile.relationship, viewedProfile.requestId);
        }
        return new RelationshipInfo("stranger", null);
    }

    public boolean isFriend(String targetUsername) {
        return friends.stream().anyMatch(f -> targetUsername.equals(f.username));
    }

    public boolean isOnline(String targetUsername) {
        return onlineUsers.contains(targetUsername);
    }
}
