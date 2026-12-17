package org.telegram.ui.mara;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.NotificationsSettingsActivity;

final class MaraNotificationActions {
    private MaraNotificationActions() {}

    static void show(BaseFragment host) {
        if (host.getParentActivity() == null) return;
        String[] labels = {
                LocaleController.getString(R.string.NotificationsPrivateChats),
                LocaleController.getString(R.string.NotificationsGroups),
                LocaleController.getString(R.string.NotificationsChannels),
                text("Все настройки уведомлений", "All notification settings")
        };
        int[] types = {NotificationsController.TYPE_PRIVATE, NotificationsController.TYPE_GROUP, NotificationsController.TYPE_CHANNEL};
        host.showDialog(new AlertDialog.Builder(host.getParentActivity(), host.getResourceProvider())
                .setTitle(text("Не беспокоить", "Do Not Disturb"))
                .setMessage(text("Выберите уведомления для паузы. Индивидуальные исключения сохраняются.",
                        "Choose which notifications to pause. Individual exceptions are preserved."))
                .setItems(labels, (dialog, index) -> {
                    if (index < types.length) showCategory(host, types[index], labels[index]);
                    else openSettings(host);
                })
                .create());
    }

    private static void showCategory(BaseFragment host, int type, String title) {
        if (host.getParentActivity() == null) return;
        host.showDialog(new AlertDialog.Builder(host.getParentActivity(), host.getResourceProvider())
                .setTitle(title)
                .setItems(new String[]{LocaleController.getString(R.string.MuteForPopup),
                        LocaleController.getString(R.string.NotificationsTurnOn),
                        text("Настройки и исключения", "Settings and exceptions")}, (dialog, index) -> {
                    if (index == 0) {
                        AlertsCreator.createMuteForPickerDialog(host.getParentActivity(), host.getResourceProvider(),
                                (notify, durationSeconds, repeat) -> {
                                    int until = (int) Math.min(Integer.MAX_VALUE,
                                            (long) host.getConnectionsManager().getCurrentTime() + durationSeconds);
                                    NotificationsController.getInstance(host.getCurrentAccount()).setGlobalNotificationsEnabled(type, until);
                                    BulletinFactory.of(host).createSimpleBulletin(R.raw.info,
                                            LocaleController.formatString("NotificationsOffUntil", R.string.NotificationsOffUntil,
                                                    LocaleController.stringForMessageListDate(until))).show();
                                });
                    } else if (index == 1) {
                        NotificationsController.getInstance(host.getCurrentAccount()).setGlobalNotificationsEnabled(type, 0);
                        BulletinFactory.of(host).createSimpleBulletin(R.raw.info,
                                LocaleController.getString(R.string.NotificationsTurnOn)).show();
                    } else openSettings(host);
                })
                .create());
    }

    private static void openSettings(BaseFragment host) {
        NotificationsSettingsActivity settings = new NotificationsSettingsActivity();
        settings.setCurrentAccount(host.getCurrentAccount());
        host.presentFragment(settings);
    }

    private static String text(String ru, String en) {
        return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en;
    }
}
