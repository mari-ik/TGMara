package org.telegram.ui.mara;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.util.TypedValue;
import android.view.inputmethod.EditorInfo;
import androidx.core.graphics.ColorUtils;

import java.util.ArrayList;
import java.util.Locale;

import dev.enodia.spaces.ui.saved.SavedFolderViews;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.FragmentSearchField;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Adapters.FiltersView;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble.VisibleReaction;

public final class MaraSavedLibraryActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {
    private LinearLayout body;
    private String query = "";
    private long ownerId;
    private FragmentSearchField searchField;
    private final ArrayList<ImageView> toolbarTools = new ArrayList<>();
    private final Runnable returnToSaved;
    private boolean foldersDelayed;
    private final Runnable foldersDeadline = () -> {
        foldersDelayed = getMessagesController().getSavedReactionTags(0) == null;
        render();
    };

    public MaraSavedLibraryActivity() { this(null); }

    MaraSavedLibraryActivity(Runnable returnToSaved) {
        this.returnToSaved = returnToSaved;
    }

    @Override public boolean onFragmentCreate() {
        ownerId = getUserConfig().getClientUserId();
        if (!valid()) return false;
        MaraSavedChatActivity.rememberView(currentAccount, "folders");
        getNotificationCenter().addObserver(this, NotificationCenter.savedReactionTagsUpdate);
        requestFolders(false);
        return super.onFragmentCreate();
    }

    private boolean valid() {
        return !isFinished && ownerId != 0 && getUserConfig().getClientUserId() == ownerId
                && UserConfig.selectedAccount == currentAccount;
    }

    boolean isAvailable() { return valid(); }

    @Override public void onResume() {
        super.onResume();
        if (!valid()) { finishFragment(); return; }
        MaraSavedChatActivity.rememberView(currentAccount, "folders");
        render();
    }

    @Override public void onFragmentDestroy() {
        AndroidUtilities.cancelRunOnUIThread(foldersDeadline);
        getNotificationCenter().removeObserver(this, NotificationCenter.savedReactionTagsUpdate);
        super.onFragmentDestroy();
    }

    @Override public View createView(Context context) {
        toolbarTools.clear();
        actionBar.setTitle(MaraSaveMessageController.label("Избранное", "Saved Messages"));
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setCastShadows(false);
        ThemeBind.backgroundColor(actionBar, Theme.key_windowBackgroundWhite, getResourceProvider());
        ThemeBind.actionBarTitleColor(actionBar, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        ThemeBind.actionBarItemsColor(actionBar, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider(), false);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) {
                if (id == -1) finishFragment();
                else if (id == 2) openMessagesView();
                else if (id == 3) newFolder();
                else if (id == 4) requestFolders(true);
            }
        });
        ActionBarMenuItem menu = actionBar.createMenu().addItem(5, R.drawable.ic_ab_other);
        menu.addSubItem(2, R.drawable.msg_saved, MaraSaveMessageController.label("Сообщения", "Messages"));
        menu.addSubItem(3, R.drawable.msg_add, MaraSaveMessageController.label("Новая папка", "New folder"));
        menu.addSubItem(4, R.drawable.msg_retry, MaraSaveMessageController.label("Обновить", "Refresh"));
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        ThemeBind.backgroundColor(root, Theme.key_windowBackgroundWhite, getResourceProvider());
        LinearLayout toolbar = new LinearLayout(context);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(10), dp(6), dp(10), dp(4));
        searchField = new FragmentSearchField(context, getResourceProvider());
        searchField.setPadding(dp(4), dp(4), dp(4), dp(4));
        searchField.setHintText(MaraSaveMessageController.label("Найти в избранном", "Search saved"), false);
        searchField.editText.setText(query);
        searchField.editText.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        searchField.editText.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) { query = value.toString(); render(); }
            @Override public void afterTextChanged(android.text.Editable value) {}
        });
        searchField.editText.setOnEditorActionListener((view, action, event) -> {
            if (action == EditorInfo.IME_ACTION_SEARCH && !query.trim().isEmpty()) { openResults(null, "", -1); return true; }
            return false;
        });
        searchField.setCloseButtonOnClickListener(() -> { searchField.editText.setText(""); AndroidUtilities.hideKeyboard(searchField.editText); });
        toolbar.addView(searchField, new LinearLayout.LayoutParams(0, dp(48), 1));
        toolbar.addView(tool(context, dev.enodia.tgmara.R.drawable.space_ui_sliders, MaraSaveMessageController.label("Тип материалов", "Material type"), this::showMaterialTypes), toolPosition());
        toolbar.addView(tool(context, R.drawable.msg_folders, MaraSaveMessageController.label("Вид избранного", "Saved view"),
                anchor -> MaraSavedChatActivity.showViewMenu(this, anchor)), toolPosition());
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));
        ScrollView scroll = new ScrollView(context);
        scroll.setClipToPadding(false);
        body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14), dp(8), dp(14), dp(20));
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        fragmentView = root;
        render();
        return root;
    }

    private LinearLayout.LayoutParams toolPosition() {
        LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(dp(44), dp(44));
        position.setMarginStart(dp(5));
        return position;
    }

    private View tool(Context context, int icon, String label, java.util.function.Consumer<View> click) {
        ImageView view = new ImageView(context);
        view.setTag(icon);
        toolbarTools.add(view);
        view.setImageDrawable(tinted(icon));
        view.setPadding(dp(11), dp(11), dp(11), dp(11));
        view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        view.setContentDescription(label);
        view.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(22), android.graphics.Color.TRANSPARENT,
                Theme.getColor(Theme.key_listSelector, getResourceProvider())));
        view.setOnClickListener(anchor -> { if (valid()) click.accept(anchor); });
        return view;
    }

    private void showMaterialTypes(View anchor) {
        ItemOptions menu = ItemOptions.makeOptions(this, anchor);
        for (FiltersView.MediaFilterData filter : FiltersView.filters) {
            menu.add(filter.iconResFilled, filter.getTitle(), () -> openResults(null, filter.getTitle(), filter.filterType));
        }
        menu.show();
    }

    private void openResults(TLRPC.Reaction reaction, String title, int material) {
        if (!valid()) return;
        MaraSavedResultsActivity results = new MaraSavedResultsActivity(currentAccount, reaction, title);
        results.setMaterialType(material);
        results.setInitialQuery(reaction == null ? query.trim() : "");
        if (searchField != null) { AndroidUtilities.hideKeyboard(searchField.editText); searchField.editText.clearFocus(); }
        presentFragment(results);
    }

    @Override public void didReceivedNotification(int id, int account, Object... args) {
        if (valid() && id == NotificationCenter.savedReactionTagsUpdate && account == currentAccount && args.length > 0 && args[0] instanceof Long && (Long) args[0] == 0L) {
            AndroidUtilities.cancelRunOnUIThread(foldersDeadline);
            foldersDelayed = false;
            render();
        }
    }

    @Override public void onThemeColorsChanged() {
        super.onThemeColorsChanged();
        if (fragmentView != null) fragmentView.setBackgroundColor(MaraColors.background());
        if (searchField != null) searchField.updateColors();
        for (ImageView tool : toolbarTools) tool.setImageDrawable(tinted((Integer) tool.getTag()));
        render();
    }

    private void render() {
        if (body == null || !valid()) return;
        body.removeAllViews();
        TextView sectionTitle = caption(MaraSaveMessageController.label("Мои папки", "My folders"), 16, MaraColors.text());
        sectionTitle.setTypeface(AndroidUtilities.bold());
        sectionTitle.setPadding(0, dp(4), 0, dp(10));
        body.addView(sectionTitle, new LinearLayout.LayoutParams(-1, -2));
        if (!query.trim().isEmpty()) {
            TextView messages = caption(MaraSaveMessageController.label("Искать в сообщениях: ", "Search messages: ") + query.trim(), 13, MaraColors.accent());
            messages.setPadding(dp(8), dp(10), dp(8), dp(12));
            messages.setBackground(Theme.getSelectorDrawable(false));
            messages.setOnClickListener(view -> openResults(null, "", -1));
            body.addView(messages, new LinearLayout.LayoutParams(-1, -2));
        }
        if (!MaraSaveMessageController.tagsAvailable(currentAccount)) {
            TextView premium = caption(MaraSaveMessageController.label("Папки используют метки Telegram Premium", "Folders use Telegram Premium tags"), 14, MaraColors.muted());
            premium.setOnClickListener(v -> MaraSaveMessageController.premium(this));
            body.addView(premium);
            return;
        }
        TLRPC.TL_messages_savedReactionsTags loaded = getMessagesController().getSavedReactionTags(0);
        if (loaded == null) {
            TextView state = caption(foldersDelayed ? MaraSaveMessageController.label("Папки пока не загрузились. Нажмите, чтобы повторить.", "Folders haven't loaded yet. Tap to retry.")
                    : MaraSaveMessageController.label("Загрузка папок…", "Loading folders…"), 14, MaraColors.muted());
            if (foldersDelayed) state.setOnClickListener(v -> requestFolders(true));
            body.addView(state);
            return;
        }
        ArrayList<View> tiles = new ArrayList<>();
        String filter = query.trim().toLowerCase(Locale.ROOT);
        for (TLRPC.TL_savedReactionTag tag : loaded.tags) {
            if (tag.reaction == null || tag.count <= 0 && TextUtils.isEmpty(tag.title)) continue;
            String title = tagLabel(tag);
            if (!filter.isEmpty() && !title.toLowerCase(Locale.ROOT).contains(filter)) continue;
            int tint = folderTint(tag.reaction);
            tiles.add(SavedFolderViews.tile(getContext(), title,
                    LocaleController.formatPluralString("messages", tag.count), reactionMark(tag.reaction),
                    ColorUtils.blendARGB(MaraColors.surface(), tint, .08f), MaraColors.text(), MaraColors.muted(), tint, false,
                    tinted(R.drawable.ic_ab_other), null, () -> openResults(tag.reaction, tagLabel(tag), -1),
                    () -> MaraSaveMessageController.askName(this, VisibleReaction.fromTL(tag.reaction),
                            name -> MaraSaveMessageController.rename(this, VisibleReaction.fromTL(tag.reaction), name))));
        }
        ImageView plus = new ImageView(getContext());
        plus.setImageDrawable(tinted(R.drawable.msg_add));
        plus.setScaleType(ImageView.ScaleType.CENTER);
        tiles.add(SavedFolderViews.tile(getContext(), MaraSaveMessageController.label("Новая папка", "New folder"), "", plus,
                MaraColors.surface(), MaraColors.text(), MaraColors.muted(), MaraColors.accent(), false,
                null, null, this::newFolder, null));
        for (int index = 0; index < tiles.size(); index += 2) {
            LinearLayout row = new LinearLayout(getContext());
            row.setBaselineAligned(false);
            row.addView(tiles.get(index), new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0, index + 1 < tiles.size() ? -2 : 0, 1);
            second.setMarginStart(dp(8));
            row.addView(index + 1 < tiles.size() ? tiles.get(index + 1) : new View(getContext()), second);
            LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(-1, -2);
            position.topMargin = dp(8);
            body.addView(row, position);
        }
        MaraTypography.apply(body);
    }

    static String tagLabel(TLRPC.TL_savedReactionTag tag) {
        if (!TextUtils.isEmpty(tag.title)) return tag.title;
        if (tag.reaction instanceof TLRPC.TL_reactionEmoji) return ((TLRPC.TL_reactionEmoji) tag.reaction).emoticon;
        return MaraSaveMessageController.label("Метка", "Tag");
    }

    private View reactionMark(TLRPC.Reaction reaction) {
        if (reaction instanceof TLRPC.TL_reactionCustomEmoji) {
            AnimatedEmojiDrawable emoji = AnimatedEmojiDrawable.make(currentAccount, AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW,
                    ((TLRPC.TL_reactionCustomEmoji) reaction).document_id);
            ImageView image = new ImageView(getContext()) {
                @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); emoji.addView(this); }
                @Override protected void onDetachedFromWindow() { emoji.removeView(this); super.onDetachedFromWindow(); }
            };
            image.setImageDrawable(emoji);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            return image;
        }
        TextView emoji = caption(((TLRPC.TL_reactionEmoji) reaction).emoticon, 24, MaraColors.accent());
        emoji.setGravity(Gravity.CENTER);
        emoji.setText(Emoji.replaceEmoji(emoji.getText(), emoji.getPaint().getFontMetricsInt(), false));
        return emoji;
    }

    private void newFolder() {
        if (!valid()) return;
        if (!MaraSaveMessageController.tagsAvailable(currentAccount)) { MaraSaveMessageController.premium(this); return; }
        MaraSaveMessageController.createFolder(this, () -> requestFolders(true));
    }

    void openMessagesView() { openSaved(null); }

    private int folderTint(TLRPC.Reaction reaction) {
        int key = reaction instanceof TLRPC.TL_reactionEmoji ? ((TLRPC.TL_reactionEmoji) reaction).emoticon.hashCode()
                : reaction instanceof TLRPC.TL_reactionCustomEmoji ? Long.hashCode(((TLRPC.TL_reactionCustomEmoji) reaction).document_id) : 0;
        int[] colors = {0xff87c5e8, 0xffa9a0ee, 0xff88c8ab, 0xffe9b482, 0xffe8a5bc, 0xffd7c37e};
        return colors[Math.floorMod(key, colors.length)];
    }

    private void openSaved(TLRPC.Reaction tag) {
        if (!valid()) return;
        MaraSavedChatActivity.rememberView(currentAccount, "messages");
        if (tag != null && !MaraSaveMessageController.tagsAvailable(currentAccount)) { MaraSaveMessageController.premium(this); return; }
        if (tag == null && returnToSaved != null) {
            returnToSaved.run();
            finishFragment();
        } else presentFragment(MaraSavedChatActivity.create(currentAccount, tag), true);
    }

    private void requestFolders(boolean force) {
        if (!valid()) return;
        foldersDelayed = false;
        AndroidUtilities.cancelRunOnUIThread(foldersDeadline);
        getMessagesController().getSavedReactionTags(0, force);
        AndroidUtilities.runOnUIThread(foldersDeadline, 10000);
        render();
    }

    private TextView caption(String text, int size, int color) {
        TextView view = new TextView(getContext());
        view.setText(text); view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size); view.setTextColor(color);
        return view;
    }
    private Drawable tinted(int resource) { Drawable icon = getContext().getDrawable(resource).mutate(); icon.setTint(MaraColors.muted()); return icon; }
    private int dp(int value) { return AndroidUtilities.dp(value); }
}
