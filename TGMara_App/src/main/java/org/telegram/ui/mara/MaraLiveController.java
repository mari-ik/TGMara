package org.telegram.ui.mara;

import android.text.TextUtils;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_feed;
import org.telegram.ui.NewsSettings;

final class MaraLiveController {
    static final class Post {
        final String key;
        MessageObject message;
        final ArrayList<MessageObject> media = new ArrayList<>();

        Post(String key, MessageObject message) {
            this.key = key;
            this.message = message;
        }

        void add(MessageObject part) {
            TLRPC.Message raw = part.messageOwner;
            if (TextUtils.isEmpty(message.messageOwner.message) && !TextUtils.isEmpty(raw.message)) message = part;
            TLRPC.Photo photo = part.getPhoto();
            TLRPC.Document document = MessageObject.getDocument(raw);
            if (part.isVideo() || part.isGif() || part.isMusic() || part.isVoice() || photo != null && !photo.sizes.isEmpty()
                    || document != null && !document.thumbs.isEmpty()) {
                int index = media.size();
                while (index > 0 && media.get(index - 1).getId() > part.getId()) index--;
                media.add(index, part);
            }
        }
    }

    private static final int PAGE_SIZE = 20;
    private final int account, guid;
    private final Runnable changed;
    private final long userId;
    private final ArrayList<Runnable> listeners = new ArrayList<>();
    private final State[] states = {new State(), new State()};
    private boolean destroyed, applyingSettings, active;
    private int selected, revision;
    private int scopedRevision = -1;
    private final ArrayList<Post> scopedPosts = new ArrayList<>();
    private MaraLocalProfiles.Profile observedProfile;
    private final Runnable profileChanged = this::onProfileChanged;

    private void onProfileChanged() {
        if (!available()) return;
        observedProfile = MaraLocalProfiles.activeProfile(account);
        for (State state : states) state.scopeLoads = 0;
        scopedRevision = -1;
        revision++;
        changed();
        continueScopedFeed();
    }

    private static final class State {
        final LinkedHashMap<String, MessageObject> messages = new LinkedHashMap<>();
        final HashMap<String, Post> albums = new HashMap<>();
        final ArrayList<Post> posts = new ArrayList<>();
        boolean loading, cacheLoaded, endReached, error, refreshPending;
        int scopeLoads;
        TL_feed.FeedPosition offset, readPosition;
        Runnable read;

        void append(MessageObject message) {
            long album = message.messageOwner.grouped_id;
            String key = message.getDialogId() + (album == 0 ? ":post:" + message.getId() : ":album:" + album);
            Post post = album == 0 ? null : albums.get(key);
            if (post == null) {
                post = new Post(key, message);
                posts.add(post);
                if (album != 0) albums.put(key, post);
            }
            post.add(message);
        }
    }

    MaraLiveController(int account, int guid, Runnable changed) {
        this.account = account;
        this.guid = guid;
        this.changed = changed;
        userId = UserConfig.getInstance(account).getClientUserId();
        observedProfile = MaraLocalProfiles.activeProfile(account);
        MaraLocalProfiles.addListener(account, profileChanged);
    }

    boolean available() {
        UserConfig config = UserConfig.getInstance(account);
        return !destroyed && userId != 0 && config.isClientActivated() && config.getClientUserId() == userId;
    }
    void addListener(Runnable listener) { if (available() && !listeners.contains(listener)) listeners.add(listener); }
    void removeListener(Runnable listener) { listeners.remove(listener); }
    private void changed() {
        if (!available()) return;
        changed.run();
        if (!listeners.isEmpty()) for (Runnable listener : new ArrayList<>(listeners)) listener.run();
    }

    private void observeScope() {
        MaraLocalProfiles.Profile profile = MaraLocalProfiles.activeProfile(account);
        if (profile != observedProfile) {
            observedProfile = profile;
            scopedRevision = -1;
            revision++;
            for (State state : states) state.scopeLoads = 0;
        }
    }

    int revision() { observeScope(); return revision; }
    boolean applyingSettings() { return applyingSettings; }
    boolean recommendations() { return selected == 0; }
    ArrayList<Post> posts() {
        observeScope();
        if (MaraLocalProfiles.isAll(account)) return states[selected].posts;
        if (scopedRevision != revision) {
            scopedRevision = revision;
            scopedPosts.clear();
            for (Post post : states[selected].posts) {
                if (MaraLocalProfiles.allowsDialog(account, post.message.getDialogId())) scopedPosts.add(post);
            }
        }
        return scopedPosts;
    }
    boolean canLoadMore() { return !states[selected].endReached; }
    boolean scoped() { return !MaraLocalProfiles.isAll(account); }
    void setActive(boolean value) { active = value; if (active) continueScopedFeed(); }
    boolean loading() { return states[selected].loading; }
    boolean error() { return states[selected].error; }

    void open(boolean recommendations) {
        if (!available()) return;
        selected = recommendations ? 0 : 1;
        revision++;
        State state = states[selected];
        if (state.cacheLoaded) { changed(); continueScopedFeed(); return; }
        state.cacheLoaded = state.loading = true;
        changed();
        final int feed = selected;
        MessagesStorage.getInstance(account).getNewsFeedCache(feed, cache -> {
            if (!available()) return;
            state.loading = state.refreshPending = false;
            if (cache != null && state.messages.isEmpty()) {
                MessagesController controller = MessagesController.getInstance(account);
                controller.putUsers(cache.users, true);
                controller.putChats(cache.chats, true);
                add(state, cache.messages);
                state.offset = cache.offset;
                state.readPosition = cache.readPosition;
                if (selected == feed && !state.posts.isEmpty()) revision++;
            }
            load(feed, true);
        });
    }

    void refresh() { load(selected, true); }
    void more() { load(selected, false); }

    private void continueScopedFeed() {
        State state = states[selected];
        if (!available() || !active || !scoped() || !state.cacheLoaded || state.loading || state.error || state.endReached
                || !posts().isEmpty() || state.scopeLoads >= 3
                || org.telegram.messenger.ApplicationLoader.mainInterfacePaused) return;
        state.scopeLoads++;
        load(selected, false);
    }

    private void load(int feed, boolean refresh) {
        if (!available()) return;
        State state = states[feed];
        if (state.loading) { state.refreshPending |= refresh; return; }
        if (!refresh && state.endReached) return;
        if (refresh) state.scopeLoads = 0;
        state.loading = true;
        state.error = false;
        if (feed == selected) changed();
        TLObject request;
        if (feed == 0) {
            TL_feed.TL_feed_getForYou forYou = new TL_feed.TL_feed_getForYou();
            forYou.limit = PAGE_SIZE;
            request = forYou;
        } else {
            TL_feed.TL_feed_getFeed subscribed = new TL_feed.TL_feed_getFeed();
            subscribed.limit = PAGE_SIZE;
            subscribed.offset_position = refresh ? null : state.offset;
            request = subscribed;
        }
        int id = ConnectionsManager.getInstance(account).sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!available()) return;
            state.loading = false;
            if (state.refreshPending) { state.refreshPending = false; load(feed, true); return; }
            ArrayList<TLRPC.Message> received = new ArrayList<>();
            boolean valid = false;
            if (response instanceof TL_feed.FeedMessages) {
                applyingSettings = feed == selected;
                try {
                    NewsSettings.apply(account, NewsSettings.settingsOf((TL_feed.FeedMessages) response));
                } finally {
                    applyingSettings = false;
                }
            }
            if (response instanceof TL_feed.TL_feedMessages) {
                TL_feed.TL_feedMessages result = (TL_feed.TL_feedMessages) response;
                cachePeers(result.users, result.chats);
                received.addAll(result.messages);
                if (result.read_max_position != null) state.readPosition = result.read_max_position;
                state.offset = result.min_position;
                valid = true;
            } else if (response instanceof TL_feed.ForYouFeed) {
                TL_feed.ForYouFeed result = (TL_feed.ForYouFeed) response;
                cachePeers(result.users, result.chats);
                for (TL_feed.FeedItem item : result.items) {
                    if (item instanceof TL_feed.TL_feedItemMessage) received.add(((TL_feed.TL_feedItemMessage) item).message);
                    else if (item instanceof TL_feed.TL_feedItemMessageGroup) received.addAll(((TL_feed.TL_feedItemMessageGroup) item).messages);
                }
                valid = true;
            } else if (response instanceof TL_feed.TL_feedMessagesNotModified) {
                valid = true;
            }
            state.error = !valid;
            if (valid && !(response instanceof TL_feed.TL_feedMessagesNotModified)) {
                if (refresh) {
                    state.messages.clear();
                    state.albums.clear();
                    state.posts.clear();
                    state.endReached = false;
                }
                int before = state.messages.size();
                add(state, received);
                if (selected == feed) revision++;
                if (state.offset == null && !received.isEmpty() && feed == 1) {
                    TLRPC.Message last = received.get(received.size() - 1);
                    if (last != null && last.peer_id != null) state.offset = position(last);
                }
                state.endReached = received.isEmpty() || state.messages.size() == before || feed == 1 && received.size() < PAGE_SIZE;
                ArrayList<TLRPC.Message> cache = new ArrayList<>();
                for (MessageObject message : state.messages.values()) {
                    TLRPC.Message item = message.messageOwner;
                    if (item.ttl_period == 0 && !MessageObject.isSecretMedia(item) && !expired(item)) cache.add(item);
                    if (cache.size() >= 200) break;
                }
                MessagesStorage.getInstance(account).putNewsFeedCache(feed, cache, state.offset, state.readPosition);
            }
            if (selected == feed) {
                changed();
                continueScopedFeed();
            }
        }));
        ConnectionsManager.getInstance(account).bindRequestToGuid(id, guid);
    }

    private void cachePeers(ArrayList<TLRPC.User> users, ArrayList<TLRPC.Chat> chats) {
        MessagesController.getInstance(account).putUsers(users, false);
        MessagesController.getInstance(account).putChats(chats, false);
        MessagesStorage.getInstance(account).putUsersAndChats(users, chats, true, true);
    }

    private void add(State state, ArrayList<TLRPC.Message> received) {
        ArrayList<MessageObject> incoming = new ArrayList<>(received.size());
        boolean overlap = false;
        for (TLRPC.Message raw : received) {
            if (raw == null || raw.peer_id == null || raw instanceof TLRPC.TL_messageEmpty || expired(raw)) continue;
            MessageObject message = new MessageObject(account, raw, false, false);
            if (state.messages.put(message.getDialogId() + ":" + raw.id, message) != null) overlap = true;
            incoming.add(message);
        }
        // A replacement may move a message between albums or remove the caption.
        if (overlap) {
            state.albums.clear();
            state.posts.clear();
        }
        for (MessageObject message : overlap ? state.messages.values() : incoming) state.append(message);
    }

    void markRead(Post post) {
        if (!available() || selected != 1 || post == null) return;
        State state = states[1];
        TL_feed.FeedPosition next = position(post.message.messageOwner);
        if (state.readPosition != null && (next.date < state.readPosition.date
                || next.date == state.readPosition.date && next.id <= state.readPosition.id)) return;
        state.readPosition = next;
        MessagesStorage.getInstance(account).updateNewsFeedState(1, state.offset, next);
        if (state.read != null) AndroidUtilities.cancelRunOnUIThread(state.read);
        AndroidUtilities.runOnUIThread(state.read = () -> {
            state.read = null;
            if (!available()) return;
            TL_feed.TL_feed_readFeed request = new TL_feed.TL_feed_readFeed();
            request.max_position = state.readPosition;
            int id = ConnectionsManager.getInstance(account).sendRequest(request, (result, error) -> {
                if (available() && result instanceof TLRPC.Updates) MessagesController.getInstance(account).processUpdates((TLRPC.Updates) result, false);
            });
            ConnectionsManager.getInstance(account).bindRequestToGuid(id, guid);
        }, 500);
    }

    private static TL_feed.FeedPosition position(TLRPC.Message message) {
        TL_feed.FeedPosition position = new TL_feed.FeedPosition();
        position.date = message.date;
        position.peer = message.peer_id;
        position.id = message.id;
        return position;
    }

    private boolean expired(TLRPC.Message message) {
        return message.ttl_period > 0 && (long) message.date + message.ttl_period <= ConnectionsManager.getInstance(account).getCurrentTime();
    }

    void destroy() {
        destroyed = true;
        MaraLocalProfiles.removeListener(account, profileChanged);
        for (State state : states) if (state.read != null) AndroidUtilities.cancelRunOnUIThread(state.read);
        if (!listeners.isEmpty()) for (Runnable listener : new ArrayList<>(listeners)) listener.run();
        listeners.clear();
    }
}
