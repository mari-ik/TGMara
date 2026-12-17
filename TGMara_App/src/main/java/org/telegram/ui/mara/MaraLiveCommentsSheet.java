package org.telegram.ui.mara;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.util.TypedValue;
import android.view.inputmethod.EditorInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLObject;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Cells.FeedPostTextView;
import org.telegram.ui.NewsLinks;

final class MaraLiveCommentsSheet {
    final MaraLiveEngagementController.State state;
    Runnable dismissed;
    private final BaseFragment host;
    private final MaraLiveEngagementController controller;
    private BottomSheet sheet;
    private LinearLayout comments, composer, heading, statePanel;
    private ScrollView scroll;
    private TextView title, status, retry;
    private EditTextBoldCursor input;
    private ImageView send;
    private boolean rendering;
    private final NewsLinks links;

    MaraLiveCommentsSheet(BaseFragment host, MaraLiveEngagementController controller, MaraLiveEngagementController.State state) {
        this.host = host;
        this.controller = controller;
        this.state = state;
        links = new NewsLinks(host, host.getResourceProvider(), (message, span) -> false);
    }

    void show() {
        if (host.isFinished || host.getParentActivity() == null || isShowing()) return;
        if (sheet == null) create(host.getParentActivity());
        render();
        if (host.showDialog(sheet, dialog -> {
            AndroidUtilities.hideKeyboard(input);
            input.clearFocus();
            if (dismissed != null) dismissed.run();
        }) == null && dismissed != null) dismissed.run();
    }

    void dismiss() { if (sheet != null) sheet.dismiss(); }
    boolean isShowing() { return sheet != null && sheet.isShowing(); }

    private void create(Context context) {
        LinearLayout panel = new LinearLayout(context) {
            private final Rect visible = new Rect();
            @Override protected void onMeasure(int width, int height) {
                int available = MeasureSpec.getMode(height) == MeasureSpec.UNSPECIFIED
                        ? AndroidUtilities.displaySize.y : MeasureSpec.getSize(height);
                getWindowVisibleDisplayFrame(visible);
                if (visible.height() > 0) available = Math.min(available, visible.height());
                int limit = Math.max(0, Math.min(Math.round(AndroidUtilities.displaySize.y * .60f), available));
                if (heading == null || composer == null || scroll == null || statePanel == null) {
                    super.onMeasure(width, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
                    return;
                }
                int heightLimit = MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST);
                measureChildWithMargins(heading, width, 0, heightLimit, 0);
                int fixed = getPaddingTop() + getPaddingBottom() + heading.getMeasuredHeight();
                for (View footer : new View[]{statePanel, composer}) if (footer.getVisibility() != View.GONE) {
                    measureChildWithMargins(footer, width, 0, heightLimit,
                            Math.max(0, fixed - getPaddingTop() - getPaddingBottom()));
                    LinearLayout.LayoutParams position = (LinearLayout.LayoutParams) footer.getLayoutParams();
                    fixed += footer.getMeasuredHeight() + position.topMargin + position.bottomMargin;
                }
                scroll.measure(getChildMeasureSpec(width, getPaddingLeft() + getPaddingRight(), -1),
                        MeasureSpec.makeMeasureSpec(Math.max(0, limit - fixed), MeasureSpec.AT_MOST));
                scroll.getLayoutParams().height = scroll.getMeasuredHeight();
                super.onMeasure(width, heightLimit);
            }
        };
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(6), dp(14), dp(12));
        panel.setFocusableInTouchMode(true);
        heading = new LinearLayout(context);
        heading.setGravity(Gravity.CENTER_VERTICAL);
        title = label(context, "", 17, MaraColors.text());
        title.setTypeface(AndroidUtilities.bold());
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        heading.addView(title, new LinearLayout.LayoutParams(0, -1, 1));
        ImageView close = new ImageView(context);
        close.setImageResource(R.drawable.msg_close);
        close.setColorFilter(MaraColors.muted());
        close.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        close.setPadding(dp(12), dp(12), dp(12), dp(12));
        close.setContentDescription(LocaleController.getString(R.string.Close));
        close.setBackground(Theme.createSimpleSelectorCircleDrawable(dp(40), Color.TRANSPARENT,
                Theme.getColor(Theme.key_listSelector)));
        close.setOnClickListener(view -> dismiss());
        heading.addView(close, new LinearLayout.LayoutParams(dp(44), dp(44)));
        panel.addView(heading, new LinearLayout.LayoutParams(-1, dp(48)));
        scroll = new ScrollView(context);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        comments = new LinearLayout(context);
        comments.setOrientation(LinearLayout.VERTICAL);
        comments.setPadding(0, dp(4), 0, dp(4));
        scroll.addView(comments, new ScrollView.LayoutParams(-1, -2));
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        statePanel = new LinearLayout(context);
        statePanel.setOrientation(LinearLayout.VERTICAL);
        status = label(context, "", 12, MaraColors.muted());
        status.setMaxLines(3);
        status.setEllipsize(TextUtils.TruncateAt.END);
        status.setPadding(0, dp(4), 0, dp(4));
        statePanel.addView(status, new LinearLayout.LayoutParams(-1, -2));
        retry = label(context, t("Повторить", "Retry"), 13, MaraColors.accent());
        retry.setPadding(0, dp(6), 0, dp(6));
        retry.setOnClickListener(v -> controller.resolve(state));
        statePanel.addView(retry, new LinearLayout.LayoutParams(-1, -2));
        panel.addView(statePanel, new LinearLayout.LayoutParams(-1, -2));
        composer = new LinearLayout(context);
        composer.setGravity(Gravity.BOTTOM);
        composer.setPadding(dp(4), dp(4), dp(4), dp(4));
        composer.setMinimumHeight(dp(48));
        int composerColor = ColorUtils.blendARGB(MaraColors.surface(), MaraColors.text(), .065f);
        composer.setBackground(Theme.createRoundRectDrawable(dp(24), ColorUtils.setAlphaComponent(composerColor, 0xe6)));
        input = new EditTextBoldCursor(context);
        input.setTextSize(14);
        input.setIncludeFontPadding(false);
        input.setTextColor(MaraColors.text());
        input.setHintTextColor(MaraColors.muted());
        input.setHint(t("Написать комментарий…", "Write a comment…"));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        input.setMaxLines(4);
        input.setGravity(Gravity.CENTER_VERTICAL);
        input.setMinHeight(dp(40));
        input.setPadding(dp(12), dp(8), dp(10), dp(8));
        input.setBackground(null);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(controller.maxLength())});
        composer.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        send = new ImageView(context);
        send.setImageResource(R.drawable.ic_send);
        send.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        send.setColorFilter(MaraColors.accent());
        send.setPadding(dp(12), dp(12), dp(12), dp(12));
        send.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(24), Color.TRANSPARENT, Theme.getColor(Theme.key_listSelector)));
        send.setOnClickListener(v -> controller.send(state));
        composer.addView(send, new LinearLayout.LayoutParams(dp(44), dp(40)));
        LinearLayout.LayoutParams composerPosition = new LinearLayout.LayoutParams(-1, -2);
        composerPosition.topMargin = dp(10);
        panel.addView(composer, composerPosition);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                if (!rendering) { controller.draft(state, s.toString()); updateSend(); }
            }
        });
        sheet = new BottomSheet.Builder(context, true, host.getResourceProvider())
                .setApplyTopPadding(false).setApplyBottomPadding(false).setCustomView(panel).create();
        sheet.setBackgroundColor(ColorUtils.setAlphaComponent(MaraColors.surface(), 0xed));
        sheet.setDimBehindAlpha(96);
        panel.requestFocus();
    }

    void render() {
        if (sheet == null) return;
        rendering = true;
        int count = state.source.messageOwner.replies == null ? 0 : Math.max(0, state.source.messageOwner.replies.replies);
        String titleText = t("Комментарии", "Comments");
        SpannableStringBuilder countText = new SpannableStringBuilder(titleText).append(" ")
                .append(LocaleController.formatNumber(count, ' '));
        countText.setSpan(new ForegroundColorSpan(MaraColors.muted()), titleText.length(), countText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        countText.setSpan(new RelativeSizeSpan(.82f), titleText.length(), countText.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        title.setText(countText);
        int previous = scroll.getScrollY();
        boolean atBottom = !scroll.canScrollVertically(1);
        comments.removeAllViews();
        for (MessageObject message : state.comments) {
            LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(-1, -2);
            if (comments.getChildCount() > 0) position.topMargin = dp(8);
            comments.addView(commentRow(message), position);
        }
        if (state.comments.isEmpty() && !state.loading && state.root != null && state.commentError == null) {
            TextView empty = label(comments.getContext(), count == 0 ? t("Комментариев пока нет", "No comments yet")
                    : t("Последние комментарии пока не получены. Повторите загрузку.", "Recent comments have not loaded. Please retry."), 14, MaraColors.muted());
            empty.setPadding(0, dp(16), 0, dp(16));
            comments.addView(empty, new LinearLayout.LayoutParams(-1, -2));
        }
        String restriction = controller.commentRestriction(state);
        String notice = state.commentError != null ? state.commentError : state.uncertain
                ? t("Статус отправки неизвестен. Проверьте обсуждение.", "The send status is unknown. Check the discussion.")
                : state.sending ? t("Отправка…", "Sending…") : state.loading ? t("Загрузка комментариев…", "Loading comments…") : restriction;
        status.setText(notice == null ? "" : notice);
        status.setVisibility(TextUtils.isEmpty(notice) ? View.GONE : View.VISIBLE);
        boolean missingRecent = state.comments.isEmpty() && count > 0 && state.root != null;
        retry.setVisibility((state.commentError != null || missingRecent) && !state.failedSend && !state.uncertain && !state.loading ? View.VISIBLE : View.GONE);
        statePanel.setVisibility(status.getVisibility() == View.VISIBLE || retry.getVisibility() == View.VISIBLE ? View.VISIBLE : View.GONE);
        boolean editable = controller.hasComments(state) && !state.sending && state.pending == null;
        composer.setVisibility(controller.hasComments(state) ? View.VISIBLE : View.GONE);
        input.setEnabled(editable);
        if (!TextUtils.equals(input.getText(), state.draft)) { input.setText(state.draft); input.setSelection(input.length()); }
        updateSend();
        rendering = false;
        scroll.post(() -> {
            if (isShowing()) scroll.scrollTo(0, atBottom ? Math.max(0, scroll.getChildAt(0).getHeight() - scroll.getHeight()) : previous);
        });
    }

    private View commentRow(MessageObject message) {
        Context context = comments.getContext();
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.TOP | Gravity.START);
        row.setPadding(dp(10), dp(10), dp(10), dp(10));
        int fill = ColorUtils.blendARGB(MaraColors.surface(), MaraColors.text(), .035f);
        row.setBackground(Theme.createRoundRectDrawable(dp(16), ColorUtils.setAlphaComponent(fill, 0x90)));
        TLObject peer = message.getFromPeerObject();
        BackupImageView avatar = new BackupImageView(context);
        avatar.getImageReceiver().setCurrentAccount(controller.account());
        avatar.setRoundRadius(dp(16));
        AvatarDrawable fallback = new AvatarDrawable();
        fallback.setInfo(controller.account(), peer);
        avatar.setForUserOrChat(peer, fallback);
        LinearLayout.LayoutParams avatarPosition = new LinearLayout.LayoutParams(dp(32), dp(32));
        avatarPosition.setMarginEnd(dp(10));
        row.addView(avatar, avatarPosition);
        LinearLayout copy = new LinearLayout(context);
        copy.setOrientation(LinearLayout.VERTICAL);
        LinearLayout metadata = new LinearLayout(context);
        metadata.setGravity(Gravity.CENTER_VERTICAL);
        String name = controller.author(message);
        if (TextUtils.isEmpty(name)) name = t("Участник", "Participant");
        TextView author = label(context, name, 14, MaraColors.text());
        author.setTypeface(AndroidUtilities.bold());
        author.setSingleLine(true);
        author.setEllipsize(TextUtils.TruncateAt.END);
        metadata.addView(author, new LinearLayout.LayoutParams(0, -2, 1));
        String time = message.messageOwner.date <= 0 ? "" : LocaleController.getInstance().getFormatterDay()
                .format(message.messageOwner.date * 1000L);
        TextView date = label(context, time, 11, MaraColors.muted());
        LinearLayout.LayoutParams datePosition = new LinearLayout.LayoutParams(-2, -2);
        datePosition.setMarginStart(dp(8));
        metadata.addView(date, datePosition);
        copy.addView(metadata, new LinearLayout.LayoutParams(-1, -2));
        View body;
        if (controller.hiddenComment(message)) {
            body = label(context, t("Содержимое комментария скрыто", "Comment content is hidden"), 14, MaraColors.muted());
        } else {
            FeedPostTextView text = new FeedPostTextView(context, host.getResourceProvider());
            text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            text.setTextColor(MaraColors.text());
            text.setLinkTextColor(MaraColors.accent());
            text.setIncludeFontPadding(false);
            text.setLineSpacing(dp(2), 1f);
            text.setAccentColor(MaraColors.accent());
            CharSequence source = !TextUtils.isEmpty(message.messageOwner.message) ? message.messageOwner.message : message.messageText;
            SpannableStringBuilder formatted = new SpannableStringBuilder(source == null ? "" : source);
            MessageObject.addEntitiesToText(formatted, message.messageOwner.entities, message.isOutOwner(), true, false, false);
            CharSequence emoji = Emoji.replaceEmoji(formatted, text.getPaint().getFontMetricsInt(), false);
            emoji = MessageObject.replaceAnimatedEmoji(emoji, message.messageOwner.entities, text.getPaint().getFontMetricsInt());
            boolean noforwards = message.messageOwner.noforwards || host.getMessagesController().isPeerNoForwards(message.getDialogId());
            text.setPostText(emoji, noforwards);
            text.setOnLinkPressListener(span -> links.onClick(text, message, null, span));
            text.setOnLinkLongPressListener(span -> links.onLongClick(text, message, null, span));
            text.setMonoCopier(span -> links.copyMono(message, span));
            body = text;
        }
        LinearLayout.LayoutParams bodyPosition = new LinearLayout.LayoutParams(-1, -2);
        bodyPosition.topMargin = dp(4);
        copy.addView(body, bodyPosition);
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    private void updateSend() {
        boolean enabled = controller.hasComments(state) && state.root != null && controller.commentRestriction(state) == null
                && !state.sending && !state.uncertain && !TextUtils.isEmpty(state.draft.trim());
        send.setImageResource(state.failedSend ? R.drawable.msg_retry : R.drawable.ic_send);
        send.setContentDescription(state.failedSend ? t("Повторить отправку", "Retry send") : t("Отправить", "Send"));
        send.setEnabled(enabled);
        send.setAlpha(enabled ? 1f : .4f);
    }

    private static TextView label(Context context, String text, int size, int color) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        return view;
    }
    private static String t(String ru, String en) { return MaraLiveEngagementController.text(ru, en); }
    private static int dp(int value) { return AndroidUtilities.dp(value); }
}
