package org.telegram.ui.mara;

import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Adapters.FiltersView;
import org.telegram.ui.Cells.DialogCell;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.SearchViewPager;
import org.telegram.ui.Components.ShareAlert;
import org.telegram.ui.FilteredSearchView;

public final class MaraSavedResultsActivity extends BaseFragment implements FilteredSearchView.UiCallback {
    private static final int SEARCH = 1, TYPE = 2, MESSAGES = 3, REFRESH = 4, OPEN_SELECTED = 10, FORWARD = 11;
    private final int account;
    private final long userId;
    private final TLRPC.Reaction tag;
    private final String title;
    private final LinkedHashMap<FilteredSearchView.MessageHashId, MessageObject> selected = new LinkedHashMap<>();
    private FilteredSearchView results;
    private TextView prompt, selectedCount;
    private ActionBarMenuItem openSelected, forward;
    private FiltersView.MediaFilterData material;
    private String query = "";
    private boolean resumed, selecting;

    public MaraSavedResultsActivity(int account, TLRPC.Reaction tag, String title) {
        this.account = account;
        this.userId = UserConfig.getInstance(account).getClientUserId();
        this.tag = tag;
        this.title = title;
        setCurrentAccount(account);
    }

    public MaraSavedResultsActivity setMaterialType(int type) {
        material = null;
        for (FiltersView.MediaFilterData filter : FiltersView.filters) if (filter.filterType == type) material = filter;
        if (results != null) search(true);
        return this;
    }

    public MaraSavedResultsActivity setInitialQuery(String value) {
        query = value == null ? "" : value;
        if (results != null) search(true);
        return this;
    }

    void openMessagesView() {
        if (!available()) return;
        MaraSavedChatActivity.rememberView(account, "messages");
        presentFragment(MaraSavedChatActivity.create(account, tag), true);
    }

    private boolean available() {
        return !isFinished && currentAccount == account && UserConfig.selectedAccount == account
                && getUserConfig().isClientActivated() && userId != 0 && getUserConfig().getClientUserId() == userId;
    }

    @Override public boolean onFragmentCreate() { return available() && super.onFragmentCreate(); }

    @Override public View createView(Context context) {
        actionBar.setTitle(TextUtils.isEmpty(title) ? text("Материалы", "Materials") : title);
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setCastShadows(false);
        ThemeBind.backgroundColor(actionBar, Theme.key_windowBackgroundWhite, getResourceProvider());
        ThemeBind.actionBarTitleColor(actionBar, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) {
                if (!available()) return;
                if (id == -1) { if (selecting) clearSelection(); else finishFragment(); }
                else if (id == TYPE) chooseType();
                else if (id == MESSAGES) openMessagesView();
                else if (id == REFRESH) { results.cancelSavedSearch(); search(true); }
                else if (id == OPEN_SELECTED && selected.size() == 1) goToMessage(selected.values().iterator().next());
                else if (id == FORWARD) shareSelected();
            }
        });
        ActionBarMenuItem search = actionBar.createMenu().addItem(SEARCH, R.drawable.outline_header_search).setIsSearchField(true);
        search.setSearchFieldHint(text("Поиск в материалах", "Search materials"));
        search.setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
            @Override public void onTextChanged(EditText field) { query = field.getText().toString(); search(true); }
        });
        if (!TextUtils.isEmpty(query)) search.getSearchField().setText(query);
        ActionBarMenuItem mode = actionBar.createMenu().addItemWithWidth(21, R.drawable.msg_folders, dp(40), text("Вид Избранного", "Saved Messages view"));
        mode.setOnClickListener(anchor -> { if (available()) MaraSavedChatActivity.showViewMenu(this, anchor); });
        ActionBarMenuItem menu = actionBar.createMenu().addItem(20, R.drawable.ic_ab_other);
        menu.addSubItem(TYPE, R.drawable.msg_settings, text("Тип материалов", "Material type"));
        menu.addSubItem(REFRESH, R.drawable.msg_retry, text("Обновить", "Refresh"));
        FrameLayout root = new FrameLayout(context) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                return !available() || super.dispatchTouchEvent(event);
            }
        };
        ThemeBind.backgroundColor(root, Theme.key_windowBackgroundWhite, getResourceProvider());
        results = new FilteredSearchView(this);
        results.setSavedReaction(tag);
        results.setUiCallback(this);
        results.setChatPreviewDelegate(new SearchViewPager.ChatPreviewDelegate() {
            @Override public void startChatPreview(RecyclerListView list, DialogCell cell) {
                if (available() && cell.getMessage() != null) { showActionMode(); toggleItemSelection(cell.getMessage(), cell, 0); }
            }
            @Override public void move(float dy) {}
            @Override public void finish() {}
        });
        root.addView(results, new FrameLayout.LayoutParams(-1, -1));
        prompt = new TextView(context);
        prompt.setTextSize(15);
        prompt.setGravity(Gravity.CENTER);
        prompt.setPadding(dp(24), dp(24), dp(24), dp(24));
        ThemeBind.textColor(prompt, Theme.key_windowBackgroundWhiteGrayText, getResourceProvider());
        root.addView(prompt, new FrameLayout.LayoutParams(-1, -1));
        fragmentView = root;
        return root;
    }

    private void chooseType() {
        CharSequence[] labels = new CharSequence[FiltersView.filters.length + 1];
        labels[0] = text("Все материалы", "All materials");
        for (int i = 0; i < FiltersView.filters.length; i++) labels[i + 1] = FiltersView.filters[i].getTitle();
        showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                .setTitle(text("Тип материалов", "Material type"))
                .setItems(labels, (dialog, index) -> {
                    if (!available()) return;
                    material = index == 0 ? null : FiltersView.filters[index - 1];
                    clearSelection();
                    search(true);
                }).create());
    }

    private void search(boolean clear) {
        if (results == null || !resumed || !available()) return;
        boolean premium = tag != null && !MaraSaveMessageController.tagsAvailable(account);
        boolean needsFilter = tag == null && material == null && TextUtils.isEmpty(query.trim());
        results.setVisibility(premium || needsFilter ? View.GONE : View.VISIBLE);
        prompt.setVisibility(premium || needsFilter ? View.VISIBLE : View.GONE);
        if (premium || needsFilter) {
            results.cancelSavedSearch();
            prompt.setText(premium ? text("Для папок с метками нужен Telegram Premium", "Telegram Premium is required for tagged folders")
                    : text("Выберите тип материалов или введите запрос", "Choose a material type or enter a search"));
            prompt.setOnClickListener(premium ? view -> { if (available()) MaraSaveMessageController.premium(this); } : null);
            return;
        }
        actionBar.setSubtitle(material == null ? null : material.getTitle());
        results.search(userId, 0, 0, 0, material, false, query.trim(), clear);
    }

    @Override public void goToMessage(MessageObject message) {
        if (!available() || message == null || message.currentAccount != account || message.getDialogId() != userId) return;
        clearSelection();
        BaseFragment chat = SearchViewPager.createFragmentFromMessage(account, message);
        chat.setCurrentAccount(account);
        presentFragment(chat);
    }

    @Override public boolean actionModeShowing() { return selecting; }
    @Override public int getFolderId() { return 0; }
    @Override public boolean isSelected(FilteredSearchView.MessageHashId id) { return selected.containsKey(id); }

    @Override public void showActionMode() {
        if (!available() || selecting) return;
        if (selectedCount == null) {
            ActionBarMenu actions = actionBar.createActionMode();
            selectedCount = new TextView(getContext());
            selectedCount.setTextSize(18);
            selectedCount.setGravity(Gravity.CENTER_VERTICAL);
            selectedCount.setPadding(dp(72), 0, 0, 0);
            ThemeBind.textColor(selectedCount, Theme.key_actionBarActionModeDefaultIcon, getResourceProvider());
            actions.addView(selectedCount, new LinearLayout.LayoutParams(0, -1, 1));
            openSelected = actions.addItemWithWidth(OPEN_SELECTED, R.drawable.msg_message, dp(54), LocaleController.getString(R.string.AccDescrGoToMessage));
            forward = actions.addItemWithWidth(FORWARD, R.drawable.msg_forward, dp(54), LocaleController.getString(R.string.Forward));
        }
        selecting = true;
        actionBar.showActionMode();
    }

    @Override public void toggleItemSelection(MessageObject item, View view, int index) {
        if (!available() || item == null || item.currentAccount != account || item.getDialogId() != userId) return;
        FilteredSearchView.MessageHashId key = new FilteredSearchView.MessageHashId(item.getId(), item.getDialogId());
        if (selected.remove(key) == null) selected.put(key, item);
        if (selected.isEmpty()) { clearSelection(); return; }
        selectedCount.setText(Integer.toString(selected.size()));
        openSelected.setVisibility(selected.size() == 1 ? View.VISIBLE : View.GONE);
        boolean permitted = true;
        for (MessageObject message : selected.values()) permitted &= MaraSaveMessageController.canSave(this, message);
        forward.setVisibility(permitted ? View.VISIBLE : View.GONE);
        results.update();
    }

    private void shareSelected() {
        if (!available() || selected.isEmpty()) return;
        ArrayList<MessageObject> messages = new ArrayList<>(selected.values());
        for (MessageObject message : messages) if (!MaraSaveMessageController.canSave(this, message)) return;
        showDialog(new ShareAlert(getParentActivity(), messages, null, true, null, false, getResourceProvider()));
        clearSelection();
    }

    private void clearSelection() {
        selecting = false;
        selected.clear();
        if (actionBar != null) actionBar.hideActionMode();
        if (results != null) results.update();
    }

    @Override public boolean onBackPressed(boolean invoked) {
        if (!selecting) return true;
        if (invoked) clearSelection();
        return false;
    }

    @Override public void onResume() {
        super.onResume();
        resumed = true;
        if (!available()) { finishFragment(); return; }
        search(true);
    }

    @Override public void onPause() {
        resumed = false;
        if (results != null) results.cancelSavedSearch();
        super.onPause();
    }

    @Override public void onFragmentDestroy() {
        if (results != null) results.cancelSavedSearch();
        super.onFragmentDestroy();
    }

    private static String text(String ru, String en) { return MaraSaveMessageController.label(ru, en); }
    private static int dp(int value) { return AndroidUtilities.dp(value); }
}
