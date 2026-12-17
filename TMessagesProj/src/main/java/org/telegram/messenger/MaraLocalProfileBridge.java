package org.telegram.messenger;

public final class MaraLocalProfileBridge {
    public interface Provider {
        boolean isQuiet(int account, long dialogId);
        int[] colors(int account, long dialogId);
    }

    public static volatile Provider provider;
    public static final int[] NO_COLORS = new int[0];

    private MaraLocalProfileBridge() { }

    public static boolean isQuiet(int account, long dialogId) {
        Provider current = provider;
        if (current == null || dialogId == 0 || account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) return false;
        UserConfig config = UserConfig.getInstance(account);
        long userId = config.getClientUserId();
        if (!config.isClientActivated() || userId == 0) return false;
        try {
            boolean result = current.isQuiet(account, dialogId);
            return config.getClientUserId() == userId && result;
        } catch (RuntimeException ignored) { return false; }
    }

    public static int[] colors(int account, long dialogId) {
        Provider current = provider;
        if (current == null || dialogId == 0 || account < 0 || account >= UserConfig.MAX_ACCOUNT_COUNT) return NO_COLORS;
        UserConfig config = UserConfig.getInstance(account);
        long userId = config.getClientUserId();
        if (!config.isClientActivated() || userId == 0) return NO_COLORS;
        try {
            int[] result = current.colors(account, dialogId);
            return config.getClientUserId() == userId && result != null ? result : NO_COLORS;
        } catch (RuntimeException ignored) { return NO_COLORS; }
    }
}
