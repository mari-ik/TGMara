package org.telegram.ui.mara;

import android.view.MotionEvent;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.MainTabsActivity;
import org.telegram.ui.ViewPagerActivity;
import org.telegram.utils.glass.source.GlassSourceRenderNode;

public final class MaraCommunicationActivity extends ViewPagerActivity
        implements MainTabsActivity.TabFragmentDelegate, MaraScreenFactory.Communication {
    private final DialogsActivity dialogs;
    private final MaraSurfaceFragment spaces;
    private boolean spacesSelected;
    private boolean showingDetail;

    public MaraCommunicationActivity(DialogsActivity dialogs) {
        this.dialogs = dialogs;
        setCurrentAccount(dialogs.getCurrentAccount());
        spaces = new MaraSurfaceFragment("space", true);
        spaces.setCurrentAccount(currentAccount);
        spaces.communicationHost = this;
        if (dialogs instanceof MaraDialogsActivity) {
            MaraDialogsActivity directory = (MaraDialogsActivity) dialogs;
            directory.openSpaces = () -> showSpaces(!directory.isSpacesMode());
            directory.openCommunity = this::openSpace;
        }
        putFragmentAtPosition(0, dialogs);
        putFragmentAtPosition(1, spaces);
    }

    @Override protected int getStartPosition() { return showingDetail ? 1 : 0; }
    @Override protected int getFragmentsCount() { return 2; }
    @Override protected BaseFragment createBaseFragmentAt(int position) { return position == 0 ? dialogs : spaces; }
    @Override protected boolean canScrollForward(MotionEvent event) { return false; }
    @Override protected boolean canScrollBackward(MotionEvent event) { return false; }

    @Override public void showSpaces(boolean selected) {
        selected &= MaraLocalProfiles.hasSpaceScope(currentAccount);
        spacesSelected = selected;
        showingDetail = false;
        if (dialogs instanceof MaraDialogsActivity) ((MaraDialogsActivity) dialogs).showSpaces(selected);
        if (viewPager != null) viewPager.scrollToPosition(0);
    }

    @Override public void openSpace(long dialogId) {
        if (!MaraLocalProfiles.hasSpaceScope(currentAccount)) { showSpaces(false); return; }
        spacesSelected = true;
        showingDetail = true;
        if (dialogs instanceof MaraDialogsActivity) ((MaraDialogsActivity) dialogs).showSpaces(true);
        spaces.openScene("space", dialogId);
        if (viewPager != null) viewPager.scrollToPosition(1);
    }

    @Override public boolean onBackPressed(boolean invoked) {
        BaseFragment current = getCurrentVisibleFragment();
        if (current != null && !current.onBackPressed(invoked)) return false;
        if (spacesSelected) {
            if (invoked) showSpaces(false);
            return false;
        }
        return true;
    }

    @Override public void setParentGlass(android.graphics.RectF position, Runnable onCaptured) {
        super.setParentGlass(position, onCaptured);
        dialogs.setParentGlass(position, onCaptured);
        spaces.setParentGlass(position, onCaptured);
    }

    @Override public void onParentTabAppear() {
        MainTabsActivity.TabFragmentDelegate active = delegate();
        if (active != null) active.onParentTabAppear();
    }

    private MainTabsActivity.TabFragmentDelegate delegate() {
        BaseFragment current = getCurrentVisibleFragment();
        return current instanceof MainTabsActivity.TabFragmentDelegate ? (MainTabsActivity.TabFragmentDelegate) current : null;
    }

    @Override public void onParentScrollToTop() {
        if (spacesSelected) {
            showSpaces(false);
            return;
        }
        MainTabsActivity.TabFragmentDelegate active = delegate();
        if (active != null) active.onParentScrollToTop();
    }

    @Override public boolean canParentTabsSlide(MotionEvent event, boolean forward) {
        MainTabsActivity.TabFragmentDelegate active = delegate();
        return active != null && active.canParentTabsSlide(event, forward);
    }

    @Override public GlassSourceRenderNode getGlassSource() {
        MainTabsActivity.TabFragmentDelegate active = delegate();
        return active == null ? null : active.getGlassSource();
    }

    @Override public GlassSourceRenderNode getFrostedGlassSource() {
        MainTabsActivity.TabFragmentDelegate active = delegate();
        return active == null ? null : active.getFrostedGlassSource();
    }
}
