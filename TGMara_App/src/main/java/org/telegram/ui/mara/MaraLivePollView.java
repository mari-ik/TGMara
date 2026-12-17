package org.telegram.ui.mara;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.FeedPostTextView;

public final class MaraLivePollView {
    private MaraLivePollView() {}

    public static View create(BaseFragment host, MessageObject message, Runnable openNativePoll) {
        if (message == null || message.messageOwner == null) return null;
        TLRPC.MessageMedia rawMedia = MessageObject.getMedia(message.messageOwner);
        if (!(rawMedia instanceof TLRPC.TL_messageMediaPoll)) return null;
        TLRPC.TL_messageMediaPoll media = (TLRPC.TL_messageMediaPoll) rawMedia;
        if (media.poll == null) return null;
        int account = host.getCurrentAccount();
        long userId = host.getUserConfig().getClientUserId();
        if (!valid(host, account, userId, message)) return null;
        Context context = host.getParentActivity();
        Runnable open = () -> {
            if (openNativePoll != null && valid(host, account, userId, message)) openNativePoll.run();
        };
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        boolean restricted = message.isSecretMedia() || DialogObject.isEncryptedDialog(message.getDialogId())
                || message.messageOwner.ttl_period != 0 || message.messageOwner.ttl != 0 || rawMedia.ttl_seconds != 0
                || message.messageOwner.noforwards || message.hasMediaSpoilers() || message.isHiddenSensitive()
                || host.getMessagesController().isPeerNoForwards(message.getDialogId());
        if (restricted) {
            body.addView(action(context, text("Открыть опрос в канале", "Open poll in channel"), open), new LinearLayout.LayoutParams(-1, dp(40)));
            return body;
        }
        TLRPC.Poll poll = media.poll;
        int baseFont = SharedConfig.fontSize;
        if (poll.question != null && !TextUtils.isEmpty(poll.question.text)) {
            FeedPostTextView question = rich(context, host, poll.question, baseFont + 1, true);
            LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(-1, -2);
            position.setMargins(0, dp(8), 0, dp(12));
            body.addView(question, position);
        }
        TLRPC.PollResults results = media.results;
        boolean knownTotal = results != null && (results.flags & 4) != 0 && results.total_voters >= 0;
        boolean hidden = poll.hide_results_until_close && !poll.closed && !poll.creator;
        boolean showResults = !hidden && results != null && (results.flags & 2) != 0
                && (poll.closed || poll.creator || MessageObject.isVoted(media) || message.forceShowPollResults);
        ArrayList<TLRPC.PollAnswer> answers = poll.shuffled_answers == null ? poll.answers : poll.shuffled_answers;
        NumberFormat numbers = NumberFormat.getIntegerInstance(LocaleController.getInstance().getCurrentLocale());
        for (int i = 0; i < answers.size(); i++) {
            TLRPC.PollAnswer answer = answers.get(i);
            TLRPC.PollAnswerVoters result = result(results, answer.option);
            boolean chosen = result != null && result.chosen;
            boolean knownCount = showResults && result != null && result.voters >= 0
                    && (result instanceof TLRPC.TL_pollAnswerVoters_layer223 || (result.flags & 4) != 0);
            boolean percentage = knownCount && knownTotal && results.total_voters > 0 && result.voters <= results.total_voters;
            float fraction = percentage ? (float) result.voters / results.total_voters : -1;
            FrameLayout option = new FrameLayout(context);
            option.setBackground(new ResultTrack(fraction, chosen));
            option.setClipToOutline(true);
            option.setForeground(Theme.getSelectorDrawable(false));
            option.setSelected(chosen);
            option.setOnClickListener(view -> open.run());
            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(44));
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            FeedPostTextView label = rich(context, host, answer.text, Math.max(12, baseFont - 2), false);
            if (TextUtils.isEmpty(label.getText())) label.setText(hasMedia(answer.media)
                    ? text("Медиа", "Media") : text("Открыть вариант", "Open option"));
            row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            if (knownCount) {
                TextView count = label(context, percentage ? Math.round(fraction * 100) + "%" : numbers.format(result.voters), 12, MaraColors.muted(), false);
                LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(-2, -2);
                placement.setMarginStart(dp(10));
                row.addView(count, placement);
            }
            if (chosen) {
                ImageView check = new ImageView(context);
                check.setImageResource(R.drawable.ic_ab_done);
                check.setColorFilter(MaraColors.accent());
                check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(dp(14), dp(14));
                placement.setMarginStart(dp(6));
                row.addView(check, placement);
            }
            option.addView(row, new FrameLayout.LayoutParams(-1, -2));
            LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) position.topMargin = dp(7);
            body.addView(option, position);
        }
        if (hasMedia(media.attached_media) || hasAnswerMedia(answers)) {
            TextView attachment = label(context, text("В опросе есть медиа", "This poll includes media"), 11, MaraColors.muted(), false);
            LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(-1, -2);
            position.topMargin = dp(8);
            body.addView(attachment, position);
        }
        if (poll.closed || knownTotal) {
            String caption = knownTotal ? LocaleController.formatPluralString(poll.quiz ? "Answer" : "Vote", results.total_voters) : "";
            if (poll.closed) caption = text("Опрос завершён", "Poll closed") + (caption.isEmpty() ? "" : " · " + caption);
            TextView total = label(context, caption, 11, MaraColors.muted(), false);
            LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(-1, -2);
            position.setMargins(0, dp(10), 0, dp(2));
            body.addView(total, position);
        }
        body.addView(action(context, poll.closed ? text("Открыть результаты", "Open results")
                : MessageObject.isVoted(media) ? text("Открыть опрос", "Open poll") : text("Проголосовать в канале", "Vote in channel"), open),
                new LinearLayout.LayoutParams(-1, dp(40)));
        return body;
    }

    private static boolean valid(BaseFragment host, int account, long userId, MessageObject message) {
        return userId != 0 && !host.isFinished && host.getParentActivity() != null && host.getCurrentAccount() == account
                && host.getUserConfig().getClientUserId() == userId && message.currentAccount == account;
    }

    private static TLRPC.PollAnswerVoters result(TLRPC.PollResults results, byte[] option) {
        if (results != null) for (TLRPC.PollAnswerVoters answer : results.results) if (Arrays.equals(answer.option, option)) return answer;
        return null;
    }

    private static boolean hasAnswerMedia(ArrayList<TLRPC.PollAnswer> answers) {
        for (TLRPC.PollAnswer answer : answers) if (hasMedia(answer.media)) return true;
        return false;
    }

    private static boolean hasMedia(TLRPC.MessageMedia media) { return media != null && !(media instanceof TLRPC.TL_messageMediaEmpty); }

    private static FeedPostTextView rich(Context context, BaseFragment host, TLRPC.TL_textWithEntities source, int size, boolean medium) {
        FeedPostTextView text = new FeedPostTextView(context, host.getResourceProvider()) {
            @Override public boolean onTouchEvent(MotionEvent event) { return false; }
        };
        text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        text.setTypeface(medium ? AndroidUtilities.bold() : android.graphics.Typeface.DEFAULT);
        text.setTextColor(MaraColors.text());
        text.setAccentColor(MaraColors.accent());
        text.setLineSpacing(dp(2), 1f);
        SpannableStringBuilder formatted = new SpannableStringBuilder(source == null || source.text == null ? "" : source.text);
        if (source != null) MessageObject.addEntitiesToText(formatted, source.entities, false, true, false, false);
        CharSequence emoji = Emoji.replaceEmoji(formatted, text.getPaint().getFontMetricsInt(), false);
        if (source != null) emoji = MessageObject.replaceAnimatedEmoji(emoji, source.entities, text.getPaint().getFontMetricsInt());
        text.setPostText(emoji, false);
        return text;
    }

    private static TextView label(Context context, String value, int size, int color, boolean medium) {
        TextView text = new TextView(context);
        text.setText(value);
        text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        text.setTypeface(medium ? AndroidUtilities.bold() : android.graphics.Typeface.DEFAULT);
        text.setTextColor(color);
        return text;
    }

    private static View action(Context context, String title, Runnable open) {
        TextView action = label(context, title, 13, MaraColors.accent(), true);
        action.setGravity(Gravity.CENTER_VERTICAL);
        action.setOnClickListener(view -> open.run());
        return action;
    }

    private static final class ResultTrack extends Drawable {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final RectF bounds = new RectF();
        final Path clip = new Path();
        final float fraction;
        final boolean chosen;
        ResultTrack(float fraction, boolean chosen) { this.fraction = fraction; this.chosen = chosen; }
        @Override public void draw(Canvas canvas) {
            bounds.set(getBounds());
            int radius = dp(12);
            paint.setColor(ColorUtils.blendARGB(MaraColors.background(), MaraColors.surface(), .6f));
            canvas.drawRoundRect(bounds, radius, radius, paint);
            if (fraction <= 0) return;
            clip.reset();
            clip.addRoundRect(bounds, radius, radius, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(clip);
            if (LocaleController.isRTL) bounds.left = bounds.right - bounds.width() * fraction;
            else bounds.right = bounds.left + bounds.width() * fraction;
            paint.setColor(ColorUtils.setAlphaComponent(MaraColors.accent(), chosen ? 52 : 28));
            canvas.drawRoundRect(bounds, radius, radius, paint);
            canvas.restore();
        }
        @Override public void getOutline(Outline outline) { outline.setRoundRect(getBounds(), dp(12)); }
        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static int dp(int value) { return AndroidUtilities.dp(value); }
    private static String text(String ru, String en) { return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en; }
}
