package org.telegram.ui.mara;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.LocaleController;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble.VisibleReaction;

final class MaraLiveEngagementView extends FrameLayout {
    private final MaraLiveEngagementController controller;
    private final MaraLiveEngagementController.State state;
    private final LinearLayout reactions, rail;
    private final HorizontalScrollView reactionScroll;
    private final TextView reactionError;
    private final Action views, forward, comments, bookmark, original;

    MaraLiveEngagementView(Context context, MaraLiveEngagementController controller, MaraLiveEngagementController.State state) {
        super(context);
        this.controller = controller;
        this.state = state;
        setClipChildren(true);
        setClipToPadding(true);
        rail = new LinearLayout(context);
        rail.setOrientation(LinearLayout.VERTICAL);
        rail.setGravity(Gravity.CENTER_HORIZONTAL);
        views = new Action(dev.enodia.tgmara.R.drawable.mara_live_eye, t("Просмотры", "Views"), null);
        forward = new Action(dev.enodia.tgmara.R.drawable.mara_live_forward, t("Переслать", "Forward"), () -> controller.forward(state));
        comments = new Action(dev.enodia.tgmara.R.drawable.mara_live_chat, t("Комментарии", "Comments"), () -> controller.expand(state));
        bookmark = new Action(dev.enodia.tgmara.R.drawable.mara_live_bookmark, t("Сохранить в избранное", "Save to Saved Messages"), () -> controller.save(state));
        original = new Action(dev.enodia.tgmara.R.drawable.mara_live_open, t("Перейти к посту", "Go to post"), () -> controller.post(state));
        rail.addView(views, railSize());
        rail.addView(forward, railSize());
        rail.addView(comments, railSize());
        rail.addView(bookmark, railSize());
        rail.addView(original, railSize());
        LayoutParams railPosition = new LayoutParams(dp(40), -2, Gravity.BOTTOM | Gravity.END);
        railPosition.bottomMargin = dp(10);
        railPosition.setMarginEnd(dp(8));
        addView(rail, railPosition);
        FrameLayout reactionArea = new FrameLayout(context);
        reactionScroll = new HorizontalScrollView(context);
        reactionScroll.setHorizontalScrollBarEnabled(false);
        reactions = new LinearLayout(context);
        reactions.setGravity(Gravity.CENTER_VERTICAL);
        reactionScroll.addView(reactions, new HorizontalScrollView.LayoutParams(-2, -1));
        reactionArea.addView(reactionScroll, new LayoutParams(-1, -1));
        reactionError = label("", 11, MaraColors.accent());
        reactionError.setMaxLines(1);
        reactionError.setEllipsize(android.text.TextUtils.TruncateAt.END);
        reactionError.setGravity(Gravity.CENTER_VERTICAL);
        reactionError.setOnClickListener(v -> controller.permissions(state));
        reactionError.setOnLongClickListener(v -> { controller.post(state); return true; });
        reactionArea.addView(reactionError, new LayoutParams(-1, -1));
        LayoutParams reactionPosition = new LayoutParams(-1, dp(32), Gravity.BOTTOM | Gravity.START);
        reactionPosition.setMargins(dp(14), 0, dp(58), dp(10));
        addView(reactionArea, reactionPosition);
        updateActions();
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); render(); }

    private void updateActions() {
        int visibleActions = 1;
        boolean hasViews = state.source.messageOwner.views > 0;
        views.setVisibility(hasViews ? VISIBLE : GONE);
        if (hasViews) { views.count(state.source.messageOwner.views); visibleActions++; }
        boolean canForward = controller.canForward(state);
        forward.setVisibility(canForward ? VISIBLE : GONE);
        if (canForward) visibleActions++;
        boolean hasComments = controller.hasComments(state);
        comments.setVisibility(hasComments ? VISIBLE : GONE);
        if (hasComments) { comments.count(state.source.messageOwner.replies.replies); visibleActions++; }
        boolean canSave = controller.canSave(state);
        bookmark.setVisibility(canSave ? VISIBLE : GONE);
        if (canSave) visibleActions++;
        setMinimumHeight(dp(56 + visibleActions * 38 + 10));
    }

    void render() {
        updateActions();
        reactions.removeAllViews();
        TLRPC.MessageReactions values = state.source.messageOwner.reactions;
        if (values != null) for (TLRPC.ReactionCount value : values.results) {
            if (value.count <= 0) continue;
            VisibleReaction selected = VisibleReaction.fromTL(value.reaction);
            if (selected == null) continue;
            LinearLayout chip = new LinearLayout(getContext());
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(dp(7), dp(3), dp(7), dp(3));
            chip.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(15), value.chosen ? MaraColors.selected() : MaraColors.glass(), Theme.getColor(Theme.key_listSelector)));
            if (value.reaction instanceof TLRPC.TL_reactionCustomEmoji) {
                BackupImageView emoji = new BackupImageView(getContext());
                emoji.getImageReceiver().setCurrentAccount(controller.account());
                emoji.setAnimatedEmojiDrawable(AnimatedEmojiDrawable.make(controller.account(), AnimatedEmojiDrawable.CACHE_TYPE_MESSAGES,
                        ((TLRPC.TL_reactionCustomEmoji) value.reaction).document_id));
                chip.addView(emoji, new LinearLayout.LayoutParams(dp(20), dp(20)));
            } else {
                String symbol = value.reaction instanceof TLRPC.TL_reactionEmoji ? ((TLRPC.TL_reactionEmoji) value.reaction).emoticon : "⭐";
                TextView emoji = label(symbol, 16, MaraColors.text());
                emoji.setText(Emoji.replaceEmoji(symbol, emoji.getPaint().getFontMetricsInt(), false));
                chip.addView(emoji, new LinearLayout.LayoutParams(-2, -2));
            }
            TextView count = label(number(value.count), 11, MaraColors.text());
            LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(-2, -2);
            position.setMarginStart(dp(4));
            chip.addView(count, position);
            chip.setContentDescription(t("Реакция: ", "Reaction: ") + count.getText());
            chip.setOnClickListener(v -> controller.reaction(state, selected, true));
            chip.setOnLongClickListener(v -> { controller.picker(state, v); return true; });
            LinearLayout.LayoutParams chipPosition = new LinearLayout.LayoutParams(-2, dp(30));
            chipPosition.setMarginEnd(dp(5));
            reactions.addView(chip, chipPosition);
        }
        if (controller.canReact(state)) {
            ImageView add = new ImageView(getContext());
            add.setImageResource(org.telegram.messenger.R.drawable.msg_reactions2);
            add.setColorFilter(MaraColors.accent());
            add.setScaleType(ImageView.ScaleType.FIT_CENTER);
            add.setPadding(dp(5), dp(5), dp(5), dp(5));
            add.setBackground(Theme.createSimpleSelectorCircleDrawable(dp(30), MaraColors.glass(), Theme.getColor(Theme.key_listSelector)));
            add.setContentDescription(t("Добавить реакцию", "Add reaction"));
            add.setOnClickListener(v -> controller.picker(state, v));
            reactions.addView(add, new LinearLayout.LayoutParams(dp(30), dp(30)));
        }
        boolean error = state.reactionError != null && !state.reactionError.isEmpty();
        reactionScroll.setVisibility(error ? GONE : VISIBLE);
        reactionError.setVisibility(error ? VISIBLE : GONE);
        reactionError.setText(error ? state.reactionError : "");
    }

    private final class Action extends LinearLayout {
        private final TextView count;
        private final String description;
        Action(int resource, String description, Runnable open) {
            super(MaraLiveEngagementView.this.getContext());
            this.description = description;
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            ImageView image = new ImageView(getContext());
            image.setImageResource(resource);
            image.setColorFilter(MaraColors.text());
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            addView(image, new LinearLayout.LayoutParams(dp(20), dp(20)));
            count = label("", 10, MaraColors.text());
            count.setSingleLine(true);
            count.setGravity(Gravity.CENTER);
            addView(count, new LinearLayout.LayoutParams(-1, -2));
            count.setVisibility(GONE);
            setContentDescription(description);
            if (open != null) {
                setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(18), ColorUtils.setAlphaComponent(MaraColors.background(), 175), Theme.getColor(Theme.key_listSelector)));
                setOnClickListener(v -> open.run());
            }
        }
        void count(int value) {
            count.setText(number(value));
            count.setVisibility(VISIBLE);
            setContentDescription(description + ": " + count.getText());
        }
    }

    private static LinearLayout.LayoutParams railSize() { return new LinearLayout.LayoutParams(dp(38), dp(38)); }
    private TextView label(String text, int size, int color) {
        TextView view = new TextView(getContext());
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        return view;
    }
    private static String number(int value) { return LocaleController.formatNumber(Math.max(0, value), ' '); }
    private static String t(String ru, String en) { return MaraLiveEngagementController.text(ru, en); }
    private static int dp(int value) { return AndroidUtilities.dp(value); }
}
