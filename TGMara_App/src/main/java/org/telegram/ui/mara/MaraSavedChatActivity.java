package org.telegram.ui.mara;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.view.View;

import org.telegram.messenger.R;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.MediaActivity;
import org.telegram.ui.Components.SharedMediaLayout;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble.VisibleReaction;

public final class MaraSavedChatActivity extends ChatActivity {
    private static final int FOLDERS = 0x4d5301;
    private final VisibleReaction initialTag;
    private final long ownerUserId;
    private boolean tagApplied;
    private boolean focusComposer;

    private MaraSavedChatActivity(Bundle args, TLRPC.Reaction tag) {
        super(args);
        ownerUserId = args.getLong("user_id");
        initialTag = tag == null ? null : VisibleReaction.fromTL(tag);
    }

    public static BaseFragment entry(int account) {
        long userId = userId(account);
        if (!session(account, userId)) return null;
        String view = preferences(userId).getString("last_view", "folders");
        if ("messages".equals(view)) return create(account);
        if ("chats".equals(view) && chatsAvailable(account)) return new SavedChatsActivity(account, userId);
        MaraSavedLibraryActivity folders = new MaraSavedLibraryActivity();
        folders.setCurrentAccount(account);
        return folders;
    }

    public static void rememberView(int account, String view) {
        long userId = userId(account);
        if (!session(account, userId) || !("folders".equals(view) || "messages".equals(view) || "chats".equals(view))) return;
        if ("chats".equals(view) && !chatsAvailable(account)) view = "folders";
        preferences(userId).edit().putString("last_view", view).apply();
    }

    public static void showViewMenu(BaseFragment owner, View anchor) {
        if (owner == null || anchor == null || !anchor.isAttachedToWindow()) return;
        int account = owner.getCurrentAccount();
        long userId = userId(account);
        if (!valid(owner, account, userId)) return;
        String view = owner instanceof MaraSavedLibraryActivity || owner instanceof MaraSavedResultsActivity ? "folders"
                : owner instanceof MaraSavedChatActivity ? "messages"
                : owner instanceof SavedChatsActivity ? "chats"
                : preferences(userId).getString("last_view", "folders");
        ItemOptions menu = ItemOptions.makeOptions(owner, anchor);
        menu.addChecked("folders".equals(view), R.drawable.msg_folders,
                MaraSaveMessageController.label("По папкам", "Folders"), () -> selectView(owner, account, userId, "folders"));
        menu.addChecked("messages".equals(view), R.drawable.msg_saved,
                MaraSaveMessageController.label("Все сообщения", "All messages"), () -> selectView(owner, account, userId, "messages"));
        if (chatsAvailable(account)) menu.addChecked("chats".equals(view), R.drawable.msg_topics,
                MaraSaveMessageController.label("По чатам", "Chats"), () -> selectView(owner, account, userId, "chats"));
        menu.show();
    }

    private static void selectView(BaseFragment owner, int account, long userId, String view) {
        if (!valid(owner, account, userId)) return;
        if ("folders".equals(view)) {
            rememberView(account, view);
            if (owner instanceof MaraSavedLibraryActivity) return;
            openFolders(owner);
        } else if ("messages".equals(view)) {
            rememberView(account, view);
            if (owner instanceof MaraSavedChatActivity) {
                ((MaraSavedChatActivity) owner).returnToMessages();
                return;
            }
            if (owner instanceof MaraSavedLibraryActivity) {
                ((MaraSavedLibraryActivity) owner).openMessagesView();
                return;
            }
            if (owner instanceof MaraSavedResultsActivity) {
                ((MaraSavedResultsActivity) owner).openMessagesView();
                return;
            }
            MaraSavedChatActivity previous = previousSavedChat(owner);
            if (previous != null) {
                previous.returnToMessages();
                owner.finishFragment();
            } else owner.presentFragment(create(account), replacesModePage(owner));
        } else if (chatsAvailable(account)) {
            rememberView(account, view);
            if (owner instanceof SavedChatsActivity) return;
            owner.presentFragment(new SavedChatsActivity(account, userId), replacesModePage(owner));
        }
    }

    private static void openFolders(BaseFragment owner) {
        BaseFragment prior = owner.getFragmentForAlert(0);
        if (!(owner instanceof MaraSavedChatActivity) && prior instanceof MaraSavedLibraryActivity
                && prior.getCurrentAccount() == owner.getCurrentAccount() && ((MaraSavedLibraryActivity) prior).isAvailable()) {
            owner.finishFragment();
            return;
        }
        MaraSavedChatActivity previous = owner instanceof MaraSavedChatActivity
                ? (MaraSavedChatActivity) owner : previousSavedChat(owner);
        MaraSavedLibraryActivity folders = new MaraSavedLibraryActivity(previous == null ? null : previous::returnToMessages);
        folders.setCurrentAccount(owner.getCurrentAccount());
        owner.presentFragment(folders, replacesModePage(owner));
    }

    private static boolean replacesModePage(BaseFragment owner) {
        return owner instanceof MaraSavedLibraryActivity || owner instanceof MaraSavedResultsActivity || owner instanceof MediaActivity;
    }

    private static MaraSavedChatActivity previousSavedChat(BaseFragment owner) {
        BaseFragment previous = owner.getFragmentForAlert(0);
        if (!(previous instanceof MaraSavedChatActivity) || previous == owner) return null;
        MaraSavedChatActivity chat = (MaraSavedChatActivity) previous;
        return chat.getCurrentAccount() == owner.getCurrentAccount() && session(chat.currentAccount, chat.ownerUserId) && !chat.isFinished ? chat : null;
    }

    private void returnToMessages() {
        if (!session(currentAccount, ownerUserId) || isFinished) return;
        clearSearch();
        if (getActionBar() != null) getActionBar().closeSearchField();
        rememberView(currentAccount, "messages");
    }

    private static long userId(int account) {
        return UserConfig.isValidAccount(account) ? UserConfig.getInstance(account).getClientUserId() : 0;
    }

    private static boolean session(int account, long userId) {
        return userId != 0 && account == UserConfig.selectedAccount && userId(account) == userId;
    }

    private static boolean valid(BaseFragment owner, int account, long userId) {
        return owner != null && !owner.isFinished && owner.getParentActivity() != null
                && owner.getCurrentAccount() == account && session(account, userId)
                && (!(owner instanceof MaraSavedChatActivity) || ((MaraSavedChatActivity) owner).ownerUserId == userId)
                && (!(owner instanceof SavedChatsActivity) || ((SavedChatsActivity) owner).ownerUserId == userId);
    }

    private static boolean chatsAvailable(int account) {
        return UserConfig.isValidAccount(account)
                && !MessagesController.getInstance(account).getSavedMessagesController().unsupported
                && MessagesController.getInstance(account).getSavedMessagesController().hasDialogs();
    }

    private static SharedPreferences preferences(long userId) {
        return ApplicationLoader.applicationContext.getSharedPreferences("mara_saved_view_" + userId, Context.MODE_PRIVATE);
    }

    public static MaraSavedChatActivity create(int account) {
        return create(account, null);
    }

    static MaraSavedChatActivity create(int account, TLRPC.Reaction tag) {
        Bundle args = new Bundle();
        args.putLong("user_id", UserConfig.getInstance(account).getClientUserId());
        MaraSavedChatActivity chat = new MaraSavedChatActivity(args, tag);
        chat.setCurrentAccount(account);
        return chat;
    }

    public static void open(BaseFragment owner) {
        if (owner == null || owner.isFinished || owner.getParentActivity() == null) return;
        BaseFragment page = entry(owner.getCurrentAccount());
        if (page != null) owner.presentFragment(page);
    }

    static void openFirstNote(BaseFragment owner) {
        if (owner == null || owner.isFinished || owner.getParentActivity() == null) return;
        MaraSavedChatActivity chat = create(owner.getCurrentAccount());
        chat.focusComposer = true;
        owner.presentFragment(chat);
    }

    @Override public View createView(Context context) {
        View view = super.createView(context);
        if (getActionBar() != null) {
            ActionBarMenuItem button = getActionBar().createMenu().getItem(FOLDERS);
            String description = MaraSaveMessageController.label("Вид избранного: сообщения", "Saved view: messages");
            if (button == null) button = getActionBar().createMenu().addItemWithWidth(FOLDERS,
                    R.drawable.msg_folders, AndroidUtilities.dp(40), description);
            button.setContentDescription(description);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) button.setTooltipText(description);
            button.setOnClickListener(clicked -> showViewMenu(this, clicked));
        }
        return view;
    }

    @Override public boolean onFragmentCreate() {
        return session(currentAccount, ownerUserId) && super.onFragmentCreate();
    }

    @Override public void onResume() {
        super.onResume();
        if (session(currentAccount, ownerUserId)) rememberView(currentAccount, "messages");
    }

    private static final class SavedChatsActivity extends MediaActivity {
        private final long ownerUserId;

        SavedChatsActivity(int account, long userId) {
            super(chatsArguments(userId), null);
            ownerUserId = userId;
            setCurrentAccount(account);
        }

        private static Bundle chatsArguments(long userId) {
            Bundle args = new Bundle();
            args.putLong("dialog_id", userId);
            args.putInt("type", MediaActivity.TYPE_MEDIA);
            args.putInt("start_from", SharedMediaLayout.TAB_SAVED_DIALOGS);
            return args;
        }

        @Override public boolean onFragmentCreate() {
            return session(currentAccount, ownerUserId) && chatsAvailable(currentAccount) && super.onFragmentCreate();
        }

        @Override public View createView(Context context) {
            View view = super.createView(context);
            if (getSimpleActionBar() != null) {
                ActionBarMenuItem button = getSimpleActionBar().createMenu().addItem(FOLDERS, R.drawable.msg_folders);
                button.setContentDescription(MaraSaveMessageController.label("Вид избранного: чаты", "Saved view: chats"));
                button.setOnClickListener(clicked -> showViewMenu(this, clicked));
            }
            return view;
        }

        @Override public void onResume() {
            super.onResume();
            if (session(currentAccount, ownerUserId)) rememberView(currentAccount, "chats");
        }
    }

    @Override public void onTransitionAnimationEnd(boolean open, boolean backward) {
        super.onTransitionAnimationEnd(open, backward);
        if (!session(currentAccount, ownerUserId)) return;
        if (open && !backward && !tagApplied && initialTag != null) {
            tagApplied = true;
            openMaraSavedTag(initialTag);
        }
        if (open && !backward && focusComposer && getChatActivityEnterView() != null
                && getChatActivityEnterView().getEditField() != null) {
            focusComposer = false;
            getChatActivityEnterView().getEditField().requestFocus();
            AndroidUtilities.showKeyboard(getChatActivityEnterView().getEditField());
        }
    }
}
