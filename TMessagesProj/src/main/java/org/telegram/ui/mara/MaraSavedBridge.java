package org.telegram.ui.mara;

import org.telegram.messenger.MessageObject;
import org.telegram.ui.ActionBar.BaseFragment;

public final class MaraSavedBridge {
    public interface Handler {
        boolean canSave(BaseFragment host, MessageObject message);
        void save(BaseFragment host, MessageObject message);
    }
    public static Handler handler;
    private MaraSavedBridge() {}
    public static boolean canSave(BaseFragment host, MessageObject message) {
        return handler != null && handler.canSave(host, message);
    }
    public static void save(BaseFragment host, MessageObject message) {
        if (handler != null) handler.save(host, message);
    }
}
