package org.telegram.ui.mara;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.function.BiConsumer;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Business.BotSearchController;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.UserCell;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;

public final class MaraAssistantSearchActivity extends BaseFragment {
    private final BiConsumer<BaseFragment, TLRPC.User> selected;
    private EditTextBoldCursor input;
    private LinearLayout results;
    private BotSearchController search;
    private boolean scheduled;
    private long accountUserId;
    private final Runnable searchTask = () -> {
        scheduled = false;
        if (!isFinished && search != null) search.search(input.getText().toString());
    };

    public MaraAssistantSearchActivity(BiConsumer<BaseFragment, TLRPC.User> selected) {
        this.selected = selected;
    }

    @Override public View createView(Context context) {
        accountUserId = getUserConfig().getClientUserId();
        actionBar.setTitle(text("Поиск публичных ботов", "Find public bots"));
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setCastShadows(false);
        ThemeBind.backgroundColor(actionBar, Theme.key_windowBackgroundWhite, getResourceProvider());
        ThemeBind.actionBarTitleColor(actionBar, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) { if (id == -1) finishFragment(); }
        });
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        ThemeBind.backgroundColor(root, Theme.key_windowBackgroundWhite, getResourceProvider());
        input = new EditTextBoldCursor(context);
        input.setSingleLine(true);
        input.setTextSize(17);
        input.setGravity(Gravity.CENTER_VERTICAL);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setHint(text("@имя, ссылка или название", "@username, link or name"));
        input.setBackground(null);
        ThemeBind.textColor(input, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        ThemeBind.hintTextColor(input, Theme.key_windowBackgroundWhiteHintText, getResourceProvider());
        root.addView(input, LayoutHelper.createLinear(-1, 56, 21, 0, 21, 0));
        ScrollView scroll = new ScrollView(context);
        results = new LinearLayout(context);
        results.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(results);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        fragmentView = root;
        search = new BotSearchController(currentAccount, this::render);
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                AndroidUtilities.cancelRunOnUIThread(searchTask);
                search.clear();
                scheduled = !TextUtils.isEmpty(s.toString().trim());
                if (scheduled) AndroidUtilities.runOnUIThread(searchTask, 350);
                render();
            }
        });
        input.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            AndroidUtilities.cancelRunOnUIThread(searchTask);
            searchTask.run();
            return true;
        });
        render();
        return root;
    }

    private void render() {
        if (isFinished || results == null) return;
        results.removeAllViews();
        if (scheduled || search.isLoading()) {
            info(text("Поиск в Telegram…", "Searching Telegram…"));
        } else if (TextUtils.isEmpty(input.getText().toString().trim())) {
            info(text("Ищите по публичному имени, ссылке t.me или названию. Бот может принадлежать любому разработчику.",
                    "Search by public username, t.me link or name. Bots from any developer can be found."));
        } else if (search.getBots().isEmpty()) {
            info(search.isResolvedNonBot() ? LocaleController.getString(R.string.BotSetAttachLinkNotBot)
                    : search.getError() == null ? LocaleController.getString(R.string.BusinessBotNotFound)
                    : text("Не удалось выполнить поиск: ", "Search failed: ") + search.getError());
        } else {
            for (TLRPC.User bot : search.getBots()) {
                UserCell row = new UserCell(getContext(), 0, 0, false, getResourceProvider());
                String username = UserObject.getPublicUsername(bot);
                row.setData(bot, null, TextUtils.isEmpty(username) ? LocaleController.getString(R.string.Bot) : "@" + username, 0, true);
                row.setBackground(Theme.getSelectorDrawable(false));
                row.setOnClickListener(v -> {
                    TLRPC.User current = getMessagesController().getUser(bot.id);
                    if (current == null || !current.bot || current.deleted || isFinished
                            || getUserConfig().getClientUserId() != accountUserId) return;
                    AndroidUtilities.hideKeyboard(input);
                    selected.accept(this, current);
                });
                results.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            info(text("Подключение к аккаунту доступно только ботам с поддержкой автоматизации. Гостевой режим — отдельная возможность бота.",
                    "Only bots that support chat automation can be connected to your account. Guest mode is a separate bot capability."));
        }
    }

    private void info(String text) {
        TextInfoPrivacyCell cell = new TextInfoPrivacyCell(getContext(), getResourceProvider());
        cell.setText(text);
        results.addView(cell, new LinearLayout.LayoutParams(-1, -2));
    }

    private static String text(String ru, String en) {
        return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en;
    }

    @Override public void onThemeColorsChanged() { super.onThemeColorsChanged(); render(); }

    @Override public void onFragmentDestroy() {
        AndroidUtilities.cancelRunOnUIThread(searchTask);
        if (search != null) search.cancel();
        super.onFragmentDestroy();
    }
}
