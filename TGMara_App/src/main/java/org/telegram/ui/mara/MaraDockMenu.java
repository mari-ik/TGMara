package org.telegram.ui.mara;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.ViewPagerFixed;
import org.telegram.ui.Components.glass.GlassTabView;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.MainTabsActivity;
import org.telegram.ui.MainTabsLayout;
import org.telegram.ui.SettingsActivity;

final class MaraDockMenu {
    private static final String MARKER = "mara_dock_overflow";

    private MaraDockMenu() {}

    static void install(BaseFragment host) {
        BaseFragment current = LaunchActivity.getLastFragment();
        if (!(current instanceof MainTabsActivity) || current.getFragmentView() == null) return;
        MainTabsActivity main = (MainTabsActivity) current;
        MainTabsLayout dock = findDock(main.getFragmentView());
        if (dock == null) return;
        dock.setMaxWidth(AndroidUtilities.dp(380));
        View existing = dock.findViewWithTag(MARKER);
        if (existing instanceof OverflowTab) {
            ((OverflowTab) existing).bind(host, main);
            existing.invalidate();
            return;
        }
        OverflowTab menu = new OverflowTab(dock.getContext());
        menu.setTag(MARKER);
        menu.bind(host, main);
        dock.addTabToIgnoreClick(menu);
        dock.addView(menu);
        dock.setViewVisible(menu, true, false);
    }

    private static MainTabsLayout findDock(View view) {
        if (view instanceof MainTabsLayout) return (MainTabsLayout) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                MainTabsLayout found = findDock(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static void restoreSelection(MainTabsActivity main) {
        View root = main.getFragmentView();
        if (!(root instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof ViewPagerFixed) {
                main.selectTab(((ViewPagerFixed) child).getCurrentPosition(), false);
                return;
            }
        }
    }

    private static boolean ru() {
        return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage());
    }

    private static final class OverflowTab extends GlassTabView {
        private final Drawable icon;
        private BaseFragment host;
        private MainTabsActivity main;
        private float visualWidth;
        private int iconColor;

        OverflowTab(Context context) {
            super(context);
            removeAllViews();
            icon = context.getDrawable(R.drawable.ic_ab_other).mutate();
            setFocusable(true);
            setContentDescription(ru() ? "Меню" : "Menu");
            setOnClickListener(view -> showMenu());
        }

        void bind(BaseFragment host, MainTabsActivity main) {
            this.host = host;
            this.main = main;
            updateColors();
        }

        private void showMenu() {
            if (host == null || main == null) return;
            restoreSelection(main);
            ItemOptions options = ItemOptions.makeOptions(main, this, false, false, true)
                    .setGravity(Gravity.RIGHT)
                    .setMinWidth(190)
                    .setDrawScrim(false)
                    .setOnDismiss(() -> restoreSelection(main));
            options.add(R.drawable.msg_settings, ru() ? "Настройки" : "Settings", () -> {
                SettingsActivity settings = new SettingsActivity();
                settings.setCurrentAccount(host.getCurrentAccount());
                main.presentFragment(settings);
            });
            options.add(R.drawable.msg_saved, ru() ? "Избранное" : "Saved Messages", () -> {
                MaraSavedChatActivity.open(main);
            });
            options.add(R.drawable.msg_mute, ru() ? "Не беспокоить" : "Do Not Disturb", () -> MaraNotificationActions.show(main));
            options.show();
            post(() -> restoreSelection(main));
        }

        @Override public float measureTextWidth() { return AndroidUtilities.dp(16); }
        @Override public float measureTextWidth(float textSizeDp) { return AndroidUtilities.dp(16); }
        @Override public int fixedWidthPx() { return AndroidUtilities.dp(36); }
        @Override public void setTextSizeDp(float textSizeDp) {}
        @Override public boolean isTabSelected() { return false; }

        @Override public void setSelected(boolean selected, boolean animated) {
            super.setSelected(false, false);
            if (selected && main != null) post(() -> restoreSelection(main));
        }

        @Override public void setVisualWidth(float width) {
            super.setVisualWidth(width);
            visualWidth = width;
        }

        @Override public void updateColors() {
            super.updateColors();
            invalidate();
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            if (icon == null) return;
            int color = Theme.getColor(Theme.key_glass_tabUnselected, main == null ? null : main.getResourceProvider());
            if (iconColor != color) {
                iconColor = color;
                icon.setColorFilter(color, PorterDuff.Mode.SRC_IN);
            }
            int size = AndroidUtilities.dp(24);
            int center = Math.round((visualWidth > 0 ? visualWidth : getWidth()) / 2f);
            int top = (getHeight() - size) / 2;
            icon.setBounds(center - size / 2, top, center + size / 2, top + size);
            icon.draw(canvas);
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName(Button.class.getName());
            info.setSelected(false);
        }
    }
}
