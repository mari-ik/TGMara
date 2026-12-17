package org.telegram.ui.mara;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Stars.StarsController;

final class MaraGiftEmptyCard {
    private enum Result { CHECKING, EMPTY, PRESENT, FAILED }
    private static final class Check {
        final int account;
        final long userId;
        final WeakReference<BaseFragment> owner;
        Result result = Result.CHECKING;
        int requestId;
        Check(BaseFragment host) {
            account = host.getCurrentAccount();
            userId = host.getUserConfig().getClientUserId();
            owner = new WeakReference<>(host);
        }
    }
    private static final WeakHashMap<StarsController.GiftsList, Check> results = new WeakHashMap<>();

    private MaraGiftEmptyCard() {}

    static void populated(StarsController.GiftsList list) {
        Check check = results.remove(list);
        if (check != null && check.requestId != 0) ConnectionsManager.getInstance(check.account).cancelRequest(check.requestId, true);
    }

    static View create(BaseFragment fragment, long dialogId, StarsController.GiftsList list, Runnable refresh) {
        boolean loading = list.loading || !list.endReached;
        Check check = results.get(list);
        if (check != null && (loading && check.result != Result.PRESENT || check.account != fragment.getCurrentAccount()
                || check.userId != fragment.getUserConfig().getClientUserId()
                || check.result == Result.CHECKING && (check.owner.get() != fragment || fragment.isFinished))) {
            populated(list);
            check = null;
        }
        if (!loading && check == null && MaraGiftEntry.active(fragment, fragment.getCurrentAccount(), fragment.getUserConfig().getClientUserId())) {
            check = checkCount(fragment, dialogId, list, refresh);
        }
        loading |= check == null || check.result == Result.CHECKING;
        boolean empty = !loading && check.result == Result.EMPTY;
        Context context = fragment.getContext();
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(Theme.createRoundRectDrawable(dp(16), MaraColors.surface()));
        TextView heading = text(context, LocaleController.getString(R.string.ProfileGifts), 16);
        heading.setTypeface(AndroidUtilities.bold());
        heading.setTextColor(MaraColors.text());
        card.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout shelf = new LinearLayout(context);
        shelf.setBaselineAligned(false);
        for (int i = 0; i < 4; i++) {
            View cell;
            if (i < 3) {
                ImageView silhouette = new ImageView(context);
                silhouette.setImageResource(R.drawable.msg_gift_premium);
                silhouette.setColorFilter(Theme.multAlpha(MaraColors.muted(), .30f));
                silhouette.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                silhouette.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                GradientDrawable shape = new GradientDrawable();
                shape.setCornerRadius(dp(12));
                shape.setColor(Theme.multAlpha(MaraColors.text(), .025f));
                shape.setStroke(1, Theme.multAlpha(MaraColors.muted(), .20f), dp(3), dp(3));
                silhouette.setBackground(shape);
                silhouette.setPadding(dp(17), dp(17), dp(17), dp(17));
                cell = silhouette;
            } else {
                boolean direct = MaraGiftEntry.directCatalog(fragment, dialogId);
                String label = direct ? label("Подарить", "Send a gift") : label("Выбрать получателя", "Choose recipient");
                LinearLayout action = new LinearLayout(context);
                action.setOrientation(LinearLayout.VERTICAL);
                action.setGravity(Gravity.CENTER);
                action.setPadding(dp(3), dp(4), dp(3), dp(4));
                action.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(12), Theme.multAlpha(MaraColors.accent(), .06f), Theme.getColor(Theme.key_listSelector, fragment.getResourceProvider())));
                ImageView plus = new ImageView(context);
                plus.setImageResource(R.drawable.msg_add);
                plus.setColorFilter(MaraColors.accent());
                plus.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                action.addView(plus, new LinearLayout.LayoutParams(dp(24), dp(24)));
                TextView caption = text(context, label, direct ? 12 : 10);
                caption.setTextColor(MaraColors.accent());
                caption.setGravity(Gravity.CENTER);
                action.addView(caption, new LinearLayout.LayoutParams(-1, -2));
                long accountUserId = fragment.getUserConfig().getClientUserId();
                int account = fragment.getCurrentAccount();
                action.setOnClickListener(view -> { if (MaraGiftEntry.active(fragment, account, accountUserId)) MaraGiftEntry.give(fragment, dialogId); });
                action.setContentDescription(label);
                action.setFocusable(true);
                cell = action;
            }
            LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(0, dp(72), 1);
            if (i > 0) position.setMarginStart(dp(7));
            shelf.addView(cell, position);
        }
        LinearLayout.LayoutParams shelfPosition = new LinearLayout.LayoutParams(-1, -2);
        shelfPosition.topMargin = dp(10);
        card.addView(shelf, shelfPosition);
        LinearLayout status = new LinearLayout(context);
        status.setGravity(Gravity.CENTER_VERTICAL);
        TextView caption = text(context, loading ? label("Загрузка подарков…", "Loading gifts…")
                : empty ? label("Подарков пока нет", "No gifts yet")
                : label("Не удалось загрузить подарки", "Couldn't load gifts"), 13);
        caption.setTextColor(MaraColors.muted());
        status.addView(caption, new LinearLayout.LayoutParams(0, -2, 1));
        if (!loading && !empty) {
            TextView retry = text(context, LocaleController.getString(R.string.Retry), 13);
            retry.setGravity(Gravity.CENTER);
            retry.setTextColor(MaraColors.accent());
            retry.setPadding(dp(9), dp(10), 0, dp(10));
            int account = fragment.getCurrentAccount();
            long userId = fragment.getUserConfig().getClientUserId();
            retry.setOnClickListener(view -> {
                if (!MaraGiftEntry.active(fragment, account, userId)) return;
                populated(list);
                list.invalidate(true);
                refresh.run();
            });
            status.addView(retry, new LinearLayout.LayoutParams(-2, -2));
        }
        LinearLayout.LayoutParams statusPosition = new LinearLayout.LayoutParams(-1, -2);
        statusPosition.topMargin = dp(8);
        card.addView(status, statusPosition);
        String unavailable = MaraGiftEntry.unavailableCaption(fragment, dialogId);
        if (unavailable != null) {
            TextView note = text(context, unavailable, 12);
            note.setTextColor(MaraColors.muted());
            card.addView(note, new LinearLayout.LayoutParams(-1, -2));
        }
        return card;
    }

    private static Check checkCount(BaseFragment fragment, long dialogId, StarsController.GiftsList list, Runnable refresh) {
        Check check = new Check(fragment);
        results.put(list, check);
        TL_stars.getSavedStarGifts request = new TL_stars.getSavedStarGifts();
        request.peer = fragment.getMessagesController().getInputPeer(dialogId);
        request.offset = "";
        request.limit = 1;
        check.requestId = ConnectionsManager.getInstance(check.account).sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            check.requestId = 0;
            BaseFragment host = check.owner.get();
            if (results.get(list) != check) return;
            if (!MaraGiftEntry.active(host, check.account, check.userId)) { results.remove(list); return; }
            if (error == null && response instanceof TL_stars.TL_payments_savedStarGifts) {
                TL_stars.TL_payments_savedStarGifts gifts = (TL_stars.TL_payments_savedStarGifts) response;
                boolean empty = gifts.count == 0 && gifts.gifts.isEmpty();
                check.result = empty ? Result.EMPTY : Result.PRESENT;
                if (!empty && list.gifts.isEmpty()) list.invalidate(true);
            } else check.result = Result.FAILED;
            refresh.run();
        }));
        ConnectionsManager.getInstance(check.account).bindRequestToGuid(check.requestId, fragment.getClassGuid());
        return check;
    }

    private static TextView text(Context context, String label, int size) {
        TextView text = new TextView(context);
        text.setText(label);
        text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        return text;
    }

    private static String label(String ru, String en) {
        return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en;
    }

    private static int dp(int value) { return AndroidUtilities.dp(value); }
}
