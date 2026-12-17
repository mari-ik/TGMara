package org.telegram.ui.mara;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import androidx.core.graphics.ColorUtils;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ApplicationLoaderImpl;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.ExtendedBitmapDrawable;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.SharedConfig;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BackupImageView;

final class MaraOfficialNews {
    private final BaseFragment owner;
    private final long ownerUserId;
    private final BiConsumer<Long, Integer> openPost;
    private final ArrayList<TLRPC.Message> posts = new ArrayList<>();
    private final Set<Long> protectedAlbums = new HashSet<>();
    private final Map<Integer, CachedCard> cards = new HashMap<>();
    private final Map<Integer, MediaItem> mediaItems = new HashMap<>();
    private final Rect visibleRect = new Rect();
    private LinearLayout items;
    private TextView updateStatus;
    private long channelId;
    private long loadedAt;
    private long requestedSession = -1;
    private int requestId;
    private boolean loading, failed, disposed, renderQueued, hasMoreHistory;
    private final Runnable renderTask = () -> { renderQueued = false; renderNow(); };

    private static final class CachedCard {
        final String version;
        final String mediaVersion;
        final View view;
        final MediaPreview preview;
        CachedCard(String version, String mediaVersion, View view, MediaPreview preview) {
            this.version = version; this.mediaVersion = mediaVersion; this.view = view; this.preview = preview;
        }
    }

    private static final class Cover {
        final ImageLocation location;
        final Drawable thumbnail;
        final String identity;
        Cover(ImageLocation location, Drawable thumbnail, String identity) {
            this.location = location; this.thumbnail = thumbnail; this.identity = identity;
        }
    }

    private static final class MediaItem {
        final TLRPC.Document document;
        final Cover cover;
        final boolean gif;
        final int width, height;
        final String title;
        MediaItem(TLRPC.Document document, Cover cover, boolean gif, int width, int height, String title) {
            this.document = document; this.cover = cover; this.gif = gif; this.width = width; this.height = height; this.title = title;
        }
    }

    MaraOfficialNews(BaseFragment owner, BiConsumer<Long, Integer> openPost) {
        this.owner = owner;
        ownerUserId = owner.getUserConfig().getClientUserId();
        this.openPost = openPost;
    }

    View view(Context context) {
        AndroidUtilities.cancelRunOnUIThread(renderTask);
        renderQueued = false;
        stopPreviews();
        cards.clear();
        LinearLayout section = column(context);
        LinearLayout heading = new LinearLayout(context);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = label(context, text("Обновления Telegram", "Telegram updates"), 16, MaraColors.text());
        title.setTypeface(AndroidUtilities.bold());
        heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView channel = label(context, text("Канал", "Channel"), 12, MaraColors.accent());
        channel.setPadding(dp(8), dp(6), 0, dp(6));
        channel.setOnClickListener(v -> owner.getMessagesController().openByUserName("telegram", owner, 1));
        heading.addView(channel);
        section.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        HorizontalScrollView scroll = new NewsStrip(context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        items = new LinearLayout(context);
        items.setOrientation(LinearLayout.HORIZONTAL);
        scroll.addView(items, new HorizontalScrollView.LayoutParams(-2, -2));
        LinearLayout.LayoutParams strip = new LinearLayout.LayoutParams(-1, -2);
        strip.topMargin = dp(6);
        section.addView(scroll, strip);
        updateStatus = label(context, "", 12, MaraColors.muted());
        updateStatus.setPadding(0, dp(8), 0, dp(4));
        section.addView(updateStatus, new LinearLayout.LayoutParams(-1, -2));
        renderNow();
        refreshIfNeeded();
        return section;
    }

    void reload() { loadedAt = 0; if (!loading) load(); }

    private boolean valid() {
        return !disposed && owner.getUserConfig().getClientUserId() == ownerUserId;
    }

    void refreshIfNeeded() {
        if (!valid() || owner.isPaused() || ApplicationLoader.mainInterfacePaused || loading
                || requestedSession == ApplicationLoaderImpl.getForegroundSession()) return;
        load();
    }

    private void load() {
        if (!valid() || loading) return;
        requestedSession = ApplicationLoaderImpl.getForegroundSession();
        loading = true;
        failed = false;
        render();
        TLObject cached = owner.getMessagesController().getUserOrChat("telegram");
        if (cached instanceof TLRPC.Chat && ((TLRPC.Chat) cached).broadcast) {
            loadHistory(((TLRPC.Chat) cached).id);
            return;
        }
        TLRPC.TL_contacts_resolveUsername request = new TLRPC.TL_contacts_resolveUsername();
        request.username = "telegram";
        requestId = owner.getConnectionsManager().sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!valid()) return;
            if (response instanceof TLRPC.TL_contacts_resolvedPeer) {
                TLRPC.TL_contacts_resolvedPeer resolved = (TLRPC.TL_contacts_resolvedPeer) response;
                owner.getMessagesController().putUsers(resolved.users, false);
                owner.getMessagesController().putChats(resolved.chats, false);
                for (TLRPC.Chat chat : resolved.chats) {
                    if (chat.broadcast && resolved.peer != null && resolved.peer.channel_id == chat.id) {
                        loadHistory(chat.id);
                        return;
                    }
                }
            }
            finish(false);
        }));
        owner.getConnectionsManager().bindRequestToGuid(requestId, owner.getClassGuid());
    }

    private void loadHistory(long id) {
        channelId = id;
        TLRPC.TL_messages_getHistory request = new TLRPC.TL_messages_getHistory();
        request.peer = owner.getMessagesController().getInputPeer(-id);
        request.limit = 48;
        requestId = owner.getConnectionsManager().sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!valid()) return;
            if (response instanceof TLRPC.messages_Messages) {
                TLRPC.messages_Messages history = (TLRPC.messages_Messages) response;
                owner.getMessagesController().putUsers(history.users, false);
                owner.getMessagesController().putChats(history.chats, false);
                posts.clear();
                protectedAlbums.clear();
                mediaItems.clear();
                Map<Long, TLRPC.Message> albumCaptions = new HashMap<>();
                for (TLRPC.Message message : history.messages) {
                    if (message.id <= 0 || message.peer_id == null || expired(message)
                            || message instanceof TLRPC.TL_messageService || message instanceof TLRPC.TL_messageEmpty) continue;
                    if (message.grouped_id != 0) {
                        if (restricted(message)) protectedAlbums.add(message.grouped_id);
                        else if (!TextUtils.isEmpty(message.message) && !albumCaptions.containsKey(message.grouped_id)) albumCaptions.put(message.grouped_id, message);
                    }
                }
                Set<Long> documents = new HashSet<>();
                for (TLRPC.Message message : history.messages) {
                    if (message.id <= 0 || message.peer_id == null || expired(message)
                            || message instanceof TLRPC.TL_messageService || message instanceof TLRPC.TL_messageEmpty
                            || message.grouped_id != 0 && protectedAlbums.contains(message.grouped_id)) continue;
                    TLRPC.Message caption = !TextUtils.isEmpty(message.message) || message.grouped_id == 0
                            ? message : albumCaptions.get(message.grouped_id);
                    MediaItem media = mediaFor(message, caption);
                    if (media == null || !documents.add(media.document.id)) continue;
                    posts.add(message);
                    mediaItems.put(message.id, media);
                }
                hasMoreHistory = history.messages.size() >= request.limit;
                finish(true);
            } else finish(false);
        }));
        owner.getConnectionsManager().bindRequestToGuid(requestId, owner.getClassGuid());
    }

    private void finish(boolean success) {
        loading = false;
        requestId = 0;
        failed = !success;
        if (success) loadedAt = SystemClock.elapsedRealtime();
        render();
        if (requestedSession != ApplicationLoaderImpl.getForegroundSession()) refreshIfNeeded();
    }

    private void render() {
        if (items == null || disposed) return;
        if (renderQueued) return;
        renderQueued = true;
        AndroidUtilities.runOnUIThread(renderTask, 120);
    }

    private void renderNow() {
        if (items == null || disposed) return;
        ArrayList<View> wanted = new ArrayList<>();
        if (updateStatus != null) {
            updateStatus.setVisibility(!posts.isEmpty() && (loading || failed) ? View.VISIBLE : View.GONE);
            updateStatus.setText(loading ? text("Обновление…", "Refreshing…") : text("Не удалось обновить. Повторить", "Couldn't refresh. Retry"));
            updateStatus.setTextColor(failed ? MaraColors.accent() : MaraColors.muted());
            updateStatus.setOnClickListener(failed && !loading ? view -> load() : null);
        }
        if (posts.isEmpty()) {
            stopPreviews();
            cards.clear();
            TextView state = label(items.getContext(), loading || loadedAt == 0 && !failed ? text("Загрузка обновлений…", "Loading updates…")
                    : failed ? text("Не удалось загрузить. Повторить", "Couldn't load. Retry")
                    : hasMoreHistory ? text("В последних сообщениях нет видео и GIF", "No videos or GIFs among the latest messages")
                    : text("Видео и GIF пока нет", "No videos or GIFs yet"), 14, MaraColors.muted());
            state.setPadding(dp(14), dp(20), dp(14), dp(20));
            state.setBackground(Theme.createRoundRectDrawable(dp(16), MaraColors.glass()));
            if (failed) state.setOnClickListener(v -> load());
            state.setLayoutParams(new LinearLayout.LayoutParams(dp(272), -2));
            wanted.add(state);
            reconcile(items, wanted);
            return;
        }
        Context context = items.getContext();
        Set<Integer> currentCards = new HashSet<>();
        for (TLRPC.Message message : posts) {
            MediaItem media = mediaItems.get(message.id);
            if (media == null || restricted(message)
                    || message.grouped_id != 0 && protectedAlbums.contains(message.grouped_id)) continue;
            currentCards.add(message.id);
            String mediaVersion = message.id + ":" + media.document.id + ":" + media.width + ":" + media.height
                    + ":" + (media.cover == null ? "" : media.cover.identity);
            String version = message.edit_date + ":" + mediaVersion + ":" + media.title + ":" + MaraColors.surface() + ":" + MaraColors.text();
            CachedCard previous = cards.get(message.id);
            if (previous != null && previous.version.equals(version)) { wanted.add(previous.view); continue; }
            boolean reusePreview = previous != null && previous.mediaVersion.equals(mediaVersion);
            if (previous != null && !reusePreview) previous.preview.setPlayback(false);
            int width = media.width >= media.height ? 168 : 144;
            int height = media.width > 0 && media.height > 0
                    ? Math.max(160, Math.min(180, Math.round((float) width * media.height / media.width))) : 172;
            FrameLayout card = new FrameLayout(context);
            card.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(16), MaraColors.glass(), Theme.getColor(Theme.key_listSelector)));
            MediaPreview image = reusePreview ? previous.preview : new MediaPreview(context, media, message, width, height);
            if (reusePreview) AndroidUtilities.removeFromParent(image);
            image.backdrop = null;
            card.addView(image, new FrameLayout.LayoutParams(-1, -1));
            if (!TextUtils.isEmpty(media.title)) {
                TextView caption = label(context, "", 13, MaraColors.text());
                caption.setText(Emoji.replaceEmoji(media.title, caption.getPaint().getFontMetricsInt(), false));
                caption.setTypeface(AndroidUtilities.bold());
                caption.setIncludeFontPadding(false);
                caption.setMaxLines(3);
                caption.setEllipsize(TextUtils.TruncateAt.END);
                caption.setLineSpacing(dp(1), 1f);
                caption.setPadding(dp(9), dp(8), dp(9), dp(9));
                GradientDrawable shade = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{ColorUtils.setAlphaComponent(MaraColors.surface(), 188), ColorUtils.setAlphaComponent(MaraColors.surface(), 242)});
                shade.setCornerRadii(new float[]{0, 0, 0, 0, dp(16), dp(16), dp(16), dp(16)});
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    CaptionPanel panel = new CaptionPanel(context, caption);
                    CaptionBackdrop backdrop = new CaptionBackdrop(context, image, panel);
                    image.backdrop = backdrop;
                    panel.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
                    View tint = new View(context);
                    tint.setBackground(shade);
                    panel.addView(tint, new FrameLayout.LayoutParams(-1, -1));
                    panel.addView(caption, new FrameLayout.LayoutParams(-1, -2));
                    card.addView(panel, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
                } else {
                    caption.setBackground(shade);
                    card.addView(caption, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
                }
            }
            card.setOnClickListener(v -> openPost.accept(-channelId, message.id));
            card.setContentDescription((media.gif ? text("Открыть GIF Telegram", "Open Telegram GIF")
                    : text("Открыть видео Telegram", "Open Telegram video")) + (media.title.isEmpty() ? "" : ": " + media.title));
            LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(dp(width), dp(height));
            position.setMarginEnd(dp(10));
            card.setLayoutParams(position);
            cards.put(message.id, new CachedCard(version, mediaVersion, card, image));
            wanted.add(card);
        }
        for (Map.Entry<Integer, CachedCard> entry : cards.entrySet()) {
            if (!currentCards.contains(entry.getKey())) entry.getValue().preview.setPlayback(false);
        }
        cards.keySet().retainAll(currentCards);
        reconcile(items, wanted);
    }

    private MediaItem mediaFor(TLRPC.Message source, TLRPC.Message caption) {
        if (restricted(source)) return null;
        TLRPC.Document document = MessageObject.getDocument(source);
        boolean gif = MessageObject.isGifDocument(document);
        if (!gif && !MessageObject.isVideoDocument(document) && !MessageObject.isRoundVideoDocument(document)) return null;
        Cover cover = source.media == null ? null : photoCover(source.media.video_cover);
        if (cover == null && source.media != null && source.media.webpage != null) cover = photoCover(source.media.webpage.photo);
        if (cover == null) cover = documentCover(document);
        int width = 0, height = 0;
        for (TLRPC.DocumentAttribute attribute : document.attributes) {
            if (attribute instanceof TLRPC.TL_documentAttributeVideo || attribute instanceof TLRPC.TL_documentAttributeImageSize) {
                width = attribute.w;
                height = attribute.h;
                if (width > 0 && height > 0) break;
            }
        }
        String title = caption == null || restricted(caption) ? "" : MaraNewsTitle.from(caption.message);
        return new MediaItem(document, cover, gif, width, height, title);
    }

    private Cover photoCover(TLRPC.Photo photo) {
        if (photo == null) return null;
        TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, 480);
        if (size == null || size instanceof TLRPC.TL_photoSizeEmpty) return null;
        ImageLocation location = ImageLocation.getForPhoto(size, photo);
        return location == null ? null : new Cover(location, ImageLoader.createStripedBitmap(photo.sizes), "photo:" + photo.id + ":" + size.type);
    }

    private Cover documentCover(TLRPC.Document document) {
        if (document == null) return null;
        TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, 480);
        if (size == null || size instanceof TLRPC.TL_photoSizeEmpty) return null;
        ImageLocation location = ImageLocation.getForDocument(size, document);
        return location == null ? null : new Cover(location, ImageLoader.createStripedBitmap(document.thumbs), "document:" + document.id + ":" + size.type);
    }

    private final class MediaPreview extends BackupImageView {
        private final MediaItem media;
        private final MessageObject parentMessage;
        private final String filter;
        private boolean animationRequested, playing;
        private CaptionBackdrop backdrop;

        MediaPreview(Context context, MediaItem media, TLRPC.Message source, int width, int height) {
            super(context);
            this.media = media;
            parentMessage = new MessageObject(owner.getCurrentAccount(), source, false, false);
            filter = width + "_" + height;
            setAspectFit(true);
            setRoundRadius(dp(16));
            getImageReceiver().setCurrentAccount(owner.getCurrentAccount());
            getImageReceiver().setAllowStartAnimation(false);
            if (media.cover != null) setImage(media.cover.location, filter, media.cover.thumbnail, parentMessage);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (backdrop != null && backdrop.isShown() && backdrop.getGlobalVisibleRect(backdrop.visibleRect)) backdrop.invalidate();
        }

        void setPlayback(boolean active) {
            if (media == null) return;
            active &= media.gif;
            if (playing == active) return;
            playing = active;
            getImageReceiver().setAllowStartAnimation(active);
            if (active) {
                if (!animationRequested) {
                    animationRequested = true;
                    TLRPC.VideoSize videoThumb = MessageObject.getDocumentVideoThumb(media.document);
                    ImageLocation animation = videoThumb == null ? ImageLocation.getForDocument(media.document)
                            : ImageLocation.getForDocument(videoThumb, media.document);
                    getImageReceiver().setImage(animation, filter,
                            media.cover == null ? null : media.cover.location, filter, null, null,
                            media.cover == null ? null : media.cover.thumbnail, videoThumb == null ? media.document.size : -1,
                            "image/gif".equals(media.document.mime_type) ? "gif" : "mp4", parentMessage, videoThumb == null ? 0 : 1);
                }
                getImageReceiver().startAnimation();
            } else getImageReceiver().stopAnimation();
        }

        boolean mostlyVisible() {
            return isShown() && getWindowVisibility() == VISIBLE && getGlobalVisibleRect(visibleRect)
                    && (long) visibleRect.width() * visibleRect.height() >= (long) getWidth() * getHeight() * .6f;
        }

        @Override
        protected void onDetachedFromWindow() {
            setPlayback(false);
            super.onDetachedFromWindow();
        }

        @Override
        protected void onVisibilityChanged(View changedView, int visibility) {
            super.onVisibilityChanged(changedView, visibility);
            if (visibility != VISIBLE) setPlayback(false);
        }
    }

    private static final class CaptionPanel extends FrameLayout {
        private final Path clip = new Path();
        private final TextView caption;

        CaptionPanel(Context context, TextView caption) { super(context); this.caption = caption; }

        @Override protected void onMeasure(int width, int height) {
            measureChild(caption, width, height);
            setMeasuredDimension(resolveSize(caption.getMeasuredWidth(), width), resolveSize(caption.getMeasuredHeight(), height));
            int measuredWidth = MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY);
            int measuredHeight = MeasureSpec.makeMeasureSpec(getMeasuredHeight(), MeasureSpec.EXACTLY);
            for (int i = 0; i < getChildCount() - 1; i++) getChildAt(i).measure(measuredWidth, measuredHeight);
        }

        @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            super.onSizeChanged(width, height, oldWidth, oldHeight);
            clip.reset();
            clip.addRoundRect(0, 0, width, height, new float[]{0, 0, 0, 0, dp(16), dp(16), dp(16), dp(16)}, Path.Direction.CW);
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            int save = canvas.save();
            canvas.clipPath(clip);
            super.dispatchDraw(canvas);
            canvas.restoreToCount(save);
        }
    }

    private static final class CaptionBackdrop extends View {
        private final MediaPreview preview;
        private final CaptionPanel panel;
        private final Rect visibleRect = new Rect();
        private final RectF bitmapArea = new RectF();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        CaptionBackdrop(Context context, MediaPreview preview, CaptionPanel panel) {
            super(context);
            this.preview = preview;
            this.panel = panel;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setRenderEffect(RenderEffect.createBlurEffect(dp(6), dp(6), Shader.TileMode.CLAMP));
        }

        @Override protected void onDraw(Canvas canvas) {
            ImageReceiver receiver = preview.getImageReceiver();
            Bitmap bitmap = receiver.getBitmap();
            RectF region = receiver.getDrawRegion();
            if (bitmap == null || bitmap.isRecycled() || region.isEmpty()) return;
            int orientation = 0, invert = 0;
            if (receiver.getAnimation() != null && receiver.getAnimation().hasBitmap()) {
                orientation = receiver.getAnimation().getOrientation();
            } else if (receiver.getDrawable() instanceof ExtendedBitmapDrawable) {
                ExtendedBitmapDrawable drawable = (ExtendedBitmapDrawable) receiver.getDrawable();
                orientation = drawable.getOrientation();
                invert = drawable.getInvert();
            }
            int save = canvas.save();
            canvas.translate(preview.getLeft() - panel.getLeft() + region.centerX(), preview.getTop() - panel.getTop() + region.centerY());
            canvas.rotate(orientation);
            canvas.scale(invert == 1 ? -1 : 1, invert == 2 ? -1 : 1);
            float width = orientation % 180 == 0 ? region.width() : region.height();
            float height = orientation % 180 == 0 ? region.height() : region.width();
            bitmapArea.set(-width / 2, -height / 2, width / 2, height / 2);
            canvas.drawBitmap(bitmap, null, bitmapArea, paint);
            canvas.restoreToCount(save);
        }
    }

    private final class NewsStrip extends HorizontalScrollView {
        private final ViewTreeObserver.OnPreDrawListener playback = () -> { updatePlayback(); return true; };

        NewsStrip(Context context) { super(context); }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            getViewTreeObserver().addOnPreDrawListener(playback);
        }

        @Override
        protected void onDetachedFromWindow() {
            getViewTreeObserver().removeOnPreDrawListener(playback);
            stopPreviews();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (visibility != VISIBLE) stopPreviews();
        }
    }

    private void updatePlayback() {
        MediaPreview selected = null;
        if (!disposed && !owner.isPaused() && SharedConfig.isAutoplayGifs() && items != null) {
            for (int i = 0; i < items.getChildCount() && selected == null; i++) {
                View card = items.getChildAt(i);
                for (CachedCard cached : cards.values()) {
                    if (cached.view == card && cached.preview.media.gif && cached.preview.mostlyVisible()) {
                        selected = cached.preview;
                        break;
                    }
                }
            }
        }
        for (CachedCard cached : cards.values()) cached.preview.setPlayback(cached.preview == selected);
    }

    private void stopPreviews() {
        for (CachedCard cached : cards.values()) cached.preview.setPlayback(false);
    }

    private boolean restricted(TLRPC.Message message) {
        MessageObject object = new MessageObject(owner.getCurrentAccount(), message, false, false);
        if (message.noforwards || message.ttl_period > 0 || object.isSecretMedia() || object.hasMediaSpoilers()
                || object.isHiddenSensitive() || owner.getMessagesController().isPeerNoForwards(-channelId)) return true;
        if (message.entities != null) for (TLRPC.MessageEntity entity : message.entities) {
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

    void dispose() {
        disposed = true;
        AndroidUtilities.cancelRunOnUIThread(renderTask);
        renderQueued = false;
        items = null;
        updateStatus = null;
        stopPreviews();
        cards.clear();
        mediaItems.clear();
        if (requestId != 0) owner.getConnectionsManager().cancelRequest(requestId, true);
    }

    private static LinearLayout column(Context context) { LinearLayout view = new LinearLayout(context); view.setOrientation(LinearLayout.VERTICAL); return view; }
    private static TextView label(Context context, String text, int size, int color) { TextView view = new TextView(context); view.setText(text); view.setTextSize(size); view.setTextColor(color); return view; }
    private static String text(String ru, String en) { return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en; }
    private static int dp(int value) { return AndroidUtilities.dp(value); }
}
