package org.telegram.ui.mara;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BirthdayController;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Gifts.GiftSheet;
import org.telegram.ui.Gifts.GiftRecipientSheet;
import org.telegram.ui.Stars.StarsController;

public final class MaraGiftEntry {
    private static final WeakHashMap<BaseFragment, Pending> pending = new WeakHashMap<>();

    private MaraGiftEntry() { }

    static boolean active(BaseFragment host, int account, long userId) {
        return host != null && !host.isFinished && !host.isPaused() && host.getParentActivity() != null
                && host.getCurrentAccount() == account && UserConfig.selectedAccount == account
                && host.getUserConfig().isClientActivated() && userId != 0 && host.getUserConfig().getClientUserId() == userId;
    }

    static boolean directCatalog(BaseFragment host, long dialogId) {
        if (dialogId > 0) {
            TLRPC.User user = host.getMessagesController().getUser(dialogId);
            return dialogId == host.getUserConfig().getClientUserId() || user != null && !UserObject.isBot(user);
        }
        TLRPC.ChatFull full = dialogId < 0 ? host.getMessagesController().getChatFull(-dialogId) : null;
        return full != null && full.stargifts_available;
    }

    static String unavailableCaption(BaseFragment host, long dialogId) {
        if (dialogId >= 0) return null;
        TLRPC.ChatFull full = host.getMessagesController().getChatFull(-dialogId);
        if (full == null || full.stargifts_available) return null;
        return host.getMessagesController().isCommunity(dialogId)
                ? text("Подарки этому сообществу пока недоступны", "Gifts to this community aren't available yet")
                : text("Подарки этому чату пока недоступны", "Gifts to this chat aren't available yet");
    }

    public static void give(BaseFragment host, long dialogId) {
        if (host == null) return;
        int account = host.getCurrentAccount();
        long userId = host.getUserConfig().getClientUserId();
        if (!active(host, account, userId)) return;
        long recipient = dialogId == 0 ? userId : dialogId;
        if (directCatalog(host, recipient)) {
            new GiftSheet(host.getContext(), account, recipient, null, null)
                    .setBirthday(BirthdayController.getInstance(account).isToday(recipient)).show();
        } else {
            GiftRecipientSheet chooser = new GiftRecipientSheet(host.getContext(), account, false,
                    BirthdayController.getInstance(account).getState(), host.getResourceProvider());
            if (!AndroidUtilities.isTablet() && !AndroidUtilities.hasDialogOnTop(host)) chooser.makeAttached(host);
            host.showDialog(chooser);
        }
    }

    public static void open(BaseFragment host, long dialogId) {
        if (host == null || !active(host, host.getCurrentAccount(), host.getUserConfig().getClientUserId())) return;
        long recipient = dialogId == 0 ? host.getUserConfig().getClientUserId() : dialogId;
        if (recipient == 0 || pending.containsKey(host)) return;
        StarsController.GiftsList cached = StarsController.getInstance(host.getCurrentAccount()).getProfileGiftsList(recipient, false);
        if (cached != null && (!cached.gifts.isEmpty() || cached.totalCount > 0)) {
            inventory(host, recipient);
            return;
        }
        Pending lookup = new Pending(host, recipient);
        pending.put(host, lookup);
        lookup.start();
    }

    private static void inventory(BaseFragment host, long dialogId) {
        MaraGiftsActivity gifts = new MaraGiftsActivity(dialogId);
        gifts.setCurrentAccount(host.getCurrentAccount());
        host.presentFragment(gifts);
    }

    private static final class Pending {
        private final WeakReference<BaseFragment> owner;
        private final int account;
        private final long accountUserId, dialogId;
        private AlertDialog progress;
        private int requestId;
        private boolean canceled;

        Pending(BaseFragment host, long dialogId) {
            owner = new WeakReference<>(host);
            account = host.getCurrentAccount();
            accountUserId = host.getUserConfig().getClientUserId();
            this.dialogId = dialogId;
        }

        void start() {
            BaseFragment host = owner.get();
            if (!valid(host)) return;
            TL_stars.getSavedStarGifts request = new TL_stars.getSavedStarGifts();
            request.peer = host.getMessagesController().getInputPeer(dialogId);
            request.offset = "";
            request.limit = 1;
            progress = new AlertDialog(host.getParentActivity(), AlertDialog.ALERT_TYPE_SPINNER);
            progress.setOnCancelListener(dialog -> {
                canceled = true;
                if (requestId != 0) ConnectionsManager.getInstance(account).cancelRequest(requestId, true);
                requestId = 0;
                BaseFragment current = owner.get();
                if (current != null && pending.get(current) == this) pending.remove(current);
            });
            host.showDialog(progress);
            requestId = ConnectionsManager.getInstance(account).sendRequest(request, (response, error) ->
                    AndroidUtilities.runOnUIThread(() -> complete(response instanceof TL_stars.TL_payments_savedStarGifts
                            ? (TL_stars.TL_payments_savedStarGifts) response : null, error)));
            ConnectionsManager.getInstance(account).bindRequestToGuid(requestId, host.getClassGuid());
        }

        private boolean valid(BaseFragment host) {
            return !canceled && active(host, account, accountUserId);
        }

        private void complete(TL_stars.TL_payments_savedStarGifts gifts, TLRPC.TL_error error) {
            requestId = 0;
            BaseFragment host = owner.get();
            if (host != null && pending.get(host) == this) pending.remove(host);
            if (progress != null) { progress.dismiss(); progress = null; }
            if (!valid(host)) return;
            if (gifts != null && error == null) {
                host.getMessagesController().putUsers(gifts.users, false);
                host.getMessagesController().putChats(gifts.chats, false);
                if (gifts.count == 0 && gifts.gifts.isEmpty()) {
                    give(host, dialogId);
                } else {
                    inventory(host, dialogId);
                }
                return;
            }
            String message = text("Не удалось загрузить подарки. Попробуйте ещё раз.", "Could not load gifts. Try again.");
            String unavailable = unavailableCaption(host, dialogId);
            if (unavailable != null) message += "\n" + unavailable;
            host.showDialog(new AlertDialog.Builder(host.getParentActivity(), host.getResourceProvider())
                    .setTitle(LocaleController.getString(R.string.ProfileGifts))
                    .setMessage(message)
                    .setPositiveButton(directCatalog(host, dialogId) ? text("Подарить", "Send a gift") : text("Выбрать получателя", "Choose recipient"), (dialog, which) -> {
                        if (valid(owner.get())) give(owner.get(), dialogId);
                    })
                    .setNeutralButton(LocaleController.getString(R.string.Retry), (dialog, which) -> {
                        if (valid(owner.get())) open(owner.get(), dialogId);
                    })
                    .setNegativeButton(LocaleController.getString(R.string.Cancel), null).create());
        }
    }

    private static String text(String ru, String en) {
        return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en;
    }
}
