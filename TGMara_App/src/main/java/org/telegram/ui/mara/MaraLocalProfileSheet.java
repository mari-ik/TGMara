package org.telegram.ui.mara;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.text.InputFilter;
import android.text.InputType;
import android.text.method.DigitsKeyListener;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.text.DateFormatSymbols;
import java.util.Calendar;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.UserCell;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.RecyclerListView;

final class MaraLocalProfileSheet {
    private MaraLocalProfileSheet() {}

    static void show(BaseFragment host) { show(host, host.getFragmentView()); }

    static void show(BaseFragment host, View anchor) {
        show(host, anchor, () -> MaraProfileActions.addStory(host));
    }

    static void show(BaseFragment host, View anchor, Runnable addStory) {
        show(host, anchor, addStory, true);
    }

    static void showForChats(BaseFragment host, View anchor) {
        show(host, anchor, () -> MaraProfileActions.addStory(host), false);
    }

    private static void show(BaseFragment host, View anchor, Runnable addStory, boolean management) {
        int account = host.getCurrentAccount();
        long userId = host.getUserConfig().getClientUserId();
        if (!valid(host, account, userId) || anchor == null || !anchor.isAttachedToWindow()) return;
        ItemOptions menu = ItemOptions.makeOptions(host, anchor).setMaxHeight(dp(320));
        if (addStory != null) {
            menu.add(R.drawable.msg_stories_add, LocaleController.getString(R.string.AddStory), () -> {
                if (valid(host, account, userId)) addStory.run();
            });
            menu.addGap();
        }
        List<MaraLocalProfiles.Profile> profiles = MaraLocalProfiles.profiles(account);
        profileChoice(host, menu, null, MaraLocalProfiles.isAll(account), () -> {
            if (valid(host, account, userId)) MaraLocalProfiles.activate(account, "");
        }, null);
        for (MaraLocalProfiles.Profile profile : profiles) {
            profileChoice(host, menu, profile, profile.id.equals(MaraLocalProfiles.activeId(account)), () -> {
                if (valid(host, account, userId)) MaraLocalProfiles.activate(account, profile.id);
            }, management ? () -> {
                if (!valid(host, account, userId)) return;
                host.showDialog(new AlertDialog.Builder(host.getParentActivity(), host.getResourceProvider())
                        .setTitle(profile.name)
                        .setItems(new CharSequence[]{text("Редактировать", "Edit"), text("Удалить", "Delete")}, (dialog, position) -> {
                            if (!valid(host, account, userId)) return;
                            if (position == 0) new Editor(host, profile).show();
                            else confirmDelete(host, profile, account, userId);
                        }).create());
            } : null);
        }
        if (management) {
            menu.add(R.drawable.msg_add, text("Создать подпрофиль", "Create subprofile"), () -> {
                if (valid(host, account, userId)) new Editor(host, null).show();
            });
            menu.add(R.drawable.msg_settings, text("Управление подпрофилями", "Manage subprofiles"), () -> {
                if (valid(host, account, userId)) MaraProfileActions.manageSubprofiles(host);
            });
        }
        menu.show();
    }

    static void create(BaseFragment host) {
        if (valid(host, host.getCurrentAccount(), host.getUserConfig().getClientUserId())) new Editor(host, null).show();
    }

    static void edit(BaseFragment host, String id) {
        if (!valid(host, host.getCurrentAccount(), host.getUserConfig().getClientUserId())) return;
        for (MaraLocalProfiles.Profile profile : MaraLocalProfiles.profiles(host.getCurrentAccount())) if (profile.id.equals(id)) {
            new Editor(host, profile).show();
            return;
        }
    }

    static void delete(BaseFragment host, String id) {
        int account = host.getCurrentAccount();
        long userId = host.getUserConfig().getClientUserId();
        if (!valid(host, account, userId)) return;
        for (MaraLocalProfiles.Profile profile : MaraLocalProfiles.profiles(account)) if (profile.id.equals(id)) {
            confirmDelete(host, profile, account, userId);
            return;
        }
    }

    private static void profileChoice(BaseFragment host, ItemOptions menu, MaraLocalProfiles.Profile profile,
                                      boolean selected, Runnable choose, Runnable manage) {
        Context context = host.getParentActivity();
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), 0, dp(14), 0);
        row.setBackground(Theme.getSelectorDrawable(false));
        BackupImageView avatar = profile == null ? MaraLocalProfileAvatars.main(host, 32) : MaraLocalProfileAvatars.profile(host, profile, 32);
        row.addView(avatar, new LinearLayout.LayoutParams(dp(32), dp(32)));
        TextView title = new TextView(context);
        title.setText(profile == null ? text("Основной", "Main") : profile.name);
        title.setTextSize(15);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTextColor(Theme.getColor(selected ? Theme.key_dialogTextLink : Theme.key_actionBarDefaultSubmenuItem, host.getResourceProvider()));
        LinearLayout.LayoutParams label = new LinearLayout.LayoutParams(0, -2, 1);
        label.setMarginStart(dp(10));
        row.addView(title, label);
        ImageView checked = new ImageView(context);
        checked.setImageResource(R.drawable.ic_ab_done);
        checked.setColorFilter(Theme.getColor(Theme.key_dialogTextLink, host.getResourceProvider()), PorterDuff.Mode.MULTIPLY);
        checked.setVisibility(selected ? View.VISIBLE : View.INVISIBLE);
        LinearLayout.LayoutParams check = new LinearLayout.LayoutParams(dp(18), dp(18));
        check.setMarginStart(dp(10));
        row.addView(checked, check);
        row.setOnClickListener(v -> { menu.dismiss(); choose.run(); });
        if (manage != null) row.setOnLongClickListener(v -> { menu.dismiss(); manage.run(); return true; });
        menu.addView(row, new LinearLayout.LayoutParams(dp(224), dp(48)));
    }

    private static void confirmDelete(BaseFragment host, MaraLocalProfiles.Profile profile, int account, long userId) {
        host.showDialog(new AlertDialog.Builder(host.getParentActivity(), host.getResourceProvider())
                .setTitle(text("Удалить подпрофиль?", "Delete subprofile?"))
                .setMessage(profile.name)
                .setPositiveButton(LocaleController.getString(R.string.Delete), (dialog, which) -> {
                    if (valid(host, account, userId)) {
                        MaraLocalProfiles.delete(account, profile.id);
                        MaraLocalProfileAvatars.deleteUnused(host, profile.avatarPath);
                    }
                }).setNegativeButton(LocaleController.getString(R.string.Cancel), null).create());
    }

    private static final class Peer {
        final long id;
        final TLObject object;
        final TLRPC.EncryptedChat secret;
        final String name, subtitle;
        Peer(long id, TLObject object, TLRPC.EncryptedChat secret, String name, String subtitle) {
            this.id = id; this.object = object; this.secret = secret; this.name = name; this.subtitle = subtitle;
        }
    }

    private static final class Editor {
        private final BaseFragment host;
        private final int account;
        private final long userId;
        private final String id, originalAvatar;
        private String name, avatarPath, startText, endText;
        private int color, quietMode, quietDays, quietStart, quietEnd;
        private final LinkedHashSet<String> imported = new LinkedHashSet<>();
        private final LinkedHashSet<Long> chats = new LinkedHashSet<>(), communities = new LinkedHashSet<>();
        private final ArrayList<Peer> filtered = new ArrayList<>();
        private EditTextBoldCursor nameField;
        private RecyclerListView list;
        private RecyclerListView.SelectionAdapter adapter;
        private FrameLayout avatarBox, results;
        private LinearLayout paletteRow, quietDetails, schedule;
        private TextView quietSummary;
        private EditTextBoldCursor startField, endField;
        private final TextView[] quietModes = new TextView[3], weekdays = new TextView[7];
        private AlertDialog dialog;
        private boolean saved, choosingPhoto, choosingPeers, quietExpanded;

        Editor(BaseFragment host, MaraLocalProfiles.Profile profile) {
            this.host = host;
            account = host.getCurrentAccount();
            userId = host.getUserConfig().getClientUserId();
            id = profile == null ? null : profile.id;
            name = profile == null ? "" : profile.name;
            color = profile == null || profile.color == 0 ? MaraLocalProfileAvatars.palette(host)[0] : profile.color;
            avatarPath = originalAvatar = profile == null ? "" : profile.avatarPath;
            quietMode = profile == null ? 0 : profile.quietMode;
            quietDays = profile == null ? 127 : profile.quietDays;
            quietStart = profile == null ? 22 * 60 : profile.quietStart;
            quietEnd = profile == null ? 8 * 60 : profile.quietEnd;
            startText = time(quietStart); endText = time(quietEnd);
            if (profile != null) { chats.addAll(profile.chatIds); communities.addAll(profile.spaceIds); }
        }

        void show() {
            if (!valid(host, account, userId)) return;
            Context context = host.getParentActivity();
            LinearLayout body = new LinearLayout(context);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(0, 0, 0, dp(4));
            LinearLayout identity = new LinearLayout(context);
            identity.setGravity(Gravity.CENTER_VERTICAL);
            identity.setPadding(dp(20), 0, dp(18), 0);
            avatarBox = new FrameLayout(context);
            avatarBox.setContentDescription(text("Выбрать фото", "Choose photo"));
            avatarBox.setOnClickListener(v -> choosePhoto());
            identity.addView(avatarBox, new LinearLayout.LayoutParams(dp(56), dp(56)));
            LinearLayout details = new LinearLayout(context);
            details.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams detailsPosition = new LinearLayout.LayoutParams(0, -2, 1);
            detailsPosition.setMarginStart(dp(12));
            identity.addView(details, detailsPosition);
            nameField = field(context, text("Название", "Name"));
            nameField.setPadding(dp(4), 0, dp(4), 0);
            nameField.setText(name);
            details.addView(nameField, new LinearLayout.LayoutParams(-1, dp(34)));
            paletteRow = new LinearLayout(context);
            paletteRow.setGravity(Gravity.CENTER_VERTICAL);
            details.addView(paletteRow, new LinearLayout.LayoutParams(-1, dp(26)));
            renderPalette();
            renderAvatar();
            nameField.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence value, int start, int before, int count) { }
                @Override public void afterTextChanged(Editable value) { name = value.toString(); if (TextUtils.isEmpty(avatarPath)) renderAvatar(); }
            });
            body.addView(identity, new LinearLayout.LayoutParams(-1, dp(66)));
            addQuiet(body, context);
            TextView selectChats = selectButton(context, text("Выбрать чаты", "Select chats"), () -> choosePeers(false));
            body.addView(selectChats, new LinearLayout.LayoutParams(-1, dp(36)));
            TextView selectCommunities = selectButton(context, text("Выбрать сообщества", "Select communities"), () -> choosePeers(true));
            body.addView(selectCommunities, new LinearLayout.LayoutParams(-1, dp(36)));
            results = new FrameLayout(context);
            list = new RecyclerListView(context);
            list.setLayoutManager(new LinearLayoutManager(context));
            list.setItemAnimator(null);
            list.setInstantClick(true);
            adapter = new RecyclerListView.SelectionAdapter() {
                @Override public boolean isEnabled(RecyclerView.ViewHolder holder) { return true; }
                @Override public int getItemCount() { return filtered.size(); }
                @Override public long getItemId(int position) { return filtered.get(position).id; }
                @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                    UserCell row = new UserCell(context, 0, 1, false, host.getResourceProvider());
                    row.avatarImageView.getImageReceiver().setCurrentAccount(account);
                    row.avatarImageView.setOnTouchListener((view, event) -> true);
                    return new RecyclerListView.Holder(row);
                }
                @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
                    Peer peer = filtered.get(position);
                    UserCell row = (UserCell) holder.itemView;
                    row.setCurrentId((int) peer.id);
                    row.setData(peer.object, peer.secret, peer.name, peer.subtitle, 0, false);
                    row.setChecked(true, false);
                    row.setTag(peer);
                }
            };
            adapter.setHasStableIds(true);
            list.setAdapter(adapter);
            list.setOnItemClickListener((view, position) -> {
                if (!usable() || !(view.getTag() instanceof Peer)) return;
                Peer peer = (Peer) view.getTag();
                LinkedHashSet<Long> selected = communities.contains(peer.id) ? communities : chats;
                selected.remove(peer.id);
                ((UserCell) view).setChecked(false, true);
                render(false);
            });
            results.addView(list, new FrameLayout.LayoutParams(-1, -1));
            body.addView(results, new LinearLayout.LayoutParams(-1, Math.min(dp(180), Math.round(AndroidUtilities.displaySize.y * .24f))));
            dialog = new AlertDialog.Builder(context, host.getResourceProvider())
                    .setTitle(id == null ? text("Новый подпрофиль", "New subprofile") : text("Подпрофиль", "Subprofile"))
                    .setView(body)
                    .setPositiveButton(LocaleController.getString(R.string.Save), null)
                    .setNegativeButton(LocaleController.getString(R.string.Cancel), null).create();
            if (host.showDialog(dialog, dismissed -> {
                AndroidUtilities.hideKeyboard(nameField);
                if (!choosingPhoto && !choosingPeers) discardImports(saved ? avatarPath : null);
            }) == null) return;
            choosingPhoto = false;
            View save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (save != null) save.setOnClickListener(v -> save());
            render(false);
        }

        private TextView selectButton(Context context, String title, Runnable select) {
            TextView button = new TextView(context);
            button.setText(title);
            button.setTextSize(14);
            button.setTextColor(color(Theme.key_dialogTextLink));
            button.setGravity(Gravity.CENTER_VERTICAL);
            button.setPadding(dp(22), 0, dp(22), 0);
            button.setBackground(Theme.getSelectorDrawable(false));
            button.setOnClickListener(v -> select.run());
            return button;
        }

        private void choosePeers(boolean community) {
            if (!usable()) return;
            captureFields();
            choosingPeers = true;
            dialog.dismiss();
            java.util.function.Consumer<List<Long>> apply = peers -> {
                if (!valid(host, account, userId)) return;
                LinkedHashSet<Long> target = community ? communities : chats;
                target.clear();
                for (Long peer : peers) if (peer != null && peer != 0 && (!community || peer < 0)) target.add(peer);
            };
            Runnable returned = () -> {
                choosingPeers = false;
                if (valid(host, account, userId)) show();
                else discardImports(null);
            };
            if (community) MaraPeerSelection.pickSpaces(host, communities, apply, returned);
            else MaraPeerSelection.pickChatsMultiple(host, chats, apply, returned);
        }

        private void renderAvatar() {
            if (avatarBox == null) return;
            avatarBox.removeAllViews();
            avatarBox.addView(MaraLocalProfileAvatars.draft(host, id, name, color, avatarPath, 56), new FrameLayout.LayoutParams(-1, -1));
            if (!TextUtils.isEmpty(avatarPath)) {
                ImageView remove = new ImageView(avatarBox.getContext());
                remove.setImageResource(R.drawable.msg_close);
                remove.setColorFilter(color(Theme.key_dialogTextBlack), PorterDuff.Mode.MULTIPLY);
                remove.setPadding(dp(3), dp(3), dp(3), dp(3));
                remove.setBackground(Theme.createRoundRectDrawable(dp(10), color(Theme.key_dialogBackground)));
                remove.setContentDescription(text("Убрать фото", "Remove photo"));
                remove.setOnClickListener(v -> { avatarPath = ""; renderAvatar(); });
                avatarBox.addView(remove, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.BOTTOM | Gravity.END));
            }
        }

        private void renderPalette() {
            paletteRow.removeAllViews();
            String[] names = {text("Синий", "Blue"), text("Голубой", "Cyan"), text("Зелёный", "Green"),
                    text("Оранжевый", "Orange"), text("Красный", "Red"), text("Розовый", "Pink"), text("Фиолетовый", "Violet")};
            int[] colors = MaraLocalProfileAvatars.palette(host);
            for (int i = 0; i < colors.length; i++) {
                final int value = colors[i];
                FrameLayout option = new FrameLayout(paletteRow.getContext());
                option.setBackground(Theme.createRoundRectDrawable(dp(11), color == value ? color(Theme.key_dialogTextBlack) : Color.TRANSPARENT));
                View dot = new View(paletteRow.getContext());
                dot.setBackground(Theme.createRoundRectDrawable(dp(9), value));
                option.addView(dot, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
                option.setContentDescription(names[i]);
                option.setOnClickListener(v -> { color = value; renderPalette(); renderAvatar(); });
                LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(dp(22), dp(22));
                position.setMarginEnd(dp(2));
                paletteRow.addView(option, position);
            }
        }

        private void choosePhoto() {
            if (!usable()) return;
            captureFields();
            choosingPhoto = true;
            dialog.dismiss();
            MaraLocalProfileAvatars.pick(host, path -> {
                if (!valid(host, account, userId)) {
                    MaraLocalProfileAvatars.discard(userId, path);
                    discardImports(null);
                    return;
                }
                if (path != null) { imported.add(path); avatarPath = path; }
                show();
            }, () -> discardImports(null));
        }

        private void discardImports(String keep) {
            for (String path : new ArrayList<>(imported)) if (!path.equals(keep)) {
                MaraLocalProfileAvatars.discard(userId, path);
                imported.remove(path);
            }
        }

        private void addQuiet(LinearLayout body, Context context) {
            quietSummary = new TextView(context);
            quietSummary.setTextSize(13);
            quietSummary.setTextColor(color(Theme.key_dialogTextGray2));
            quietSummary.setGravity(Gravity.CENTER_VERTICAL);
            quietSummary.setPadding(dp(22), 0, dp(22), 0);
            quietSummary.setOnClickListener(v -> { quietExpanded = !quietExpanded; renderQuiet(); });
            body.addView(quietSummary, new LinearLayout.LayoutParams(-1, dp(34)));
            quietDetails = new LinearLayout(context);
            quietDetails.setOrientation(LinearLayout.VERTICAL);
            quietDetails.setPadding(dp(18), 0, dp(18), dp(4));
            LinearLayout options = new LinearLayout(context);
            String[] labels = {text("Выкл", "Off"), text("Всегда", "Always"), text("По времени", "Schedule")};
            for (int i = 0; i < quietModes.length; i++) {
                final int value = i;
                TextView choice = quietModes[i] = chip(context, labels[i]);
                choice.setOnClickListener(v -> { quietMode = value; renderQuiet(); });
                options.addView(choice, new LinearLayout.LayoutParams(0, dp(32), 1));
            }
            quietDetails.addView(options, new LinearLayout.LayoutParams(-1, -2));
            schedule = new LinearLayout(context);
            schedule.setOrientation(LinearLayout.VERTICAL);
            LinearLayout days = new LinearLayout(context);
            String[] dayNames = new DateFormatSymbols(LocaleController.getInstance().getCurrentLocale()).getShortWeekdays();
            for (int i = 0; i < weekdays.length; i++) {
                final int bit = 1 << i;
                TextView day = weekdays[i] = chip(context, dayNames[(i + 1) % 7 + Calendar.SUNDAY]);
                day.setOnClickListener(v -> { quietDays ^= bit; renderQuiet(); });
                days.addView(day, new LinearLayout.LayoutParams(0, dp(30), 1));
            }
            schedule.addView(days, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout times = new LinearLayout(context);
            times.setGravity(Gravity.CENTER_VERTICAL);
            startField = timeField(context, startText);
            endField = timeField(context, endText);
            times.addView(startField, new LinearLayout.LayoutParams(0, dp(34), 1));
            TextView dash = chip(context, "–");
            times.addView(dash, new LinearLayout.LayoutParams(dp(24), dp(34)));
            times.addView(endField, new LinearLayout.LayoutParams(0, dp(34), 1));
            schedule.addView(times, new LinearLayout.LayoutParams(-1, -2));
            quietDetails.addView(schedule, new LinearLayout.LayoutParams(-1, -2));
            body.addView(quietDetails, new LinearLayout.LayoutParams(-1, -2));
            renderQuiet();
        }

        private TextView chip(Context context, String title) {
            TextView choice = new TextView(context);
            choice.setText(title);
            choice.setTextSize(12);
            choice.setGravity(Gravity.CENTER);
            choice.setTextColor(color(Theme.key_dialogTextGray2));
            return choice;
        }

        private EditTextBoldCursor timeField(Context context, String value) {
            EditTextBoldCursor field = field(context, "00:00");
            field.setGravity(Gravity.CENTER);
            field.setPadding(0, 0, 0, 0);
            field.setTextSize(14);
            field.setInputType(InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_TIME);
            field.setKeyListener(DigitsKeyListener.getInstance("0123456789:"));
            field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(5)});
            field.setText(value);
            return field;
        }

        private void renderQuiet() {
            String value = quietMode == 0 ? text("Выкл", "Off") : quietMode == 1 ? text("Всегда", "Always") : text("По времени", "Schedule");
            quietSummary.setText(text("Не беспокоить", "Quiet mode") + " · " + value + (quietExpanded ? "  ⌃" : "  ⌄"));
            quietDetails.setVisibility(quietExpanded ? View.VISIBLE : View.GONE);
            schedule.setVisibility(quietMode == 2 ? View.VISIBLE : View.GONE);
            for (int i = 0; i < quietModes.length; i++) styleChip(quietModes[i], quietMode == i);
            for (int i = 0; i < weekdays.length; i++) styleChip(weekdays[i], (quietDays & (1 << i)) != 0);
        }

        private void styleChip(TextView chip, boolean selected) {
            chip.setTextColor(color(selected ? Theme.key_dialogTextLink : Theme.key_dialogTextGray2));
            chip.setBackground(Theme.createRoundRectDrawable(dp(13), selected ? color(Theme.key_dialogSearchBackground) : Color.TRANSPARENT));
        }

        private void captureFields() {
            name = nameField.getText().toString();
            startText = startField.getText().toString();
            endText = endField.getText().toString();
        }

        private static String time(int minutes) { return String.format(Locale.ROOT, "%02d:%02d", minutes / 60, minutes % 60); }
        private static int minutes(String value) {
            String[] parts = value.trim().split(":", -1);
            if (parts.length != 2) return -1;
            try {
                int hour = Integer.parseInt(parts[0]), minute = Integer.parseInt(parts[1]);
                return hour >= 0 && hour <= 23 && minute >= 0 && minute <= 59 ? hour * 60 + minute : -1;
            } catch (NumberFormatException ignored) { return -1; }
        }

        private EditTextBoldCursor field(Context context, String hint) {
            EditTextBoldCursor field = new EditTextBoldCursor(context);
            field.setSingleLine(true);
            field.setTextSize(16);
            field.setTextColor(color(Theme.key_dialogTextBlack));
            field.setHintTextColor(color(Theme.key_dialogTextHint));
            field.setHint(hint);
            field.setPadding(dp(22), 0, dp(22), 0);
            field.setBackground(null);
            return field;
        }

        private boolean usable() { return !saved && valid(host, account, userId) && dialog != null && dialog.isShowing(); }
        private int color(int key) { return Theme.getColor(key, host.getResourceProvider()); }

        private Peer peer(long id, boolean community) {
            TLRPC.EncryptedChat secret = null;
            TLObject object;
            String subtitle;
            if (DialogObject.isEncryptedDialog(id)) {
                secret = host.getMessagesController().getEncryptedChat(DialogObject.getEncryptedChatId(id));
                object = secret == null ? null : host.getMessagesController().getUser(secret.user_id);
                subtitle = text("Секретный чат", "Secret chat");
            } else if (id > 0) {
                object = host.getMessagesController().getUser(id);
                subtitle = text("Чат", "Chat");
            } else {
                TLRPC.Chat chat = host.getMessagesController().getChat(-id);
                object = chat;
                subtitle = community ? text("Сообщество", "Community") : ChatObject.isChannelAndNotMegaGroup(chat)
                        ? text("Канал", "Channel") : text("Группа", "Group");
            }
            String title = object instanceof TLRPC.User ? UserObject.getUserName((TLRPC.User) object)
                    : object instanceof TLRPC.Chat ? ((TLRPC.Chat) object).title : text("Недоступный чат", "Unavailable chat");
            if (TextUtils.isEmpty(title)) title = text("Недоступный чат", "Unavailable chat");
            return new Peer(id, object, secret, title, subtitle);
        }

        private void render(boolean scrollTop) {
            if (adapter == null) return;
            filtered.clear();
            LinkedHashSet<Long> selected = new LinkedHashSet<>(chats);
            selected.addAll(communities);
            for (long peer : selected) filtered.add(peer(peer, communities.contains(peer)));
            adapter.notifyDataSetChanged();
            results.setVisibility(filtered.isEmpty() ? View.GONE : View.VISIBLE);
            ViewGroup.LayoutParams height = results.getLayoutParams();
            int wanted = Math.min(dp(180), dp(58) * filtered.size());
            if (height.height != wanted) { height.height = wanted; results.setLayoutParams(height); }
            if (scrollTop) list.scrollToPosition(0);
        }

        private void save() {
            if (!usable()) return;
            captureFields();
            String title = nameField.getText().toString().trim();
            if (title.isEmpty()) { nameField.setError(text("Введите название", "Enter a name")); return; }
            if (quietMode == 2) {
                if (quietDays == 0) { quietExpanded = true; renderQuiet(); quietSummary.setError(text("Выберите дни", "Choose days")); return; }
                int start = minutes(startText), end = minutes(endText);
                if (start < 0 || end < 0) {
                    quietExpanded = true; renderQuiet();
                    (start < 0 ? startField : endField).setError(text("Формат 00:00–23:59", "Use 00:00–23:59"));
                    return;
                }
                quietStart = start; quietEnd = end;
            }
            if (id != null) {
                boolean exists = false;
                for (MaraLocalProfiles.Profile profile : MaraLocalProfiles.profiles(account)) if (id.equals(profile.id)) exists = true;
                if (!exists) { dialog.dismiss(); return; }
            }
            MaraLocalProfiles.Profile result = MaraLocalProfiles.save(account, id, title, chats, communities,
                    color, avatarPath, quietMode, quietDays, quietStart, quietEnd);
            if (result == null) return;
            saved = true;
            if (id == null) MaraLocalProfiles.activate(account, result.id);
            if (!TextUtils.equals(originalAvatar, avatarPath)) MaraLocalProfileAvatars.deleteUnused(host, originalAvatar);
            dialog.dismiss();
        }
    }

    private static boolean valid(BaseFragment host, int account, long userId) {
        return userId != 0 && !host.isFinished && host.getParentActivity() != null
                && host.getCurrentAccount() == account && host.getUserConfig().getClientUserId() == userId;
    }

    private static int dp(int value) { return AndroidUtilities.dp(value); }
    private static String text(String ru, String en) { return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en; }
}
