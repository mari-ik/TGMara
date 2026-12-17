package org.telegram.ui.mara;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import org.telegram.ui.Components.ViewPagerFixed;
import org.telegram.ui.NewsActivity;
import org.telegram.ui.NewsSettings;

final class MaraNativeNewsActivity extends NewsActivity {
    private final MaraLiveHost host;
    private Boolean pendingExpanded;
    private long scopeOwnerId;
    private final Runnable profileChanged = () -> {
        if (!isFinished) invalidateLocalFeedProjection();
    };

    MaraNativeNewsActivity(MaraLiveHost host) { this.host = host; }

    @Override public boolean onFragmentCreate() {
        if (!super.onFragmentCreate()) return false;
        scopeOwnerId = getUserConfig().getClientUserId();
        MaraLocalProfiles.addListener(currentAccount, profileChanged);
        return true;
    }

    @Override protected boolean hasLocalFeedProjection() {
        return getUserConfig().getClientUserId() != scopeOwnerId || !MaraLocalProfiles.isAll(currentAccount);
    }

    @Override protected boolean includeLocalFeedMessage(org.telegram.messenger.MessageObject message) {
        return getUserConfig().getClientUserId() == scopeOwnerId
                && MaraLocalProfiles.allowsDialog(currentAccount, message.getDialogId());
    }

    @Override public void onFragmentDestroy() {
        MaraLocalProfiles.removeListener(currentAccount, profileChanged);
        super.onFragmentDestroy();
    }

    void selectExpanded(boolean expanded) {
        if (getFragmentView() == null) pendingExpanded = expanded;
        else setExpandedMode(expanded);
    }

    @Override public View createView(Context context) {
        View view = super.createView(context);
        if (pendingExpanded != null) {
            setExpandedMode(pendingExpanded);
            pendingExpanded = null;
        }
        return view;
    }

    @Override protected boolean onModeClick(View anchor, boolean expanded) {
        host.showModePicker(this, anchor, expanded ? MaraLiveHost.EXPANDED : MaraLiveHost.COMPACT);
        return true;
    }

    @Override public void onResume() {
        super.onResume();
        invalidateLocalFeedProjection();
        View root = getFragmentView();
        if (!(root instanceof ViewGroup)) return;
        ViewPagerFixed feedPager = null;
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            if (!(group.getChildAt(i) instanceof ViewPagerFixed)) continue;
            if (feedPager != null) return;
            feedPager = (ViewPagerFixed) group.getChildAt(i);
        }
        if (feedPager == null || feedPager.adapter == null || feedPager.adapter.getItemCount() != 2) return;
        int tab = NewsSettings.isOpenAdded(currentAccount) ? 1 : 0;
        if (feedPager.getCurrentPosition() != tab) feedPager.setPosition(tab);
    }
}
