package org.telegram.messenger;

import dev.enodia.tgmara.BuildConfig;
import org.telegram.messenger.mara.MaraUpdater;

public final class ApplicationLoaderImpl extends ApplicationLoader {
    private static long foregroundSession;

    public static long getForegroundSession() {
        return foregroundSession;
    }

    @Override
    public void onResume() {
        super.onResume();
        foregroundSession++;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        org.telegram.ui.mara.MaraLocalProfileIntegration.install();
        org.telegram.ui.mara.MaraScreenFactory.conceptNavigation = true;
        org.telegram.ui.mara.MaraScreenFactory.newsProvider = org.telegram.ui.mara.MaraLiveHost::new;
        org.telegram.ui.mara.MaraSaveMessageController.install();
        org.telegram.ui.mara.MaraScreenFactory.provider = org.telegram.ui.mara.MaraSurfaceFragment::new;
        org.telegram.ui.mara.MaraScreenFactory.dialogsProvider = org.telegram.ui.mara.MaraDialogsActivity::new;
        org.telegram.ui.mara.MaraScreenFactory.communicationProvider = org.telegram.ui.mara.MaraCommunicationActivity::new;
        org.telegram.ui.mara.MaraAppearance.restoreNativeAppearance();
        org.telegram.ui.mara.MaraScreenFactory.requestUpdate = () -> MaraUpdater.check(true);
    }

    @Override
    protected String onGetApplicationId() {
        return BuildConfig.APPLICATION_ID;
    }

    @Override
    protected boolean isStandalone() {
        return true;
    }

    @Override
    protected void checkForUpdatesInternal() {
        MaraUpdater.check(false);
    }
}
