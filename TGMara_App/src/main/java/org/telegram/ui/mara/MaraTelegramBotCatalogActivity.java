package org.telegram.ui.mara;

import android.content.Context;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Business.BotSearchController;
import org.telegram.ui.Business.ChatbotsActivity;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.DialogsBotsAdapter;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

public final class MaraTelegramBotCatalogActivity extends BaseFragment {
    private static final int RETRY = -10001;
    private RecyclerListView list;
    private DialogsBotsAdapter nativeAdapter;
    private BotSearchController search;
    private EditTextBoldCursor input;
    private String currentQuery = "";
    private boolean scheduled, disposed;
    private long accountUserId;
    private final Runnable searchTask = () -> {
        scheduled = false;
        if (isActive()) search.search(currentQuery);
    };

    @Override public View createView(Context context) {
        accountUserId = getUserConfig().getClientUserId();
        actionBar.setTitle(text("Каталог Telegram", "Telegram catalogue"));
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setCastShadows(false);
        ThemeBind.backgroundColor(actionBar, Theme.key_windowBackgroundWhite, getResourceProvider());
        ThemeBind.actionBarTitleColor(actionBar, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) {
                if (id == -1) finishFragment();
                else if (id == 1) show(new ChatbotsActivity());
                else if (id == 2) show(new MaraAssistantActivity());
                else if (id == 3) MaraAssistantActivity.openModelAndConnection(MaraTelegramBotCatalogActivity.this, null);
                else if (id == 4) refresh();
            }
        });
        ActionBarMenuItem menu = actionBar.createMenu().addItem(0, R.drawable.ic_ab_other);
        menu.addSubItem(1, R.drawable.msg_settings, LocaleController.getString(R.string.BusinessBots2));
        menu.addSubItem(2, R.drawable.msg_bot, text("Подключённый ассистент", "Connected assistant"));
        menu.addSubItem(3, R.drawable.msg_settings, text("Модель и подключение", "Model and connection"));
        menu.addSubItem(4, R.drawable.msg_retry, text("Обновить список", "Refresh list"));

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        ThemeBind.backgroundColor(root, Theme.key_windowBackgroundWhite, getResourceProvider());
        TextInfoPrivacyCell explanation = new TextInfoPrivacyCell(context, getResourceProvider());
        explanation.setText(text("Выберите ассистента. Здесь показаны популярные приложения и боты из внутреннего каталога Telegram. Возможности подключения зависят от выбранного бота.",
                "Choose an assistant. These are popular apps and bots from Telegram's built-in catalogue. Connection options depend on the selected bot."));
        root.addView(explanation);
        input = new EditTextBoldCursor(context);
        input.setSingleLine(true);
        input.setTextSize(17);
        input.setBackground(null);
        input.setHint(text("Название, @имя или ссылка на бота", "Name, @username or bot link"));
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        ThemeBind.textColor(input, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        ThemeBind.hintTextColor(input, Theme.key_windowBackgroundWhiteHintText, getResourceProvider());
        root.addView(input, LayoutHelper.createLinear(-1, 52, 21, 0, 21, 0));
        list = new RecyclerListView(context);
        list.setLayoutManager(new LinearLayoutManager(context));
        list.setVerticalScrollBarEnabled(true);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        fragmentView = root;
        search = new BotSearchController(currentAccount, this::applySearchState);
        createNativeAdapter();
        list.setOnItemClickListener((view, position) -> {
            UItem item = nativeAdapter.getItem(position);
            if (item == null || !isActive()) return;
            if (item.id == RETRY) refresh();
            else if (item.object instanceof TLRPC.User) select((TLRPC.User) item.object);
        });
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(RecyclerView view, int dx, int dy) {
                if (isActive()) nativeAdapter.checkBottom();
            }
            @Override public void onScrollStateChanged(RecyclerView view, int state) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) AndroidUtilities.hideKeyboard(input);
            }
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                AndroidUtilities.cancelRunOnUIThread(searchTask);
                search.clear();
                currentQuery = s.toString().trim();
                scheduled = !currentQuery.isEmpty();
                applySearchState();
                if (scheduled) AndroidUtilities.runOnUIThread(searchTask, 350);
                else list.post(() -> { if (isActive()) nativeAdapter.checkBottom(); });
                list.scrollToPosition(0);
            }
        });
        input.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            AndroidUtilities.cancelRunOnUIThread(searchTask);
            AndroidUtilities.hideKeyboard(input);
            searchTask.run();
            return true;
        });
        list.post(() -> { if (isActive()) nativeAdapter.checkBottom(); });
        return root;
    }

    private void createNativeAdapter() {
        nativeAdapter = new DialogsBotsAdapter(list, getContext(), currentAccount, 0, true, getResourceProvider()) {
            @Override public void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
                super.fillItems(items, adapter);
                if (!TextUtils.isEmpty(currentQuery)) {
                    if (scheduled || search != null && search.isLoading()) {
                        items.add(UItem.asShadow(text("Поиск в Telegram…", "Searching Telegram…")));
                    } else if (items.isEmpty()) {
                        String state = search != null && search.isResolvedNonBot() ? LocaleController.getString(R.string.BotSetAttachLinkNotBot)
                                : search == null || search.getError() == null ? LocaleController.getString(R.string.BusinessBotNotFound)
                                : text("Не удалось выполнить поиск: ", "Search failed: ") + search.getError();
                        items.add(UItem.asShadow(state));
                        items.add(UItem.asButton(RETRY, R.drawable.msg_retry, text("Повторить поиск", "Retry search")));
                    }
                } else if (items.isEmpty()) {
                    items.add(UItem.asShadow(text("Список не загружен. Попробуйте обновить его.", "The list has not loaded. Try refreshing it.")));
                    items.add(UItem.asButton(RETRY, R.drawable.msg_retry, text("Повторить", "Retry")));
                }
            }

            @Override public void openBot(TLRPC.User user) { select(user); }

            @Override public void update(boolean animated) {
                if (isActive()) super.update(animated);
            }
        };
        list.setAdapter(nativeAdapter);
    }

    private void applySearchState() {
        if (!isActive() || nativeAdapter == null) return;
        nativeAdapter.query = currentQuery;
        nativeAdapter.searchMine.clear();
        nativeAdapter.searchGlobal.clear();
        nativeAdapter.searchGlobal.addAll(search.getBots());
        nativeAdapter.searchMessages.clear();
        nativeAdapter.loadingMessages = false;
        nativeAdapter.loadingBots = scheduled || search.isLoading();
        nativeAdapter.update(true);
    }

    private void refresh() {
        if (!isActive()) return;
        AndroidUtilities.cancelRunOnUIThread(searchTask);
        if (currentQuery.isEmpty()) {
            createNativeAdapter();
            nativeAdapter.checkBottom();
        } else searchTask.run();
    }

    private void select(TLRPC.User candidate) {
        if (!isActive()) return;
        TLRPC.User bot = getMessagesController().getUser(candidate.id);
        if (bot == null || !bot.bot || bot.deleted) return;
        AndroidUtilities.hideKeyboard(input);
        MaraAssistantActivity.showBotOptions(this, bot);
    }

    private boolean isActive() {
        return !disposed && !isFinished && getUserConfig().getClientUserId() == accountUserId;
    }

    private void show(BaseFragment next) {
        next.setCurrentAccount(currentAccount);
        presentFragment(next);
    }

    private static String text(String ru, String en) {
        return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en;
    }

    @Override public void onThemeColorsChanged() {
        super.onThemeColorsChanged();
        if (nativeAdapter != null && isActive()) nativeAdapter.update(false);
    }

    @Override public void onFragmentDestroy() {
        disposed = true;
        AndroidUtilities.cancelRunOnUIThread(searchTask);
        if (search != null) search.cancel();
        super.onFragmentDestroy();
    }
}
