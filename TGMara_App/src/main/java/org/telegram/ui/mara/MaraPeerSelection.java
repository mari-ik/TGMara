package org.telegram.ui.mara;

import android.content.Context;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.UserCell;
import org.telegram.ui.Cells.DialogCell;
import org.telegram.ui.Cells.ProfileSearchCell;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

public final class MaraPeerSelection {
    private MaraPeerSelection() {}

    private static boolean valid(BaseFragment owner, int account, long userId) {
        return !owner.isFinished && owner.getParentActivity() != null && owner.getCurrentAccount() == account
                && owner.getUserConfig().getClientUserId() == userId;
    }

    public static void pickChats(BaseFragment owner, Collection<Long> selected, Consumer<List<Long>> apply) {
        int account = owner.getCurrentAccount();
        long userId = owner.getUserConfig().getClientUserId();
        if (!valid(owner, account, userId)) return;
        LinkedHashSet<Long> draft = new LinkedHashSet<>(selected);
        Bundle args = new Bundle();
        args.putBoolean("onlySelect", true);
        args.putBoolean("checkCanWrite", false);
        args.putBoolean("canSelectTopics", false);
        args.putBoolean("allowGlobalSearch", false);
        args.putBoolean("allowSwitchAccount", false);
        args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_DEFAULT);
        DialogsActivity picker = new DialogsActivity(args) {
            @Override public ArrayList<TLRPC.Dialog> getDialogsArray(int current, int type, int folder, boolean frozen) {
                if (type != DIALOGS_TYPE_DEFAULT || folder != 0) return super.getDialogsArray(current, type, folder, frozen);
                ArrayList<TLRPC.Dialog> result = new ArrayList<>();
                for (TLRPC.Dialog dialog : getMessagesController().getAllDialogs()) {
                    if (!(dialog instanceof TLRPC.TL_dialogFolder) && dialog.id != 0 && !getMessagesController().isCommunity(dialog.id)) result.add(dialog);
                }
                return result;
            }
            @Override public boolean addOrRemoveSelectedDialog(long dialogId, View cell) {
                didSelectResult(dialogId, 0, false, false);
                return true;
            }
            @Override public View createView(Context context) {
                View view = super.createView(context);
                actionBar.setTitle(text("Добавить чат", "Add chat"));
                return view;
            }
        };
        picker.setCurrentAccount(account);
        boolean[] delivered = {false};
        picker.setDelegate((page, dialogs, message, param, notify, schedule, repeat, topics) -> {
            if (delivered[0] || !valid(owner, account, userId) || page.isFinished || page.getCurrentAccount() != account) return false;
            boolean changed = false;
            for (org.telegram.messenger.MessagesStorage.TopicKey choice : dialogs) {
                long peer = choice.dialogId;
                if (peer == 0 || owner.getMessagesController().getDialog(peer) == null || owner.getMessagesController().isCommunity(peer)) continue;
                draft.add(peer);
                changed = true;
            }
            if (!changed) return false;
            delivered[0] = true;
            apply.accept(new ArrayList<>(draft));
            page.finishFragment();
            return true;
        });
        owner.presentFragment(picker);
    }

    public static void pickChatsMultiple(BaseFragment owner, Collection<Long> selected, Consumer<List<Long>> apply, Runnable dismissed) {
        int account = owner.getCurrentAccount();
        long userId = owner.getUserConfig().getClientUserId();
        if (!valid(owner, account, userId)) { if (dismissed != null) dismissed.run(); return; }
        Bundle args = new Bundle();
        args.putBoolean("onlySelect", true);
        args.putBoolean("checkCanWrite", false);
        args.putBoolean("canSelectTopics", false);
        args.putBoolean("allowGlobalSearch", false);
        args.putBoolean("allowSwitchAccount", false);
        args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_WIDGET);
        class Picker extends DialogsActivity {
            private boolean applied, returned;
            private boolean seeded;
            private ArrayList<TLRPC.Dialog> candidates;
            private int candidateSize;
            Picker() { super(args); }
            @Override public ArrayList<TLRPC.Dialog> getDialogsArray(int current, int type, int folder, boolean frozen) {
                if (type != DIALOGS_TYPE_WIDGET) return super.getDialogsArray(current, type, folder, frozen);
                if (candidates != null && candidateSize == getMessagesController().dialogs_dict.size()) return candidates;
                LinkedHashMap<Long, TLRPC.Dialog> peers = new LinkedHashMap<>();
                for (TLRPC.Dialog peer : super.getDialogsArray(current, type, folder, frozen)) add(peers, peer);
                for (int i = 0; i < getMessagesController().dialogs_dict.size(); i++) add(peers, getMessagesController().dialogs_dict.valueAt(i));
                ArrayList<TLRPC.Dialog> result = new ArrayList<>(peers.values());
                result.sort((a, b) -> a.pinned != b.pinned ? a.pinned ? -1 : 1
                        : a.pinned ? Integer.compare(b.pinnedNum, a.pinnedNum) : Integer.compare(b.last_message_date, a.last_message_date));
                candidateSize = getMessagesController().dialogs_dict.size();
                return candidates = result;
            }
            @Override public void didReceivedNotification(int event, int current, Object... values) {
                candidates = null;
                super.didReceivedNotification(event, current, values);
            }
            private void add(LinkedHashMap<Long, TLRPC.Dialog> peers, TLRPC.Dialog peer) {
                if (peer != null && peer.id != 0 && !(peer instanceof TLRPC.TL_dialogFolder) && !(peer instanceof TLRPC.TL_dialogCommunity)
                        && !getMessagesController().isCommunity(peer.id) && !getMessagesController().isNewsOnlyDialog(peer.id)) peers.put(peer.id, peer);
            }
            private boolean canChoose() {
                return !applied && !isFinished && getCurrentAccount() == account && valid(owner, account, userId);
            }
            @Override public boolean addOrRemoveSelectedDialog(long peer, View cell) {
                if (!canChoose() || peer == 0 || getMessagesController().isCommunity(peer) || getMessagesController().isNewsOnlyDialog(peer)) return false;
                ArrayList<Long> chosen = getSelectedDialogsForPicker();
                boolean checked = !chosen.remove(peer);
                if (checked) chosen.add(peer);
                if (cell instanceof DialogCell) ((DialogCell) cell).setChecked(checked, true);
                else if (cell instanceof ProfileSearchCell) ((ProfileSearchCell) cell).setChecked(checked, true);
                return checked;
            }
            @Override public void didSelectResult(long peer, long topicId, boolean useAlert, boolean param) {
                // Telegram routes the first search result and forum taps through single selection.
                if (!canChoose()) return;
                RecyclerListView list = getListView();
                View row = null;
                for (int i = 0; i < list.getChildCount(); i++) {
                    View child = list.getChildAt(i);
                    if (child instanceof DialogCell && ((DialogCell) child).getDialogId() == peer) {
                        row = child;
                        break;
                    }
                }
                addOrRemoveSelectedDialog(peer, row);
                actionBar.closeSearchField();
            }
            @Override public View createView(Context context) {
                ArrayList<Long> prior = seeded ? new ArrayList<>(getSelectedDialogsForPicker()) : new ArrayList<>(new LinkedHashSet<>(selected));
                View view = super.createView(context);
                getSelectedDialogsForPicker().addAll(prior);
                seeded = true;
                actionBar.setTitle(text("Выбрать чаты", "Select chats"));
                View done = actionBar.createMenu().addItem(0x4d5044, R.drawable.ic_ab_done);
                done.setContentDescription(LocaleController.getString(R.string.Done));
                done.setOnClickListener(v -> complete(true));
                getListView().addOnScrollListener(new RecyclerView.OnScrollListener() {
                    @Override public void onScrolled(RecyclerView list, int dx, int dy) {
                        RecyclerView.LayoutManager layout = list.getLayoutManager();
                        if (dy >= 0 && layout instanceof LinearLayoutManager
                                && ((LinearLayoutManager) layout).findLastVisibleItemPosition() >= list.getAdapter().getItemCount() - 10) loadArchive();
                    }
                });
                loadArchive();
                return view;
            }
            private void loadArchive() {
                if (!valid(owner, account, userId) || isFinished) return;
                boolean cache = !getMessagesController().isDialogsEndReached(1);
                if (cache || !getMessagesController().isServerDialogsEndReached(1)) getMessagesController().loadDialogs(1, -1, 100, cache);
            }
            boolean complete(boolean allowEmpty) {
                if (!canChoose() || !allowEmpty && getSelectedDialogsForPicker().isEmpty()) return false;
                applied = true;
                apply.accept(new ArrayList<>(new LinkedHashSet<>(getSelectedDialogsForPicker())));
                finishFragment();
                return true;
            }
            private void returned() {
                if (returned) return;
                returned = true;
                AndroidUtilities.runOnUIThread(() -> { if (dismissed != null) dismissed.run(); }, 1);
            }
            @Override public void onFragmentDestroy() { super.onFragmentDestroy(); returned(); }
        }
        Picker picker = new Picker();
        picker.setCurrentAccount(account);
        picker.setDelegate((page, dialogs, message, param, notify, schedule, repeat, topics) -> page == picker && picker.complete(false));
        if (!owner.presentFragment(picker) && dismissed != null) dismissed.run();
    }

    public static void pickSpaces(BaseFragment owner, Collection<Long> selected, Consumer<List<Long>> apply) {
        pickSpaces(owner, selected, apply, null);
    }

    public static void pickSpaces(BaseFragment owner, Collection<Long> selected, Consumer<List<Long>> apply, Runnable dismissed) {
        int account = owner.getCurrentAccount();
        long userId = owner.getUserConfig().getClientUserId();
        if (!valid(owner, account, userId)) { if (dismissed != null) dismissed.run(); return; }
        Context context = owner.getParentActivity();
        Theme.ResourcesProvider resources = owner.getResourceProvider();
        LinkedHashSet<Long> draft = new LinkedHashSet<>(selected);
        ArrayList<TLRPC.Chat> spaces = new ArrayList<>(owner.getMessagesController().getJoinedCommunities());
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        EditTextBoldCursor search = new EditTextBoldCursor(context);
        search.setSingleLine(true);
        search.setTextSize(16);
        search.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resources));
        search.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint, resources));
        search.setHint(LocaleController.getString(R.string.Search));
        search.setPadding(dp(20), 0, dp(20), 0);
        search.setBackground(null);
        body.addView(search, new LinearLayout.LayoutParams(-1, dp(48)));
        ArrayList<TLRPC.Chat> filtered = new ArrayList<>();
        RecyclerListView choices = new RecyclerListView(context);
        choices.setLayoutManager(new LinearLayoutManager(context));
        choices.setInstantClick(true);
        RecyclerListView.SelectionAdapter adapter = new RecyclerListView.SelectionAdapter() {
            @Override public boolean isEnabled(RecyclerView.ViewHolder holder) { return true; }
            @Override public int getItemCount() { return filtered.size(); }
            @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                return new RecyclerListView.Holder(new UserCell(context, 0, 1, false, resources));
            }
            @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
                TLRPC.Chat space = filtered.get(position);
                long peer = -space.id;
                UserCell row = (UserCell) holder.itemView;
                row.avatarImageView.getImageReceiver().setCurrentAccount(account);
                row.setData(space, null, LocaleController.getString(R.string.Community), 0, true);
                row.setChecked(draft.contains(peer), false);
                row.setBackground(Theme.getSelectorDrawable(false));
            }
        };
        choices.setAdapter(adapter);
        FrameLayout results = new FrameLayout(context);
        results.addView(choices, new FrameLayout.LayoutParams(-1, -1));
        TextInfoPrivacyCell state = new TextInfoPrivacyCell(context, resources);
        results.addView(state, new FrameLayout.LayoutParams(-1, -2));
        body.addView(results, new LinearLayout.LayoutParams(-1, Math.max(dp(120), Math.round(AndroidUtilities.displaySize.y * .5f))));
        BottomSheet sheet = new BottomSheet.Builder(context, true, resources)
                .setTitle(dismissed == null ? text("Добавить сообщество", "Add community") : text("Выбрать сообщества", "Select communities"))
                .setApplyBottomPadding(false).setCustomView(body).create();
        boolean[] applied = {false};
        choices.setOnItemClickListener((view, position) -> {
            if (applied[0] || !valid(owner, account, userId) || !sheet.isShowing()) return;
            Object space = ((UserCell) view).getCurrentObject();
            if (!(space instanceof TLRPC.Chat)) return;
            long peer = -((TLRPC.Chat) space).id;
            if (peer >= 0) return;
            if (!draft.remove(peer)) draft.add(peer);
            ((UserCell) view).setChecked(draft.contains(peer), true);
        });
        boolean[] loading = {spaces.isEmpty()}, failed = {false};
        Runnable render = () -> {
            filtered.clear();
            String query = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            for (TLRPC.Chat space : spaces) {
                if (space.title == null || !space.title.toLowerCase(Locale.ROOT).contains(query)) continue;
                filtered.add(space);
            }
            adapter.notifyDataSetChanged();
            choices.setVisibility(filtered.isEmpty() ? View.GONE : View.VISIBLE);
            state.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
            if (filtered.isEmpty()) {
                state.setText(loading[0] ? text("Загрузка сообществ…", "Loading communities…")
                        : failed[0] ? text("Не удалось загрузить сообщества", "Could not load communities")
                        : spaces.isEmpty() ? text("Вы пока не участвуете в сообществах", "You haven't joined any communities yet")
                        : text("Ничего не найдено", "Nothing found"));
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) { render.run(); }
        });
        ButtonWithCounterView done = new ButtonWithCounterView(context, resources);
        done.setText(LocaleController.getString(R.string.Apply), false);
        done.setOnClickListener(v -> {
            if (applied[0] || !valid(owner, account, userId) || !sheet.isShowing()) return;
            applied[0] = true;
            done.setEnabled(false);
            apply.accept(new ArrayList<>(draft));
            sheet.dismiss();
        });
        LinearLayout.LayoutParams button = new LinearLayout.LayoutParams(-1, dp(48));
        button.setMargins(dp(16), dp(12), dp(16), dp(12));
        body.addView(done, button);
        render.run();
        if (owner.showDialog(sheet, closed -> {
            AndroidUtilities.hideKeyboard(search);
            if (dismissed != null) AndroidUtilities.runOnUIThread(dismissed, 1);
        }) == null) { if (dismissed != null) dismissed.run(); return; }
        if (spaces.isEmpty() || dismissed != null) owner.getMessagesController().fetchJoinedCommunities(result -> {
            if (!valid(owner, account, userId) || !sheet.isShowing()) return;
            loading[0] = false;
            failed[0] = result == null;
            if (result != null) { spaces.clear(); spaces.addAll(result); }
            render.run();
        }, owner.getClassGuid());
    }

    private static String text(String ru, String en) { return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en; }
    private static int dp(int value) { return AndroidUtilities.dp(value); }
}
