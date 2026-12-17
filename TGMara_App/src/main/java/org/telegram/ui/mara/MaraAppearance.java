package org.telegram.ui.mara;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.nio.file.Files;
import java.security.MessageDigest;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.Theme;

public final class MaraAppearance {
    private MaraAppearance() {}

    public static void restoreNativeAppearance() {
        SharedPreferences preferences = ApplicationLoader.applicationContext
                .getSharedPreferences("mara_appearance", Context.MODE_PRIVATE);
        if (!preferences.getBoolean("initialized", false)
                || preferences.getBoolean("local_mara_cleanup_done", false)) return;
        Theme.ThemeInfo forced = Theme.getTheme("Mara.attheme");
        if (forced != null && forced.info == null && forced.overrideWallpaper == null
                && isOriginalPalette(forced.pathToFile)) {
            if (Theme.getCurrentTheme() == forced || Theme.getActiveTheme() == forced) {
                MessagesController.getGlobalMainSettings().edit().remove("theme").apply();
                Theme.applyTheme(Theme.getTheme("Blue"), false, false);
                Theme.checkAutoNightThemeConditions();
            }
            Theme.deleteTheme(forced);
        }
        File source = new File(ApplicationLoader.getFilesDirFixed(), "mara.attheme");
        if (isOriginalPalette(source.getAbsolutePath())) source.delete();
        preferences.edit().putBoolean("local_mara_cleanup_done", true).apply();
    }

    private static boolean isOriginalPalette(String path) {
        if (path == null) return false;
        File file = new File(path);
        if (!file.isFile() || file.length() > 16384) return false;
        try {
            byte[] data;
            try (java.io.FileInputStream input = new java.io.FileInputStream(file);
                 java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                data = output.toByteArray();
            }
            return "73705981b1c42770c53fd99a50e4e0b9f271a661ae4f3077dc4b346ec39846f9".equalsIgnoreCase(
                    Utilities.bytesToHex(MessageDigest.getInstance("SHA-256").digest(data)));
        } catch (Exception ignored) {
            return false;
        }
    }
}
