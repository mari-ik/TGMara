package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.view.MotionEvent;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.utils.glass.BaseFragmentSimpleGlass;

public final class NewsFeedTabs {
    private NewsFeedTabs() {}

    public static org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProvider colors(Theme.ResourcesProvider resourceProvider, boolean tabs) {
        return new org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProviderBuilder(resourceProvider)
            .setBackgroundColor((r, isDark) -> {
                final boolean liquid = org.telegram.messenger.LiteMode.isEnabled(org.telegram.messenger.LiteMode.FLAG_LIQUID_GLASS);
                final float alpha = isDark ? (liquid ? .85f : .76f) : (liquid ? .90f : .85f);
                final int colorBg = Theme.getColor(Theme.key_windowBackgroundWhite, r);
                final int colorTarget = Theme.getColor(Theme.key_glass_targetMainTopPanel, r);
                return BlurredBackgroundProviderImpl.solveSrcColor(colorBg, colorTarget, alpha);
            })
            .setStrokeColorTop(0x11000000, 0x06FFFFFF)
            .setStrokeColorBottom(0x20000000, 0x11FFFFFF)
            .setShadowColor(0x20000000, 0x04FFFFFF)
            .setShadowLayer(AndroidUtilities.dpf2(tabs ? 1.75f : 2.667f), 0, AndroidUtilities.dpf2(tabs ? .6f : .85f))
            .setStrokeWidth(AndroidUtilities.dpf2(.4f), AndroidUtilities.dpf2(.4f))
            .build();
    }

    public static FilterTabsView create(Context context, Theme.ResourcesProvider resourceProvider,
            BaseFragmentSimpleGlass glass, FilterTabsView.FilterTabsViewDelegate delegate) {
        FilterTabsView view = new FilterTabsView(context, resourceProvider) {
            @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int width = 2 * dp(23.5f - 12) + getPaddingLeft() + getPaddingRight(), tabs = 0;
                for (int i = 0; i < getTabsCount(); i++) tabs += getTab(i).getWidth(false) + dp(24);
                final int extra = getTabsCount() > 0 ? Math.round(tabs * .25f / getTabsCount()) : 0;
                setExtraTabWidth(extra);
                width += tabs + extra * getTabsCount();
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec);
            }
            @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
                getParent().requestDisallowInterceptTouchEvent(true);
                return super.onInterceptTouchEvent(ev);
            }
        };
        view.setBlurredBackground(glass.factory.create(view)
            .setColorProvider(colors(resourceProvider, true))
            .setRadius(dp(18))
            .setPadding(dp(6.666f)));
        view.setPadding(0, dp(7), 0, dp(7));
        view.setDelegate(delegate);
        view.addTab(0, 0, getString(R.string.NewsForYou), false, false, false);
        view.addTab(1, 1, getString(R.string.Added), false, false, false);
        view.finishAddingTabs(false);
        view.selectTabWithId(0, 1f);
        return view;
    }
}
