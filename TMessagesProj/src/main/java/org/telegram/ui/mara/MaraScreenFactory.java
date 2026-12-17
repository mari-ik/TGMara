package org.telegram.ui.mara;

import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.NewsActivity;
import android.os.Bundle;
import java.util.function.Function;
import java.util.function.Supplier;

public final class MaraScreenFactory {
    public interface Provider {
        BaseFragment create(String mode, boolean mainTab);
    }

    public static Provider provider;
    public static Function<Bundle, DialogsActivity> dialogsProvider;
    public static Function<DialogsActivity, BaseFragment> communicationProvider;
    public static boolean conceptNavigation;
    public static Supplier<BaseFragment> newsProvider;
    public static Runnable requestUpdate;

    public interface Communication {
        void showSpaces(boolean spaces);
        void openSpace(long dialogId);
    }

    private MaraScreenFactory() {}

    public static BaseFragment create(String mode, boolean mainTab) {
        if (provider == null) throw new IllegalStateException("Client screens are not initialized");
        return provider.create(mode, mainTab);
    }

    public static DialogsActivity createDialogs(Bundle args) {
        return dialogsProvider == null ? new DialogsActivity(args) : dialogsProvider.apply(args);
    }

    public static BaseFragment wrapDialogs(DialogsActivity dialogs) {
        return communicationProvider == null ? dialogs : communicationProvider.apply(dialogs);
    }

    public static BaseFragment createNews() {
        BaseFragment screen = newsProvider == null ? null : newsProvider.get();
        return screen == null ? new NewsActivity() : screen;
    }
}
