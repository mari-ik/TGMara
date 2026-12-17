package org.telegram.ui.mara;

import android.content.Context;
import android.graphics.PorterDuff;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import dev.enodia.spaces.ui.home.HomeViews;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.TLObject;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.CheckBox2;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

final class MaraHomeShortcutsEditor extends BaseFragment {
    private final LinkedHashMap<String, HomeViews.Tile> options = new LinkedHashMap<>();
    private final LinkedHashSet<String> draft;
    private final Consumer<Set<String>> save;
    private final ArrayList<Row> rows = new ArrayList<>();
    private final LinkedHashMap<String, Long> rowIds = new LinkedHashMap<>();
    private RecyclerListView list;
    private LinearLayoutManager layout;
    private RowsAdapter adapter;
    private ItemTouchHelper drag;
    private String revealId;
    private int account;
    private long userId;

    MaraHomeShortcutsEditor(List<HomeViews.Tile> options, Set<String> selected, Consumer<Set<String>> save) {
        for (HomeViews.Tile tile : options) this.options.put(tile.id, tile);
        draft = new LinkedHashSet<>(selected);
        this.save = save;
    }

    @Override public boolean onFragmentCreate() {
        if (!super.onFragmentCreate()) return false;
        account = currentAccount;
        userId = getUserConfig().getClientUserId();
        return true;
    }

    @Override public View createView(Context context) {
        actionBar.setAddToContainer(true);
        actionBar.setOccupyStatusBar(true);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(text("Быстрый доступ", "Quick access"));
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) { if (id == -1) finishFragment(); }
        });
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        ThemeBind.backgroundColor(root, Theme.key_windowBackgroundGray, getResourceProvider());
        list = new RecyclerListView(context);
        list.setLayoutManager(layout = new LinearLayoutManager(context));
        list.setClipToPadding(false);
        list.setPadding(0, dp(4), 0, dp(8));
        list.setItemAnimator(null);
        adapter = new RowsAdapter();
        adapter.setHasStableIds(true);
        list.setAdapter(adapter);
        list.setOnItemClickListener((view, position) -> {
            if (!valid() || position < 0 || position >= rows.size()) return;
            Row row = rows.get(position);
            if (row.type == Row.TILE) {
                if (!draft.remove(row.tile.id)) draft.add(row.tile.id);
                updateRows();
            } else if (row.type == Row.ADD_CHAT) {
                MaraPeerSelection.pickChats(this, selectedPeers(false), this::applyPeers);
            } else if (row.type == Row.ADD_SPACE) {
                MaraPeerSelection.pickSpaces(this, selectedPeers(true), values -> {
                    if (!valid()) return;
                    for (TLRPC.Chat space : getMessagesController().getJoinedCommunities()) {
                        if (!values.contains(-space.id)) draft.remove("peer:" + -space.id);
                    }
                    applyPeers(values);
                });
            }
        });
        drag = new ItemTouchHelper(new ItemTouchHelper.Callback() {
            @Override public boolean isLongPressDragEnabled() { return true; }
            @Override public boolean isItemViewSwipeEnabled() { return false; }
            @Override public int getMovementFlags(RecyclerView recycler, RecyclerView.ViewHolder holder) {
                return makeMovementFlags(isSelectedRow(holder.getAdapterPosition()) ? ItemTouchHelper.UP | ItemTouchHelper.DOWN : 0, 0);
            }
            @Override public boolean onMove(RecyclerView recycler, RecyclerView.ViewHolder source, RecyclerView.ViewHolder target) {
                int from = source.getAdapterPosition(), to = target.getAdapterPosition();
                if (!valid() || !isSelectedRow(from) || !isSelectedRow(to)) return false;
                rows.add(to, rows.remove(from));
                draft.clear();
                for (Row row : rows) if (row.type == Row.TILE && row.selected) draft.add(row.tile.id);
                adapter.notifyItemMoved(from, to);
                return true;
            }
            @Override public void onSwiped(RecyclerView.ViewHolder holder, int direction) { }
        });
        drag.attachToRecyclerView(list);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        ButtonWithCounterView button = new ButtonWithCounterView(context, getResourceProvider());
        button.setText(LocaleController.getString(R.string.Save), false);
        button.setOnClickListener(v -> {
            if (!valid()) return;
            save.accept(new LinkedHashSet<>(draft));
            finishFragment();
        });
        LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(-1, dp(48));
        position.setMargins(dp(16), dp(10), dp(16), dp(12));
        root.addView(button, position);
        fragmentView = root;
        updateRows();
        return root;
    }

    @Override public void onResume() { super.onResume(); revealSelection(); }
    @Override public void onThemeColorsChanged() {
        super.onThemeColorsChanged();
        if (adapter != null) adapter.notifyItemRangeChanged(0, rows.size());
    }

    private boolean valid() {
        return !isFinished && currentAccount == account && getUserConfig().getClientUserId() == userId;
    }

    private boolean isSelectedRow(int position) {
        return position >= 0 && position < rows.size() && rows.get(position).type == Row.TILE && rows.get(position).selected;
    }

    private void updateRows() {
        if (adapter == null || !valid()) return;
        ArrayList<Row> next = new ArrayList<>();
        next.add(new Row("help", Row.HELP, null, false));
        next.add(new Row("selected", Row.HEADING, null, false));
        for (String id : draft) {
            HomeViews.Tile tile = options.get(id);
            if (tile == null && id.startsWith("peer:")) {
                try { tile = peerTile(this, Long.parseLong(id.substring(5))); }
                catch (NumberFormatException ignored) { }
            }
            if (tile == null) tile = new HomeViews.Tile(id, text("Недоступный ярлык", "Unavailable shortcut"), "", "");
            options.put(id, tile);
            next.add(new Row("tile:" + id, Row.TILE, tile, true));
        }
        if (options.size() > draft.size()) next.add(new Row("available", Row.HEADING, null, false));
        for (HomeViews.Tile tile : options.values()) if (!draft.contains(tile.id)) next.add(new Row("tile:" + tile.id, Row.TILE, tile, false));
        next.add(new Row("add_chat", Row.ADD_CHAT, null, false));
        next.add(new Row("add_space", Row.ADD_SPACE, null, false));
        ArrayList<Row> previous = new ArrayList<>(rows);
        DiffUtil.DiffResult changes = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override public int getOldListSize() { return previous.size(); }
            @Override public int getNewListSize() { return next.size(); }
            @Override public boolean areItemsTheSame(int oldPosition, int newPosition) { return previous.get(oldPosition).key.equals(next.get(newPosition).key); }
            @Override public boolean areContentsTheSame(int oldPosition, int newPosition) {
                Row old = previous.get(oldPosition), value = next.get(newPosition);
                return old.selected == value.selected && (old.tile == null && value.tile == null
                        || old.tile != null && value.tile != null && TextUtils.equals(old.tile.title, value.tile.title)
                        && TextUtils.equals(old.tile.subtitle, value.tile.subtitle) && TextUtils.equals(old.tile.artwork, value.tile.artwork));
            }
        });
        rows.clear();
        rows.addAll(next);
        changes.dispatchUpdatesTo(adapter);
        revealSelection();
    }

    private void revealSelection() {
        if (list == null || revealId == null) return;
        list.post(() -> {
            if (!valid() || !list.isAttachedToWindow() || revealId == null) return;
            for (int position = 0; position < rows.size(); position++) if (rows.get(position).key.equals("tile:" + revealId)) {
                layout.scrollToPositionWithOffset(position, dp(8));
                revealId = null;
                break;
            }
        });
    }

    private List<Long> selectedPeers(boolean spaces) {
        ArrayList<Long> peers = new ArrayList<>();
        for (String id : draft) if (id.startsWith("peer:")) {
            try {
                long peer = Long.parseLong(id.substring(5));
                if (getMessagesController().isCommunity(peer) == spaces) peers.add(peer);
            } catch (NumberFormatException ignored) { }
        }
        return peers;
    }

    private void applyPeers(Collection<Long> values) {
        if (!valid()) return;
        for (long peer : values) {
            if (peer == getUserConfig().getClientUserId()) {
                if (draft.add("saved")) revealId = "saved";
                continue;
            }
            HomeViews.Tile tile = peerTile(this, peer);
            options.put(tile.id, tile);
            if (draft.add(tile.id)) revealId = tile.id;
        }
        updateRows();
    }

    private static final class Row {
        static final int HELP = 0, HEADING = 1, TILE = 2, ADD_CHAT = 3, ADD_SPACE = 4;
        final String key;
        final int type;
        final HomeViews.Tile tile;
        final boolean selected;
        Row(String key, int type, HomeViews.Tile tile, boolean selected) {
            this.key = key; this.type = type; this.tile = tile; this.selected = selected;
        }
    }

    private final class RowsAdapter extends RecyclerListView.SelectionAdapter {
        @Override public int getItemCount() { return rows.size(); }
        @Override public long getItemId(int position) {
            String key = rows.get(position).key;
            Long id = rowIds.get(key);
            if (id == null) { id = (long) rowIds.size() + 1; rowIds.put(key, id); }
            return id;
        }
        @Override public int getItemViewType(int position) {
            int type = rows.get(position).type;
            return type == Row.HELP || type == Row.HEADING ? type : Row.TILE;
        }
        @Override public boolean isEnabled(RecyclerView.ViewHolder holder) { return holder.itemView instanceof ShortcutCell; }
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            View view;
            if (type == Row.TILE) view = new ShortcutCell(parent.getContext());
            else {
                TextView label = new TextView(parent.getContext());
                label.setTextSize(type == Row.HELP ? 13 : 14);
                label.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
                label.setPadding(dp(20), dp(type == Row.HELP ? 12 : 14), dp(20), dp(type == Row.HELP ? 10 : 10));
                if (type == Row.HEADING) label.setTypeface(AndroidUtilities.bold());
                label.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
                view = label;
            }
            return new RecyclerListView.Holder(view);
        }
        @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            Row row = rows.get(position);
            if (holder.itemView instanceof ShortcutCell) {
                ShortcutCell cell = (ShortcutCell) holder.itemView;
                cell.bind(row);
                cell.grip.setOnTouchListener((view, event) -> {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN && valid() && isSelectedRow(holder.getAdapterPosition())) {
                        drag.startDrag(holder);
                        return true;
                    }
                    return false;
                });
            } else {
                TextView label = (TextView) holder.itemView;
                label.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText2));
                label.setText(row.type == Row.HELP
                        ? text("Выберите ярлыки для «Обзора». Перетаскивайте выбранные карточки за ручку справа. Изменения применятся после сохранения.",
                               "Choose overview shortcuts. Drag selected cards by the handle on the right. Changes apply when you save.")
                        : "selected".equals(row.key) ? text("В «Обзоре»", "In Overview") : text("Другие ярлыки", "Other shortcuts"));
            }
        }
    }

    private final class ShortcutCell extends FrameLayout {
        final FrameLayout card;
        final BackupImageView avatar;
        final ImageView icon, grip;
        final TextView title, subtitle;
        final CheckBox2 check;

        ShortcutCell(Context context) {
            super(context);
            setLayoutParams(new RecyclerView.LayoutParams(-1, dp(72)));
            setPadding(dp(16), 0, dp(16), dp(8));
            card = new FrameLayout(context);
            addView(card, new FrameLayout.LayoutParams(-1, -1));
            avatar = new BackupImageView(context);
            avatar.getImageReceiver().setCurrentAccount(account);
            avatar.setRoundRadius(dp(20));
            FrameLayout.LayoutParams imagePosition = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.START | Gravity.CENTER_VERTICAL);
            imagePosition.setMarginStart(dp(12));
            card.addView(avatar, imagePosition);
            icon = new ImageView(context);
            icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            icon.setPadding(dp(8), dp(8), dp(8), dp(8));
            FrameLayout.LayoutParams iconPosition = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.START | Gravity.CENTER_VERTICAL);
            iconPosition.setMarginStart(dp(12));
            card.addView(icon, iconPosition);
            LinearLayout labels = new LinearLayout(context);
            labels.setOrientation(LinearLayout.VERTICAL);
            labels.setGravity(Gravity.CENTER_VERTICAL);
            FrameLayout.LayoutParams labelPosition = new FrameLayout.LayoutParams(-1, -1);
            labelPosition.setMarginStart(dp(64));
            labelPosition.setMarginEnd(dp(78));
            card.addView(labels, labelPosition);
            title = new TextView(context);
            title.setTextSize(15);
            title.setTypeface(AndroidUtilities.bold());
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            title.setGravity(Gravity.START);
            labels.addView(title, new LinearLayout.LayoutParams(-1, -2));
            subtitle = new TextView(context);
            subtitle.setTextSize(12);
            subtitle.setSingleLine(true);
            subtitle.setEllipsize(TextUtils.TruncateAt.END);
            subtitle.setGravity(Gravity.START);
            labels.addView(subtitle, new LinearLayout.LayoutParams(-1, -2));
            check = new CheckBox2(context, 21, getResourceProvider());
            check.setDrawUnchecked(true);
            check.setDrawBackgroundAsArc(0);
            check.setColor(Theme.key_checkbox, Theme.key_windowBackgroundWhiteGrayText2, Theme.key_checkboxCheck);
            check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams checkPosition = new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.END | Gravity.CENTER_VERTICAL);
            checkPosition.setMarginEnd(dp(46));
            card.addView(check, checkPosition);
            grip = new ImageView(context);
            grip.setImageResource(R.drawable.list_reorder);
            grip.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            grip.setPadding(dp(11), dp(11), dp(11), dp(11));
            grip.setContentDescription(text("Изменить порядок", "Reorder"));
            FrameLayout.LayoutParams gripPosition = new FrameLayout.LayoutParams(dp(44), -1, Gravity.END);
            card.addView(grip, gripPosition);
        }

        void bind(Row row) {
            card.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(16), getThemedColor(Theme.key_windowBackgroundWhite), getThemedColor(Theme.key_listSelector)));
            title.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
            subtitle.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteGrayText2));
            grip.setColorFilter(getThemedColor(Theme.key_windowBackgroundWhiteGrayText2), PorterDuff.Mode.MULTIPLY);
            boolean tile = row.type == Row.TILE;
            title.setText(tile ? row.tile.title : row.type == Row.ADD_CHAT ? text("Добавить чат", "Add chat") : text("Добавить сообщество", "Add community"));
            subtitle.setText(tile ? row.tile.subtitle : text("Выбрать в Telegram", "Choose in Telegram"));
            subtitle.setVisibility(TextUtils.isEmpty(subtitle.getText()) ? View.GONE : View.VISIBLE);
            check.setVisibility(tile ? View.VISIBLE : View.GONE);
            check.setChecked(row.selected, false);
            grip.setVisibility(tile && row.selected ? View.VISIBLE : View.INVISIBLE);
            TLObject peer = tile ? peerForTile(row.tile) : null;
            avatar.setVisibility(peer == null ? View.GONE : View.VISIBLE);
            icon.setVisibility(peer == null ? View.VISIBLE : View.GONE);
            if (peer != null) {
                AvatarDrawable placeholder = new AvatarDrawable(getResourceProvider());
                placeholder.setInfo(account, peer);
                avatar.setForUserOrChat(peer, placeholder);
            } else {
                avatar.clearImage();
                icon.setImageResource(tile ? featureIcon(row.tile.id) : R.drawable.msg_add);
                int accent = getThemedColor(Theme.key_windowBackgroundWhiteBlueText);
                icon.setColorFilter(accent, PorterDuff.Mode.MULTIPLY);
                icon.setBackground(Theme.createRoundRectDrawable(dp(12), (accent & 0x00ffffff) | 0x14000000));
            }
            setContentDescription(title.getText() + (tile ? row.selected ? text(", выбрано", ", selected") : text(", не выбрано", ", not selected") : ""));
        }
    }

    private TLObject peerForTile(HomeViews.Tile tile) {
        String identity = tile.artwork;
        if (identity == null || !identity.startsWith("peer:")) return null;
        try {
            long peer = Long.parseLong(identity.substring(5));
            if (DialogObject.isEncryptedDialog(peer)) {
                TLRPC.EncryptedChat encrypted = getMessagesController().getEncryptedChat(DialogObject.getEncryptedChatId(peer));
                return encrypted == null ? null : getMessagesController().getUser(encrypted.user_id);
            }
            return peer > 0 ? getMessagesController().getUser(peer) : getMessagesController().getChat(-peer);
        } catch (NumberFormatException ignored) { return null; }
    }

    private static int featureIcon(String id) {
        switch (id) {
            case "spaces": return R.drawable.msg_groups;
            case "saved": return R.drawable.msg_saved;
            case "assistant": return R.drawable.msg_bots;
            case "updates": return R.drawable.msg_send;
            case "profile": return R.drawable.msg_contacts;
            default: return R.drawable.msg_msgbubble;
        }
    }

    private static int dp(int value) { return AndroidUtilities.dp(value); }

    static HomeViews.Tile peerTile(BaseFragment owner, long peer) {
        String title, subtitle, icon = "peer:" + peer;
        if (DialogObject.isEncryptedDialog(peer)) {
            TLRPC.EncryptedChat encrypted = owner.getMessagesController().getEncryptedChat(DialogObject.getEncryptedChatId(peer));
            TLRPC.User user = encrypted == null ? null : owner.getMessagesController().getUser(encrypted.user_id);
            title = user == null ? text("Чат недоступен", "Chat unavailable") : UserObject.getUserName(user);
            subtitle = text("Секретный чат", "Secret chat");
            if (user != null) icon = "peer:" + user.id;
        } else if (peer > 0) {
            TLRPC.User user = owner.getMessagesController().getUser(peer);
            title = user == null ? text("Чат недоступен", "Chat unavailable") : UserObject.getUserName(user);
            subtitle = text("Чат", "Chat");
        } else {
            TLRPC.Chat chat = owner.getMessagesController().getChat(-peer);
            title = chat == null ? text("Чат недоступен", "Chat unavailable") : chat.title;
            subtitle = owner.getMessagesController().isCommunity(peer) ? text("Сообщество", "Community")
                    : ChatObject.isChannelAndNotMegaGroup(chat) ? text("Канал", "Channel") : text("Группа", "Group");
        }
        return new HomeViews.Tile("peer:" + peer, title, subtitle, icon);
    }

    private static String text(String ru, String en) { return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en; }
}
