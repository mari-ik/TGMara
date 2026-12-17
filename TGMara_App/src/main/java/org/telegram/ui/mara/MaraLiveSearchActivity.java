package org.telegram.ui.mara;

import android.view.View;
import android.view.ViewGroup;
import org.telegram.ui.Components.FragmentSearchField;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.NewsActivity;

final class MaraLiveSearchActivity extends NewsActivity {
    private final long ownerId;
    private boolean opened;

    MaraLiveSearchActivity(int account, long ownerId) {
        setCurrentAccount(account);
        this.ownerId = ownerId;
    }

    @Override public boolean onFragmentCreate() {
        return ownerId != 0 && getUserConfig().getClientUserId() == ownerId && super.onFragmentCreate();
    }

    @Override public void onTransitionAnimationEnd(boolean isOpen, boolean backward) {
        super.onTransitionAnimationEnd(isOpen, backward);
        if (isOpen) focusSearch();
    }

    @Override public void onResume() {
        super.onResume();
        View root = getFragmentView();
        if (root != null) root.post(() -> {
            if (parentLayout == null || !parentLayout.isTransitionAnimationInProgress()) focusSearch();
        });
    }

    @Override public boolean onBackPressed(boolean invoked) {
        if (invoked) hideSearchKeyboard();
        return true;
    }

    private void hideSearchKeyboard() {
        View root = getFragmentView();
        View focus = root == null ? null : root.findFocus();
        if (focus != null) { AndroidUtilities.hideKeyboard(focus); focus.clearFocus(); }
    }

    private void closeSearchPage() {
        if (isFinished || getUserConfig().getClientUserId() != ownerId) return;
        hideSearchKeyboard();
        finishFragment();
    }

    private void focusSearch() {
        if (opened || isFinished || isPaused() || getUserConfig().getClientUserId() != ownerId) return;
        View root = getFragmentView();
        if (!(root instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) root;
        for (int i = 0; i < group.getChildCount(); i++) {
            if (group.getChildAt(i) instanceof FragmentSearchField) {
                FragmentSearchField field = (FragmentSearchField) group.getChildAt(i);
                field.setCloseButtonOnClickListener(this::closeSearchPage);
                opened = field.editText.requestFocus();
                return;
            }
        }
    }
}
