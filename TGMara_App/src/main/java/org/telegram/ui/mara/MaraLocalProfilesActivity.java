package org.telegram.ui.mara;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.Rect;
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
import java.util.HashMap;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.UserCell;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

public final class MaraLocalProfilesActivity extends BaseFragment {
    private final ArrayList<MaraLocalProfiles.Profile> profiles = new ArrayList<>();
    private final HashMap<String, Long> rowIds = new HashMap<>();
    private final Runnable changed = this::refresh;
    private RecyclerListView list;
    private ProfilesAdapter adapter;
    private int account;
    private long userId;

    @Override public boolean onFragmentCreate() {
        if (!super.onFragmentCreate()) return false;
        account = currentAccount;
        userId = getUserConfig().getClientUserId();
        if (userId == 0) return false;
        MaraLocalProfiles.addListener(account, changed);
        return true;
    }

    @Override public View createView(Context context) {
        actionBar.setTitle(text("Управление подпрофилями", "Manage subprofiles"));
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        ThemeBind.backgroundColor(actionBar, Theme.key_windowBackgroundWhite, getResourceProvider());
        ThemeBind.actionBarTitleColor(actionBar, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        ThemeBind.actionBarItemsColor(actionBar, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider(), false);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) { if (id == -1) finishFragment(); }
        });
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        ThemeBind.backgroundColor(root, Theme.key_windowBackgroundGray, getResourceProvider());
        list = new RecyclerListView(context);
        list.setLayoutManager(new LinearLayoutManager(context));
        list.setPadding(dp(16), dp(12), dp(16), dp(8));
        list.setItemAnimator(null);
        list.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override public void getItemOffsets(Rect offsets, View view, RecyclerView parent, RecyclerView.State state) { offsets.bottom = dp(8); }
        });
        adapter = new ProfilesAdapter();
        adapter.setHasStableIds(true);
        list.setAdapter(adapter);
        list.setOnItemClickListener((view, position) -> {
            if (!valid()) return;
            if (position >= 0 && position < profiles.size()) MaraProfileActions.editSubprofile(this, profiles.get(position).id);
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        ButtonWithCounterView create = new ButtonWithCounterView(context, getResourceProvider());
        create.setText(text("Создать подпрофиль", "Create subprofile"), false);
        create.setOnClickListener(view -> { if (valid()) MaraProfileActions.createSubprofile(this); });
        LinearLayout.LayoutParams position = new LinearLayout.LayoutParams(-1, dp(48));
        position.setMargins(dp(16), dp(10), dp(16), dp(12));
        root.addView(create, 0, position);
        fragmentView = root;
        refresh();
        return root;
    }

    private boolean valid() {
        return !isFinished && currentAccount == account && userId != 0 && getUserConfig().getClientUserId() == userId;
    }

    private void refresh() {
        if (!valid() || adapter == null) return;
        if (list.isComputingLayout()) { list.post(this::refresh); return; }
        profiles.clear();
        profiles.addAll(MaraLocalProfiles.profiles(account));
        adapter.notifyDataSetChanged();
    }

    private void edit(MaraLocalProfiles.Profile profile) {
        if (!valid()) return;
        MaraProfileActions.editSubprofile(this, profile.id);
    }

    @Override public void onResume() {
        super.onResume();
        if (!valid()) { finishFragment(); return; }
        refresh();
        MaraLocalProfileAvatars.resume(this);
    }

    @Override public void onPause() {
        MaraLocalProfileAvatars.pause(this);
        super.onPause();
    }

    @Override public void onFragmentDestroy() {
        MaraLocalProfileAvatars.cancel(this);
        MaraLocalProfiles.removeListener(account, changed);
        super.onFragmentDestroy();
    }

    @Override public void onThemeColorsChanged() {
        super.onThemeColorsChanged();
        refresh();
    }

    private final class ProfilesAdapter extends RecyclerListView.SelectionAdapter {
        @Override public boolean isEnabled(RecyclerView.ViewHolder holder) { return true; }
        @Override public int getItemCount() { return profiles.size(); }
        @Override public long getItemId(int position) {
            String id = profiles.get(position).id;
            Long value = rowIds.get(id);
            if (value == null) { value = (long) rowIds.size() + 2; rowIds.put(id, value); }
            return value;
        }
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            return new RecyclerListView.Holder(new ProfileRow(parent.getContext()));
        }
        @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            ((ProfileRow) holder.itemView).bind(profiles.get(position));
        }
    }

    private final class ProfileRow extends FrameLayout {
        final UserCell peer;
        final FrameLayout avatar;
        final TextView edit;
        final ImageView more;
        final View color;

        ProfileRow(Context context) {
            super(context);
            setLayoutParams(new RecyclerView.LayoutParams(-1, dp(64)));
            peer = new UserCell(context, 0, 0, false, getResourceProvider());
            peer.avatarImageView.setVisibility(View.INVISIBLE);
            FrameLayout.LayoutParams peerPosition = new FrameLayout.LayoutParams(-1, dp(58), Gravity.CENTER_VERTICAL);
            peerPosition.setMarginEnd(dp(154));
            addView(peer, peerPosition);
            avatar = new FrameLayout(context);
            FrameLayout.LayoutParams avatarPosition = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.START | Gravity.CENTER_VERTICAL);
            avatarPosition.setMarginStart(dp(10));
            addView(avatar, avatarPosition);
            color = new View(context);
            FrameLayout.LayoutParams colorPosition = new FrameLayout.LayoutParams(dp(8), dp(8), Gravity.END | Gravity.CENTER_VERTICAL);
            colorPosition.setMarginEnd(dp(142));
            addView(color, colorPosition);
            edit = new TextView(context);
            edit.setText(text("Редактировать", "Edit"));
            edit.setTextSize(12);
            edit.setGravity(Gravity.CENTER);
            edit.setSingleLine(true);
            edit.setTypeface(AndroidUtilities.bold());
            FrameLayout.LayoutParams editPosition = new FrameLayout.LayoutParams(dp(96), dp(44), Gravity.END | Gravity.CENTER_VERTICAL);
            editPosition.setMarginEnd(dp(36));
            addView(edit, editPosition);
            more = new ImageView(context);
            more.setImageResource(R.drawable.ic_ab_other);
            more.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            more.setPadding(dp(10), dp(10), dp(10), dp(10));
            more.setContentDescription(text("Действия", "Actions"));
            addView(more, new FrameLayout.LayoutParams(dp(36), dp(44), Gravity.END | Gravity.CENTER_VERTICAL));
        }

        void bind(MaraLocalProfiles.Profile profile) {
            setBackground(Theme.createRoundRectDrawable(dp(16), getThemedColor(Theme.key_windowBackgroundWhite)));
            String subtitle = text("Чаты: ", "Chats: ") + profile.chatIds.size() + " · " + text("Сообщества: ", "Communities: ") + profile.spaceIds.size();
            peer.setData(null, profile.name, subtitle, 0, false);
            peer.avatarImageView.setVisibility(View.INVISIBLE);
            avatar.removeAllViews();
            avatar.addView(MaraLocalProfileAvatars.profile(MaraLocalProfilesActivity.this, profile, 40), new FrameLayout.LayoutParams(-1, -1));
            color.setBackground(Theme.createRoundRectDrawable(dp(4), profile.color));
            edit.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlueText));
            edit.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(12), android.graphics.Color.TRANSPARENT, getThemedColor(Theme.key_listSelector)));
            edit.setOnClickListener(view -> MaraLocalProfilesActivity.this.edit(profile));
            more.setColorFilter(getThemedColor(Theme.key_windowBackgroundWhiteGrayIcon), PorterDuff.Mode.MULTIPLY);
            more.setOnClickListener(view -> {
                if (!valid()) return;
                ItemOptions.makeOptions(MaraLocalProfilesActivity.this, more)
                        .add(R.drawable.msg_edit, text("Редактировать", "Edit"), () -> MaraLocalProfilesActivity.this.edit(profile))
                        .add(R.drawable.msg_delete, text("Удалить", "Delete"), () -> MaraLocalProfileSheet.delete(MaraLocalProfilesActivity.this, profile.id))
                        .show();
            });
        }
    }

    private static int dp(int value) { return AndroidUtilities.dp(value); }
    private static String text(String ru, String en) { return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en; }
}
