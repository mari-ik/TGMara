package org.telegram.ui.mara;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MaraLocalProfileBridge;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.UserConfig;

public final class MaraLocalProfileIntegration implements NotificationCenter.NotificationCenterDelegate {
    private static MaraLocalProfileIntegration instance;
    private final long[] users = new long[UserConfig.MAX_ACCOUNT_COUNT];
    private final long[] pendingUsers = new long[UserConfig.MAX_ACCOUNT_COUNT];
    private final boolean[] forceRefresh = new boolean[UserConfig.MAX_ACCOUNT_COUNT];
    private final Runnable[] changes = new Runnable[UserConfig.MAX_ACCOUNT_COUNT];
    private final Runnable[] membership = new Runnable[UserConfig.MAX_ACCOUNT_COUNT];
    private final Runnable clockTick = this::refreshClock;

    private MaraLocalProfileIntegration() {
        for (int i = 0; i < UserConfig.MAX_ACCOUNT_COUNT; i++) {
            final int account = i;
            changes[i] = () -> {
                queueMembership(account, true);
                scheduleClock();
            };
            membership[i] = () -> refreshAccount(account);
            NotificationCenter center = NotificationCenter.getInstance(account);
            center.addObserver(this, NotificationCenter.dialogsNeedReload);
            center.addObserver(this, NotificationCenter.chatInfoDidLoad);
            center.addObserver(this, NotificationCenter.updateInterfaces);
            center.addObserver(this, NotificationCenter.appDidLogout);
            center.addObserver(this, NotificationCenter.mainUserInfoChanged);
        }
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.activeAccountChanged);
        BroadcastReceiver clock = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                AndroidUtilities.runOnUIThread(MaraLocalProfileIntegration.this::refreshClock);
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_TIME_CHANGED);
        filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        filter.addAction(Intent.ACTION_DATE_CHANGED);
        Context context = ApplicationLoader.applicationContext;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) context.registerReceiver(clock, filter, Context.RECEIVER_NOT_EXPORTED);
        else context.registerReceiver(clock, filter);
        refreshClock();
    }

    public static void install() {
        if (instance != null) return;
        MaraLocalProfileBridge.provider = new MaraLocalProfileBridge.Provider() {
            @Override public boolean isQuiet(int account, long dialogId) { return MaraLocalProfiles.isQuiet(account, dialogId); }
            @Override public int[] colors(int account, long dialogId) { return MaraLocalProfiles.colors(account, dialogId); }
        };
        instance = new MaraLocalProfileIntegration();
    }

    private void bindAccounts() {
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            UserConfig config = UserConfig.getInstance(account);
            long userId = config.isClientActivated() ? config.getClientUserId() : 0;
            if (users[account] == userId) continue;
            MaraLocalProfiles.removeListener(account, changes[account]);
            AndroidUtilities.cancelRunOnUIThread(membership[account]);
            users[account] = userId;
            pendingUsers[account] = 0;
            forceRefresh[account] = false;
            if (userId != 0) {
                MaraLocalProfiles.addListener(account, changes[account]);
                MaraLocalProfiles.refreshMembership(account);
            }
        }
    }

    private void queueMembership(int account, boolean force) {
        if (account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) return;
        long userId = UserConfig.getInstance(account).getClientUserId();
        if (userId == 0) return;
        if (pendingUsers[account] != userId) forceRefresh[account] = false;
        pendingUsers[account] = userId;
        forceRefresh[account] |= force;
        AndroidUtilities.cancelRunOnUIThread(membership[account]);
        AndroidUtilities.runOnUIThread(membership[account], 250);
    }

    private void refreshAccount(int account) {
        UserConfig config = UserConfig.getInstance(account);
        boolean force = forceRefresh[account];
        forceRefresh[account] = false;
        if (!config.isClientActivated() || config.getClientUserId() != pendingUsers[account]) return;
        boolean changed = MaraLocalProfiles.refreshMembership(account);
        if (!force && !changed) return;
        NotificationsController.getInstance(account).showNotifications();
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.updateInterfaces,
                MessagesController.UPDATE_MASK_AVATAR, this);
    }

    private void refreshClock() {
        bindAccounts();
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            if (users[account] != 0 && UserConfig.getInstance(account).getClientUserId() == users[account]) {
                NotificationsController.getInstance(account).showNotifications();
            }
        }
        scheduleClock();
    }

    private void scheduleClock() {
        AndroidUtilities.cancelRunOnUIThread(clockTick);
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            if (users[account] == 0 || UserConfig.getInstance(account).getClientUserId() != users[account]) continue;
            if (MaraLocalProfiles.hasQuietSchedule(account)) {
                AndroidUtilities.runOnUIThread(clockTick, 60_000L - System.currentTimeMillis() % 60_000L + 50L);
                return;
            }
        }
    }

    @Override public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.updateInterfaces && args.length > 1 && args[1] == this) return;
        if (id == NotificationCenter.activeAccountChanged || id == NotificationCenter.appDidLogout
                || id == NotificationCenter.mainUserInfoChanged) {
            bindAccounts();
            scheduleClock();
        }
        if (id != NotificationCenter.activeAccountChanged) queueMembership(account, false);
    }
}
