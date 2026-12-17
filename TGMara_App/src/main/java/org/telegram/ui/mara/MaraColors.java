package org.telegram.ui.mara;

import androidx.core.graphics.ColorUtils;
import dev.enodia.spaces.ui.home.HomeViews;
import dev.enodia.spaces.ui.space.SpaceViews;
import org.telegram.ui.ActionBar.Theme;

final class MaraColors {
    static int background() { return Theme.getColor(Theme.key_windowBackgroundWhite); }
    static int surface() { return Theme.getColor(Theme.key_dialogBackground); }
    static int raised() { return Theme.getColor(Theme.key_dialogBackground); }
    static int text() { return Theme.getColor(Theme.key_windowBackgroundWhiteBlackText); }
    static int muted() { return Theme.getColor(Theme.key_windowBackgroundWhiteGrayText); }
    static int accent() { return Theme.getColor(Theme.key_windowBackgroundWhiteBlueText); }
    static int line() { return Theme.getColor(Theme.key_divider); }
    static int selected() { return ColorUtils.blendARGB(surface(), accent(), .16f); }
    static int onAccent() { return Theme.getColor(Theme.key_featuredStickers_buttonText); }
    static int glass() { return ColorUtils.setAlphaComponent(surface(), 0xd9); }

    static HomeViews.Theme home() {
        return new HomeViews.Theme(background(), surface(), raised(), text(), muted(), line(),
                accent(), accent(), onAccent(), selected());
    }

    static SpaceViews.Palette spaces() {
        return new SpaceViews.Palette(text(), muted(), surface(), raised(), glass(),
                Theme.getColor(Theme.key_listSelector));
    }
}
