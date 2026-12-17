package org.telegram.ui.mara;

import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.SpannableStringBuilder;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.ArrayList;
import java.util.LinkedHashMap;

import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_account;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Business.BusinessChatbotController;
import org.telegram.ui.Business.ChatbotsActivity;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.UserCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.Forum.ForumUtilities;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.ProfileActivity;
import org.telegram.ui.community.CommunityEditActivity;

public final class MaraAssistantActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {
    private final long communityId;
    private LinearLayout body;
    private ScrollView scroll;
    private boolean automationLoading;
    private boolean automationFailed;
    private boolean destroyed;
    private long accountUserId;

    public MaraAssistantActivity() {
        this(0);
    }

    public MaraAssistantActivity(long communityId) {
        this.communityId = Math.abs(communityId);
    }

    @Override public boolean onFragmentCreate() {
        if (!super.onFragmentCreate()) return false;
        accountUserId = getUserConfig().getClientUserId();
        getNotificationCenter().addObserver(this, NotificationCenter.updatedChatbot);
        getNotificationCenter().addObserver(this, NotificationCenter.reloadGuestBotHints);
        getNotificationCenter().addObserver(this, NotificationCenter.reloadInlineHints);
        getNotificationCenter().addObserver(this, NotificationCenter.chatInfoDidLoad);
        getMediaDataController().loadHints(true);
        automationLoading = communityId == 0;
        return true;
    }

    @Override public View createView(Context context) {
        ThemeBind.backgroundColor(actionBar, Theme.key_windowBackgroundWhite, getResourceProvider());
        ThemeBind.actionBarTitleColor(actionBar, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        actionBar.setCastShadows(false);
        actionBar.setTitle(communityId == 0 ? text("Мой ассистент", "My assistant")
                : text("Ассистенты сообщества", "Community assistants"));
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) {
                if (id == -1) finishFragment();
                else if (id == 1) openSettings();
                else if (id == 2) reload(true);
            }
        });
        actionBar.createMenu().addItem(1, R.drawable.msg_settings);
        actionBar.createMenu().addItem(2, R.drawable.msg_retry);
        FrameLayout root = new FrameLayout(context);
        ThemeBind.backgroundColor(root, Theme.key_windowBackgroundWhite, getResourceProvider());
        scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        fragmentView = root;
        render();
        return root;
    }

    @Override public void onResume() {
        super.onResume();
        reload();
    }

    private void reload() {
        reload(false);
    }

    private void reload(boolean force) {
        if (destroyed) return;
        if (communityId == 0) {
            automationLoading = true;
            automationFailed = false;
            if (force) BusinessChatbotController.getInstance(currentAccount).invalidate(false);
            BusinessChatbotController.getInstance(currentAccount).load(value -> {
                if (destroyed) return;
                automationLoading = false;
                automationFailed = value == null;
                render();
            });
        } else {
            getMessagesController().loadFullChat(communityId, classGuid, force);
        }
        getMediaDataController().loadHints(!force);
        render();
    }

    private void render() {
        if (body == null || destroyed) return;
        int previous = scroll.getScrollY();
        body.removeAllViews();
        if (communityId == 0) {
            heading(LocaleController.getString(R.string.BusinessBots2));
            TL_account.connectedBots connected = BusinessChatbotController.getInstance(currentAccount).getValue();
            int count = 0;
            if (connected != null) {
                for (TL_account.TL_connectedBot connection : connected.connected_bots) {
                    TLRPC.User bot = getMessagesController().getUser(connection.bot_id);
                    if (!usableBot(bot)) continue;
                    botRow(bot, () -> openBot(bot));
                    count++;
                }
            }
            if (count == 0) {
                info(automationLoading ? text("Загрузка подключённого ассистента…", "Loading connected assistant…")
                        : automationFailed ? text("Не удалось загрузить подключение. Попробуйте обновить или откройте настройки.", "Could not load the connection. Refresh or open settings.")
                        : text("Ассистент пока не подключён.", "No assistant connected yet."));
            }
            action(text("Выбрать и настроить ассистента", "Choose and configure an assistant"), R.drawable.msg_settings, this::openSettings);
            info(text("Выберите бота и чаты, в которых он сможет помогать. Доступ и действия настраиваются в автоматизации чатов Telegram.",
                    "Choose a bot and the chats where it can help. Telegram chat automation controls its access and actions."));
        } else {
            TLRPC.Chat community = getMessagesController().getChat(communityId);
            heading(community == null ? text("Боты сообщества", "Community bots") : community.title);
            int count = 0;
            for (MessagesController.CommunityPeerDialog peer : accessiblePeers()) {
                if (!usableBot(peer.user)) continue;
                TLRPC.User bot = peer.user;
                botRow(bot, () -> openBot(bot));
                count++;
            }
            if (count == 0) {
                info(getMessagesController().getChatFull(communityId) == null
                        ? text("Загрузка ботов сообщества…", "Loading community bots…")
                        : text("В сообществе пока нет доступных подключённых ботов.", "This community has no accessible connected bots yet."));
            }
            if (canManageCommunity()) {
                action(text("Настройки ботов и связей сообщества", "Community bot and linked chat settings"), R.drawable.msg_settings, this::openSettings);
            }
            info(text("Здесь показаны боты, связанные с этим сообществом. Доступные настройки и модели определяет сам бот.",
                    "These bots are linked to this space. Available settings and models depend on each bot."));
        }

        heading(text("Готовые ассистенты", "Ready-made assistants"));
        action(text("Поиск публичных ботов", "Find public bots"), R.drawable.msg_search,
                () -> show(new MaraAssistantSearchActivity((host, bot) -> showBotOptions(host, bot, communityId))));
        action(text("Модель и подключение", "Model and connection"), R.drawable.msg_settings,
                () -> openModelAndConnection(this, connectedBot()));

        heading(text("Недавние гостевые боты", "Recent guest bots"));
        LinkedHashMap<Long, TLRPC.User> guests = new LinkedHashMap<>();
        for (TLRPC.TL_topPeer peer : getMediaDataController().guestBots) {
            addGuest(guests, getMessagesController().getUser(DialogObject.getPeerDialogId(peer.peer)));
        }
        for (TLRPC.User bot : guests.values()) botRow(bot, () -> showBotOptions(this, bot, communityId));
        if (guests.isEmpty()) info(text("Здесь появятся доступные гостевые боты, которыми вы пользуетесь в Telegram.",
                "Guest bots you use in Telegram will appear here."));
        else info(text("Это недавние боты с гостевым режимом, а не каталог AI-моделей. Выберите бота и чат, затем напишите запрос.",
                "These are recent guest-capable bots, not an AI model catalogue. Choose a bot and a chat, then write your request."));
        scroll.post(() -> { if (!destroyed) scroll.scrollTo(0, previous); });
    }

    private ArrayList<MessagesController.CommunityPeerDialog> accessiblePeers() {
        MessagesController.CommunityPeersDialog peers = getMessagesController().buildCommunityPeers(communityId);
        ArrayList<MessagesController.CommunityPeerDialog> result = new ArrayList<>();
        result.addAll(peers.chatsYouAreIn);
        result.addAll(peers.chatsYouCanView);
        result.addAll(peers.chatsYouCanJoin);
        return result;
    }

    private static boolean usableBot(TLRPC.User bot) {
        return bot != null && bot.bot && !bot.deleted;
    }

    private static void addGuest(LinkedHashMap<Long, TLRPC.User> guests, TLRPC.User bot) {
        if (usableBot(bot) && bot.bot_guestchat && !TextUtils.isEmpty(UserObject.getPublicUsername(bot))) guests.put(bot.id, bot);
    }

    private boolean currentAccountIsValid() {
        return !destroyed && getUserConfig().getClientUserId() == accountUserId;
    }

    private TLRPC.User connectedBot() {
        if (communityId != 0) {
            for (MessagesController.CommunityPeerDialog peer : accessiblePeers()) if (usableBot(peer.user)) return peer.user;
            return null;
        }
        TL_account.connectedBots value = BusinessChatbotController.getInstance(currentAccount).getValue();
        if (value != null) {
            for (TL_account.TL_connectedBot connected : value.connected_bots) {
                TLRPC.User bot = getMessagesController().getUser(connected.bot_id);
                if (usableBot(bot)) return bot;
            }
        }
        return null;
    }

    public static void showBotOptions(BaseFragment host, TLRPC.User candidate) {
        showBotOptions(host, candidate, 0);
    }

    private static void showBotOptions(BaseFragment host, TLRPC.User candidate, long communityId) {
        if (host == null || candidate == null || host.isFinished || host.getParentActivity() == null) return;
        final int account = host.getCurrentAccount();
        final long accountUserId = host.getUserConfig().getClientUserId();
        TLRPC.User bot = host.getMessagesController().getUser(candidate.id);
        if (!usableBot(bot)) return;
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        labels.add(text("Открыть чат с ботом", "Open bot chat"));
        actions.add(() -> openBot(host, bot));
        if (bot.bot_business) {
            labels.add(text("Настроить автоответы", "Configure chat automation"));
            actions.add(() -> {
                ChatbotsActivity settings = new ChatbotsActivity();
                settings.setCurrentAccount(account);
                settings.setInitialBot(bot);
                host.presentFragment(settings);
            });
        }
        if (bot.bot_guestchat && !TextUtils.isEmpty(UserObject.getPublicUsername(bot))) {
            labels.add(text("Вызвать в чате", "Use in a chat"));
            actions.add(() -> chooseGuestChat(host, bot, communityId));
        }
        labels.add(text("Модель и подключение", "Model and connection"));
        actions.add(() -> openModelAndConnection(host, bot));
        labels.add(text("Профиль бота", "Bot profile"));
        actions.add(() -> openBotProfile(host, bot.id, false));
        labels.add(text("Похожие боты", "Similar bots"));
        actions.add(() -> openBotProfile(host, bot.id, true));
        host.showDialog(new AlertDialog.Builder(host.getParentActivity(), host.getResourceProvider())
                .setTitle(UserObject.getUserName(bot))
                .setItems(labels.toArray(new CharSequence[0]), (dialog, index) -> {
                    if (host.getUserConfig().getClientUserId() == accountUserId && !host.isFinished) actions.get(index).run();
                }).create());
    }

    public static void openBotProfile(BaseFragment host, long botId, boolean similar) {
        if (host == null || host.isFinished) return;
        Bundle args = new Bundle();
        args.putLong("user_id", botId);
        args.putBoolean("similar", similar);
        ProfileActivity profile = new ProfileActivity(args);
        profile.setCurrentAccount(host.getCurrentAccount());
        host.presentFragment(profile);
    }

    private boolean canManageCommunity() {
        TLRPC.Chat chat = getMessagesController().getChat(communityId);
        return chat != null && !ChatObject.isNotInChat(chat)
                && ChatObject.canUserDoAction(chat, ChatObject.ACTION_MANAGE_LINKED_CHATS);
    }

    private void openSettings() {
        if (communityId == 0) {
            show(new ChatbotsActivity());
        } else if (canManageCommunity()) {
            Bundle args = new Bundle();
            args.putLong("community_id", communityId);
            show(new CommunityEditActivity(args));
        } else if (getParentActivity() != null) {
            showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                    .setTitle(text("Настройки сообщества", "Community settings"))
                    .setMessage(text("Для изменения ботов нужно право управления связями сообщества.",
                            "Managing the space's linked peers is required to change its bots."))
                    .setPositiveButton(LocaleController.getString(R.string.OK), null).create());
        }
    }

    private void openBot(TLRPC.User bot) {
        openBot(this, bot);
    }

    private static void openBot(BaseFragment host, TLRPC.User bot) {
        Bundle args = new Bundle();
        args.putLong("user_id", bot.id);
        if (!host.isFinished && host.getMessagesController().checkCanOpenChat(args, host)) {
            ChatActivity chat = new ChatActivity(args);
            chat.setCurrentAccount(host.getCurrentAccount());
            host.presentFragment(chat);
        }
    }

    private static void chooseGuestChat(BaseFragment host, TLRPC.User bot, long communityId) {
        final int account = host.getCurrentAccount();
        final long accountUserId = host.getUserConfig().getClientUserId();
        String username = UserObject.getPublicUsername(bot);
        if (TextUtils.isEmpty(username)) return;
        Bundle args = new Bundle();
        args.putBoolean("onlySelect", true);
        args.putBoolean("canSelectTopics", true);
        args.putBoolean("checkCanWrite", true);
        args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_FORWARD);
        if (communityId != 0) args.putLong("community_id", communityId);
        DialogsActivity chooser = new DialogsActivity(args);
        chooser.setCurrentAccount(account);
        chooser.setDelegate((picker, selected, message, param, notify, schedule, repeat, topics) -> {
            if (host.isFinished || host.getUserConfig().getClientUserId() != accountUserId
                    || picker.getCurrentAccount() != account || selected.isEmpty()) return false;
            long dialogId = selected.get(0).dialogId;
            long topicId = selected.get(0).topicId;
            if (DialogObject.isEncryptedDialog(dialogId)) {
                BulletinFactory.of(picker).createErrorBulletin(text("Для гостевого бота выберите обычный чат.",
                        "Choose a regular chat for the guest bot.")).show();
                return false;
            }
            if (host.getMessagesController().isCommunity(dialogId)) {
                BulletinFactory.of(picker).createErrorBulletin(text("Выберите чат внутри сообщества.",
                        "Choose a chat inside the space.")).show();
                return false;
            }
            TLRPC.Chat selectedChat = dialogId < 0 ? host.getMessagesController().getChat(-dialogId) : null;
            if (ChatObject.isMonoForum(selectedChat) || ChatObject.isChannelAndNotMegaGroup(selectedChat)) {
                BulletinFactory.of(picker).createErrorBulletin(text("Гостевого бота можно вызвать в личном чате или группе, но не в канале или чате канала.",
                        "Guest bots work in private chats and groups, not channels or channel chats.")).show();
                return false;
            }
            Bundle chatArgs = new Bundle();
            chatArgs.putLong(dialogId > 0 ? "user_id" : "chat_id", Math.abs(dialogId));
            if (!host.getMessagesController().checkCanOpenChat(chatArgs, picker)) return false;
            ChatActivity chat = new ChatActivity(chatArgs) {
                private boolean prepared;
                @Override public void onTransitionAnimationEnd(boolean open, boolean backward) {
                    super.onTransitionAnimationEnd(open, backward);
                    if (open && !backward && !prepared) {
                        prepared = true;
                        prepareGuestMention(this, username, dialogId, topicId);
                    }
                }
            };
            chat.setCurrentAccount(account);
            if (selected.get(0).topicId != 0) ForumUtilities.applyTopic(chat, selected.get(0));
            boolean opened = picker.presentFragment(chat, true);
            if (opened && topics != null) picker.removeSelfFromStack();
            return opened;
        });
        host.presentFragment(chooser);
    }

    private static void prepareGuestMention(ChatActivity chat, String username, long dialogId, long topicId) {
        org.telegram.ui.Components.ChatActivityEnterView input = chat.getChatActivityEnterView();
        if (input == null || chat.getParentActivity() == null) return;
        TLRPC.DraftMessage draft = chat.getMediaDataController().getDraft(dialogId, topicId);
        if (draft != null && draft.rich_message != null || chat.getMediaDataController().getDraftVoice(dialogId, topicId) != null) {
            chat.showDialog(new AlertDialog.Builder(chat.getParentActivity(), chat.getResourceProvider())
                    .setMessage(text("В чате есть форматированный или голосовой черновик. Он сохранён без изменений. Упоминание бота можно добавить после завершения черновика.",
                            "This chat has a rich-text or voice draft. It was kept unchanged. Add the bot's mention after finishing the draft."))
                    .setPositiveButton(LocaleController.getString(R.string.OK), null).create());
            return;
        }
        CharSequence current = input.getFieldText();
        String prefix = "@" + username;
        String content = current == null ? "" : current.toString();
        java.util.regex.Matcher leading = java.util.regex.Pattern.compile("^@[A-Za-z0-9_]+(?=\\s|$)").matcher(content);
        if (leading.find()) {
            if (leading.group().equalsIgnoreCase(prefix)) return;
            int end = leading.end();
            chat.showDialog(new AlertDialog.Builder(chat.getParentActivity(), chat.getResourceProvider())
                    .setMessage(text("В черновике уже указано другое упоминание. Заменить его на выбранного бота, сохранив остальной текст?",
                            "The draft starts with another mention. Replace it with this bot and keep the remaining text?"))
                    .setPositiveButton(text("Заменить упоминание", "Replace mention"), (d, which) -> {
                        SpannableStringBuilder updated = new SpannableStringBuilder(current);
                        updated.replace(0, end, prefix + (end == content.length() ? " " : ""));
                        input.setFieldText(updated);
                    })
                    .setNegativeButton(text("Оставить черновик", "Keep draft"), null).create());
            return;
        }
        SpannableStringBuilder updated = new SpannableStringBuilder(prefix + " ");
        if (current != null) updated.append(current);
        input.setFieldText(updated);
    }

    private void show(BaseFragment next) {
        next.setCurrentAccount(currentAccount);
        presentFragment(next);
    }

    public static void openModelAndConnection(BaseFragment host, TLRPC.User bot) {
        if (host == null || host.getParentActivity() == null) return;
        final long botId = bot == null ? 0 : bot.id;
        BaseFragment page = new BaseFragment() {
            @Override public View createView(Context context) {
                actionBar.setTitle(text("Модель и подключение", "Model and connection"));
                actionBar.setBackButtonImage(R.drawable.ic_ab_back);
                actionBar.setCastShadows(false);
                ThemeBind.backgroundColor(actionBar, Theme.key_windowBackgroundWhite, getResourceProvider());
                ThemeBind.actionBarTitleColor(actionBar, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
                actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
                    @Override public void onItemClick(int id) { if (id == -1) finishFragment(); }
                });
                ScrollView root = new ScrollView(context);
                ThemeBind.backgroundColor(root, Theme.key_windowBackgroundWhite, getResourceProvider());
                LinearLayout content = new LinearLayout(context);
                content.setOrientation(LinearLayout.VERTICAL);
                root.addView(content);
                HeaderCell heading = new HeaderCell(context, getResourceProvider());
                heading.setText(text("Готовый бот", "Ready-made bot"));
                content.addView(heading);
                TLRPC.User selected = getMessagesController().getUser(botId);
                TextInfoPrivacyCell description = new TextInfoPrivacyCell(context, getResourceProvider());
                description.setText(text("Модель, тариф и доступные интеграции выбираются в настройках самого бота.",
                        "Models, pricing and integrations are managed in the bot's own settings."));
                content.addView(description);
                if (usableBot(selected)) {
                    TextCell open = new TextCell(context, getResourceProvider());
                    open.setTextAndIcon(text("Открыть бота", "Open bot"), R.drawable.msg_bot, false);
                    open.setBackground(Theme.getSelectorDrawable(false));
                    open.setOnClickListener(v -> {
                        Bundle args = new Bundle();
                        args.putLong("user_id", selected.id);
                        if (getMessagesController().checkCanOpenChat(args, this)) {
                            ChatActivity chat = new ChatActivity(args);
                            chat.setCurrentAccount(currentAccount);
                            presentFragment(chat);
                        }
                    });
                    content.addView(open);
                    TextInfoPrivacyCell capabilities = new TextInfoPrivacyCell(context, getResourceProvider());
                    capabilities.setText(selected.bot_business
                            ? text("Этот бот поддерживает автоматизацию чатов. Права и чаты выбираются перед сохранением подключения.",
                                    "This bot supports chat automation. Permissions and chats are selected before saving the connection.")
                            : text("Этот бот не поддерживает подключение к вашему аккаунту для автоматизации чатов. С ним можно общаться в его чате.",
                                    "This bot cannot be connected to your account for chat automation. You can talk to it in its own chat."));
                    content.addView(capabilities);
                } else {
                    TextInfoPrivacyCell empty = new TextInfoPrivacyCell(context, getResourceProvider());
                    empty.setText(text("Сначала выберите готового ассистента в каталоге или поиске.", "Choose an assistant from the catalogue or search first."));
                    content.addView(empty);
                }
                TextCell api = new TextCell(context, getResourceProvider());
                api.setTextAndValue(text("Своё API-подключение", "Custom API connection"), text("Пока недоступно", "Not available yet"), false);
                api.setEnabled(false);
                content.addView(api);
                TextInfoPrivacyCell unavailable = new TextInfoPrivacyCell(context, getResourceProvider());
                unavailable.setText(text("Прямое подключение провайдера моделей в этой сборке ещё не реализовано.",
                        "Direct model provider connections are not implemented in this build yet."));
                content.addView(unavailable);
                return fragmentView = root;
            }
        };
        page.setCurrentAccount(host.getCurrentAccount());
        host.presentFragment(page);
    }

    private void heading(CharSequence title) {
        HeaderCell header = new HeaderCell(getContext(), getResourceProvider());
        header.setText(title);
        body.addView(header, new LinearLayout.LayoutParams(-1, -2));
    }

    private void botRow(TLRPC.User bot, Runnable click) {
        UserCell row = new UserCell(getContext(), 0, 0, false, getResourceProvider());
        String username = UserObject.getPublicUsername(bot);
        row.setData(bot, null, TextUtils.isEmpty(username) ? LocaleController.getString(R.string.Bot) : "@" + username, 0, true);
        row.setBackground(Theme.getSelectorDrawable(false));
        row.setOnClickListener(view -> click.run());
        body.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private void action(String label, int icon, Runnable click) {
        TextCell row = new TextCell(getContext(), getResourceProvider());
        row.setTextAndIcon(label, icon, false);
        row.setBackground(Theme.getSelectorDrawable(false));
        row.setOnClickListener(view -> click.run());
        body.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }

    private void info(String text) {
        TextInfoPrivacyCell cell = new TextInfoPrivacyCell(getContext(), getResourceProvider());
        cell.setText(text);
        body.addView(cell, new LinearLayout.LayoutParams(-1, -2));
    }

    private static String text(String ru, String en) {
        return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en;
    }

    @Override public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.chatInfoDidLoad) {
            if (communityId == 0 || args.length == 0 || !(args[0] instanceof TLRPC.ChatFull)
                    || ((TLRPC.ChatFull) args[0]).id != communityId) return;
        }
        render();
    }

    @Override public void onThemeColorsChanged() {
        super.onThemeColorsChanged();
        render();
    }

    @Override public void onFragmentDestroy() {
        destroyed = true;
        getNotificationCenter().removeObserver(this, NotificationCenter.updatedChatbot);
        getNotificationCenter().removeObserver(this, NotificationCenter.reloadGuestBotHints);
        getNotificationCenter().removeObserver(this, NotificationCenter.reloadInlineHints);
        getNotificationCenter().removeObserver(this, NotificationCenter.chatInfoDidLoad);
        super.onFragmentDestroy();
    }
}
