package org.telegram.ui.mara;

import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import android.view.ViewGroup;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.function.LongConsumer;
import java.util.function.Consumer;
import java.util.function.LongPredicate;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_communities;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.Cells.DialogCell;
import org.telegram.ui.Components.FragmentSearchField;
import org.telegram.ui.Components.FilterTabsView;

public final class MaraDialogsActivity extends DialogsActivity {
    Runnable openSpaces;
    LongConsumer openCommunity;
    private final boolean mainTab;
    private ActionBarMenuItem sectionItem;
    private long profileOwnerId;
    private final Consumer<View> profileChooser = anchor -> {
        if (canUseProfileSelector()) MaraLocalProfileSheet.showForChats(this, anchor);
    };
    private final Runnable expandProfileStories = () -> {
        if (canUseProfileSelector()) scrollToTop(true, true);
    };
    private boolean spacesMode;
    private String spaceQuery = "";
    private int chatFolderId;
    private boolean communitiesLoading, communitiesLoaded;
    private long communitiesAttempt;
    private MaraLocalProfiles.Profile projectionProfile;
    private MaraLocalProfiles.Profile selectedProfileForReset;
    private long projectionUserId;
    private ArrayList<TLRPC.Dialog> communityCatalog;
    private final HashMap<Long, Projection> projections = new HashMap<>();
    private final HashMap<MessagesController.DialogFilter, Integer> projectionCounters = new HashMap<>();
    private final HashMap<MessagesController.DialogFilter, Boolean> projectionFolderPresence = new HashMap<>();

    private static final class Projection {
        final ArrayList<TLRPC.Dialog> source, result;
        final int sourceSize, dictionarySize;
        Projection(ArrayList<TLRPC.Dialog> source, ArrayList<TLRPC.Dialog> result, int dictionarySize) {
            this.source = source;
            this.result = result;
            sourceSize = source == null ? 0 : source.size();
            this.dictionarySize = dictionarySize;
        }
    }
    private final HashSet<Long> storyCommunities = new HashSet<>();
    private final HashMap<Long, Long> linkedStoryCommunities = new HashMap<>();
    private final LongPredicate communityStoryPublisher = this::allowsCommunityStoryPublisher;
    private final Runnable localProfileChanged = () -> {
        if (isFinished) return;
        MaraLocalProfiles.Profile profile = MaraLocalProfiles.activeProfile(currentAccount);
        boolean reset = selectedProfileForReset == null ? profile != null : profile == null
                || !selectedProfileForReset.id.equals(profile.id) || !selectedProfileForReset.chatIds.equals(profile.chatIds)
                || !selectedProfileForReset.spaceIds.equals(profile.spaceIds);
        selectedProfileForReset = profile;
        if (spacesMode && !MaraLocalProfiles.hasSpaceScope(currentAccount)) {
            if (openSpaces != null) openSpaces.run();
            else showSpaces(false);
        }
        clearProjection();
        invalidateLocalDialogsFilter(reset);
        if (!isPaused()) rebuildLocalDialogFilterTabs();
        View view = getFragmentView();
        if (view != null) view.post(() -> {
            if (!isFinished) updateSectionControl(view.getContext());
        });
    };

    public MaraDialogsActivity(Bundle args) {
        super(args);
        mainTab = args != null && args.getBoolean("hasMainTabs", false) && !args.getBoolean("onlySelect", false);
    }

    @Override public boolean onFragmentCreate() {
        if (!super.onFragmentCreate()) return false;
        profileOwnerId = getUserConfig().getClientUserId();
        selectedProfileForReset = MaraLocalProfiles.activeProfile(currentAccount);
        if (mainTab) MaraLocalProfiles.addListener(currentAccount, localProfileChanged);
        if (mainTab) requestCommunities(false);
        return true;
    }

    boolean isSpacesMode() { return spacesMode; }

    void showSpaces(boolean selected) {
        selected &= MaraLocalProfiles.hasSpaceScope(currentAccount);
        if (spacesMode == selected) return;
        if (getFragmentView() != null && actionBar != null) actionBar.closeSearchField();
        if (selected) {
            chatFolderId = currentFolderId(getFragmentView());
        }
        spacesMode = selected;
        spaceQuery = "";
        clearProjection();
        if (selected) requestCommunities(true);
        if (getFragmentView() != null) {
            updateSectionControl(getFragmentView().getContext());
            scrollToFolder(selected ? 0 : chatFolderId);
        }
        invalidateLocalDialogsFilter(true);
    }

    private void clearProjection() {
        projections.clear();
        projectionCounters.clear();
        projectionFolderPresence.clear();
        communityCatalog = null;
    }

    private void observeProjection() {
        MaraLocalProfiles.Profile profile = MaraLocalProfiles.activeProfile(currentAccount);
        long userId = getUserConfig().getClientUserId();
        if (projectionProfile != profile || projectionUserId != userId) {
            clearProjection();
            projectionProfile = profile;
            projectionUserId = userId;
        }
    }

    private void requestCommunities(boolean force) {
        long userId = getUserConfig().getClientUserId();
        if (!mainTab || isFinished || userId == 0 || userId != profileOwnerId || communitiesLoading) return;
        long now = SystemClock.elapsedRealtime();
        if (!force && (communitiesLoaded || communitiesAttempt != 0 && now - communitiesAttempt < 5000)) return;
        communitiesAttempt = now;
        communitiesLoading = true;
        getMessagesController().fetchJoinedCommunities(chats -> {
            if (isFinished || getUserConfig().getClientUserId() != userId) return;
            communitiesLoading = false;
            if (chats != null) communitiesLoaded = true;
            clearProjection();
            invalidateLocalDialogsFilter();
            if (!isPaused()) updateStoryScope();
        }, classGuid);
    }

    @Override public boolean isLocalDialogsProjection() {
        return mainTab && (spacesMode || !MaraLocalProfiles.isAll(currentAccount));
    }

    @Override protected boolean shouldLoadDialogsForList() { return !mainTab || !spacesMode; }

    @Override public ArrayList<TLRPC.Dialog> getDialogsArray(int account, int type, int folder, boolean frozen) {
        ArrayList<TLRPC.Dialog> original = super.getDialogsArray(account, type, folder, frozen);
        if (!mainTab || account != currentAccount) return original;
        observeProjection();
        if (frozen && hasFrozenDialogsSnapshot()) return original;
        if (!isLocalDialogsProjection()) return original;
        long key = ((long) type << 32) ^ (folder & 0xffffffffL);
        int dictionarySize = getMessagesController().dialogs_dict.size();
        Projection cached = projections.get(key);
        if (!frozen && cached != null && cached.source == original
                && cached.sourceSize == (original == null ? 0 : original.size()) && cached.dictionarySize == dictionarySize) return cached.result;
        ArrayList<TLRPC.Dialog> result = spacesMode && folder == 0
                ? communityDialogs(type, true) : profileDialogs(original, type, folder, frozen);
        if (!frozen) {
            if (projections.size() >= 12) projections.clear();
            projections.put(key, new Projection(original, result, dictionarySize));
        }
        return result;
    }

    private ArrayList<TLRPC.Dialog> communityCatalog() {
        if (communityCatalog != null) return communityCatalog;
        LinkedHashMap<Long, TLRPC.Chat> communities = new LinkedHashMap<>();
        for (TLRPC.Chat joined : getMessagesController().getJoinedCommunities()) {
            TLRPC.Chat chat = getMessagesController().getChat(joined.id);
            if (chat != null) communities.put(chat.id, chat);
        }
        if (!communitiesLoaded) for (TLRPC.Chat chat : getMessagesController().getChats().values()) {
            if (ChatObject.isCommunity(chat) && !ChatObject.isNotInChat(chat)) communities.put(chat.id, chat);
        }
        ArrayList<TLRPC.Dialog> result = new ArrayList<>();
        for (TLRPC.Chat chat : communities.values()) {
            if (!ChatObject.isCommunity(chat) || ChatObject.isNotInChat(chat)) continue;
            TLRPC.Dialog dialog = getMessagesController().dialogs_dict.get(-chat.id);
            if (dialog == null) {
                TLRPC.TL_dialogCommunity joined = new TLRPC.TL_dialogCommunity();
                joined.community_id = chat.id;
                joined.notify_settings = new TLRPC.TL_peerNotifySettings();
                DialogObject.initDialog(joined);
                dialog = joined;
            }
            result.add(dialog);
        }
        return communityCatalog = result;
    }

    private ArrayList<TLRPC.Dialog> communityDialogs(int type, boolean search) {
        MessagesController.DialogFilter filter = type == DIALOGS_TYPE_FOLDER1 || type == DIALOGS_TYPE_FOLDER2
                ? getMessagesController().selectedDialogFilter[type == DIALOGS_TYPE_FOLDER1 ? 0 : 1] : null;
        String query = spaceQuery.toLowerCase(Locale.ROOT);
        ArrayList<TLRPC.Dialog> result = new ArrayList<>();
        for (TLRPC.Dialog dialog : communityCatalog()) {
            TLRPC.Chat chat = getMessagesController().getChat(-dialog.id);
            if (chat == null || ChatObject.isNotInChat(chat) || !MaraLocalProfiles.allowsSpace(currentAccount, dialog.id)) continue;
            if (filter != null && !includesFilter(filter, dialog)) continue;
            if (type == DIALOGS_TYPE_DEFAULT && isDialogsTypeUnreadOnly(type) && !getMessagesController().isDialogUnreadForList(dialog)
                    && !getMessagesController().isDialogKeptForUnreadList(dialog)) continue;
            String title = chat.title == null ? "" : chat.title;
            String username = chat.username == null ? "" : chat.username;
            if (!search || query.isEmpty() || (title + " " + username).toLowerCase(Locale.ROOT).contains(query)) result.add(dialog);
        }
        return result;
    }

    private ArrayList<TLRPC.Dialog> profileDialogs(ArrayList<TLRPC.Dialog> source, int type, int folderId, boolean frozen) {
        if (source == null || MaraLocalProfiles.isAll(currentAccount)) return source;
        LinkedHashMap<Long, TLRPC.Dialog> dialogs = new LinkedHashMap<>();
        for (TLRPC.Dialog dialog : source) {
            if (dialog instanceof TLRPC.TL_dialogFolder) {
                TLRPC.TL_dialogFolder folder = (TLRPC.TL_dialogFolder) dialog;
                if (folder.folder != null && folder.folder.id > 0) {
                    ArrayList<TLRPC.Dialog> contents = getMessagesController().getDialogs(folder.folder.id);
                    if (contents != null) for (TLRPC.Dialog item : contents) {
                        if (!(item instanceof TLRPC.TL_dialogFolder) && MaraLocalProfiles.allowsDialog(currentAccount, item.id)) {
                            dialogs.put(dialog.id, dialog);
                            break;
                        }
                    }
                    if (!dialogs.containsKey(dialog.id)) for (int i = 0; i < getMessagesController().dialogs_dict.size(); i++) {
                        TLRPC.Dialog item = getMessagesController().dialogs_dict.valueAt(i);
                        if (item.folder_id == folder.folder.id && MaraLocalProfiles.allowsDialog(currentAccount, item.id)
                                && acceptsProfileDialog(item, DIALOGS_TYPE_DEFAULT, folder.folder.id)) {
                            dialogs.put(dialog.id, dialog);
                            break;
                        }
                    }
                }
            } else if (MaraLocalProfiles.allowsDialog(currentAccount, dialog.id)) dialogs.put(dialog.id, dialog);
        }
        boolean added = false;
        if (!frozen) for (int i = 0; i < getMessagesController().dialogs_dict.size(); i++) {
            TLRPC.Dialog dialog = getMessagesController().dialogs_dict.valueAt(i);
            if (!dialogs.containsKey(dialog.id) && MaraLocalProfiles.allowsDialog(currentAccount, dialog.id)
                    && acceptsProfileDialog(dialog, type, folderId)) {
                dialogs.put(dialog.id, dialog);
                added = true;
            }
        }
        ArrayList<TLRPC.Dialog> result = new ArrayList<>(dialogs.values());
        if (added && type == DIALOGS_TYPE_DEFAULT) getMessagesController().sortDialogsList(result);
        return result;
    }

    private boolean acceptsProfileDialog(TLRPC.Dialog dialog, int type, int folderId) {
        if (dialog == null || dialog.id == 0 || dialog instanceof TLRPC.TL_dialogFolder
                || getMessagesController().isNewsOnlyDialog(dialog.id)) return false;
        if (getMessagesController().isCommunity(dialog.id)) {
            TLRPC.Chat chat = getMessagesController().getChat(-dialog.id);
            if (chat == null || !chat.collapsed_in_dialogs) return false;
        }
        if (type == DIALOGS_TYPE_DEFAULT) {
            return dialog.folder_id == folderId && (folderId != 0 || !isDialogsTypeUnreadOnly(type)
                    || getMessagesController().isDialogUnreadForList(dialog) || getMessagesController().isDialogKeptForUnreadList(dialog));
        }
        if (type != DIALOGS_TYPE_FOLDER1 && type != DIALOGS_TYPE_FOLDER2) return false;
        MessagesController.DialogFilter filter = getMessagesController().selectedDialogFilter[type == DIALOGS_TYPE_FOLDER1 ? 0 : 1];
        if (filter == null) return dialog.folder_id == folderId;
        return includesFilter(filter, dialog);
    }

    private boolean includesFilter(MessagesController.DialogFilter filter, TLRPC.Dialog dialog) {
        long peer = dialog.id;
        if (DialogObject.isEncryptedDialog(peer)) {
            TLRPC.EncryptedChat secret = getMessagesController().getEncryptedChat(DialogObject.getEncryptedChatId(peer));
            if (secret == null) return false;
            peer = secret.user_id;
        }
        boolean kept = getMessagesController().isDialogKeptForUnreadList(dialog);
        if (getMessagesController().isFilterUnreadOnly(filter)
                && !getMessagesController().isDialogUnreadForList(dialog) && !kept) return false;
        return filter.includesDialog(getAccountInstance(), peer, dialog, kept);
    }

    @Override protected boolean useLocalDialogFilterTabs() {
        return mainTab && !MaraLocalProfiles.isAll(currentAccount);
    }

    @Override protected boolean shouldShowLocalDialogFilter(int tabIndex) {
        if (!useLocalDialogFilterTabs()) return true;
        observeProjection();
        ArrayList<MessagesController.DialogFilter> filters = getMessagesController().getDialogFilters();
        if (tabIndex < 0 || tabIndex >= filters.size()) return false;
        MessagesController.DialogFilter filter = filters.get(tabIndex);
        if (filter.isDefault()) return true;
        Boolean cached = projectionFolderPresence.get(filter);
        if (cached != null) return cached;
        boolean found = false;
        if (spacesMode) {
            for (TLRPC.Dialog dialog : communityCatalog()) {
                if (MaraLocalProfiles.allowsSpace(currentAccount, dialog.id) && includesFilter(filter, dialog)) {
                    found = true; break;
                }
            }
        } else {
            for (int i = 0; i < getMessagesController().dialogs_dict.size(); i++) {
                TLRPC.Dialog dialog = getMessagesController().dialogs_dict.valueAt(i);
                if (dialog == null || dialog.id == 0 || dialog instanceof TLRPC.TL_dialogFolder
                        || getMessagesController().isNewsOnlyDialog(dialog.id)
                        || !MaraLocalProfiles.allowsDialog(currentAccount, dialog.id)) continue;
                TLRPC.Chat chat = dialog.id < 0 ? getMessagesController().getChat(-dialog.id) : null;
                if (chat != null && (ChatObject.isNotInChat(chat) || chat.migrated_to != null
                        || ChatObject.isCommunity(chat) && !chat.collapsed_in_dialogs)) continue;
                if (includesFilter(filter, dialog)) { found = true; break; }
            }
        }
        projectionFolderPresence.put(filter, found);
        return found;
    }

    @Override public int getLocalDialogsTabCounter(int tabIndex) {
        if (!isLocalDialogsProjection()) return -1;
        observeProjection();
        ArrayList<MessagesController.DialogFilter> filters = getMessagesController().getDialogFilters();
        if (tabIndex < 0 || tabIndex >= filters.size()) return 0;
        MessagesController.DialogFilter filter = filters.get(tabIndex);
        Integer cached = projectionCounters.get(filter);
        if (cached != null) return cached;
        LinkedHashMap<Long, TLRPC.Dialog> candidates = new LinkedHashMap<>();
        if (spacesMode) {
            for (TLRPC.Dialog dialog : communityCatalog()) {
                if (MaraLocalProfiles.allowsSpace(currentAccount, dialog.id)) candidates.put(dialog.id, dialog);
            }
        } else if (filter.isDefault()) {
            for (TLRPC.Dialog dialog : getDialogsArray(currentAccount, DIALOGS_TYPE_DEFAULT, 0, false)) candidates.put(dialog.id, dialog);
        } else {
            for (int i = 0; i < getMessagesController().dialogs_dict.size(); i++) {
                TLRPC.Dialog dialog = getMessagesController().dialogs_dict.valueAt(i);
                if (!MaraLocalProfiles.allowsDialog(currentAccount, dialog.id) || dialog instanceof TLRPC.TL_dialogFolder
                        || getMessagesController().isNewsOnlyDialog(dialog.id)) continue;
                TLRPC.Chat chat = dialog.id < 0 ? getMessagesController().getChat(-dialog.id) : null;
                if (chat != null && (ChatObject.isNotInChat(chat) || chat.migrated_to != null
                        || ChatObject.isCommunity(chat) && !chat.collapsed_in_dialogs)) continue;
                candidates.put(dialog.id, dialog);
            }
        }
        int count = 0;
        for (TLRPC.Dialog dialog : candidates.values()) {
            if (dialog instanceof TLRPC.TL_dialogFolder || !getMessagesController().isDialogUnreadForList(dialog)) continue;
            if (filter.isDefault()) {
                if (dialog.folder_id != 0) continue;
                MessagesController.UnreadCounts community = dialog instanceof TLRPC.TL_dialogCommunity
                        ? getMessagesController().getCommunityUnreadCount(-dialog.id) : null;
                boolean mentions = dialog.unread_mentions_count > 0 || community != null && community.mentionCount > 0;
                boolean muted = community != null ? !community.hasUnmutedUnreadDialogs
                        : getMessagesController().isDialogMuted(dialog.id, 0);
                if (!getNotificationsController().showBadgeMuted && muted && !mentions) continue;
            } else if (!includesFilter(filter, dialog)) continue;
            count++;
        }
        projectionCounters.put(filter, count);
        return count;
    }

    @Override protected boolean useLocalDialogsSearch() { return mainTab && spacesMode; }

    @Override protected boolean onLocalDialogsSearchQuery(String query) {
        if (!useLocalDialogsSearch()) return false;
        spaceQuery = query == null ? "" : query;
        clearProjection();
        refreshPages(getFragmentView());
        return true;
    }

    @Override protected boolean onOpenCommunity(long id) {
        if (!mainTab || openCommunity == null) return false;
        openCommunity.accept(-id);
        return true;
    }

    @Override public void onDialogCellBound(DialogCell cell, TLRPC.Dialog dialog) {
        boolean wasOutsideMainList = cell.insideCommunityListNoDialog;
        boolean outsideMainList = mainTab && spacesMode && getMessagesController().dialogs_dict.get(dialog.id) == null;
        cell.insideCommunityListNoDialog = outsideMainList;
        if (outsideMainList) {
            ArrayList<MessageObject> messages = getMessagesController().dialogMessage.get(dialog.id);
            MessageObject last = messages == null || messages.isEmpty() ? null : messages.get(0);
            cell.setDialog(dialog.id, last, last == null ? dialog.last_message_date : last.messageOwner.date, false, false);
        } else if (wasOutsideMainList) {
            cell.update(0, false);
        }
    }

    private void refreshPages(View view) {
        if (view == null) return;
        if (view instanceof DialogsActivity.ViewPage) {
            ((DialogsActivity.ViewPage) view).updateList(false);
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) refreshPages(group.getChildAt(i));
        }
    }

    @Override public View createView(Context context) {
        View result = super.createView(context);
        if (mainTab && isMainDialogList() && !isArchive() && !isCommunity()) {
            updateSectionControl(context);
            if (spacesMode) {
                chatFolderId = currentFolderId(result);
                scrollToFolder(0);
                refreshPages(result);
            }
        }
        return result;
    }

    private int currentFolderId(View view) {
        FilterTabsView tabs = findFolderTabs(view);
        if (tabs == null) return 0;
        int index = tabs.getCurrentTabId();
        ArrayList<MessagesController.DialogFilter> filters = getMessagesController().getDialogFilters();
        return index >= 0 && index < filters.size() ? filters.get(index).id : 0;
    }

    private FilterTabsView findFolderTabs(View view) {
        if (view instanceof FilterTabsView) return (FilterTabsView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                FilterTabsView tabs = findFolderTabs(group.getChildAt(i));
                if (tabs != null) return tabs;
            }
        }
        return null;
    }

    private void updateSectionControl(Context context) {
        MaraNativeHeader.compactLogo(actionBar, context);
        compactStoriesLogo();
        sectionItem = MaraNativeHeader.addCommunicationSwitch(actionBar, spacesMode,
                () -> { if (openSpaces != null) openSpaces.run(); }, MaraLocalProfiles.hasSpaceScope(currentAccount));
        updateOwnProfileSelector();
        updateSearchHint(getFragmentView());
    }

    @Override protected boolean hasSelfProfileSelector() {
        return mainTab && getType() == DIALOGS_TYPE_DEFAULT && isMainDialogList() && !isArchive() && !isCommunity();
    }

    private boolean canUseProfileSelector() {
        return hasSelfProfileSelector() && !isFinished && !isPaused() && profileOwnerId != 0
                && getUserConfig().getClientUserId() == profileOwnerId;
    }

    private void updateOwnProfileSelector() {
        if (!hasSelfProfileSelector() || dialogStoriesCell == null) return;
        String name = MaraLocalProfiles.activeName(currentAccount);
        String title = ("ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage())
                ? "Подпрофили: " : "Subprofiles: ") + name;
        dialogStoriesCell.setSelfProfileSelector(profileChooser, expandProfileStories, name, title);
        updateStoryScope();
    }

    private void updateStoryScope() {
        if (!mainTab || dialogStoriesCell == null || isFinished) return;
        storyCommunities.clear();
        linkedStoryCommunities.clear();
        if (spacesMode && getUserConfig().getClientUserId() == profileOwnerId) {
            for (TLRPC.Chat joined : getMessagesController().getJoinedCommunities()) {
                TLRPC.Chat current = getMessagesController().getChat(joined.id);
                if (current == null || ChatObject.isNotInChat(current)
                        || !MaraLocalProfiles.allowsSpace(currentAccount, -current.id)) continue;
                storyCommunities.add(current.id);
                TLRPC.ChatFull full = getMessagesController().getChatFull(current.id);
                if (full != null && full.linked_peers != null) for (TL_communities.CommunityPeer peer : full.linked_peers) {
                    linkedStoryCommunities.put(DialogObject.getPeerDialogId(peer.peer), current.id);
                }
            }
        }
        dialogStoriesCell.setStoryPeerFilter(spacesMode ? communityStoryPublisher : null);
    }

    private boolean allowsCommunityStoryPublisher(long peerId) {
        if (isFinished || getUserConfig().getClientUserId() != profileOwnerId) return false;
        long communityId = 0;
        TLRPC.Dialog dialog = getMessagesController().dialogs_dict.get(peerId);
        if (dialog != null) communityId = dialog.community_id;
        if (peerId < 0) {
            TLRPC.Chat chat = getMessagesController().getChat(-peerId);
            if (ChatObject.isCommunity(chat)) communityId = chat.id;
            else if (chat != null && chat.linked_community_id != 0) communityId = chat.linked_community_id;
        } else {
            TLRPC.User user = getMessagesController().getUser(peerId);
            if (user != null && user.linked_community_id != 0) communityId = user.linked_community_id;
        }
        if (communityId == 0) {
            Long linked = linkedStoryCommunities.get(peerId);
            if (linked != null) communityId = linked;
        }
        return storyCommunities.contains(communityId);
    }

    @Override public void didReceivedNotification(int id, int account, Object... args) {
        if (account == currentAccount && mainTab) clearProjection();
        super.didReceivedNotification(id, account, args);
        if (account == currentAccount && mainTab && isLocalDialogsProjection()
                && (id == NotificationCenter.dialogsNeedReload || id == NotificationCenter.chatInfoDidLoad || id == NotificationCenter.topicsDidLoaded
                || id == NotificationCenter.dialogsUnreadCounterChanged || id == NotificationCenter.updateInterfaces
                && args.length > 1 && args[1] instanceof MaraLocalProfileIntegration)) invalidateLocalDialogsFilter();
        if (account == currentAccount && mainTab && spacesMode
                && (id == NotificationCenter.dialogsNeedReload || id == NotificationCenter.chatInfoDidLoad)) updateStoryScope();
    }

    private void updateSearchHint(View view) {
        if (view instanceof FragmentSearchField) {
            boolean ru = "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage());
            ((FragmentSearchField) view).setHintText(spacesMode ? (ru ? "Поиск сообществ" : "Search communities")
                    : LocaleController.getString(R.string.SearchChats), false);
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) updateSearchHint(group.getChildAt(i));
        }
    }

    private void compactStoriesLogo() {
        if (dialogStoriesCell == null) return;
        CharSequence label = LocaleController.getString(R.string.AppName);
        for (int i = 0; i < dialogStoriesCell.getChildCount(); i++) {
            View child = dialogStoriesCell.getChildAt(i);
            if (child instanceof ImageView && TextUtils.equals(label, child.getContentDescription())) {
                android.view.ViewGroup.LayoutParams layout = child.getLayoutParams();
                int width = AndroidUtilities.dp(72);
                int height = AndroidUtilities.dp(22);
                if (layout.width != width || layout.height != height) {
                    layout.width = width;
                    layout.height = height;
                    child.setLayoutParams(layout);
                }
                break;
            }
        }
    }

    @Override public void onThemeColorsChanged() {
        super.onThemeColorsChanged();
        if (sectionItem != null) updateSectionControl(sectionItem.getContext());
    }

    @Override public void onResume() {
        clearProjection();
        super.onResume();
        MaraLocalProfileAvatars.resume(this);
        if (mainTab) {
            if (spacesMode && !MaraLocalProfiles.hasSpaceScope(currentAccount)) {
                if (openSpaces != null) openSpaces.run(); else showSpaces(false);
            }
            if (getFragmentView() != null) updateSectionControl(getFragmentView().getContext());
            rebuildLocalDialogFilterTabs();
        }
        if (spacesMode) requestCommunities(false);
        refreshPages(getFragmentView());
        if (mainTab && getFragmentView() != null) {
            getFragmentView().post(() -> MaraDockMenu.install(this));
        }
    }

    @Override public void onPause() {
        MaraLocalProfileAvatars.pause(this);
        super.onPause();
    }

    @Override public void onFragmentDestroy() {
        clearProjection();
        if (dialogStoriesCell != null) {
            dialogStoriesCell.setSelfProfileSelector(null, null, null, null);
            dialogStoriesCell.setStoryPeerFilter(null);
        }
        MaraLocalProfileAvatars.cancel(this);
        if (mainTab) MaraLocalProfiles.removeListener(currentAccount, localProfileChanged);
        super.onFragmentDestroy();
    }
}
