package org.telegram.ui.mara;

import android.graphics.Canvas;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.Consumer;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble.VisibleReaction;
import org.telegram.ui.SelectAnimatedEmojiDialog;

final class MaraReactionPicker {
    private MaraReactionPicker() { }

    static SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow show(BaseFragment host, View anchor, int type,
            List<VisibleReaction> reactions, HashSet<VisibleReaction> selected,
            Consumer<VisibleReaction> chosen, Runnable failed) {
        if (host == null) return null;
        int account = host.getCurrentAccount();
        long userId = host.getUserConfig().getClientUserId();
        View fallback = host.getActionBar() != null && host.getActionBar().isAttachedToWindow()
                ? host.getActionBar() : host.getFragmentView();
        View target = anchor != null && anchor.isAttachedToWindow() ? anchor : fallback;
        if (!active(host, account, userId) || target == null || target.getWindowToken() == null) return null;
        if (UserConfig.selectedAccount != account) {
            if (failed != null) failed.run();
            return null;
        }
        final SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow[] popup = new SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow[1];
        final boolean[] broken = {false};
        final boolean[] picked = {false};
        Runnable failure = () -> {
            if (broken[0]) return;
            broken[0] = true;
            target.post(() -> {
                dismiss(popup[0]);
                if (active(host, account, userId) && failed != null) failed.run();
            });
        };
        Consumer<VisibleReaction> select = reaction -> {
            if (reaction == null || broken[0] || picked[0] || !active(host, account, userId)
                    || UserConfig.selectedAccount != account) return;
            picked[0] = true;
            dismiss(popup[0]);
            chosen.accept(reaction);
        };
        try {
            SelectAnimatedEmojiDialog content = new SelectAnimatedEmojiDialog(host, host.getContext(), false,
                    null, type, host.getResourceProvider()) {
                @Override protected void onReactionClick(ImageViewEmoji emoji, VisibleReaction reaction) {
                    try { select.accept(reaction); } catch (RuntimeException error) { failure.run(); }
                }

                @Override protected void onEmojiSelected(View view, Long documentId, TLRPC.Document document,
                        TL_stars.TL_starGiftUnique gift, Integer until) {
                    try {
                        long id = documentId != null ? documentId : document != null ? document.id : 0;
                        if (id == 0) return;
                        if (document != null) AnimatedEmojiDrawable.getDocumentFetcher(account).putDocument(document);
                        select.accept(VisibleReaction.fromCustomEmoji(id));
                    } catch (RuntimeException error) { failure.run(); }
                }

                @Override protected void onMeasure(int width, int height) {
                    try { super.onMeasure(width, height); }
                    catch (RuntimeException error) { setMeasuredDimension(0, 0); failure.run(); }
                }

                @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                    try { super.onLayout(changed, left, top, right, bottom); }
                    catch (RuntimeException error) { failure.run(); }
                }

                @Override protected void dispatchDraw(Canvas canvas) {
                    try { super.dispatchDraw(canvas); }
                    catch (RuntimeException error) { failure.run(); }
                }
            };
            content.setRecentReactions(new ArrayList<>(reactions));
            content.setSelectedReactions(new HashSet<>(selected));
            popup[0] = new SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow(content,
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            View.OnAttachStateChangeListener detach = new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View view) { }
                @Override public void onViewDetachedFromWindow(View view) { dismiss(popup[0]); }
            };
            target.addOnAttachStateChangeListener(detach);
            popup[0].setOnDismissListener(() -> target.removeOnAttachStateChangeListener(detach));
            popup[0].showAsDropDown(target, 0, AndroidUtilities.dp(8), Gravity.TOP | Gravity.RIGHT);
            return popup[0];
        } catch (RuntimeException error) {
            failure.run();
            return null;
        }
    }

    private static boolean active(BaseFragment host, int account, long userId) {
        return host != null && !host.isFinished && !host.isPaused() && host.getParentActivity() != null
                && !host.getParentActivity().isFinishing() && !host.getParentActivity().isDestroyed()
                && host.getCurrentAccount() == account && host.getUserConfig().getClientUserId() == userId;
    }

    static void dismiss(SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow popup) {
        if (popup == null) return;
        try { popup.dismiss(); } catch (RuntimeException ignored) { }
    }
}
