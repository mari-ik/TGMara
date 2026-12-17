package org.telegram.ui.mara;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.IntConsumer;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BackupImageView;

final class MaraLiveMediaCarousel extends FrameLayout {
    private final ArrayList<MessageObject> media;
    private final RecyclerView pages;
    private final LinearLayoutManager manager;
    private final PagerSnapHelper snap = new PagerSnapHelper();
    private final TextView count;
    private final IntConsumer selected;
    private int index;

    static FrameLayout create(Context context, int account, List<MessageObject> messages, int initial,
            BiConsumer<BackupImageView, MessageObject> image, IntConsumer tap,
            IntConsumer openGallery, IntConsumer selected) {
        if (messages.size() == 1) {
            MediaPage page = new MediaPage(context, account);
            page.bind(messages.get(0), image);
            page.setOnClickListener(view -> tap.accept(0));
            page.setOnLongClickListener(view -> { openGallery.accept(0); return true; });
            return page;
        }
        return new MaraLiveMediaCarousel(context, account, messages, initial, image, tap, openGallery, selected);
    }

    private MaraLiveMediaCarousel(Context context, int account, List<MessageObject> messages, int initial,
            BiConsumer<BackupImageView, MessageObject> image, IntConsumer tap,
            IntConsumer openGallery, IntConsumer selected) {
        super(context);
        media = new ArrayList<>(messages);
        this.selected = selected;
        index = Math.max(0, Math.min(initial, media.size() - 1));
        pages = new RecyclerView(context) {
            private final int slop = ViewConfiguration.get(context).getScaledTouchSlop();
            private float downX, downY;
            private int direction;
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    downX = event.getX(); downY = event.getY(); direction = 0;
                    getParent().requestDisallowInterceptTouchEvent(true);
                } else if (action == MotionEvent.ACTION_MOVE) {
                    float dx = Math.abs(event.getX() - downX), dy = Math.abs(event.getY() - downY);
                    if (direction == 0) {
                        if (dy > slop && dy > dx * 1.2f) direction = 2;
                        else if (dx > slop && dx > dy * 1.2f) direction = 1;
                    }
                    getParent().requestDisallowInterceptTouchEvent(direction != 2);
                }
                boolean handled = super.dispatchTouchEvent(event);
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
                    getParent().requestDisallowInterceptTouchEvent(false);
                return handled;
            }
        };
        pages.setOverScrollMode(OVER_SCROLL_NEVER);
        pages.setItemAnimator(null);
        pages.setItemViewCacheSize(1);
        manager = new LinearLayoutManager(context, RecyclerView.HORIZONTAL, false);
        pages.setLayoutManager(manager);
        pages.setAdapter(new RecyclerView.Adapter<MediaHolder>() {
            @Override public MediaHolder onCreateViewHolder(ViewGroup parent, int type) {
                MediaPage frame = new MediaPage(context, account);
                frame.setLayoutParams(new RecyclerView.LayoutParams(-1, -1));
                MediaHolder holder = new MediaHolder(frame);
                frame.setOnClickListener(view -> {
                    int position = holder.getAdapterPosition();
                    if (position != RecyclerView.NO_POSITION) tap.accept(position);
                });
                frame.setOnLongClickListener(view -> {
                    int position = holder.getAdapterPosition();
                    if (position == RecyclerView.NO_POSITION) return false;
                    openGallery.accept(position);
                    return true;
                });
                return holder;
            }
            @Override public void onBindViewHolder(MediaHolder holder, int position) {
                holder.page.bind(media.get(position), image);
            }
            @Override public void onViewRecycled(MediaHolder holder) { holder.page.image.clearImage(); }
            @Override public int getItemCount() { return media.size(); }
        });
        snap.attachToRecyclerView(pages);
        addView(pages, new FrameLayout.LayoutParams(-1, -1));
        count = new TextView(context);
        count.setTextSize(11);
        count.setTextColor(Color.WHITE);
        count.setGravity(Gravity.CENTER);
        count.setBackground(Theme.createRoundRectDrawable(dp(12), 0x77000000));
        count.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams badge = new FrameLayout.LayoutParams(dp(48), dp(26), Gravity.TOP | Gravity.START);
        badge.setMargins(dp(10), dp(10), dp(10), dp(10));
        addView(count, badge);
        updateCount();
        manager.scrollToPositionWithOffset(index, 0);
        pages.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(RecyclerView view, int dx, int dy) { updateSelection(); }
            @Override public void onScrollStateChanged(RecyclerView view, int state) { updateSelection(); }
        });
    }

    private void updateSelection() {
        View centered = snap.findSnapView(manager);
        int position = centered == null ? RecyclerView.NO_POSITION : manager.getPosition(centered);
        if (position < 0 || position >= media.size() || position == index) return;
        index = position;
        updateCount();
        selected.accept(index);
    }

    private void updateCount() { count.setText((index + 1) + " / " + media.size()); }

    private static final class MediaHolder extends RecyclerView.ViewHolder {
        final MediaPage page;
        MediaHolder(MediaPage page) {
            super(page);
            this.page = page;
        }
    }

    private static final class MediaPage extends FrameLayout {
        final BackupImageView image;
        final ImageView play;
        MediaPage(Context context, int account) {
            super(context);
            image = new FeedPreview(context);
            image.getImageReceiver().setCurrentAccount(account);
            image.getImageReceiver().setAllowStartAnimation(false);
            image.setAspectFit(false);
            addView(image, new FrameLayout.LayoutParams(-1, -1));
            play = new ImageView(context);
            play.setImageResource(R.drawable.ic_action_play);
            play.setColorFilter(Color.WHITE);
            play.setBackground(Theme.createRoundRectDrawable(dp(24), 0x66000000));
            play.setPadding(dp(12), dp(12), dp(12), dp(12));
            addView(play, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER));
        }

        void bind(MessageObject message, BiConsumer<BackupImageView, MessageObject> imageLoader) {
            imageLoader.accept(image, message);
            play.setVisibility(message.isVideo() || message.isGif() ? VISIBLE : GONE);
        }
    }

    private static final class FeedPreview extends BackupImageView {
        FeedPreview(Context context) { super(context); }

        @Override protected void onDraw(Canvas canvas) {
            int width = getWidth(), height = getHeight();
            if (width <= 0 || height <= 0) return;
            int sourceWidth = Math.max(1, getImageReceiver().getBitmapWidth());
            int sourceHeight = Math.max(1, getImageReceiver().getBitmapHeight());
            float scale = Math.max((float) width / sourceWidth, (float) height / sourceHeight);
            float drawnWidth = sourceWidth * scale, drawnHeight = sourceHeight * scale;
            float cropY = Math.min(Math.max(0, drawnHeight - height), drawnHeight * .15f);
            getImageReceiver().setImageCoords((width - drawnWidth) / 2f, -cropY, drawnWidth, drawnHeight);
            int saved = canvas.save();
            canvas.clipRect(0, 0, width, height);
            getImageReceiver().draw(canvas);
            canvas.restoreToCount(saved);
        }
    }

    private static int dp(int value) { return AndroidUtilities.dp(value); }
}
