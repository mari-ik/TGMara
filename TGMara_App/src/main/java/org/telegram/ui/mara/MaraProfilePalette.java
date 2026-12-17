package org.telegram.ui.mara;

import android.graphics.Color;
import org.telegram.ui.ActionBar.Theme;

final class MaraProfilePalette {
    static int BACKGROUND = MaraColors.background();
    static int SURFACE = MaraColors.surface();
    static int PRIMARY = MaraColors.text();
    static int SECONDARY = MaraColors.muted();
    static int ACCENT = MaraColors.accent();
    static int ACCENT_STRONG = Theme.getColor(Theme.key_featuredStickers_addButton);
    static int GLASS = MaraColors.surface();
    static int PROFILE_GLASS = MaraColors.glass();

    final boolean tinted;
    final int accent;
    final int glass;
    final int cover;

    static void refreshColors() {
        BACKGROUND = MaraColors.background();
        SURFACE = MaraColors.surface();
        PRIMARY = MaraColors.text();
        SECONDARY = MaraColors.muted();
        ACCENT = MaraColors.accent();
        ACCENT_STRONG = Theme.getColor(Theme.key_featuredStickers_addButton);
        GLASS = MaraColors.surface();
        PROFILE_GLASS = MaraColors.glass();
    }

    MaraProfilePalette(int tint) {
        refreshColors();
        tinted = tint != 0;
        accent = tinted ? tint : ACCENT;
        glass = tinted ? blend(GLASS, tint, .25f) : GLASS;
        cover = tinted ? blend(BACKGROUND, tint, .47f) : MaraColors.selected();
    }

    static int blend(int base, int tint, float amount) {
        int r = Math.round(Color.red(base) * (1 - amount) + Color.red(tint) * amount);
        int g = Math.round(Color.green(base) * (1 - amount) + Color.green(tint) * amount);
        int b = Math.round(Color.blue(base) * (1 - amount) + Color.blue(tint) * amount);
        return Color.rgb(r, g, b);
    }

}
