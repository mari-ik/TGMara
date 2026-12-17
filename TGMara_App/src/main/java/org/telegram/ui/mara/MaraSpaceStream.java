package org.telegram.ui.mara;

import android.content.Context;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BackupImageView;

final class MaraSpaceStream {
    private static final long REFRESH_INTERVAL_MS = 600_000;
    final long spaceId;
    private final BaseFragment owner;
    private final boolean library;
    private final BiConsumer<Long, Integer> open;
    private final Set<Long> sources = new HashSet<>();
    private final Set<String> ended = new HashSet<>(), failed = new HashSet<>();
    private final Map<String, Integer> offsets = new HashMap<>(), requests = new HashMap<>();
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();
    private final ArrayDeque<String> queue = new ArrayDeque<>();
    private final Map<String, CachedCard> cards = new HashMap<>();
    private LinearLayout root;
    private View filterStrip;
    private String filter = "all";
    private int generation, active, visible = 30;
    private boolean started, disposed;
    private boolean uiActive = true, dirty = true;
    private long lastRefreshAttempt = -1;
    private boolean renderQueued;
    private final Runnable renderTask = () -> { renderQueued = false; renderNow(); };

    private static final class Entry {
        final long peer;
        final TLRPC.Message message;
        final MessageObject object;
        boolean albumProtected;
        Entry(long peer, TLRPC.Message message, int account) {
            this.peer = peer;
            this.message = message;
            object = new MessageObject(account, message, false, false);
        }
    }

    private static final class CachedCard {
        final String version;
        final View view;
        CachedCard(String version, View view) { this.version = version; this.view = view; }
    }

    MaraSpaceStream(BaseFragment owner, long spaceId, boolean library, BiConsumer<Long, Integer> open) {
        this.owner = owner;
        this.spaceId = spaceId;
        this.library = library;
        this.open = open;
    }

    void setSources(Collection<Long> ids) {
        Set<Long> next = new HashSet<>(ids);
        if (sources.equals(next)) return;
        cancel();
        sources.clear();
        sources.addAll(next);
        entries.clear(); ended.clear(); offsets.clear(); failed.clear();
        cards.clear();
        visible = 30;
        started = false;
    }

    View view(Context context) {
        AndroidUtilities.cancelRunOnUIThread(renderTask);
        renderQueued = false;
        root = column(context);
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                if (!uiActive || disposed || view != root) return;
                maybeRefresh();
                renderNow();
            }
            @Override public void onViewDetachedFromWindow(View view) {
                if (view != root) return;
                AndroidUtilities.cancelRunOnUIThread(renderTask);
                renderQueued = false;
                dirty = true;
            }
        });
        filterStrip = null;
        cards.clear();
        dirty = true;
        maybeRefresh();
        return root;
    }

    void setActive(boolean value) {
        if (disposed) return;
        uiActive = value;
        if (!value) {
            AndroidUtilities.cancelRunOnUIThread(renderTask);
            renderQueued = false;
            dirty = true;
        } else {
            maybeRefresh();
            if (dirty) render();
        }
    }

    void maybeRefresh() { reload(false); }

    void reload(boolean force) {
        if (disposed) return;
        long now = SystemClock.elapsedRealtime();
        if (!force && (!uiActive || active > 0 || !queue.isEmpty()
                || started && lastRefreshAttempt >= 0 && now - lastRefreshAttempt < REFRESH_INTERVAL_MS)) return;
        cancel();
        entries.clear(); ended.clear(); offsets.clear(); failed.clear();
        cards.clear();
        visible = 30;
        started = false;
        lastRefreshAttempt = now;
        loadMore();
    }

    private void select(String type) {
        if (filter.equals(type)) return;
        filter = type;
        cancel();
        entries.clear(); ended.clear(); offsets.clear(); failed.clear();
        cards.clear(); filterStrip = null;
        visible = 30;
        started = false;
        lastRefreshAttempt = SystemClock.elapsedRealtime();
        loadMore();
    }

    private void loadMore() {
        if (disposed || active > 0 || !queue.isEmpty()) return;
        started = true;
        failed.clear();
        for (long peer : sources) {
            String[] kinds = library && "all".equals(filter) ? new String[]{"media", "links"} : new String[]{filter};
            for (String kind : kinds) {
                String key = peer + ":" + kind;
                if (!ended.contains(key)) queue.add(key);
            }
        }
        render();
        pump();
    }

    private void pump() {
        if (disposed) return;
        while (active < 2 && !queue.isEmpty()) request(queue.removeFirst());
        render();
    }

    private void request(String key) {
        int separator = key.indexOf(':');
        long peer = Long.parseLong(key.substring(0, separator));
        String kind = key.substring(separator + 1);
        int token = generation;
        int offset = offsets.containsKey(key) ? offsets.get(key) : 0;
        active++;
        org.telegram.tgnet.TLObject request;
        if (!library) {
            TLRPC.TL_messages_getHistory history = new TLRPC.TL_messages_getHistory();
            history.peer = owner.getMessagesController().getInputPeer(peer);
            history.limit = 10;
            history.offset_id = offset;
            request = history;
        } else {
            TLRPC.TL_messages_search search = new TLRPC.TL_messages_search();
            search.peer = owner.getMessagesController().getInputPeer(peer);
            search.q = "";
            search.limit = 12;
            search.offset_id = offset;
            search.filter = "photos".equals(kind) ? new TLRPC.TL_inputMessagesFilterPhotoVideo()
                    : "files".equals(kind) ? new TLRPC.TL_inputMessagesFilterDocument()
                    : "links".equals(kind) ? new TLRPC.TL_inputMessagesFilterUrl()
                    : new TLRPC.TL_inputMessagesFilterPhotoVideoDocuments();
            request = search;
        }
        int id = owner.getConnectionsManager().sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (disposed || token != generation) return;
            active--;
            requests.remove(key);
            if (response instanceof TLRPC.messages_Messages) {
                TLRPC.messages_Messages messages = (TLRPC.messages_Messages) response;
                owner.getMessagesController().putUsers(messages.users, false);
                owner.getMessagesController().putChats(messages.chats, false);
                int oldest = 0;
                for (TLRPC.Message message : messages.messages) {
                    if (message.id > 0 && (oldest == 0 || message.id < oldest)) oldest = message.id;
                    if (message.id <= 0 || message.peer_id == null || message instanceof TLRPC.TL_messageService
                            || message instanceof TLRPC.TL_messageEmpty || expired(message)) continue;
                    if (library && !isMaterial(message)) continue;
                    if (TextUtils.isEmpty(message.message) && message.media == null) continue;
                    entries.put(peer + ":" + message.id, new Entry(peer, message, owner.getCurrentAccount()));
                }
                if (oldest == 0 || oldest == offset || messages.messages.size() < (library ? 12 : 10)) ended.add(key);
                if (oldest > 0) offsets.put(key, oldest);
            } else failed.add(key);
            pump();
        }));
        requests.put(key, id);
        owner.getConnectionsManager().bindRequestToGuid(id, owner.getClassGuid());
    }

    private boolean isMaterial(TLRPC.Message message) {
        if (message.media != null && (message.media.photo != null || message.media.document != null || message.media.webpage != null)) return true;
        if (message.entities != null) for (TLRPC.MessageEntity entity : message.entities) {
            if (entity instanceof TLRPC.TL_messageEntityUrl || entity instanceof TLRPC.TL_messageEntityTextUrl) return true;
        }
        return false;
    }

    private void render() {
        dirty = true;
        if (root == null || disposed || !uiActive || !root.isAttachedToWindow()) return;
        if (renderQueued) return;
        renderQueued = true;
        AndroidUtilities.runOnUIThread(renderTask, 120);
    }

    private void renderNow() {
        if (root == null || disposed) return;
        if (!uiActive || !root.isAttachedToWindow()) { dirty = true; return; }
        dirty = false;
        Context context = root.getContext();
        ArrayList<View> wanted = new ArrayList<>();
        if (library) {
            if (filterStrip == null) {
            HorizontalScrollView scroll = new HorizontalScrollView(context);
            scroll.setHorizontalScrollBarEnabled(false);
            LinearLayout filters = new LinearLayout(context);
            String[] ids = {"all", "photos", "files", "links"};
            String[] labels = {text("Все", "All"), text("Медиа", "Media"), text("Файлы", "Files"), text("Ссылки", "Links")};
            for (int i = 0; i < ids.length; i++) {
                final String type = ids[i];
                TextView chip = label(context, labels[i], 13, filter.equals(type) ? MaraColors.accent() : MaraColors.muted());
                chip.setGravity(Gravity.CENTER);
                chip.setPadding(dp(13), 0, dp(13), 0);
                chip.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(18), filter.equals(type) ? MaraColors.selected() : MaraColors.surface(), Theme.getColor(Theme.key_listSelector)));
                chip.setOnClickListener(v -> select(type));
                LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(-2, dp(36));
                position.setMarginEnd(dp(8));
                filters.addView(chip, position);
            }
            scroll.addView(filters, new HorizontalScrollView.LayoutParams(-2, -2));
            filterStrip = scroll;
            }
            wanted.add(filterStrip);
        }
        ArrayList<Entry> sorted = new ArrayList<>(entries.values());
        sorted.sort((a, b) -> Integer.compare(b.message.date, a.message.date));
        LinkedHashMap<String, Entry> publications = new LinkedHashMap<>();
        Set<String> protectedAlbums = new HashSet<>();
        for (Entry entry : sorted) {
            if (expired(entry.message)) continue;
            String key = !library && entry.message.grouped_id != 0 ? entry.peer + ":album:" + entry.message.grouped_id
                    : entry.peer + ":" + entry.message.id;
            if (restricted(entry)) protectedAlbums.add(key);
            Entry current = publications.get(key);
            if (current == null || TextUtils.isEmpty(current.message.message) && !TextUtils.isEmpty(entry.message.message)) publications.put(key, entry);
        }
        int shown = 0;
        Set<String> currentCards = new HashSet<>();
        for (Map.Entry<String, Entry> item : publications.entrySet()) {
            if (shown >= visible) break;
            Entry entry = item.getValue();
            currentCards.add(entry.peer + ":" + entry.message.id);
            entry.albumProtected = protectedAlbums.contains(item.getKey());
            View card = cachedCard(context, entry);
            card.setLayoutParams(margins(-1, -2, 12));
            wanted.add(card);
            shown++;
        }
        cards.keySet().retainAll(currentCards);
        boolean loading = !started && !sources.isEmpty() || active > 0 || !queue.isEmpty();
        boolean complete = ended.size() >= sources.size() * (library && "all".equals(filter) ? 2 : 1);
        if (shown == 0) {
            String message = loading ? text("Загрузка…", "Loading…") : !failed.isEmpty() ? text("Не удалось загрузить материалы", "Couldn't load content")
                    : sources.isEmpty() ? text("Нет доступных источников", "No available sources")
                    : !complete ? text("В загруженной части пока нет подходящих материалов", "No matching content in the loaded portion yet")
                    : library ? text("Материалов пока нет", "No materials yet") : text("Публикаций пока нет", "No posts yet");
            TextView state = label(context, message, 14, MaraColors.muted());
            state.setPadding(dp(4), dp(18), dp(4), dp(18));
            state.setLayoutParams(margins(-1, -2, 12));
            wanted.add(state);
        }
        final int count = publications.size();
        if (!failed.isEmpty() && !loading) wanted.add(action(context, text("Не все источники загрузились. Повторить", "Some sources couldn't load. Retry"), () -> {
            lastRefreshAttempt = SystemClock.elapsedRealtime();
            loadMore();
        }));
        else if (loading) wanted.add(action(context, text("Загрузка…", "Loading…"), null));
        else if (count > visible || !complete) wanted.add(action(context, text("Показать ещё", "Load more"), () -> { int previous = visible; visible += 20; if (count > previous) render(); else loadMore(); }));
        reconcile(root, wanted);
    }

    private View cachedCard(Context context, Entry entry) {
        TLRPC.Message message = entry.message;
        String key = entry.peer + ":" + message.id;
        long media = message.media == null ? 0 : message.media.photo != null ? message.media.photo.id
                : message.media.document != null ? message.media.document.id : 0;
        String version = message.date + ":" + message.edit_date + ":" + message.message + ":" + media + ":" + entry.albumProtected
                + ":" + source(entry.peer) + ":" + MaraColors.surface() + ":" + MaraColors.text();
        CachedCard existing = cards.get(key);
        if (existing != null && existing.version.equals(version)) return existing.view;
        View view = card(context, entry);
        cards.put(key, new CachedCard(version, view));
        return view;
    }

    private View card(Context context, Entry entry) {
        TLRPC.Message message = entry.message;
        MessageObject object = entry.object;
        LinearLayout card = column(context);
        card.setPadding(dp(12), dp(10), dp(12), dp(12));
        card.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(16), MaraColors.glass(), Theme.getColor(Theme.key_listSelector)));
        String source = source(entry.peer);
        TextView header = label(context, source + " · " + LocaleController.getInstance().getFormatterDayMonth().format((long) message.date * 1000), 11, MaraColors.muted());
        card.addView(header, new LinearLayout.LayoutParams(-1, -2));
        ImageLocation location = null;
        boolean protectedContent = entry.albumProtected || restricted(entry);
        if (!protectedContent && message.media != null) {
            if (message.media.photo != null) {
                TLRPC.PhotoSize photo = FileLoader.getClosestPhotoSizeWithSize(message.media.photo.sizes, 640);
                if (photo != null) location = ImageLocation.getForPhoto(photo, message.media.photo);
            } else if (message.media.document != null) {
                TLRPC.PhotoSize photo = FileLoader.getClosestPhotoSizeWithSize(message.media.document.thumbs, 640);
                if (photo != null) location = ImageLocation.getForDocument(photo, message.media.document);
            }
        }
        if (location != null) {
            BackupImageView image = new BackupImageView(context);
            image.getImageReceiver().setCurrentAccount(owner.getCurrentAccount());
            image.getImageReceiver().setAllowStartAnimation(false);
            image.setAspectFit(true);
            image.setRoundRadius(dp(10));
            image.setImage(location, "640_360", Theme.createRoundRectDrawable(dp(10), MaraColors.selected()), object);
            card.addView(image, margins(-1, dp(library ? 132 : 188), 9));
        }
        String copy = protectedContent ? text("Открыть защищённую публикацию в исходном чате", "Open this protected post in its original chat") : message.message;
        if (!protectedContent && TextUtils.isEmpty(copy) && message.media != null && message.media.document != null) copy = FileLoader.getDocumentFileName(message.media.document);
        if (TextUtils.isEmpty(copy)) copy = object.isVideo() ? text("Видео", "Video") : object.isPhoto() ? text("Фото", "Photo") : text("Материал", "Material");
        TextView text = label(context, copy, library ? 14 : 15, MaraColors.text());
        text.setMaxLines(library ? 3 : 8);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setLineSpacing(dp(2), 1);
        card.addView(text, margins(-1, -2, 9));
        card.setOnClickListener(v -> open.accept(entry.peer, message.id));
        card.setContentDescription(source + ", " + copy);
        return card;
    }

    private View action(Context context, String label, Runnable action) {
        TextView button = label(context, label, 13, action == null ? MaraColors.muted() : MaraColors.accent());
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(10), dp(14), dp(10), dp(14));
        if (action != null) button.setOnClickListener(v -> action.run());
        button.setLayoutParams(margins(-1, -2, 10));
        return button;
    }

    private String source(long peer) {
        TLRPC.Chat chat = peer < 0 ? owner.getMessagesController().getChat(-peer) : null;
        TLRPC.User user = peer > 0 ? owner.getMessagesController().getUser(peer) : null;
        return chat != null ? chat.title : user != null ? UserObject.getUserName(user) : "";
    }

    private boolean restricted(Entry entry) {
        MessageObject object = entry.object;
        if (entry.message.noforwards || entry.message.ttl_period > 0 || owner.getMessagesController().isPeerNoForwards(entry.peer)
                || object.isSecretMedia() || object.hasMediaSpoilers() || object.isHiddenSensitive()) return true;
        if (entry.message.entities != null) for (TLRPC.MessageEntity entity : entry.message.entities) {
            if (entity instanceof TLRPC.TL_messageEntitySpoiler) return true;
        }
        return false;
    }

    private boolean expired(TLRPC.Message message) {
        return message.ttl_period > 0 && (long) message.date + message.ttl_period <= owner.getConnectionsManager().getCurrentTime();
    }

    private static void reconcile(LinearLayout parent, List<View> wanted) {
        for (int i = 0; i < wanted.size(); i++) {
            View view = wanted.get(i);
            if (i < parent.getChildCount() && parent.getChildAt(i) == view) continue;
            AndroidUtilities.removeFromParent(view);
            parent.addView(view, i);
        }
        while (parent.getChildCount() > wanted.size()) parent.removeViewAt(parent.getChildCount() - 1);
    }

    private void cancel() {
        generation++;
        AndroidUtilities.cancelRunOnUIThread(renderTask);
        renderQueued = false;
        for (int request : requests.values()) owner.getConnectionsManager().cancelRequest(request, true);
        requests.clear(); queue.clear(); active = 0;
    }

    void dispose() { disposed = true; cancel(); root = null; cards.clear(); filterStrip = null; }
    private static LinearLayout column(Context context) { LinearLayout view = new LinearLayout(context); view.setOrientation(LinearLayout.VERTICAL); return view; }
    private static TextView label(Context context, String value, int size, int color) { TextView view = new TextView(context); view.setText(value); view.setTextSize(size); view.setTextColor(color); return view; }
    private static LinearLayout.LayoutParams margins(int width, int height, int top) { LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(width, height); size.topMargin = dp(top); return size; }
    private static String text(String ru, String en) { return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en; }
    private static int dp(int value) { return AndroidUtilities.dp(value); }
}
