package org.telegram.ui.mara;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.ShareAlert;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble.VisibleReaction;
import org.telegram.ui.SelectAnimatedEmojiDialog;

public final class MaraLiveEngagementController implements NotificationCenter.NotificationCenterDelegate {
    private static final String MARKER = "mara_live_comment";
    private final BaseFragment host;
    private final int account;
    private final long accountUserId;
    private final SharedPreferences drafts;
    private final LinkedHashMap<String, State> states = new LinkedHashMap<>();
    private final HashMap<Long, Runnable> fullLoading = new HashMap<>();
    private boolean disposed;
    private MaraLiveCommentsSheet commentsSheet;
    private SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow reactionPicker;

    static final class State {
        MessageObject source, root, pending;
        ArrayList<MessageObject> roots = new ArrayList<>(), comments = new ArrayList<>();
        final ArrayList<MessageObject> forward = new ArrayList<>();
        final ArrayList<WeakReference<MaraLiveEngagementView>> views = new ArrayList<>();
        String key, draft, submitted, marker, commentError, reactionError, nativeDraftOriginal;
        boolean expanded, loading, sending, failedSend, reactionBusy, uncertain, sourceComments;
        int localId, requestId, routeGeneration;
        long randomId, sourceLinkedGroup;
    }

    public MaraLiveEngagementController(BaseFragment host) {
        this.host = host;
        account = host.getCurrentAccount();
        accountUserId = host.getUserConfig().getClientUserId();
        drafts = ApplicationLoader.applicationContext.getSharedPreferences("mara_live_drafts_" + account + "_" + accountUserId, Context.MODE_PRIVATE);
        for (int id : events()) host.getNotificationCenter().addObserver(this, id);
    }

    private static int[] events() {
        return new int[]{NotificationCenter.didReceiveNewMessages, NotificationCenter.messageReceivedByServer,
                NotificationCenter.messageSendError, NotificationCenter.didUpdateReactions, NotificationCenter.chatInfoDidLoad};
    }

    public View view(Context context, MessageObject post, List<MessageObject> media) {
        MessageObject source = primary(post, media);
        if (source == null || source.messageOwner == null || source.currentAccount != account) return new View(context);
        String key = source.getDialogId() + ":" + source.getId();
        State state = states.get(key);
        if (state == null) {
            state = new State();
            state.key = key;
            state.draft = drafts.getString(key, "");
            state.uncertain = drafts.getBoolean(key + ":pending", false);
            states.put(key, state);
        }
        boolean routeChanged = state.source != null && (state.sourceComments != commentsEnabled(source)
                || state.sourceLinkedGroup != linkedGroup(source));
        state.source = source;
        state.forward.clear();
        if (source.getGroupId() != 0 && media != null) for (MessageObject member : media) {
            if (member != null && member.currentAccount == account && member.getDialogId() == source.getDialogId()
                    && member.getGroupId() == source.getGroupId()) state.forward.add(member);
        }
        if (state.forward.isEmpty()) state.forward.add(source);
        else state.forward.sort(java.util.Comparator.comparingInt(MessageObject::getId));
        state.sourceComments = commentsEnabled(source);
        state.sourceLinkedGroup = linkedGroup(source);
        if (routeChanged || state.root != null && !currentDiscussion(state)) resetRoute(state);
        MaraLiveEngagementView view = new MaraLiveEngagementView(context, this, state);
        for (int i = state.views.size() - 1; i >= 0; i--) {
            if (state.views.get(i).get() == null) state.views.remove(i);
        }
        state.views.add(new WeakReference<>(view));
        if (source.getDialogId() < 0) loadFull(-source.getDialogId());
        return view;
    }

    public View view(Context context, MessageObject post) { return view(context, post, null); }

    private MessageObject primary(MessageObject post, List<MessageObject> media) {
        if (post == null || media == null || post.getGroupId() == 0) return post;
        MessageObject.GroupedMessages group = new MessageObject.GroupedMessages();
        for (MessageObject member : media) {
            if (member != null && member.currentAccount == account && member.getDialogId() == post.getDialogId()
                    && member.getGroupId() == post.getGroupId()) group.messages.add(member);
        }
        if (group.messages.size() < 2) return post;
        MessageObject result = group.findPrimaryMessageObject();
        return result == null ? post : result;
    }

    private boolean valid() {
        return !disposed && !host.isFinished && host.getCurrentAccount() == account
                && host.getUserConfig().getClientUserId() == accountUserId;
    }

    private void changed(State state) {
        for (int i = state.views.size() - 1; i >= 0; i--) {
            MaraLiveEngagementView view = state.views.get(i).get();
            if (view == null) state.views.remove(i); else if (!disposed && view.isAttachedToWindow()) view.render();
        }
        if (commentsSheet != null && commentsSheet.state == state) commentsSheet.render();
    }

    void draft(State state, String text) {
        state.draft = text;
        drafts.edit().putString(state.key, text).apply();
    }

    boolean hasComments(State state) {
        return commentsEnabled(state.source);
    }

    private static boolean commentsEnabled(MessageObject source) {
        return source.getDialogId() < 0 && source.getId() > 0
                && source.messageOwner.replies != null && source.messageOwner.replies.comments;
    }

    private static long linkedGroup(MessageObject source) {
        return source.messageOwner.replies == null ? 0 : source.messageOwner.replies.channel_id;
    }

    private boolean currentDiscussion(State state) {
        return hasComments(state) && state.root != null
                && (linkedGroup(state.source) <= 0 || state.root.getDialogId() == -linkedGroup(state.source));
    }

    private void resetRoute(State state) {
        state.routeGeneration++;
        if (state.requestId != 0) host.getConnectionsManager().cancelRequest(state.requestId, true);
        state.requestId = 0;
        state.loading = false;
        state.comments.clear();
        state.commentError = null;
        if (state.pending == null && !state.sending) {
            state.root = null;
            state.roots.clear();
        }
    }

    void expand(State state) {
        if (!valid() || !hasComments(state)) return;
        pause();
        state.expanded = true;
        MaraLiveCommentsSheet sheet = new MaraLiveCommentsSheet(host, this, state);
        commentsSheet = sheet;
        sheet.dismissed = () -> {
            if (commentsSheet == sheet) {
                state.expanded = false;
                commentsSheet = null;
            }
        };
        sheet.show();
        if (!state.loading) {
            if (state.root == null) resolve(state); else loadReplies(state);
        }
        changed(state);
    }

    public void pause() {
        MaraReactionPicker.dismiss(reactionPicker);
        reactionPicker = null;
        MaraLiveCommentsSheet sheet = commentsSheet;
        commentsSheet = null;
        if (sheet != null) {
            sheet.state.expanded = false;
            sheet.dismiss();
        }
    }

    public boolean isCommentsVisible() { return commentsSheet != null && commentsSheet.isShowing(); }

    void resolve(State state) {
        if (!valid() || state.loading) return;
        if (!hasComments(state)) {
            state.commentError = text("Комментарии к этой публикации закрыты.", "Comments on this post are closed.");
            changed(state);
            return;
        }
        if (state.root != null && !currentDiscussion(state)) {
            resetRoute(state);
            if (state.pending != null || state.sending) { changed(state); return; }
        }
        if (state.root != null) {
            state.commentError = null;
            loadFull(-state.root.getDialogId());
            if (state.expanded) loadReplies(state);
            changed(state);
            return;
        }
        state.loading = true;
        state.commentError = null;
        TLRPC.TL_messages_getDiscussionMessage request = new TLRPC.TL_messages_getDiscussionMessage();
        request.peer = host.getMessagesController().getInputPeer(state.source.getDialogId());
        request.msg_id = state.source.getId();
        final int generation = state.routeGeneration;
        int id = host.getConnectionsManager().sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!valid() || generation != state.routeGeneration) return;
            state.requestId = 0;
            state.loading = false;
            if (response instanceof TLRPC.TL_messages_discussionMessage) {
                TLRPC.TL_messages_discussionMessage discussion = (TLRPC.TL_messages_discussionMessage) response;
                host.getMessagesController().putUsers(discussion.users, false);
                host.getMessagesController().putChats(discussion.chats, false);
                state.roots.clear();
                for (TLRPC.Message message : discussion.messages) {
                    if (!(message instanceof TLRPC.TL_messageEmpty) && !(message instanceof TLRPC.TL_messageService) && message.id > 0) {
                        state.roots.add(new MessageObject(account, message, false, false));
                    }
                }
                MessageObject root = state.roots.isEmpty() ? null : state.roots.get(state.roots.size() - 1);
                TLRPC.Chat group = root == null ? null : host.getMessagesController().getChat(-root.getDialogId());
                long linkedGroup = state.source.messageOwner.replies == null ? 0 : state.source.messageOwner.replies.channel_id;
                if (root != null && group != null && !ChatObject.isChannelAndNotMegaGroup(group)
                        && MaraLiveCommentIdentity.discussionRoot(state.source.getDialogId(), state.source.getId(), linkedGroup,
                        root.getDialogId(), root.getId(), root.messageOwner.fwd_from == null ? 0
                                : DialogObject.getPeerDialogId(root.messageOwner.fwd_from.from_id),
                        root.messageOwner.fwd_from == null ? 0 : root.messageOwner.fwd_from.channel_post)) {
                    state.root = root;
                    loadFull(-root.getDialogId());
                    TLRPC.DraftMessage nativeDraft = host.getMediaDataController().getDraft(root.getDialogId(), root.getId());
                    if (nativeDraft != null && plainRootDraft(nativeDraft, root) && !TextUtils.isEmpty(nativeDraft.message)) {
                        if (TextUtils.isEmpty(state.draft)) draft(state, nativeDraft.message);
                        if (TextUtils.equals(state.draft, nativeDraft.message)) state.nativeDraftOriginal = nativeDraft.message;
                    }
                    if (state.expanded) loadReplies(state);
                } else state.commentError = text("Не удалось определить обсуждение этой публикации.", "Could not identify this post's discussion.");
            } else state.commentError = text("Комментарии недоступны. Повторить", "Comments unavailable. Retry") + error(error);
            changed(state);
        }));
        state.requestId = id;
        host.getConnectionsManager().bindRequestToGuid(id, host.getClassGuid());
        changed(state);
    }

    private void loadFull(long chatId) {
        if (!valid() || chatId <= 0 || host.getMessagesController().getChatFull(chatId) != null || fullLoading.containsKey(chatId)) return;
        Runnable timeout = () -> {
            if (fullLoading.remove(chatId) == null || !valid()) return;
            for (State state : states.values()) {
                if (!usesChat(state, chatId)) continue;
                if (state.root != null && state.root.getDialogId() == -chatId) {
                    state.commentError = text("Не удалось проверить доступ к комментариям. Повторить", "Could not check comment permissions. Retry");
                }
                if (state.source.getDialogId() == -chatId) state.reactionError = text("Не удалось проверить доступные реакции. Повторить", "Could not check available reactions. Retry");
                changed(state);
            }
        };
        fullLoading.put(chatId, timeout);
        AndroidUtilities.runOnUIThread(timeout, 12_000);
        host.getMessagesController().loadFullChat(chatId, host.getClassGuid(), false);
    }

    private static boolean usesChat(State state, long chatId) {
        return state.source.getDialogId() == -chatId || state.root != null && state.root.getDialogId() == -chatId;
    }

    private void loadReplies(State state) {
        if (!valid() || state.root == null || state.loading) return;
        state.loading = true;
        state.commentError = null;
        TLRPC.TL_messages_getReplies request = new TLRPC.TL_messages_getReplies();
        request.peer = host.getMessagesController().getInputPeer(state.root.getDialogId());
        request.msg_id = state.root.getId();
        request.limit = 20;
        final int generation = state.routeGeneration;
        int id = host.getConnectionsManager().sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!valid() || generation != state.routeGeneration) return;
            state.requestId = 0;
            state.loading = false;
            if (response instanceof TLRPC.messages_Messages) {
                TLRPC.messages_Messages result = (TLRPC.messages_Messages) response;
                host.getMessagesController().putUsers(result.users, false);
                host.getMessagesController().putChats(result.chats, false);
                state.comments.clear();
                for (int i = result.messages.size() - 1; i >= 0; i--) {
                    TLRPC.Message message = result.messages.get(i);
                    if (belongs(state, message)) state.comments.add(new MessageObject(account, message, false, false));
                }
            } else state.commentError = text("Не удалось загрузить комментарии. Повторить", "Could not load comments. Retry") + error(error);
            changed(state);
        }));
        state.requestId = id;
        host.getConnectionsManager().bindRequestToGuid(id, host.getClassGuid());
    }

    String commentRestriction(State state) {
        if (state.root == null) return null;
        if (!currentDiscussion(state)) return text("Обсуждение публикации изменилось. Обновите комментарии.", "This post's discussion has changed. Refresh comments.");
        long peer = state.root.getDialogId();
        TLRPC.Chat group = host.getMessagesController().getChat(-peer);
        TLRPC.ChatFull full = host.getMessagesController().getChatFull(-peer);
        if (full == null) return text("Проверка доступа к комментариям…", "Checking comment permissions…");
        if (group != null && !ChatObject.isKickedFromChat(group) && ChatObject.isNotInChat(group)
                && (group.join_to_send || ChatObject.isForum(group))) {
            return text("Для отправки комментария нужно вступить в группу обсуждения.", "Join the discussion group to send a comment.");
        }
        if (group == null || ChatObject.isKickedFromChat(group) || !ChatObject.canWriteToChat(group)
                || !ChatObject.canSendMessages(group) || !ChatObject.canSendPlain(group)) {
            return text("Комментарии закрыты или у вас нет права писать в обсуждении.", "Comments are closed or you cannot write in this discussion.");
        }
        long price = host.getMessagesController().getSendPaidMessagesStars(peer);
        if (price > 0) return text("Комментарий стоит ", "This comment costs ") + price + text(" Stars. Продолжить можно в обсуждении Telegram.", " Stars. Continue in the Telegram discussion.");
        TLRPC.DraftMessage nativeDraft = host.getMediaDataController().getDraft(peer, state.root.getId());
        if (host.getMediaDataController().getDraftVoice(peer, state.root.getId()) != null || !plainRootDraft(nativeDraft, state.root)
                || nativeDraft != null && !TextUtils.isEmpty(nativeDraft.message) && !TextUtils.equals(nativeDraft.message, state.draft)
                && !TextUtils.equals(nativeDraft.message, state.nativeDraftOriginal)) {
            return text("В обсуждении есть другой черновик с ответом или форматированием. Продолжите его в Telegram.", "The discussion has another reply or formatted draft. Continue it in Telegram.");
        }
        return null;
    }

    private static boolean plainRootDraft(TLRPC.DraftMessage draft, MessageObject root) {
        return draft == null || draft.rich_message == null && (draft.entities == null || draft.entities.isEmpty())
                && (draft.reply_to == null || draft.reply_to instanceof TLRPC.TL_inputReplyToMessage
                && draft.reply_to.reply_to_msg_id == root.getId() && TextUtils.isEmpty(draft.reply_to.quote_text)
                && (draft.reply_to.quote_entities == null || draft.reply_to.quote_entities.isEmpty())
                && (draft.reply_to.quote_rich == null || draft.reply_to.quote_rich.isEmpty())
                && (draft.reply_to.top_msg_id == 0 || draft.reply_to.top_msg_id == root.getId())
                && draft.reply_to.reply_to_peer_id == null);
    }

    void send(State state) {
        if (!valid() || state.sending || state.uncertain || TextUtils.isEmpty(state.draft.trim())) return;
        if (!currentDiscussion(state)) {
            resetRoute(state);
            if (hasComments(state) && state.pending == null) resolve(state);
            else changed(state);
            return;
        }
        String restriction = commentRestriction(state);
        if (restriction != null) { state.commentError = restriction; changed(state); return; }
        if (host.getMessagesController().isFrozen()) { state.commentError = text("Аккаунт временно ограничен Telegram.", "Telegram has temporarily restricted this account."); changed(state); return; }
        if (AlertsCreator.checkSlowMode(host.getContext(), account, state.root.getDialogId(), false)) return;
        state.sending = true;
        state.failedSend = false;
        state.commentError = null;
        if (state.pending != null) {
            if (!belongs(state, state.pending.messageOwner) || state.pending.messageOwner.random_id != state.randomId
                    || state.pending.getId() != state.localId || state.localId >= 0) {
                state.sending = false;
                state.commentError = text("Не удалось проверить предыдущую отправку. Откройте обсуждение.", "Could not verify the previous send. Open the discussion.");
            } else if (!host.getSendMessagesHelper().retrySendMessage(state.pending, false, 0)) {
                state.sending = false;
                state.failedSend = true;
                state.commentError = text("Не удалось повторить отправку. Откройте обсуждение.", "Could not retry the send. Open the discussion.");
            }
        } else {
            state.submitted = state.draft;
            state.marker = UUID.randomUUID().toString();
            HashMap<String, String> params = new HashMap<>();
            params.put(MARKER, state.marker);
            drafts.edit().putBoolean(state.key + ":pending", true).apply();
            MessageObject top = state.root.getId() == 1 ? new MessageObject(account, state.root.messageOwner, false, false) : state.root;
            SendMessagesHelper.SendMessageParams send = SendMessagesHelper.SendMessageParams.of(state.submitted,
                    state.root.getDialogId(), state.root, top, null, false, null, null, params, true, 0, 0, null, false);
            host.getSendMessagesHelper().sendMessage(send);
            if (state.pending == null) {
                state.sending = false;
                state.uncertain = true;
                state.commentError = text("Статус отправки не подтверждён. Проверьте обсуждение перед повтором.", "Send status is unconfirmed. Check the discussion before retrying.");
            }
        }
        changed(state);
    }

    void original(State state) {
        if (!valid() || state.root == null) return;
        pause();
        Bundle args = new Bundle();
        args.putLong("chat_id", -state.root.getDialogId());
        ChatActivity discussion = new ChatActivity(args);
        discussion.setCurrentAccount(account);
        for (MessageObject root : state.roots) root.messageOwner.isThreadMessage = true;
        discussion.setThreadMessages(new ArrayList<>(state.roots), host.getMessagesController().getChat(-state.source.getDialogId()),
                state.source.getId(), 0, 0, null);
        host.presentFragment(discussion);
    }

    void post(State state) {
        if (!valid()) return;
        Bundle args = new Bundle();
        long peer = state.source.getDialogId();
        args.putLong(peer < 0 ? "chat_id" : "user_id", Math.abs(peer));
        args.putInt("message_id", state.source.getId());
        if (!host.getMessagesController().checkCanOpenChat(args, host)) return;
        pause();
        ChatActivity chat = new ChatActivity(args);
        chat.setCurrentAccount(account);
        host.presentFragment(chat);
    }

    boolean canReact(State state) {
        if (!valid() || state.source.getId() <= 0 || state.source.getDialogId() >= 0 || state.reactionBusy
                || !state.source.isReactionsAvailable() || state.source.isSecretMedia()) return false;
        TLRPC.Chat chat = host.getMessagesController().getChat(-state.source.getDialogId());
        TLRPC.ChatFull full = host.getMessagesController().getChatFull(-state.source.getDialogId());
        return chat != null && !ChatObject.isKickedFromChat(chat) && full != null
                && (full.available_reactions instanceof TLRPC.TL_chatReactionsAll || full.available_reactions instanceof TLRPC.TL_chatReactionsSome)
                && (ChatObject.isChannelAndNotMegaGroup(chat) || ChatObject.canUserDoAction(chat, ChatObject.ACTION_SEND_REACTIONS));
    }

    void picker(State state) {
        picker(state, null);
    }

    void picker(State state, View anchor) {
        if (!canReact(state) || host.getParentActivity() == null) return;
        if (reactionPicker != null && reactionPicker.isShowing()) return;
        TLRPC.ChatFull full = host.getMessagesController().getChatFull(-state.source.getDialogId());
        ArrayList<VisibleReaction> available = new ArrayList<>();
        int unique = 0;
        if (state.source.messageOwner.reactions != null) {
            for (TLRPC.ReactionCount result : state.source.messageOwner.reactions.results) {
                if (!(result.reaction instanceof TLRPC.TL_reactionPaid)) unique++;
            }
        }
        boolean atLimit = unique >= host.getMessagesController().getChatMaxUniqReactions(state.source.getDialogId());
        if (atLimit && state.source.messageOwner.reactions != null) {
            for (TLRPC.ReactionCount result : state.source.messageOwner.reactions.results) addPickerReaction(available, result.reaction);
        } else if (full.available_reactions instanceof TLRPC.TL_chatReactionsSome) {
            for (TLRPC.Reaction value : ((TLRPC.TL_chatReactionsSome) full.available_reactions).reactions) addPickerReaction(available, value);
        } else {
            for (TLRPC.TL_availableReaction value : host.getMediaDataController().getEnabledReactionsList()) {
                addPickerReaction(available, VisibleReaction.fromEmojicon(value).toTLReaction());
            }
        }
        boolean restricted = atLimit || full.available_reactions instanceof TLRPC.TL_chatReactionsSome;
        reactionPicker = MaraReactionPicker.show(host, anchor,
                restricted ? SelectAnimatedEmojiDialog.TYPE_EXPANDABLE_REACTIONS : SelectAnimatedEmojiDialog.TYPE_REACTIONS,
                available, new HashSet<>(state.source.getChoosenReactions()), selected -> {
                    reactionPicker = null;
                    if (!canReact(state)) return;
                    TLRPC.Chat chat = host.getMessagesController().getChat(-state.source.getDialogId());
                    if (selected.documentId != 0 && !host.getUserConfig().isPremium() && !ChatObject.isChannelAndNotMegaGroup(chat)) {
                        state.reactionError = text("Эта эмодзи-реакция доступна с Telegram Premium.", "This emoji reaction requires Telegram Premium.");
                        changed(state);
                        return;
                    }
                    reaction(state, selected, true);
                }, () -> pickerFailed(state, anchor));
    }

    private static void addPickerReaction(ArrayList<VisibleReaction> result, TLRPC.Reaction reaction) {
        VisibleReaction value = reaction == null ? null : VisibleReaction.fromTL(reaction);
        if (value != null && !value.isStar && !result.contains(value)) result.add(value);
    }

    private void pickerFailed(State state, View anchor) {
        reactionPicker = null;
        if (!valid() || host.isPaused() || host.getParentActivity() == null) return;
        state.reactionError = text("Не удалось открыть список реакций. Попробуйте ещё раз.", "Could not open reactions. Please try again.");
        changed(state);
        try {
            host.showDialog(new AlertDialog.Builder(host.getParentActivity(), host.getResourceProvider())
                    .setMessage(state.reactionError)
                    .setPositiveButton(LocaleController.getString(org.telegram.messenger.R.string.Retry), (dialog, which) -> picker(state, anchor))
                    .setNegativeButton(LocaleController.getString(org.telegram.messenger.R.string.Cancel), null).create());
        } catch (RuntimeException ignored) { }
    }

    void quickReaction(State state) {
        if (!canReact(state)) return;
        ArrayList<VisibleReaction> chosen = state.source.getChoosenReactions();
        if (!chosen.isEmpty()) { reaction(state, chosen.get(0), false); return; }
        String configured = host.getMediaDataController().getDoubleTapReaction();
        VisibleReaction value = null;
        if (configured != null) {
            try {
                value = configured.startsWith("animated_") ? VisibleReaction.fromCustomEmoji(Long.parseLong(configured.substring(9)))
                        : VisibleReaction.fromEmojicon(configured);
            } catch (NumberFormatException ignored) { }
        }
        TLRPC.ChatFull full = host.getMessagesController().getChatFull(-state.source.getDialogId());
        if (full != null && full.available_reactions instanceof TLRPC.TL_chatReactionsSome) {
            VisibleReaction allowed = null;
            for (TLRPC.Reaction item : ((TLRPC.TL_chatReactionsSome) full.available_reactions).reactions) {
                VisibleReaction candidate = VisibleReaction.fromTL(item);
                if (candidate == null || candidate.isStar) continue;
                if (allowed == null) allowed = candidate;
                if (value != null && value.isSame(item)) { allowed = value; break; }
            }
            value = allowed;
        }
        if (value == null || value.isStar) picker(state);
        else reaction(state, value, true);
    }

    boolean canSave(State state) { return valid() && MaraSaveMessageController.canSave(host, state.source); }

    void save(State state) { if (canSave(state)) MaraSaveMessageController.show(host, state.source); }

    boolean canForward(State state) {
        if (!valid() || UserConfig.selectedAccount != account || state.forward.isEmpty()) return false;
        for (MessageObject message : state.forward) if (!MaraSaveMessageController.canSave(host, message)) return false;
        return true;
    }

    void forward(State state) {
        if (!canForward(state) || host.getParentActivity() == null) return;
        host.showDialog(new ShareAlert(host.getParentActivity(), new ArrayList<>(state.forward), null,
                true, null, false, host.getResourceProvider()));
    }

    void reaction(State state, VisibleReaction reaction, boolean recent) {
        if (!canReact(state) || reaction == null) return;
        if (reaction.isStar) {
            state.reactionError = text("Платные реакции доступны в исходной публикации Telegram.", "Paid reactions are available in the original Telegram post.");
            changed(state);
            return;
        }
        if (host.getMessagesController().isFrozen()) {
            state.reactionError = text("Аккаунт временно ограничен Telegram.", "Telegram has temporarily restricted this account."); changed(state); return;
        }
        TLRPC.ChatFull full = host.getMessagesController().getChatFull(-state.source.getDialogId());
        if (full.available_reactions instanceof TLRPC.TL_chatReactionsSome) {
            boolean allowed = false;
            for (TLRPC.Reaction item : ((TLRPC.TL_chatReactionsSome) full.available_reactions).reactions) if (reaction.isSame(item)) { allowed = true; break; }
            if (!allowed) { state.reactionError = text("Эта реакция больше не разрешена в канале.", "This reaction is no longer allowed in this channel."); changed(state); return; }
        }
        ArrayList<VisibleReaction> chosen = new ArrayList<>(state.source.getChoosenReactions());
        boolean removed = chosen.removeIf(value -> value.isSame(reaction.toTLReaction()));
        if (!removed) {
            while (chosen.size() >= host.getMessagesController().getMaxUserReactionsCount() && !chosen.isEmpty()) chosen.remove(0);
            chosen.add(reaction);
        }
        state.reactionBusy = true;
        state.reactionError = null;
        host.getSendMessagesHelper().sendReaction(reactionAddress(state), chosen,
                removed ? null : reaction, false, recent, host, () -> {
                    if (!valid()) return;
                    state.reactionBusy = false;
                    changed(state);
                }, error -> {
                    if (!valid()) return;
                    state.reactionBusy = false;
                    state.reactionError = text("Реакция не отправлена", "Reaction wasn't sent") + error(error);
                    changed(state);
                });
        changed(state);
    }

    private MessageObject reactionAddress(State state) {
        TLRPC.TL_message address = new TLRPC.TL_message();
        address.id = state.source.getId();
        address.peer_id = state.source.messageOwner.peer_id;
        address.dialog_id = state.source.getDialogId();
        address.reactions = state.source.messageOwner.reactions;
        return new MessageObject(account, address, false, false);
    }

    int account() { return account; }
    int maxLength() { return host.getMessagesController().getMaxMessageLength(); }
    boolean hiddenComment(MessageObject message) {
        if (message == null || message.messageOwner == null || message.currentAccount != account
                || message.isSecretMedia() || message.messageOwner.ttl_period > 0 || message.hasMediaSpoilers()
                || message.isHiddenSensitive() || message.messageOwner.noforwards
                || host.getMessagesController().isPeerNoForwards(message.getDialogId())) return true;
        TLRPC.MessageMedia media = MessageObject.getMedia(message.messageOwner);
        if (media != null && media.ttl_seconds > 0) return true;
        if (message.messageOwner.entities != null) for (TLRPC.MessageEntity entity : message.messageOwner.entities) {
            if (entity instanceof TLRPC.TL_messageEntitySpoiler) return true;
        }
        return false;
    }
    void permissions(State state) {
        state.reactionError = null;
        loadFull(-state.source.getDialogId());
        changed(state);
    }
    String author(MessageObject message) {
        long from = message.getFromChatId();
        if (from < 0) {
            TLRPC.Chat chat = host.getMessagesController().getChat(-from);
            return chat == null ? "" : chat.title;
        }
        return UserObject.getUserName(host.getMessagesController().getUser(from));
    }

    private static boolean belongs(State state, TLRPC.Message message) {
        if (state.root == null || message == null || message.peer_id == null || message.reply_to == null) return false;
        return MaraLiveCommentIdentity.sameThread(state.root.getDialogId(), state.root.getId(),
                DialogObject.getPeerDialogId(message.peer_id), message.reply_to.reply_to_msg_id, message.reply_to.reply_to_top_id);
    }

    @Override public void didReceivedNotification(int id, int eventAccount, Object... args) {
        if (!valid() || eventAccount != account) return;
        if (id == NotificationCenter.chatInfoDidLoad && args.length > 0 && args[0] instanceof TLRPC.ChatFull) {
            long chatId = ((TLRPC.ChatFull) args[0]).id;
            Runnable timeout = fullLoading.remove(chatId);
            if (timeout != null) AndroidUtilities.cancelRunOnUIThread(timeout);
            for (State state : states.values()) {
                if (!usesChat(state, chatId)) continue;
                if (state.source.getDialogId() == -chatId) state.reactionError = null;
                if (state.root != null && state.root.getDialogId() == -chatId
                        && TextUtils.equals(state.commentError, text("Не удалось проверить доступ к комментариям. Повторить", "Could not check comment permissions. Retry"))) state.commentError = null;
                changed(state);
            }
        } else if (id == NotificationCenter.didUpdateReactions && args.length >= 3) {
            State state = states.get(args[0] + ":" + args[1]);
            if (state != null) {
                MessageObject.updateReactions(state.source.messageOwner, (TLRPC.TL_messageReactions) args[2]);
                changed(state);
            }
        } else if (id == NotificationCenter.didReceiveNewMessages && args.length > 1 && args[1] instanceof ArrayList) {
            for (Object value : (ArrayList<?>) args[1]) {
                if (!(value instanceof MessageObject)) continue;
                MessageObject message = (MessageObject) value;
                if (message.currentAccount != account || message.messageOwner == null || message.getId() >= 0
                        || message.messageOwner.random_id == 0 || message.messageOwner.params == null) continue;
                String marker = message.messageOwner.params.get(MARKER);
                if (marker == null) continue;
                for (State state : states.values()) if (state.sending && marker.equals(state.marker) && belongs(state, message.messageOwner)) {
                    state.pending = message;
                    state.localId = message.getId();
                    state.randomId = message.messageOwner.random_id;
                }
            }
        } else if (id == NotificationCenter.messageSendError && args.length > 0) {
            for (State state : states.values()) if (state.pending != null && state.localId == (Integer) args[0] && state.sending) {
                state.sending = false;
                state.failedSend = true;
                state.commentError = text("Комментарий не отправлен. Повторить", "Comment wasn't sent. Retry");
                drafts.edit().putBoolean(state.key + ":pending", false).apply();
                changed(state);
            }
        } else if (id == NotificationCenter.messageReceivedByServer && args.length >= 4 && args[2] instanceof TLRPC.Message) {
            TLRPC.Message received = (TLRPC.Message) args[2];
            for (State state : states.values()) if (state.pending != null
                    && MaraLiveCommentIdentity.sameAck(state.localId, (Integer) args[0], (Integer) args[1], state.randomId, received.random_id)
                    && state.root.getDialogId() == (Long) args[3] && belongs(state, received)) {
                state.sending = state.failedSend = false;
                state.pending = null;
                state.marker = null;
                state.commentError = null;
                drafts.edit().putBoolean(state.key + ":pending", false).apply();
                if (TextUtils.equals(state.draft, state.submitted)) draft(state, "");
                state.comments.add(new MessageObject(account, received, false, false));
                while (state.comments.size() > 3) state.comments.remove(0);
                changed(state);
            }
        }
    }

    static String error(TLRPC.TL_error error) { return error == null || TextUtils.isEmpty(error.text) ? "" : " (" + error.text + ")"; }
    static String text(String ru, String en) { return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en; }

    public void dispose() {
        pause();
        disposed = true;
        for (int id : events()) host.getNotificationCenter().removeObserver(this, id);
        for (Runnable timeout : fullLoading.values()) AndroidUtilities.cancelRunOnUIThread(timeout);
        fullLoading.clear();
        for (State state : states.values()) {
            if (state.requestId != 0) host.getConnectionsManager().cancelRequest(state.requestId, true);
            state.views.clear();
        }
        states.clear();
    }
}
