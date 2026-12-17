package org.telegram.ui.mara;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BirthdayController;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Gifts.ProfileGiftsContainer;
import org.telegram.ui.Gifts.GiftRecipientSheet;

public final class MaraGiftsActivity extends BaseFragment {
    private final long dialogId;
    private ProfileGiftsContainer gifts;
    private ActionBarMenuItem done;

    public MaraGiftsActivity(long dialogId) {
        this.dialogId = dialogId;
    }

    @Override public View createView(Context context) {
        ThemeBind.backgroundColor(actionBar, Theme.key_windowBackgroundWhite, getResourceProvider());
        actionBar.setTitle(LocaleController.getString(R.string.ProfileGifts));
        ThemeBind.actionBarTitleColor(actionBar, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        actionBar.setCastShadows(false);
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) {
                if (id == -1) {
                    if (onBackPressed(true)) finishFragment();
                } else if (id == 1 && gifts != null) {
                    gifts.resetReordering();
                } else if (id == 3) {
                    openGiftRecipients();
                }
            }
        });
        done = actionBar.createMenu().addItemWithWidth(1, R.drawable.ic_ab_done,
                AndroidUtilities.dp(56), LocaleController.getString(R.string.Done));
        done.setVisibility(View.GONE);
        actionBar.createMenu().addItem(2, R.drawable.ic_ab_other).addSubItem(3,
                R.drawable.msg_gift_premium, LocaleController.getString(R.string.SendAGift));

        FrameLayout root = new FrameLayout(context);
        ThemeBind.backgroundColor(root, Theme.key_windowBackgroundWhite, getResourceProvider());
        fragmentView = root;
        gifts = new ProfileGiftsContainer(this, context, currentAccount, dialogId,
                getResourceProvider(), getBaseSimpleGlass().factory) {
            @Override protected void updatedReordering(boolean reordering) {
                done.setVisibility(reordering ? View.VISIBLE : View.GONE);
            }
        };
        gifts.setGlassEngine(glassEngine);
        root.addView(gifts, new FrameLayout.LayoutParams(-1, -1));
        getBaseSimpleGlass().setViews(root, (View) null, getResourceProvider());
        getBaseSimpleGlass().setCapture((canvas, position) -> gifts.capturePages(canvas, position, root));
        gifts.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> gifts.setVisibleHeight(bottom - top));
        return root;
    }

    private void openGiftRecipients() {
        if (getParentActivity() == null) return;
        GiftRecipientSheet chooser = new GiftRecipientSheet(getContext(), currentAccount, false,
                BirthdayController.getInstance(currentAccount).getState(), getResourceProvider());
        if (!AndroidUtilities.isTablet() && !AndroidUtilities.hasDialogOnTop(this)) chooser.makeAttached(this);
        showDialog(chooser);
    }

    @Override public boolean onBackPressed(boolean invoked) {
        if (gifts != null && gifts.currentMenu != null && gifts.currentMenu.isShown()) {
            if (invoked) gifts.currentMenu.dismiss();
            return false;
        }
        if (done != null && done.getVisibility() == View.VISIBLE) {
            if (invoked) gifts.discardReordering();
            return false;
        }
        return super.onBackPressed(invoked);
    }

    @Override public void onThemeColorsChanged() {
        super.onThemeColorsChanged();
        if (gifts != null) gifts.updateColors();
    }

    @Override public boolean isLightStatusBar() {
        return androidx.core.graphics.ColorUtils.calculateLuminance(
                getThemedColor(Theme.key_windowBackgroundWhite)) > .7;
    }
}
