package org.telegram.ui.mara;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import java.util.function.IntConsumer;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.MainTabsActivity;
import org.telegram.ui.ViewPagerActivity;
import org.telegram.utils.glass.source.GlassSourceRenderNode;

public final class MaraLiveHost extends ViewPagerActivity implements MainTabsActivity.TabFragmentDelegate {
    public static final int COMPACT = 0, EXPANDED = 1, PERSONAL = 2;
    private final boolean mainTab;
    private MaraNativeNewsActivity nativePage;
    private MaraLiveActivity personalPage;
    private RectF parentGlassPosition;
    private Runnable parentGlassCapture;

    public MaraLiveHost() { this(true); }
    public MaraLiveHost(boolean mainTab) { this.mainTab = mainTab; }

    private SharedPreferences preferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences("mara_live_host_" + getUserConfig().getClientUserId(), Context.MODE_PRIVATE);
    }

    @Override protected int getStartPosition() { return preferences().getBoolean("personal", true) ? 1 : 0; }
    @Override protected int getFragmentsCount() { return 2; }
    @Override protected boolean canScrollForward(MotionEvent event) { return false; }
    @Override protected boolean canScrollBackward(MotionEvent event) { return false; }

    @Override public View createView(Context context) {
        View view = super.createView(context);
        applyParentGlass();
        return view;
    }

    @Override protected void onViewPagerTabAnimationUpdate(boolean manual) { applyParentGlass(); }

    private void applyParentGlass() {
        BaseFragment current = getCurrentVisibleFragment();
        if (current != null) current.setParentGlass(parentGlassPosition, parentGlassCapture);
    }

    @Override protected BaseFragment createBaseFragmentAt(int position) {
        if (position == 0) return nativePage();
        return personalPage();
    }

    private MaraLiveActivity personalPage() {
        if (personalPage == null) {
            personalPage = new MaraLiveActivity(mainTab);
            personalPage.setCurrentAccount(currentAccount);
            personalPage.setParentGlass(parentGlassPosition, parentGlassCapture);
            personalPage.displayModePicker = (owner, anchor) -> showModePicker(owner, anchor, PERSONAL);
        }
        return personalPage;
    }

    private MaraNativeNewsActivity nativePage() {
        if (nativePage == null) {
            nativePage = new MaraNativeNewsActivity(this);
            nativePage.setCurrentAccount(currentAccount);
            nativePage.setParentGlass(parentGlassPosition, parentGlassCapture);
        }
        return nativePage;
    }

    public void selectMode(int mode) {
        if (mode < COMPACT || mode > PERSONAL || isFinished) return;
        boolean personal = mode == PERSONAL;
        BaseFragment current = getCurrentVisibleFragment();
        if (!personal && current != null && current == personalPage && current.getFragmentView() != null) {
            View focus = current.getFragmentView().findFocus();
            if (focus != null) {
                org.telegram.messenger.AndroidUtilities.hideKeyboard(focus);
                focus.clearFocus();
            }
        }
        preferences().edit().putBoolean("personal", personal).apply();
        if (!personal) nativePage().selectExpanded(mode == EXPANDED);
        if (viewPager != null) viewPager.setPosition(personal ? 1 : 0);
    }

    void showModePicker(BaseFragment owner, View anchor, int selected) {
        showPicker(owner, anchor, selected, this::selectMode);
    }

    static void showPicker(BaseFragment owner, View anchor, int selected, IntConsumer changed) {
        String[] names = { LocaleController.getString(R.string.NewsCompact), LocaleController.getString(R.string.NewsExpanded),
                text("Персональный", "Personal") };
        if (anchor != null && anchor.isAttachedToWindow()) {
            ItemOptions options = ItemOptions.makeOptions(owner, anchor);
            options.addChecked(selected == COMPACT, R.drawable.news_compact, names[COMPACT], () -> changed.accept(COMPACT));
            options.addChecked(selected == EXPANDED, R.drawable.news_expanded, names[EXPANDED], () -> changed.accept(EXPANDED));
            options.addChecked(selected == PERSONAL, R.drawable.msg_customize, names[PERSONAL], () -> changed.accept(PERSONAL));
            options.show();
        } else if (owner.getParentActivity() != null) {
            owner.showDialog(new AlertDialog.Builder(owner.getParentActivity(), owner.getResourceProvider())
                    .setTitle(text("Вид ленты", "Feed view"))
                    .setItems(names, (dialog, position) -> changed.accept(position)).create());
        }
    }

    private MainTabsActivity.TabFragmentDelegate active() {
        BaseFragment current = getCurrentVisibleFragment();
        return current instanceof MainTabsActivity.TabFragmentDelegate ? (MainTabsActivity.TabFragmentDelegate) current : null;
    }

    @Override public void setParentGlass(RectF position, Runnable onCaptured) {
        parentGlassPosition = position == null ? null : new RectF(position);
        parentGlassCapture = onCaptured;
        super.setParentGlass(position, onCaptured);
        if (nativePage != null) nativePage.setParentGlass(position, onCaptured);
        if (personalPage != null) personalPage.setParentGlass(position, onCaptured);
    }
    @Override public void onParentTabAppear() { MainTabsActivity.TabFragmentDelegate page = active(); if (page != null) page.onParentTabAppear(); }
    @Override public void onParentScrollToTop() { MainTabsActivity.TabFragmentDelegate page = active(); if (page != null) page.onParentScrollToTop(); }
    @Override public boolean canParentTabsSlide(MotionEvent event, boolean forward) {
        MainTabsActivity.TabFragmentDelegate page = active();
        return page != null && page.canParentTabsSlide(event, forward);
    }
    @Override public GlassSourceRenderNode getGlassSource() { MainTabsActivity.TabFragmentDelegate page = active(); return page == null ? null : page.getGlassSource(); }
    @Override public GlassSourceRenderNode getFrostedGlassSource() { MainTabsActivity.TabFragmentDelegate page = active(); return page == null ? null : page.getFrostedGlassSource(); }

    private static String text(String ru, String en) {
        return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en;
    }
}
