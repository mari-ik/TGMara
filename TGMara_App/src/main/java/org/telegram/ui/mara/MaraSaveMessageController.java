package org.telegram.ui.mara;

import android.os.Bundle;
import android.text.TextUtils;
import android.text.InputFilter;
import android.view.View;
import android.widget.EditText;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.lang.ref.WeakReference;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.R;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.RequestDelegate;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.Premium.PremiumFeatureBottomSheet;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble.VisibleReaction;
import org.telegram.ui.PremiumPreviewFragment;
import org.telegram.ui.SelectAnimatedEmojiDialog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;

public final class MaraSaveMessageController {
    private static final HashSet<String> inFlight = new HashSet<>();
    private MaraSaveMessageController() {}

    public static void install() {
        MaraSavedBridge.handler = new MaraSavedBridge.Handler() {
            @Override public boolean canSave(BaseFragment host, MessageObject message) { return MaraSaveMessageController.canSave(host, message); }
            @Override public void save(BaseFragment host, MessageObject message) { show(host, message); }
        };
    }

    public static boolean canSave(BaseFragment host, MessageObject message) {
        if (host == null || message == null || message.messageOwner == null || host.getCurrentAccount() != message.currentAccount
                || !UserConfig.getInstance(message.currentAccount).isClientActivated() || !message.isSent() || message.getId() <= 0
                || message.scheduled || message.isQuickReply() || message.preview || message.messageOwner.ttl_period != 0
                || message.messageOwner instanceof TLRPC.TL_messageService || message.type == MessageObject.TYPE_STORY_MENTION
                || message.isExpiredStory() || message.isWallpaperAction()
                || message.isSecretMedia() || message.isVoiceOnce() || message.isRoundOnce()
                || DialogObject.isEncryptedDialog(message.getDialogId()) || !message.canForwardMessage()) return false;
        return !MessagesController.getInstance(message.currentAccount).isPeerNoForwards(message.getDialogId())
                && !MessagesController.getInstance(message.currentAccount).isFrozen();
    }

    static boolean tagsAvailable(int account) {
        return UserConfig.getInstance(account).isPremium()
                && !MessagesController.getInstance(account).getSavedMessagesController().unsupported;
    }

    public static void show(BaseFragment host, MessageObject message) {
        if (!canSave(host, message) || host.getParentActivity() == null) return;
        int account = host.getCurrentAccount();
        MessagesController controller = MessagesController.getInstance(account);
        TLRPC.TL_messages_savedReactionsTags tags = controller.getSavedReactionTags(0);
        if (tagsAvailable(account) && tags == null) { awaitFolders(host, message); return; }
        ArrayList<TLRPC.TL_savedReactionTag> available = new ArrayList<>();
        ArrayList<String> labels = new ArrayList<>();
        labels.add(label("Без папки", "Without a folder"));
        if (tagsAvailable(account) && tags != null) {
            for (TLRPC.TL_savedReactionTag tag : tags.tags) {
                if (tag.reaction == null || tag.count <= 0 && TextUtils.isEmpty(tag.title)) continue;
                available.add(tag);
                labels.add(MaraSavedLibraryActivity.tagLabel(tag));
            }
        }
        labels.add(label("Новая папка…", "New folder…"));
        new AlertDialog.Builder(host.getParentActivity(), host.getResourceProvider())
                .setTitle(LocaleController.getString(R.string.SavedMessages))
                .setItems(labels.toArray(new String[0]), (dialog, index) -> {
                    if (index == 0) save(host, message, null, null);
                    else if (index == labels.size() - 1) {
                        if (!tagsAvailable(account)) { premium(host); return; }
                        pickReaction(host, reaction -> askName(host, reaction,
                                title -> save(host, message, reaction, title)));
                    } else save(host, message, VisibleReaction.fromTL(available.get(index - 1).reaction), null);
                }).show();
    }

    private static void save(BaseFragment host, MessageObject source, VisibleReaction tag, String title) {
        if (!canSave(host, source) || tag != null && !tagsAvailable(host.getCurrentAccount())) return;
        int account = host.getCurrentAccount();
        long self = host.getUserConfig().getClientUserId();
        ArrayList<MessageObject> messages = new ArrayList<>();
        MessageObject.GroupedMessages group = host instanceof ChatActivity ? ((ChatActivity) host).getValidGroupedMessage(source) : null;
        MessageObject primary = group == null ? source : group.findPrimaryMessageObject();
        if (primary == null) primary = source;
        if (group == null) messages.add(source); else messages.addAll(group.messages);
        for (MessageObject message : messages) if (!canSave(host, message)) {
            failure(host, label("Этот альбом нельзя сохранить целиком", "This album can't be saved in full"), null);
            return;
        }
        String key = account + ":" + source.getDialogId() + ":" + (group == null ? "m" + source.getId() : "g" + source.getGroupId());
        if (!inFlight.add(key)) return;
        MaraSavedTransaction operation = new MaraSavedTransaction(account, self, primary.getId());
        if (source.getDialogId() == self) {
            inFlight.remove(key);
            operation.acceptSaved(account, self, primary.getId());
            if (tag != null) tagSaved(host, operation, primary, tag, title);
            else notice(host, label("Сообщение уже в Избранном", "Already in Saved Messages"));
            return;
        }
        notice(host, label("Сохраняем…", "Saving…"));
        int result = SendMessagesHelper.getInstance(account).sendMessage(messages, self, false, false, true,
                0, 0, null, -1, 0, 0, null, new SendMessagesHelper.ForwardedMessageCallback() {
                    @Override public void onForwarded(TLRPC.Message copy, int sourceMessageId) {
                        if (!operation.acceptSaved(account, MessageObject.getDialogId(copy), copy.id, sourceMessageId)) return;
                        inFlight.remove(key);
                        MessageObject saved = new MessageObject(account, copy, false, false);
                        if (tag == null) notice(host, label("Сохранено в Избранное", "Saved to Saved Messages"));
                        else tagSaved(host, operation, saved, tag, title);
                    }
                    @Override public void onError(TLRPC.TL_error error) {
                        inFlight.remove(key);
                        operation.saveFailed();
                        failure(host, label("Не удалось сохранить сообщение", "Couldn't save the message"),
                                () -> save(host, source, tag, title));
                    }
                });
        if (result != 0) {
            inFlight.remove(key);
            operation.saveFailed();
            failure(host, label("Это сообщение нельзя переслать в Избранное", "This message can't be forwarded to Saved Messages"), null);
        }
    }

    private static void awaitFolders(BaseFragment host, MessageObject source) {
        int account = host.getCurrentAccount();
        NotificationCenter center = NotificationCenter.getInstance(account);
        AlertDialog loading = new AlertDialog.Builder(host.getParentActivity(), host.getResourceProvider())
                .setTitle(LocaleController.getString(R.string.SavedMessages))
                .setMessage(label("Загрузка папок…", "Loading folders…"))
                .setPositiveButton(label("Без папки", "Without a folder"), (d, which) -> save(host, source, null, null))
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null).create();
        NotificationCenter.NotificationCenterDelegate observer = (id, changedAccount, args) -> {
            if (changedAccount == account && (Long) args[0] == 0L
                    && MessagesController.getInstance(account).getSavedReactionTags(0) != null) {
                loading.dismiss();
                if (host.getCurrentAccount() == account) show(host, source);
            }
        };
        Runnable deadline = () -> {
            loading.dismiss();
            failure(host, label("Папки пока не загрузились. Можно повторить запрос или сохранить без папки.",
                    "Folders haven't loaded yet. Retry or save without a folder."), () -> {
                MessagesController.getInstance(account).getSavedReactionTags(0, true);
                show(host, source);
            });
        };
        loading.setOnDismissListener(d -> {
            center.removeObserver(observer, NotificationCenter.savedReactionTagsUpdate);
            AndroidUtilities.cancelRunOnUIThread(deadline);
        });
        center.addObserver(observer, NotificationCenter.savedReactionTagsUpdate);
        loading.show();
        AndroidUtilities.runOnUIThread(deadline, 10000);
    }

    private static void tagSaved(BaseFragment host, MaraSavedTransaction operation, MessageObject saved, VisibleReaction tag, String title) {
        if (host.getCurrentAccount() != operation.account || !tagsAvailable(operation.account)) {
            failure(host, label("Сообщение сохранено. Для папок нужна Telegram Premium.", "The message was saved. Folders require Telegram Premium."), null);
            return;
        }
        if (!operation.beginTag(operation.account, saved.getDialogId(), saved.getId())) return;
        ArrayList<VisibleReaction> chosen = new ArrayList<>(saved.getChoosenReactions());
        if (!chosen.contains(tag)) chosen.add(tag);
        TLRPC.TL_message address = new TLRPC.TL_message();
        address.id = saved.getId();
        address.dialog_id = operation.selfId;
        address.peer_id = MessagesController.getInstance(operation.account).getPeer(operation.selfId);
        address.out = true;
        MessageObject target = new MessageObject(operation.account, address, false, false);
        SendMessagesHelper.getInstance(operation.account).sendReaction(target, chosen, tag, false, false, host, () -> {
            if (!operation.tagResult(true)) return;
            MessagesController.getInstance(operation.account).getSavedReactionTags(0, true);
            if (title == null) notice(host, label("Сохранено в папку", "Saved to folder"));
            else rename(host, tag, title);
        }, error -> {
            if (!operation.tagResult(false)) return;
            failure(host, label("Сообщение сохранено, но папка не назначена. Повторить?", "The message was saved, but its folder wasn't assigned. Retry?"),
                    () -> tagSaved(host, operation, saved, tag, title));
        });
    }

    static void rename(BaseFragment host, VisibleReaction reaction, String title) {
        int account = host.getCurrentAccount();
        TLRPC.TL_messages_updateSavedReactionTag request = new TLRPC.TL_messages_updateSavedReactionTag();
        request.reaction = reaction.toTLReaction();
        request.flags |= 1;
        request.title = title;
        ConnectionsManager.getInstance(account).sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (response instanceof TLRPC.TL_boolTrue) {
                MessagesController.getInstance(account).getSavedReactionTags(0, true);
                notice(host, label("Название папки сохранено", "Folder name saved"));
            } else failure(host, label("Метка назначена, но название папки не сохранено", "The tag was assigned, but its folder name wasn't saved"),
                    () -> rename(host, reaction, title));
        }));
    }

    static void createFolder(BaseFragment host, Runnable created) {
        if (host == null || host.isFinished || host.isPaused() || host.getParentActivity() == null) return;
        if (!tagsAvailable(host.getCurrentAccount())) { premium(host); return; }
        int account = host.getCurrentAccount();
        long userId = host.getUserConfig().getClientUserId();
        pickReaction(host, reaction -> {
            if (!folderOwnerActive(host, account, userId)) return;
            askName(host, reaction, title -> {
                if (folderOwnerActive(host, account, userId)) new FolderCreation(host, reaction, title, created).start();
            });
        });
    }

    private static boolean folderOwnerActive(BaseFragment host, int account, long userId) {
        return host != null && !host.isFinished && !host.isPaused() && host.getParentActivity() != null
                && host.getCurrentAccount() == account && host.getUserConfig().getClientUserId() == userId;
    }

    private static final class FolderCreation {
        final WeakReference<BaseFragment> owner;
        final int account;
        final long userId;
        final VisibleReaction reaction;
        final String title;
        final Runnable created;
        AlertDialog progress;
        int requestId;
        boolean canceled;

        FolderCreation(BaseFragment host, VisibleReaction reaction, String title, Runnable created) {
            owner = new WeakReference<>(host);
            account = host.getCurrentAccount();
            userId = host.getUserConfig().getClientUserId();
            this.reaction = reaction;
            this.title = title;
            this.created = created;
        }

        boolean active() { return !canceled && folderOwnerActive(owner.get(), account, userId); }

        void start() {
            if (!active()) return;
            BaseFragment host = owner.get();
            progress = new AlertDialog(host.getParentActivity(), AlertDialog.ALERT_TYPE_SPINNER);
            progress.setOnCancelListener(dialog -> {
                canceled = true;
                if (requestId != 0) ConnectionsManager.getInstance(account).cancelRequest(requestId, true);
                requestId = 0;
            });
            host.showDialog(progress);
            readTags((response, error) -> {
                if (error != null) { failed(error.text); return; }
                if (!(response instanceof TLRPC.TL_messages_savedReactionsTags)
                        && !(response instanceof TLRPC.TL_messages_savedReactionsTagsNotModified)) { failed(null); return; }
                if (response instanceof TLRPC.TL_messages_savedReactionsTags) {
                    for (TLRPC.TL_savedReactionTag tag : ((TLRPC.TL_messages_savedReactionsTags) response).tags) {
                        if (reaction.isSame(tag.reaction) && (tag.count > 0 || !TextUtils.isEmpty(tag.title))) {
                            collision(tag);
                            return;
                        }
                    }
                }
                TLRPC.TL_messages_updateSavedReactionTag request = new TLRPC.TL_messages_updateSavedReactionTag();
                request.reaction = reaction.toTLReaction();
                request.flags = 1;
                request.title = title;
                send(request, (updated, updateError) -> {
                    if (updateError != null || !(updated instanceof TLRPC.TL_boolTrue)) {
                        failed(updateError == null ? null : updateError.text);
                        return;
                    }
                    readTags((verified, readError) -> {
                        if (readError != null) { failed(readError.text); return; }
                        if (verified instanceof TLRPC.TL_messages_savedReactionsTags) {
                            for (TLRPC.TL_savedReactionTag tag : ((TLRPC.TL_messages_savedReactionsTags) verified).tags) {
                                if (reaction.isSame(tag.reaction) && TextUtils.equals(title, tag.title)) {
                                    finish();
                                    if (created != null) created.run();
                                    notice(owner.get(), label("Список создан", "List created"));
                                    return;
                                }
                            }
                        }
                        failed(null);
                    });
                });
            });
        }

        void readTags(RequestDelegate callback) {
            TLRPC.TL_messages_getSavedReactionTags request = new TLRPC.TL_messages_getSavedReactionTags();
            request.hash = 0;
            send(request, callback);
        }

        void send(TLObject request, RequestDelegate callback) {
            if (!active()) { finish(); return; }
            BaseFragment host = owner.get();
            requestId = ConnectionsManager.getInstance(account).sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                requestId = 0;
                if (!active()) { finish(); return; }
                callback.run(response, error);
            }));
            ConnectionsManager.getInstance(account).bindRequestToGuid(requestId, host.getClassGuid());
        }

        void finish() {
            if (progress != null) { progress.dismiss(); progress = null; }
        }

        void collision(TLRPC.TL_savedReactionTag tag) {
            finish();
            if (!active()) return;
            BaseFragment host = owner.get();
            new AlertDialog.Builder(host.getParentActivity(), host.getResourceProvider())
                    .setTitle(label("Значок уже используется", "Icon already in use"))
                    .setMessage(label("Этот значок относится к списку «", "This icon belongs to “")
                            + MaraSavedLibraryActivity.tagLabel(tag) + label("». Выберите другой значок или откройте существующий список.",
                            "”. Choose another icon or open the existing list."))
                    .setPositiveButton(LocaleController.getString(R.string.Open), (dialog, which) -> {
                        if (active()) host.presentFragment(MaraSavedChatActivity.create(account, tag.reaction));
                    })
                    .setNeutralButton(label("Другой значок", "Another icon"), (dialog, which) -> {
                        if (active()) createFolder(host, created);
                    })
                    .setNegativeButton(LocaleController.getString(R.string.Cancel), null).show();
        }

        void failed(String reason) {
            finish();
            if (!active()) return;
            BaseFragment host = owner.get();
            String message = label("Не удалось подтвердить создание списка. Можно повторить запрос или начать с первой заметки.",
                    "Could not confirm the new list. Retry or start with your first note.");
            if (!TextUtils.isEmpty(reason)) message += "\n" + reason;
            new AlertDialog.Builder(host.getParentActivity(), host.getResourceProvider())
                    .setTitle(label("Новый список", "New list"))
                    .setMessage(message)
                    .setPositiveButton(LocaleController.getString(R.string.Retry), (dialog, which) -> {
                        if (active()) new FolderCreation(host, reaction, title, created).start();
                    })
                    .setNeutralButton(label("Написать заметку", "Write a note"), (dialog, which) -> {
                        if (active()) MaraSavedChatActivity.openFirstNote(host);
                    })
                    .setNegativeButton(LocaleController.getString(R.string.Cancel), null).show();
        }
    }

    interface ReactionChosen { void choose(VisibleReaction reaction); }
    interface NameChosen { void choose(String name); }
    static void pickReaction(BaseFragment host, ReactionChosen chosen) {
        int account = host.getCurrentAccount();
        long userId = host.getUserConfig().getClientUserId();
        if (!folderOwnerActive(host, account, userId)) return;
        ArrayList<VisibleReaction> reactions = new ArrayList<>();
        TLRPC.TL_messages_savedReactionsTags tags = host.getMessagesController().getSavedReactionTags(0);
        if (tags != null) for (TLRPC.TL_savedReactionTag tag : tags.tags) addFolderReaction(reactions, tag.reaction);
        for (TLRPC.Reaction reaction : host.getMediaDataController().getSavedReactions()) addFolderReaction(reactions, reaction);
        if (reactions.isEmpty()) for (TLRPC.TL_availableReaction reaction : host.getMediaDataController().getEnabledReactionsList()) {
            addFolderReaction(reactions, VisibleReaction.fromEmojicon(reaction).toTLReaction());
        }
        MaraReactionPicker.show(host, host.getActionBar(), SelectAnimatedEmojiDialog.TYPE_TAGS, reactions,
                new HashSet<>(), reaction -> {
                    if (folderOwnerActive(host, account, userId) && tagsAvailable(account) && !reaction.isStar) chosen.choose(reaction);
                }, () -> {
                    if (!folderOwnerActive(host, account, userId)) return;
                    try {
                        host.showDialog(new AlertDialog.Builder(host.getParentActivity(), host.getResourceProvider())
                                .setMessage(label("Не удалось открыть значки папок. Попробуйте ещё раз.", "Could not open folder icons. Please try again."))
                                .setPositiveButton(LocaleController.getString(R.string.Retry), (dialog, which) -> pickReaction(host, chosen))
                                .setNegativeButton(LocaleController.getString(R.string.Cancel), null).create());
                    } catch (RuntimeException ignored) { }
                });
    }

    private static void addFolderReaction(ArrayList<VisibleReaction> reactions, TLRPC.Reaction reaction) {
        VisibleReaction value = reaction == null ? null : VisibleReaction.fromTL(reaction);
        if (value != null && !value.isStar && !reactions.contains(value)) reactions.add(value);
    }

    static void askName(BaseFragment host, VisibleReaction reaction, NameChosen chosen) {
        EditText input = new EditText(host.getContext());
        input.setSingleLine(true);
        input.setTextColor(MaraColors.text());
        input.setHintTextColor(MaraColors.muted());
        input.setHint(label("Название папки", "Folder name"));
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
        input.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(12), AndroidUtilities.dp(20), AndroidUtilities.dp(12));
        AlertDialog dialog = new AlertDialog.Builder(host.getParentActivity(), host.getResourceProvider())
                .setTitle(label("Название папки", "Folder name")).setView(input)
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .setPositiveButton(LocaleController.getString(R.string.Save), (d, which) -> {}).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String name = input.getText().toString().trim();
            if (TextUtils.isEmpty(name)) { input.setError(label("Введите название", "Enter a name")); return; }
            dialog.dismiss();
            chosen.choose(name);
        }));
        dialog.show();
    }

    static void premium(BaseFragment host) {
        new PremiumFeatureBottomSheet(host, PremiumPreviewFragment.PREMIUM_FEATURE_SAVED_TAGS, true).show();
    }
    static void notice(BaseFragment host, String message) {
        if (host.getContext() != null) Toast.makeText(host.getContext(), message, Toast.LENGTH_SHORT).show();
    }
    private static void failure(BaseFragment host, String message, Runnable retry) {
        if (host.getParentActivity() == null || host.getParentActivity().isFinishing() || host.getParentActivity().isDestroyed()) return;
        AlertDialog.Builder alert = new AlertDialog.Builder(host.getParentActivity(), host.getResourceProvider())
                .setMessage(message).setNegativeButton(LocaleController.getString(R.string.Close), null);
        if (retry != null) alert.setPositiveButton(LocaleController.getString(R.string.Retry), (d, which) -> retry.run());
        alert.show();
    }
    static String label(String ru, String en) {
        return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en;
    }
}
