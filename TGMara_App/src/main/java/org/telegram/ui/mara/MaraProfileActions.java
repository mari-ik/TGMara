package org.telegram.ui.mara;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.ShareAlert;
import org.telegram.ui.Components.Premium.LimitReachedBottomSheet;
import org.telegram.ui.Components.Premium.PremiumFeatureBottomSheet;
import org.telegram.ui.PremiumPreviewFragment;
import org.telegram.ui.Stories.StoriesController;
import org.telegram.ui.Stories.recorder.StoryRecorder;
import org.telegram.ui.PeerColorActivity;
import org.telegram.ui.PrivacySettingsActivity;
import org.telegram.ui.UserInfoActivity;
import org.telegram.ui.QrShare.QrShareActivity;

public final class MaraProfileActions {
    private MaraProfileActions() {}

    public static void edit(BaseFragment host) {
        MaraLocalProfiles.Profile profile = MaraLocalProfiles.activeProfile(host.getCurrentAccount());
        if (profile != null) { editSubprofile(host, profile.id); return; }
        editMain(host);
    }

    public static void editMain(BaseFragment host) {
        show(host, new UserInfoActivity());
    }

    public static void editSubprofile(BaseFragment host, String id) {
        MaraLocalProfileSheet.edit(host, id);
    }

    public static void createSubprofile(BaseFragment host) {
        MaraLocalProfileSheet.create(host);
    }

    public static void manageSubprofiles(BaseFragment host) {
        show(host, new MaraLocalProfilesActivity());
    }

    public static void privacy(BaseFragment host) {
        show(host, new PrivacySettingsActivity());
    }

    public static void appearance(BaseFragment host) {
        show(host, new PeerColorActivity(0).startOnProfile().setOnApplied(host));
    }

    public static void gifts(BaseFragment host) {
        show(host, new MaraGiftsActivity(host.getUserConfig().getClientUserId()));
    }

    public static void share(BaseFragment host) {
        if (host == null) return;
        int account = host.getCurrentAccount();
        long userId = host.getUserConfig().getClientUserId();
        if (!canShare(host, account, userId)) return;
        host.showDialog(new AlertDialog.Builder(host.getParentActivity(), host.getResourceProvider())
                .setTitle(text("Поделиться профилем Telegram", "Share Telegram profile"))
                .setItems(new CharSequence[]{text("Поделиться ссылкой", "Share link"), LocaleController.getString(R.string.QrCode)}, (dialog, index) -> {
                    if (!canShare(host, account, userId)) return;
                    if (index == 1) { qrCode(host, account, userId); return; }
                    String username = UserObject.getPublicUsername(host.getUserConfig().getCurrentUser());
                    if (TextUtils.isEmpty(username)) { qrCode(host, account, userId); return; }
                    String link = "https://" + host.getMessagesController().linkPrefix + "/" + username;
                    host.showDialog(new ShareAlert(host.getParentActivity(), null, link, false, link, false, host.getResourceProvider()));
                }).create());
    }

    private static void qrCode(BaseFragment host, int account, long userId) {
        if (!canShare(host, account, userId)) return;
        Bundle args = new Bundle();
        args.putLong("user_id", userId);
        QrShareActivity screen = new QrShareActivity(args);
        screen.setCurrentAccount(account);
        host.presentFragment(screen);
    }

    private static boolean canShare(BaseFragment host, int account, long userId) {
        return host != null && !host.isFinished && !host.isPaused() && host.getParentActivity() != null
                && !host.getParentActivity().isFinishing() && !host.getParentActivity().isDestroyed()
                && userId != 0 && host.getUserConfig().isClientActivated() && UserConfig.selectedAccount == account
                && host.getCurrentAccount() == account && host.getUserConfig().getClientUserId() == userId;
    }

    public static void menu(BaseFragment host, View anchor) {
        if (host.getParentActivity() == null || anchor == null) return;
        boolean local = !MaraLocalProfiles.isAll(host.getCurrentAccount());
        ItemOptions.makeOptions(host, anchor)
                .add(R.drawable.msg_settings, text("Управление подпрофилями", "Manage subprofiles"), () -> manageSubprofiles(host))
                .add(R.drawable.msg_secret, local ? text("Приватность основного профиля", "Main profile privacy") : text("Приватность", "Privacy"), () -> privacy(host))
                .add(R.drawable.msg_colors, local ? text("Оформление основного профиля", "Main profile appearance") : text("Оформление профиля", "Profile appearance"), () -> appearance(host))
                .add(R.drawable.msg_gift_premium, local ? text("Подарки основного профиля", "Main profile gifts") : text("Мои подарки", "My gifts"), () -> gifts(host))
                .show();
    }

    public static void chooseProfile(BaseFragment host) {
        MaraLocalProfileSheet.show(host);
    }

    public static void chooseProfile(BaseFragment host, View anchor) {
        MaraLocalProfileSheet.show(host, anchor);
    }

    public static void addStory(BaseFragment host) {
        int account = host.getCurrentAccount();
        long userId = host.getUserConfig().getClientUserId();
        if (host.isFinished || host.getParentActivity() == null || userId == 0
                || !host.getUserConfig().isClientActivated() || UserConfig.selectedAccount != account) return;
        if (!host.getMessagesController().storiesEnabled()) {
            host.showDialog(new PremiumFeatureBottomSheet(host, PremiumPreviewFragment.PREMIUM_FEATURE_STORIES, true));
            return;
        }
        StoriesController.StoryLimit limit = host.getMessagesController().getStoriesController().checkStoryLimit();
        if (limit != null && limit.active(account, 1)) {
            host.showDialog(new LimitReachedBottomSheet(host, host.getParentActivity(), limit.getLimitReachedType(), account, host.getResourceProvider()));
            return;
        }
        if (host.getCurrentAccount() != account || host.getUserConfig().getClientUserId() != userId) return;
        StoryRecorder.getInstance(host.getParentActivity(), account).selectedPeerId(userId).canChangePeer(true).open(null, true);
    }

    static View statusBadge(BaseFragment host) {
        TLRPC.User user = host.getUserConfig().getCurrentUser();
        Long documentId = UserObject.getEmojiStatusDocumentId(user);
        if (documentId == null || documentId == 0) return null;
        ImageView view = new ImageView(host.getContext());
        view.setScaleType(ImageView.ScaleType.CENTER);
        AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable status = new AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable(
                view, AndroidUtilities.dp(24), AnimatedEmojiDrawable.CACHE_TYPE_KEYBOARD);
        status.set(documentId, false);
        boolean collectible = user.emoji_status instanceof TLRPC.TL_emojiStatusCollectible;
        status.setParticles(collectible, false);
        status.setColor(Theme.getColor(Theme.key_profile_verifiedBackground, host.getResourceProvider()));
        view.setImageDrawable(status);
        view.setContentDescription(collectible ? text("Надетый коллекционный подарок", "Worn collectible gift")
                : text("Статус профиля", "Profile status"));
        view.setOnClickListener(clicked -> { if (collectible) gifts(host); else appearance(host); });
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View attached) { status.attach(); }
            @Override public void onViewDetachedFromWindow(View detached) { status.detach(); }
        });
        return view;
    }

    private static void show(BaseFragment host, BaseFragment screen) {
        screen.setCurrentAccount(host.getCurrentAccount());
        host.presentFragment(screen);
    }

    private static String text(String ru, String en) {
        return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en;
    }
}
