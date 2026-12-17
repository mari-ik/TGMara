package org.telegram.ui.mara;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import dev.enodia.spaces.ui.feed.PublicationCard;
import dev.enodia.spaces.ui.gifts.GiftShowcaseView;
import dev.enodia.spaces.ui.gifts.ShowcaseTheme;
import dev.enodia.spaces.ui.home.HomeViews;
import dev.enodia.spaces.ui.identity.IdentityPresentation;
import dev.enodia.spaces.ui.messaging.MessagingViews;
import dev.enodia.spaces.ui.space.SpaceViews;
import dev.enodia.spaces.ui.style.ConceptTypography;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.CallLogActivity;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.ContactsActivity;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.MainTabsActivity;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.NewsActivity;
import org.telegram.ui.ProfileActivity;
import org.telegram.ui.SettingsActivity;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.FragmentSearchField;
import org.telegram.ui.Components.MediaActivity;
import org.telegram.ui.Components.SharedMediaLayout;
import org.telegram.ui.Components.blur3.utils.Blur3Utils;
import org.telegram.ui.Stars.StarGiftSheet;
import org.telegram.ui.Stars.StarsController;
import org.telegram.ui.community.CommunityCreateActivity;
import org.telegram.ui.concept.TelegramGiftShowcaseAdapter;
import org.telegram.ui.concept.TelegramGiftTheme;
import org.telegram.utils.glass.source.GlassSourceRenderNode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;

public final class MaraSurfaceFragment extends BaseFragment implements NotificationCenter.NotificationCenterDelegate,
        MainTabsActivity.TabFragmentDelegate, HomeViews.Actions {
    private String mode;
    private long peerId;
    private final boolean mainTab;
    MaraCommunicationActivity communicationHost;
    private FrameLayout content;
    private View primaryScroll;
    private final WeakHashMap<View, int[]> baseScrollPadding = new WeakHashMap<>();
    private final WeakHashMap<View, Integer> baseOverlayBottom = new WeakHashMap<>();
    private ViewTreeObserver glassScrollObserver;
    private final ViewTreeObserver.OnScrollChangedListener glassScrollChanged = () -> glassEngine.invalidateScroll();
    private ActionBarMenuItem sectionItem;
    private ActionBarMenuItem overflowItem;
    private int insetLeft, insetTop, insetRight, insetBottom;
    private int scrollY;
    private String query = "";
    private boolean profileCommunitiesLoading;
    private boolean profileCommunitiesFailed;
    private org.json.JSONObject homeStructure;
    private String homeStructureLanguage;
    private String renderedHomeSignature;
    private android.widget.ScrollView homeScroll;
    private long homeScrollTime;
    private List<HomeViews.Tile> shortcutOptions = Collections.emptyList();
    private String spaceTab = "overview";
    private String profileTab = "wall";
    private String spaceQuery = "";
    private int spaceFilter;
    private boolean spaceSortByName;
    private String roomFilter = "all";
    private String roomQuery = "";
    private long roomQueryPeer;
    private LinearLayout roomPanel;
    private TextView roomEmpty;
    private boolean roomDataLoaded;
    private final LinkedHashMap<Long, MaraRoomCell> roomCells = new LinkedHashMap<>();
    private final LinkedHashMap<String, TextView> roomFilterChips = new LinkedHashMap<>();
    private final Set<String> selected = new LinkedHashSet<>();
    private final java.util.Map<Integer, Boolean> expanded = new LinkedHashMap<>();
    private final ArrayList<ImageReceiver> artwork = new ArrayList<>();
    private final LinkedHashMap<Long, PeerDrawable> communityAvatars = new LinkedHashMap<>();
    private final ArrayList<TLRPC.Message> wall = new ArrayList<>();
    private long wallPeer;
    private boolean wallLoading;
    private boolean wallFailed;
    private boolean active;
    private boolean refreshPending;
    private TelegramGiftShowcaseAdapter giftsAdapter;
    private MaraOfficialNews officialNews;
    private LinearLayout spaceSection, spaceTabStrip;
    private TextView spaceDescription;
    private long spaceSectionPeer;
    private String spaceHeroVersion;
    private int spaceBodyArtworkStart;
    private MaraSpaceStream spaceFeed, spaceLibrary;
    private final Runnable localProfileChanged = this::refresh;

    public MaraSurfaceFragment(String mode, boolean mainTab) {
        this(mode, 0, mainTab);
    }

    public MaraSurfaceFragment(String mode, long peerId, boolean mainTab) {
        this.mode = mode;
        this.peerId = peerId;
        this.mainTab = mainTab;
    }

    @Override
    public boolean onFragmentCreate() {
        MaraLocalProfiles.addListener(currentAccount, localProfileChanged);
        NotificationCenter center = getNotificationCenter();
        center.addObserver(this, NotificationCenter.dialogsNeedReload);
        center.addObserver(this, NotificationCenter.userInfoDidLoad);
        center.addObserver(this, NotificationCenter.chatInfoDidLoad);
        center.addObserver(this, NotificationCenter.updateInterfaces);
        center.addObserver(this, NotificationCenter.starUserGiftsLoaded);
        selected.addAll(Arrays.asList("spaces", "personal_chat", "saved", "assistant", "updates"));
        String savedShortcuts = preferences().getString("shortcut_order", "");
        if (!savedShortcuts.isEmpty()) {
            try {
                org.json.JSONArray values = new org.json.JSONArray(savedShortcuts);
                LinkedHashSet<String> restored = new LinkedHashSet<>();
                for (int index = 0; index < values.length(); index++) restored.add(values.getString(index));
                selected.clear();
                selected.addAll(restored);
            } catch (org.json.JSONException ignored) {}
        }
        expanded.put(0, true);
        if ("home".equals(mode) || "spaces".equals(mode) || "profile".equals(mode)) {
            loadCommunities();
        }
        if ("profile".equals(mode)) {
            TLRPC.User user = getUserConfig().getCurrentUser();
            if (user != null) getMessagesController().loadFullUser(user, classGuid, false);
            StarsController.getInstance(currentAccount).getProfileGiftsList(getUserConfig().getClientUserId()).load();
        }
        if ("space".equals(mode) && peerId != 0) getMessagesController().loadFullChat(Math.abs(peerId), classGuid, false);
        return super.onFragmentCreate();
    }

    @Override
    public boolean isSupportEdgeToEdge() { return true; }

    @Override
    public boolean isLightStatusBar() {
        return androidx.core.graphics.ColorUtils.calculateLuminance(MaraColors.background()) > .7;
    }

    @Override
    public View createView(Context context) {
        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(MaraColors.background());
        content = new FrameLayout(context);
        content.setBackgroundColor(MaraColors.background());
        root.addView(content, new FrameLayout.LayoutParams(-1, -1));
        MaraNativeHeader.configure(actionBar, context);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) {
                if (id == -1) back();
                else if (id == 730511) route("settings");
                else if (id == 730513) org.telegram.messenger.mara.MaraUpdater.check(true);
            }
        });
        overflowItem = actionBar.createMenu().addItem(730510, R.drawable.ic_ab_other);
        overflowItem.setContentDescription(text("Меню", "Menu"));
        overflowItem.addSubItem(730511, R.drawable.msg_settings, text("Настройки", "Settings"));
        overflowItem.addSubItem(730513, R.drawable.msg_download, text("Проверить обновления", "Check for updates"));
        root.addView(actionBar, new FrameLayout.LayoutParams(-1, ActionBar.getCurrentActionBarHeight(), Gravity.TOP));
        fragmentView = root;
        if (mainTab) {
            FrameLayout capturedContent = content;
            getBaseSimpleGlass().setViews(root, (View) null, getResourceProvider());
            getBaseSimpleGlass().setCapture((canvas, position) ->
                    Blur3Utils.captureRelativeParent((localCanvas, localPosition) -> {
                        int saved = localCanvas.save();
                        localCanvas.clipRect(localPosition);
                        capturedContent.draw(localCanvas);
                        localCanvas.restoreToCount(saved);
                    }, canvas, position, capturedContent, root));
        }
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root, this::onInsetsInternal);
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                watchGlassScroll(mainTab ? view : null);
                androidx.core.view.ViewCompat.requestApplyInsets(view);
                view.post(() -> MaraDockMenu.install(MaraSurfaceFragment.this));
            }
            @Override public void onViewDetachedFromWindow(View view) { watchGlassScroll(null); }
        });
        root.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> applyContentInsets());
        onInsets(0, AndroidUtilities.statusBarHeight, 0, 0);
        render();
        return root;
    }

    @Override public GlassSourceRenderNode getGlassSource() { return mainTab ? getBaseSimpleGlass().getGlassSource() : null; }
    @Override public GlassSourceRenderNode getFrostedGlassSource() { return mainTab ? getBaseSimpleGlass().getFrostedGlassSource() : null; }

    private void watchGlassScroll(View root) {
        if (glassScrollObserver != null && glassScrollObserver.isAlive()) glassScrollObserver.removeOnScrollChangedListener(glassScrollChanged);
        glassScrollObserver = root == null ? null : root.getViewTreeObserver();
        if (glassScrollObserver != null) glassScrollObserver.addOnScrollChangedListener(glassScrollChanged);
    }

    private View findPrimaryScroll(View view) {
        if (view.getVisibility() == View.GONE) return null;
        if (view instanceof android.widget.ScrollView) return view;
        if (view instanceof androidx.recyclerview.widget.RecyclerView) {
            androidx.recyclerview.widget.RecyclerView.LayoutManager manager = ((androidx.recyclerview.widget.RecyclerView) view).getLayoutManager();
            if (manager != null && manager.canScrollVertically()) return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View scroll = findPrimaryScroll(group.getChildAt(i));
                if (scroll != null) return scroll;
            }
        }
        return null;
    }

    private void applyDockPadding(int dock) {
        if (primaryScroll == null) return;
        int[] padding = baseScrollPadding.get(primaryScroll);
        if (padding == null) {
            padding = new int[]{primaryScroll.getPaddingLeft(), primaryScroll.getPaddingTop(), primaryScroll.getPaddingRight(), primaryScroll.getPaddingBottom()};
            baseScrollPadding.put(primaryScroll, padding);
        }
        if (primaryScroll.getPaddingBottom() != padding[3] + dock) primaryScroll.setPadding(padding[0], padding[1], padding[2], padding[3] + dock);
        ((ViewGroup) primaryScroll).setClipToPadding(false);
        if (content.getChildCount() == 0 || !(content.getChildAt(0) instanceof FrameLayout)) return;
        FrameLayout page = (FrameLayout) content.getChildAt(0);
        for (int i = 0; i < page.getChildCount(); i++) {
            View child = page.getChildAt(i);
            FrameLayout.LayoutParams layout = (FrameLayout.LayoutParams) child.getLayoutParams();
            if ((layout.gravity & Gravity.VERTICAL_GRAVITY_MASK) != Gravity.BOTTOM) continue;
            Integer bottom = baseOverlayBottom.get(child);
            if (bottom == null) { bottom = layout.bottomMargin; baseOverlayBottom.put(child, bottom); }
            if (layout.bottomMargin != bottom + dock) { layout.bottomMargin = bottom + dock; child.setLayoutParams(layout); }
        }
    }

    @Override
    public void onInsets(int left, int top, int right, int bottom) {
        insetLeft = left;
        insetTop = top;
        insetRight = right;
        insetBottom = bottom;
        applyContentInsets();
    }

    private void applyContentInsets() {
        if (content == null || fragmentView == null) return;
        int safeTop = Math.max(insetTop, AndroidUtilities.statusBarHeight);
        int safeBottom = insetBottom;
        androidx.core.view.WindowInsetsCompat window = androidx.core.view.ViewCompat.getRootWindowInsets(fragmentView);
        if (window != null && fragmentView.getHeight() > 0) {
            androidx.core.graphics.Insets system = AndroidUtilities.getDefaultWindowInsets(window, false);
            int[] position = new int[2];
            fragmentView.getLocationOnScreen(position);
            safeTop = Math.max(0, system.top - Math.max(0, position[1]));
            int outsideBottom = Math.max(0, fragmentView.getRootView().getHeight() - position[1] - fragmentView.getHeight());
            safeBottom = Math.max(0, system.bottom - outsideBottom);
        }
        int dock = mainTab ? AndroidUtilities.dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS) : 0;
        if (primaryScroll == null) safeBottom += dock;
        else applyDockPadding(dock);
        int headerHeight = ActionBar.getCurrentActionBarHeight();
        if (actionBar != null && actionBar.getParent() == fragmentView) {
            FrameLayout.LayoutParams header = (FrameLayout.LayoutParams) actionBar.getLayoutParams();
            if (header.topMargin != safeTop || header.height != headerHeight) {
                header.topMargin = safeTop;
                header.height = headerHeight;
                actionBar.setLayoutParams(header);
            }
        }
        safeTop += headerHeight;
        int left = mainTab ? 0 : insetLeft;
        int right = mainTab ? 0 : insetRight;
        FrameLayout.LayoutParams layout = (FrameLayout.LayoutParams) content.getLayoutParams();
        if (layout.leftMargin != left || layout.topMargin != safeTop
                || layout.rightMargin != right || layout.bottomMargin != safeBottom) {
            layout.setMargins(left, safeTop, right, safeBottom);
            content.setLayoutParams(layout);
        }
    }

    @Override
    public void onThemeColorsChanged() {
        super.onThemeColorsChanged();
        if (fragmentView != null) fragmentView.setBackgroundColor(MaraColors.background());
        if (content != null) { content.setBackgroundColor(MaraColors.background()); render(); }
    }

    private SharedPreferences preferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences("mara_ui_" + getUserConfig().getClientUserId(), Context.MODE_PRIVATE);
    }

    private void render() {
        if (content == null) return;
        updateHeader();
        MaraProfilePalette.refreshColors();
        releaseArtwork();
        homeScroll = null;
        spaceSection = null;
        spaceTabStrip = null;
        spaceDescription = null;
        clearRoomViews();
        content.removeAllViews();
        primaryScroll = null;
        View page;
        switch (mode) {
            case "home": page = home(); break;
            case "chats":
            case "bots": page = chats(); break;
            case "spaces": page = spaces(); break;
            case "space": page = space(); break;
            case "profile": page = profile(); break;
            default: page = home();
        }
        if (!"profile".equals(mode)) MaraSurfaceStyle.apply(page);
        MaraTypography.apply(page);
        content.addView(page, new FrameLayout.LayoutParams(-1, -1));
        if (mainTab) primaryScroll = findPrimaryScroll(page);
        applyContentInsets();
        glassEngine.invalidate();
    }

    private void updateHeader() {
        MaraNativeHeader.configure(actionBar, getContext());
        actionBar.setBackButtonImage("space".equals(mode) || !mainTab ? R.drawable.ic_ab_back : 0);
        if ("profile".equals(mode)) actionBar.setTitle(text("Мой профиль", "My profile"));
        if (sectionItem != null) sectionItem.setVisibility(View.GONE);
        if ("spaces".equals(mode) || "space".equals(mode)) {
            sectionItem = MaraNativeHeader.addCommunicationSwitch(actionBar, true, () -> route("chats"),
                    MaraLocalProfiles.hasSpaceScope(currentAccount));
            sectionItem.setVisibility(View.VISIBLE);
        }
    }

    private View withoutConceptHeader(View page, boolean divider) {
        if (page instanceof FrameLayout && ((FrameLayout) page).getChildCount() > 0) {
            withoutConceptHeader(((FrameLayout) page).getChildAt(0), divider);
        }
        if (page instanceof LinearLayout) {
            LinearLayout root = (LinearLayout) page;
            if (root.getChildCount() > 0) root.getChildAt(0).setVisibility(View.GONE);
            if (divider && root.getChildCount() > 1) root.getChildAt(1).setVisibility(View.GONE);
        }
        return page;
    }

    private View home() {
        HomeViews views = new HomeViews(getContext(), MaraColors.home(), this::label, this::drawable, this);
        ArrayList<HomeViews.Tile> features = structureTiles("features");
        ArrayList<HomeViews.Tile> markets = structureTiles("categories");
        ArrayList<HomeViews.Tile> options = homeShortcutOptions();
        ArrayList<HomeViews.Tile> shortcuts = new ArrayList<>();
        shortcutOptions = options;
        renderedHomeSignature = homeSignature(options);
        for (String id : selected) {
            for (HomeViews.Tile tile : options) if (tile.id.equals(id)) shortcuts.add(tile);
        }
        View dashboard = withoutConceptHeader(views.home(shortcuts, features,
                markets,
                scrollY, value -> {
                    scrollY = value;
                    homeScrollTime = android.os.SystemClock.uptimeMillis();
                }), true);
        MaraHomePresentation.compact(dashboard);
        MaraHomePresentation.removeMarketing(dashboard);
        LinearLayout body = MaraHomePresentation.body(dashboard);
        if (body != null) {
            for (android.view.ViewParent parent = body.getParent(); parent != null; parent = parent.getParent()) {
                if (parent instanceof android.widget.ScrollView) {
                    homeScroll = (android.widget.ScrollView) parent;
                    break;
                }
            }
            MaraHomePresentation.addMarketTile(body, text("Маркет расширений", "Extension market"),
                    text("Боты и мини-приложения", "Bots and mini apps"), this::openMarket);
            if (officialNews == null) officialNews = new MaraOfficialNews(this, (dialog, message) -> openPeer(dialog, message));
            LinearLayout.LayoutParams newsPosition = new LinearLayout.LayoutParams(-1, -2);
            newsPosition.topMargin = AndroidUtilities.dp(4);
            newsPosition.bottomMargin = AndroidUtilities.dp(6);
            body.addView(officialNews.view(getContext()), newsPosition);
        }
        return dashboard;
    }

    private ArrayList<HomeViews.Tile> homeShortcutOptions() {
        ArrayList<HomeViews.Tile> options = new ArrayList<>();
        options.add(tile("spaces", text("Мои сообщества", "My communities"), text("Все мои сообщества", "All my communities"), "layers"));
        long personal = personalDialog();
        if (selected.contains("personal_chat")) options.add(tile("personal_chat", personal == 0 ? text("Личный чат", "Personal chat") : peerName(personal),
                text("Личный чат", "Personal chat"), personal == 0 ? "chat" : "peer:" + personal));
        options.add(tile("saved", text("Избранное", "Saved Messages"), text("Заметки и списки", "Notes and lists"), "bookmark"));
        options.add(tile("assistant", text("Мой ассистент", "My assistant"), text("Личный помощник", "Personal assistant"), "bot"));
        options.add(tile("updates", text("Обновления Telegram", "Telegram updates"), "Telegram", "send"));
        options.add(tile("profile", text("Мой профиль", "My profile"), UserObject.getUserName(getUserConfig().getCurrentUser()), "peer:" + getUserConfig().getClientUserId()));
        for (String id : selected) if (id.startsWith("peer:")) {
            try { options.add(MaraHomeShortcutsEditor.peerTile(this, Long.parseLong(id.substring(5)))); }
            catch (NumberFormatException ignored) { }
        }
        return options;
    }

    private String homeSignature(List<HomeViews.Tile> options) {
        StringBuilder value = new StringBuilder();
        value.append(getUserConfig().getClientUserId()).append('|')
                .append(LocaleController.getInstance().getCurrentLocale().toLanguageTag()).append('|');
        HomeViews.Theme colors = MaraColors.home();
        value.append(colors.background).append('|').append(colors.surface).append('|')
                .append(colors.text).append('|').append(colors.muted).append('|')
                .append(colors.accent).append('|').append(colors.selected).append('|')
                .append(colors.line).append('|').append(colors.actionText).append('|');
        for (String id : selected) {
            value.append(id).append('\u0000');
            for (HomeViews.Tile tile : options) {
                if (!id.equals(tile.id)) continue;
                value.append(tile.title).append('\u0000').append(tile.subtitle).append('\u0000')
                        .append(tile.artwork).append('\u0000').append(tile.unread).append('|');
                if (tile.artwork != null && tile.artwork.startsWith("peer:")) {
                    try {
                        long dialog = Long.parseLong(tile.artwork.substring(5));
                        TLObject peer = peerForDialog(dialog);
                        TLRPC.User user = peer instanceof TLRPC.User ? (TLRPC.User) peer : null;
                        TLRPC.Chat chat = peer instanceof TLRPC.Chat ? (TLRPC.Chat) peer : null;
                        TLRPC.FileLocation small = null;
                        if (user != null && user.photo != null) {
                            value.append(user.photo.photo_id).append('|').append(user.photo.dc_id).append('|');
                            small = user.photo.photo_small;
                        } else if (chat != null && chat.photo != null) {
                            value.append(chat.photo.photo_id).append('|').append(chat.photo.dc_id).append('|');
                            small = chat.photo.photo_small;
                        }
                        if (small != null) value.append(small.volume_id).append('|').append(small.local_id);
                    } catch (NumberFormatException ignored) {}
                }
                value.append('\u0000');
                break;
            }
        }
        return value.toString();
    }

    private void refreshHome() {
        if (officialNews != null) officialNews.refreshIfNeeded();
        ArrayList<HomeViews.Tile> options = homeShortcutOptions();
        shortcutOptions = options;
        if (homeSignature(options).equals(renderedHomeSignature)) return;
        if (android.os.SystemClock.uptimeMillis() - homeScrollTime < 180) {
            refresh();
            return;
        }
        render();
    }

    private org.json.JSONObject homeStructure() {
        String language = "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? "ru" : "en";
        if (homeStructure == null || !language.equals(homeStructureLanguage)) {
            try (java.io.InputStream input = getContext().getAssets().open("mara-home-" + language + ".json")) {
                java.io.ByteArrayOutputStream data = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) data.write(buffer, 0, count);
                homeStructure = new org.json.JSONObject(data.toString("UTF-8"));
                homeStructureLanguage = language;
            } catch (java.io.IOException | org.json.JSONException error) {
                throw new IllegalStateException("Home presentation is unavailable", error);
            }
        }
        return homeStructure;
    }

    private ArrayList<HomeViews.Tile> structureTiles(String section) {
        ArrayList<HomeViews.Tile> result = new ArrayList<>();
        org.json.JSONArray items = homeStructure().optJSONArray(section);
        if (items == null) return result;
        for (int index = 0; index < items.length(); index++) {
            org.json.JSONObject item = items.optJSONObject(index);
            if (item == null) continue;
            String title = item.optString("title", item.optString("label"));
            String artwork = item.isNull("logo") ? item.optString("icon") : item.optString("logo", item.optString("icon"));
            result.add(new HomeViews.Tile(item.optString("id"), title, item.optString("summary"), artwork,
                    0, "cocoon".equals(item.optString("id"))));
        }
        return result;
    }

    private long personalDialog() {
        for (TLRPC.Dialog dialog : getMessagesController().getAllDialogs()) {
            if (dialog.id <= 0 || dialog.id == getUserConfig().getClientUserId()) continue;
            TLRPC.User user = getMessagesController().getUser(dialog.id);
            if (user != null && !user.deleted && !user.bot && !user.support) return dialog.id;
        }
        return 0;
    }

    @Override
    public boolean isAvailable(String action, String id) {
        if (HomeViews.MARKET.equals(action) || HomeViews.CATEGORY.equals(action)) {
            return id.isEmpty() || "bots".equals(id) || "miniapps".equals(id);
        }
        if (HomeViews.FEATURE.equals(action)) return Arrays.asList("premium", "stars", "gifts", "wallet", "fragment", "cocoon").contains(id);
        if (HomeViews.SHORTCUT.equals(action)) return !"personal_chat".equals(id) || personalDialog() != 0;
        return true;
    }

    private HomeViews.Tile tile(String id, String title, String subtitle, String icon) {
        return new HomeViews.Tile(id, title, subtitle, icon);
    }

    private View chats() {
        MessagingViews views = new MessagingViews(getContext(), MaraColors.home(), this::drawable, this::label);
        return views.chatsDirectory(text("Общение", "Communication"), null, null,
                text("Поиск", "Search"), query, value -> query = value,
                Collections.singletonList(Arrays.asList(
                        new MessagingViews.Control(text("Чаты", "Chats"), "chats".equals(mode), () -> show(new MaraSurfaceFragment("chats", false))),
                        new MessagingViews.Control(text("Контакты", "Contacts"), false, () -> route("contacts")),
                        new MessagingViews.Control(text("Сообщества", "Communities"), false, () -> route("spaces")))),
                this::entries, text("Пока ничего нет", "Nothing here yet"), scrollY, value -> scrollY = value,
                this::back, null, this::menu);
    }

    private List<MessagingViews.Entry> entries() {
        ArrayList<MessagingViews.Entry> result = new ArrayList<>();
        String filter = query.toLowerCase(Locale.ROOT);
        for (TLRPC.Dialog dialog : getMessagesController().getAllDialogs()) {
            if (dialog.id == 0) continue;
            long identityId = dialog.id;
            if (DialogObject.isEncryptedDialog(dialog.id)) {
                TLRPC.EncryptedChat encrypted = getMessagesController().getEncryptedChat(DialogObject.getEncryptedChatId(dialog.id));
                if (encrypted == null || "bots".equals(mode)) continue;
                identityId = encrypted.user_id;
            } else if (dialog.id > 0) {
                TLRPC.User user = getMessagesController().getUser(dialog.id);
                if (user == null || user.deleted || "bots".equals(mode) && !user.bot) continue;
            } else {
                TLRPC.Chat chat = getMessagesController().getChat(-dialog.id);
                if (chat == null || ChatObject.isNotInChat(chat) || "bots".equals(mode)) continue;
            }
            String name = peerName(identityId);
            if (!name.toLowerCase(Locale.ROOT).contains(filter)) continue;
            ArrayList<MessageObject> last = getMessagesController().dialogMessage.get(dialog.id);
            MessageObject message = last == null || last.isEmpty() ? null : last.get(0);
            String preview = message == null || message.messageText == null ? "" : message.messageText.toString();
            String time = dialog.last_message_date > 0 ? LocaleController.getInstance().getFormatterDay().format((long) dialog.last_message_date * 1000) : "";
            long displayId = identityId;
            result.add(new MessagingViews.Entry(identity(displayId), "", preview, "", time,
                    Integer.toString(dialog.unread_count), dialog.unread_count, getMessagesController().isDialogMuted(dialog.id, 0), false,
                    () -> openPeer(dialog.id, 0), () -> nativeProfile(displayId)));
        }
        return result;
    }

    private View communicationHeader(boolean spaces) {
        MessagingViews views = new MessagingViews(getContext(), MaraColors.home(), this::drawable, this::label);
        return views.communicationAppBar(Arrays.asList(
                new MessagingViews.Control(text("Чаты", "Chats"), !spaces, spaces ? () -> route("chats") : null),
                new MessagingViews.Control(text("Сообщества", "Communities"), spaces, spaces ? null : () -> route("spaces"))),
                (java.util.function.Consumer<View>) anchor -> menu());
    }

    private int glyph(String name, int fallback) {
        int id = MaraArtwork.resource(getContext(), name);
        return id == 0 ? fallback : id;
    }

    private View spaces() {
        SpaceViews ui = ui();
        SpaceViews.Screen screen = ui.directoryScreen(communicationHeader(true));
        withoutConceptHeader(screen.root, false);
        screen.body.setPadding(ui.dp(7), 0, ui.dp(7), screen.body.getPaddingBottom());
        LinearLayout entries = ui.column();
        entries.setPadding(ui.dp(7), 0, ui.dp(7), 0);
        org.telegram.ui.Components.FragmentSearchField search = new org.telegram.ui.Components.FragmentSearchField(getContext(), getResourceProvider());
        search.setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
        search.setHintText(text("Поиск сообществ", "Search communities"), false);
        search.editText.setText(spaceQuery);
        search.editText.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                spaceQuery = value.toString();
                fillSpaces(entries, ui);
                MaraTypography.apply(entries);
            }
            @Override public void afterTextChanged(android.text.Editable value) {}
        });
        View filter = ui.anchorButton(glyph("space_ui_sliders", R.drawable.msg_settings), text("Фильтр", "Filter"),
                spaceFilter == 0 ? MaraColors.muted() : MaraColors.accent(), anchor -> {
            new org.telegram.ui.ActionBar.AlertDialog.Builder(getParentActivity(), getResourceProvider())
                    .setItems(new String[]{text("Все сообщества", "All communities"), text("Мои сообщества", "Owned communities"), text("Участвую", "Member communities")},
                            (dialog, which) -> { spaceFilter = which; render(); }).show();
        });
        filter.setBackground(ui.glass(spaceFilter != 0));
        filter.setLayoutParams(new LinearLayout.LayoutParams(ui.dp(32), -1));
        search.addAdditionalIcon(filter);
        View sort = ui.anchorButton(glyph("space_ui_list", R.drawable.msg_recent), text("Сортировка", "Sort"), MaraColors.muted(), anchor -> {
            spaceSortByName = !spaceSortByName;
            fillSpaces(entries, ui);
        });
        sort.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        sort.setLayoutParams(new LinearLayout.LayoutParams(ui.dp(32), -1));
        search.addAdditionalIcon(sort);
        screen.body.addView(search, new LinearLayout.LayoutParams(-1, ui.dp(48)));
        if (spaceFilter != 0) {
            LinearLayout filters = ui.chips(screen.body);
            addChoiceChip(filters, (spaceFilter == 1 ? text("Мои сообщества", "Owned communities") : text("Участвую", "Member communities")) + " ×", true,
                    () -> { spaceFilter = 0; render(); });
        }
        ui.add(screen.body, entries, 16);
        fillSpaces(entries, ui);
        screen.rememberScroll(scrollY, value -> scrollY = value);
        FrameLayout root = new FrameLayout(getContext());
        root.addView(screen.root, new FrameLayout.LayoutParams(-1, -1));
        screen.body.setPadding(screen.body.getPaddingLeft(), screen.body.getPaddingTop(), screen.body.getPaddingRight(), screen.body.getPaddingBottom() + ui.dp(38));
        View create = ui.iconButton(dev.enodia.spaces.ui.R.drawable.dashboard_icon_plus, text("Создать сообщество", "Create a community"), MaraColors.onAccent(), () -> {
            Bundle args = new Bundle();
            args.putLong("dialog_id", getUserConfig().getClientUserId());
            show(new CommunityCreateActivity(args));
        });
        android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{MaraColors.accent(), MaraColors.accent()});
        background.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        background.setStroke(ui.dp(1), MaraColors.line());
        create.setBackground(background);
        create.setElevation(ui.dp(3));
        create.setPadding(ui.dp(10), ui.dp(10), ui.dp(10), ui.dp(10));
        FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(ui.dp(40), ui.dp(40), Gravity.BOTTOM | Gravity.END);
        position.setMarginEnd(ui.dp(13));
        position.bottomMargin = ui.dp(13);
        root.addView(create, position);
        return root;
    }

    private void fillSpaces(LinearLayout entries, SpaceViews ui) {
        entries.removeAllViews();
        ArrayList<TLRPC.Chat> communities = new ArrayList<>(getMessagesController().getJoinedCommunities());
        if (spaceSortByName) communities.sort((first, second) -> first.title.compareToIgnoreCase(second.title));
        String filter = spaceQuery.toLowerCase(Locale.ROOT);
        ui.add(entries, ui.directoryHeading(text("Каталог", "Directory"), glyph("space_ui_layers", R.drawable.msg_groups)), 0);
        int shown = 0;
        for (TLRPC.Chat chat : communities) {
            if (ChatObject.isNotInChat(chat) || !MaraLocalProfiles.allowsSpace(currentAccount, -chat.id)
                    || !chat.title.toLowerCase(Locale.ROOT).contains(filter)
                    || spaceFilter == 1 && !chat.creator || spaceFilter == 2 && chat.creator) continue;
            String role = chat.creator ? text("Владелец", "Owner") : chat.admin_rights != null ? text("Администратор", "Admin") : "";
            TLRPC.ChatFull full = getMessagesController().getChatFull(chat.id);
            String description = full == null || full.about == null ? "" : full.about;
            if (full == null) getMessagesController().loadFullChat(chat.id, classGuid, false);
            ui.add(entries, ui.directoryEntry(chat.title, description, role, MaraColors.accent(),
                    "—", communityAvatar(chat),
                    glyph("space_ui_users", R.drawable.msg_contacts), glyph("space_ui_more", R.drawable.ic_ab_other), chat.title, text("Меню", "Menu"),
                    () -> openSpace(-chat.id), anchor -> nativeProfile(-chat.id)), 9);
            shown++;
        }
        if (shown == 0) ui.add(entries, ui.caption(!MaraLocalProfiles.isAll(currentAccount)
                ? text("В этом субпрофиле нет сообществ", "No communities in this subprofile")
                : communities.isEmpty() ? text("У вас пока нет сообществ", "You have no communities yet")
                : text("Ничего не найдено", "Nothing found")), 18);
    }

    private View space() {
        if (roomQueryPeer != peerId) {
            roomQueryPeer = peerId;
            roomQuery = "";
        }
        SpaceViews ui = new SpaceViews(getContext(), MaraColors.background(), MaraColors.accent(), ConceptTypography.family(getContext()), MaraColors.spaces());
        TLRPC.Chat chat = getMessagesController().getChat(-peerId);
        SpaceViews.Screen screen = ui.anchoredHubScreen(text("Сообщество", "Community"), text("Назад", "Back"), this::back,
                text("Меню Telegram", "Telegram menu"), anchor -> menu(),
                glyph("space_ui_telegram", R.drawable.msg_channel), glyph("space_ui_more", R.drawable.ic_ab_other));
        withoutConceptHeader(screen.root, true);
        if (chat == null) return screen.root;
        spaceHeroVersion = heroVersion(chat);
        TLRPC.ChatFull full = getMessagesController().getChatFull(chat.id);
        LinearLayout hero = ui.hero(MaraArtwork.drawable(getContext(), "space_ui_contours"));
        LinearLayout row = ui.line();
        row.setGravity(Gravity.TOP);
        row.setBaselineAligned(false);
        row.setClipChildren(false);
        int cardWidth = getContext().getResources().getConfiguration().screenWidthDp - 26;
        int referenceWidth = Math.round(cardWidth / .7f);
        int markSize = referenceWidth <= 310 ? 56 : referenceWidth <= 400 ? 67 : 101;
        int headingSize = referenceWidth <= 310 ? 15 : referenceWidth <= 400 ? 17 : 20;
        LinearLayout.LayoutParams mark = new LinearLayout.LayoutParams(ui.dp(markSize), ui.dp(markSize));
        mark.setMarginEnd(ui.dp(9));
        row.addView(ui.heroMark(chat.title, drawable("peer:" + peerId), null, markSize), mark);
        LinearLayout copy = ui.column();
        LinearLayout heading = ui.line();
        heading.setGravity(Gravity.TOP);
        heading.addView(ui.heroName(chat.title, null, headingSize), new LinearLayout.LayoutParams(0, -2, 1));
        View more = ui.anchorButton(glyph("space_ui_more", R.drawable.ic_ab_other), text("Меню", "Menu"), MaraColors.text(), anchor -> nativeProfile(peerId));
        more.setPadding(ui.dp(7), ui.dp(5), ui.dp(7), ui.dp(5));
        more.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        heading.addView(more, new LinearLayout.LayoutParams(ui.dp(25), ui.dp(27)));
        copy.addView(heading);
        spaceDescription = ui.heroCaption(full == null || full.about == null ? "" : full.about);
        ui.add(copy, spaceDescription, 4);
        LinearLayout summary = ui.line();
        if (chat.creator || chat.admin_rights != null) {
            String role = chat.creator ? text("Владелец", "Owner") : text("Администратор", "Admin");
            summary.addView(ui.hubText(role + " · ", 10, MaraColors.muted(), 500));
        }
        View members = ui.meta(glyph("space_ui_users", R.drawable.msg_contacts), text("Участники", "Members"),
                text("Состав сообщества пока не подключён", "Community member list is not connected yet"), 16, MaraColors.muted(), () -> {});
        members.setEnabled(false);
        members.setOnClickListener(null);
        summary.addView(members);
        ui.add(copy, summary, 5);
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        hero.addView(row, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout actions = ui.line();
        for (String action : new String[]{"contact", "assistant"}) {
            boolean assistant = "assistant".equals(action);
            View button = ui.communication(glyph("space_ui_" + ("contact".equals(action) ? "chat" : "bot"), R.drawable.msg_discussion),
                    "contact".equals(action) ? text("Контакт", "Contact") : text("Ассистент", "Assistant"), MaraColors.accent(),
                    () -> { if (assistant) show(new MaraAssistantActivity(peerId)); });
            button.setEnabled(assistant);
            if (!assistant) button.setOnClickListener(null);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(0, -1, 1);
            if (actions.getChildCount() != 0) size.setMarginStart(ui.dp(8));
            actions.addView(button, size);
        }
        View share = ui.iconButton(glyph("space_ui_share", R.drawable.msg_share), text("Поделиться", "Share"), MaraColors.text(), () -> {
            if (chat.username != null && !chat.username.isEmpty()) org.telegram.messenger.browser.Browser.openUrl(getContext(), "https://t.me/" + chat.username);
        });
        share.setPadding(ui.dp(13), ui.dp(13), ui.dp(13), ui.dp(13));
        share.setEnabled(chat.username != null && !chat.username.isEmpty());
        LinearLayout.LayoutParams shareSize = new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44));
        shareSize.setMarginStart(ui.dp(8));
        actions.addView(share, shareSize);
        ui.add(hero, actions, 16);
        ui.add(screen.body, hero, 0);
        spaceTabStrip = ui.tabStrip(screen.body);
        spaceSection = ui.column();
        spaceSectionPeer = peerId;
        ui.add(screen.body, spaceSection, 8);
        spaceBodyArtworkStart = artwork.size();
        fillSpaceTabs(ui);
        populateSpaceSection(spaceSection, ui, chat, full);
        screen.rememberScroll(scrollY, value -> scrollY = value);
        return screen.root;
    }

    private void fillSpaceTabs(SpaceViews ui) {
        if (spaceTabStrip == null) return;
        spaceTabStrip.removeAllViews();
        ui.tab(spaceTabStrip, glyph("space_ui_layers", R.drawable.msg_groups), text("Обзор", "Overview"), "overview".equals(spaceTab), () -> selectSpaceTab("overview"));
        ui.tab(spaceTabStrip, glyph("space_ui_channel", R.drawable.msg_channel), text("Лента", "Feed"), "feed".equals(spaceTab), () -> selectSpaceTab("feed"));
        ui.tab(spaceTabStrip, glyph("space_ui_folder", R.drawable.msg_info), text("Материалы", "Materials"), "materials".equals(spaceTab), () -> selectSpaceTab("materials"));
        ui.tab(spaceTabStrip, glyph("space_ui_info", R.drawable.msg_info), text("Информация", "Info"), "info".equals(spaceTab), () -> selectSpaceTab("info"));
    }

    private void populateSpaceSection(LinearLayout body, SpaceViews ui, TLRPC.Chat chat, TLRPC.ChatFull full) {
        clearRoomViews();
        if (spaceFeed != null) spaceFeed.setActive(active && "feed".equals(spaceTab));
        if (spaceLibrary != null) spaceLibrary.setActive(active && "materials".equals(spaceTab));
        if ("info".equals(spaceTab)) {
            ui.add(body, ui.section(text("Описание", "Description")), 6);
            ui.add(body, ui.caption(full == null ? text("Загрузка описания…", "Loading description…")
                    : TextUtils.isEmpty(full.about) ? text("Описание не добавлено", "No description yet") : full.about), 10);
        } else {
            List<TLRPC.Dialog> dialogs = communityDialogs(chat.id);
            if ("overview".equals(spaceTab)) {
                addGifts(body, peerId);
                FragmentSearchField search = new FragmentSearchField(getContext(), getResourceProvider());
                search.setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
                search.setHintText(text("Найти чат или канал", "Find a chat or channel"), false);
                search.editText.setText(roomQuery);
                search.editText.addTextChangedListener(new android.text.TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
                    @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                        roomQuery = value.toString();
                        applyRoomFilters();
                    }
                    @Override public void afterTextChanged(android.text.Editable value) {}
                });
                search.setCloseButtonOnClickListener(() -> search.editText.setText(""));
                LinearLayout.LayoutParams searchPosition = new LinearLayout.LayoutParams(-1, AndroidUtilities.dp(48));
                searchPosition.topMargin = ui.dp(10);
                body.addView(search, searchPosition);
                LinearLayout controls = ui.chips(body);
                addRoomFilter(controls, text("Все", "All"), "all");
                addRoomFilter(controls, text("Каналы", "Channels"), "channels");
                addRoomFilter(controls, text("Чаты", "Chats"), "chats");
                roomPanel = ui.roomPanel(false);
                roomPanel.setPadding(0, 0, 0, 0);
                syncRoomSources(dialogs, full != null);
                ui.add(body, roomPanel, 10);
                roomEmpty = ui.caption("");
                ui.add(body, roomEmpty, 10);
                applyRoomFilters();
            } else if ("materials".equals(spaceTab)) {
                showSpaceStream(body, dialogs, true, full != null);
            } else if (dialogs != null) {
                showSpaceStream(body, dialogs, false, full != null);
            }
        }
    }

    private void showSpaceStream(LinearLayout body, List<TLRPC.Dialog> dialogs, boolean library, boolean loaded) {
        if (!loaded) { body.addView(ui().caption(text("Загрузка сообщества…", "Loading community…"))); return; }
        ArrayList<Long> peers = new ArrayList<>();
        for (TLRPC.Dialog dialog : dialogs) {
            if (dialog.id == 0 || dialog.id == peerId || getMessagesController().isCommunity(dialog.id)) continue;
            TLRPC.Chat chat = dialog.id < 0 ? getMessagesController().getChat(-dialog.id) : null;
            if (!library && (chat == null || !chat.broadcast)) continue;
            peers.add(dialog.id);
        }
        MaraSpaceStream stream = library ? spaceLibrary : spaceFeed;
        if (stream == null || stream.spaceId != peerId) {
            if (stream != null) stream.dispose();
            stream = new MaraSpaceStream(this, peerId, library, (peer, id) -> openPeer(peer, id));
            if (library) spaceLibrary = stream; else spaceFeed = stream;
        }
        stream.setSources(peers);
        body.addView(stream.view(getContext()), new LinearLayout.LayoutParams(-1, -2));
        stream.setActive(active);
    }

    private void refreshSpaceSection() {
        if (spaceSection == null || spaceSectionPeer != peerId) { render(); return; }
        TLRPC.Chat chat = getMessagesController().getChat(-peerId);
        if (chat == null) return;
        if (!heroVersion(chat).equals(spaceHeroVersion)) { render(); return; }
        while (artwork.size() > spaceBodyArtworkStart) artwork.remove(artwork.size() - 1).onDetachedFromWindow();
        if (giftsAdapter != null) { giftsAdapter.releaseArtwork(); giftsAdapter = null; }
        spaceSection.removeAllViews();
        TLRPC.ChatFull full = getMessagesController().getChatFull(chat.id);
        if (spaceDescription != null) spaceDescription.setText(full == null || full.about == null ? "" : full.about);
        SpaceViews ui = ui();
        fillSpaceTabs(ui);
        populateSpaceSection(spaceSection, ui, chat, full);
        MaraSurfaceStyle.apply(spaceSection);
        MaraTypography.apply(spaceSection);
    }

    private String heroVersion(TLRPC.Chat chat) {
        return chat.id + ":" + chat.title + ":" + chat.username + ":" + (chat.photo == null ? 0 : chat.photo.photo_id)
                + ":" + chat.creator + ":" + (chat.admin_rights != null);
    }

    private void selectSpaceTab(String tab) {
        spaceTab = tab;
        refreshSpaceSection();
    }

    private void addRoomFilter(LinearLayout row, String label, String filter) {
        TextView chip = addChoiceChip(row, label, filter.equals(roomFilter), () -> {
            roomFilter = filter;
            applyRoomFilters();
        });
        roomFilterChips.put(filter, chip);
    }

    private void clearRoomViews() {
        roomPanel = null;
        roomEmpty = null;
        roomCells.clear();
        roomFilterChips.clear();
    }

    private void syncRoomSources(List<TLRPC.Dialog> dialogs, boolean loaded) {
        if (roomPanel == null) return;
        roomDataLoaded = loaded;
        LinkedHashSet<Long> present = new LinkedHashSet<>();
        if (dialogs != null) for (TLRPC.Dialog dialog : dialogs) {
            if (dialog.id == 0 || dialog.id == peerId || getMessagesController().isCommunity(dialog.id)) continue;
            present.add(dialog.id);
            if (roomCells.containsKey(dialog.id)) continue;
            ArrayList<MessageObject> last = getMessagesController().dialogMessage.get(dialog.id);
            MessageObject lastMessage = last == null || last.isEmpty() ? null : last.get(0);
            MaraRoomCell cell = new MaraRoomCell(getContext(), currentAccount, dialog, lastMessage, getResourceProvider());
            cell.setOnClickListener(view -> openPeer(dialog.id, 0));
            cell.setOnLongClickListener(view -> { nativeProfile(dialog.id); return true; });
            roomCells.put(dialog.id, cell);
            roomPanel.addView(cell, new LinearLayout.LayoutParams(-1, AndroidUtilities.dp(60)));
        }
        for (Long dialogId : new ArrayList<>(roomCells.keySet())) {
            if (!present.contains(dialogId)) roomPanel.removeView(roomCells.remove(dialogId));
        }
        applyRoomFilters();
    }

    private void applyRoomFilters() {
        if (roomPanel == null) return;
        String query = roomQuery.trim().toLowerCase(Locale.ROOT);
        int visible = 0;
        for (java.util.Map.Entry<Long, MaraRoomCell> entry : roomCells.entrySet()) {
            long dialogId = entry.getKey();
            TLObject peer = peerForDialog(dialogId);
            boolean channel = peer instanceof TLRPC.Chat && ((TLRPC.Chat) peer).broadcast;
            boolean typeMatches = !("channels".equals(roomFilter) && !channel || "chats".equals(roomFilter) && channel);
            String username = peer instanceof TLRPC.Chat ? ChatObject.getPublicUsername((TLRPC.Chat) peer)
                    : peer instanceof TLRPC.User ? UserObject.getPublicUsername((TLRPC.User) peer) : "";
            String key = (peerName(dialogId) + " @" + (username == null ? "" : username)).toLowerCase(Locale.ROOT);
            boolean matches = typeMatches && (query.isEmpty() || key.contains(query));
            entry.getValue().setVisibility(matches ? View.VISIBLE : View.GONE);
            if (matches) visible++;
        }
        for (java.util.Map.Entry<String, TextView> entry : roomFilterChips.entrySet()) {
            boolean selected = entry.getKey().equals(roomFilter);
            if (entry.getValue().isSelected() != selected) styleChoiceChip(entry.getValue(), selected);
        }
        roomPanel.setVisibility(visible > 0 ? View.VISIBLE : View.GONE);
        if (roomEmpty != null) {
            roomEmpty.setText(!roomDataLoaded ? text("Загрузка чатов…", "Loading chats…")
                    : !query.isEmpty() || !"all".equals(roomFilter) ? text("Ничего не найдено", "No results")
                    : text("В сообществе пока нет чатов или каналов", "This community has no chats or channels yet"));
            roomEmpty.setVisibility(visible == 0 ? View.VISIBLE : View.GONE);
        }
    }

    private TextView addChoiceChip(LinearLayout row, String label, boolean selected, Runnable action) {
        TextView chip = new TextView(getContext());
        chip.setText(label);
        chip.setTextSize(14);
        chip.setTypeface(AndroidUtilities.bold());
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(AndroidUtilities.dp(16), 0, AndroidUtilities.dp(16), 0);
        styleChoiceChip(chip, selected);
        chip.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-2, AndroidUtilities.dp(40));
        layout.setMarginEnd(AndroidUtilities.dp(8));
        layout.topMargin = AndroidUtilities.dp(4);
        layout.bottomMargin = AndroidUtilities.dp(6);
        row.addView(chip, layout);
        return chip;
    }

    private void styleChoiceChip(TextView chip, boolean selected) {
        chip.setTextColor(selected ? MaraColors.accent() : MaraColors.text());
        chip.setBackground(org.telegram.ui.ActionBar.Theme.createSimpleSelectorRoundRectDrawable(AndroidUtilities.dp(20),
                selected ? MaraColors.selected() : MaraColors.surface(),
                org.telegram.ui.ActionBar.Theme.getColor(org.telegram.ui.ActionBar.Theme.key_listSelector)));
        chip.setSelected(selected);
    }

    private void openSharedMedia(long dialogId, int tab) {
        if (dialogId == 0 || getMessagesController().isCommunity(dialogId)) return;
        Bundle args = new Bundle();
        args.putLong("dialog_id", dialogId);
        args.putInt("type", MediaActivity.TYPE_MEDIA);
        args.putInt("start_from", tab);
        MediaActivity media = new MediaActivity(args, null);
        if (dialogId < 0) media.setChatInfo(getMessagesController().getChatFull(-dialogId));
        show(media);
    }

    private void openProfileMedia() {
        Bundle args = new Bundle();
        args.putLong("user_id", getUserConfig().getClientUserId());
        args.putBoolean("my_profile", true);
        show(new ProfileActivity(args) {
            @Override
            public void onTransitionAnimationEnd(boolean isOpen, boolean backward) {
                super.onTransitionAnimationEnd(isOpen, backward);
                if (isOpen && !backward && getFragmentView() != null) {
                    getFragmentView().post(() -> scrollToSharedMedia(false));
                }
            }
        });
    }

    private void addProfileInfo(LinearLayout parent, MaraProfileWidgets widgets, String label, String value) {
        if (TextUtils.isEmpty(value)) return;
        parent.addView(widgets.text(label, 12, MaraProfilePalette.SECONDARY, false), widgets.spaced(12, 0));
        parent.addView(widgets.text(value, 14, MaraProfilePalette.PRIMARY, false), widgets.spaced(3, 0));
    }

    private View profile() {
        long id = getUserConfig().getClientUserId();
        TLRPC.User user = getUserConfig().getCurrentUser();
        TLRPC.UserFull full = getMessagesController().getUserFull(id);
        MaraProfilePage page = new MaraProfilePage(getContext(), this::drawable, this);
        MaraProfileWidgets widgets = page.widgets;
        LinearLayout root = widgets.column();
        root.setBackgroundColor(MaraProfilePalette.BACKGROUND);
        android.widget.ScrollView scroll = new android.widget.ScrollView(getContext());
        scroll.setClipToPadding(false);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout body = widgets.column();
        body.setPadding(widgets.dp(14), widgets.dp(12), widgets.dp(14), widgets.dp(18));
        scroll.addView(body, new android.widget.ScrollView.LayoutParams(-1, -2));
        IdentityPresentation self = new IdentityPresentation(UserObject.getUserName(user), "peer:" + id, "", "", "", MaraColors.selected());
        String username = UserObject.getPublicUsername(user);
        if (username == null) username = "";
        body.addView(page.header(self, username, "", () -> MaraProfileActions.edit(this),
                () -> MaraProfileActions.share(this), anchor -> MaraProfileActions.menu(this, anchor)), widgets.full());
        java.util.function.Consumer<String> choose = section -> {
            if ("assistant".equals(section)) { show(new MaraTelegramBotCatalogActivity()); return; }
            if ("media".equals(section)) {
                openProfileMedia();
                return;
            }
            profileTab = section;
            scrollY = 0;
            render();
        };
        body.addView(page.shortcuts(profileTab, choose, () -> route("saved")), widgets.spaced(8, 0));
        body.addView(page.tabs(profileTab, choose), widgets.spaced(12, 0));
        LinearLayout section = widgets.column();
        body.addView(section, widgets.spaced(10, 0));
        long channel = full == null ? 0 : full.personal_channel_id;
        if (channel != 0 && wallPeer != -channel && !wallLoading) loadWall(-channel);
        if ("about".equals(profileTab)) {
            LinearLayout about = widgets.column();
            about.setBackground(widgets.panel(MaraProfilePalette.SURFACE, 16));
            about.setPadding(widgets.dp(13), widgets.dp(12), widgets.dp(13), widgets.dp(12));
            about.addView(widgets.text(page.label("about"), 16, MaraProfilePalette.PRIMARY, true), widgets.full());
            addProfileInfo(about, widgets, text("Имя", "Name"), UserObject.getUserName(user));
            if (!TextUtils.isEmpty(username)) addProfileInfo(about, widgets,
                    LocaleController.getString(R.string.Username), "@" + username);
            String biography = full == null ? text("Загрузка профиля…", "Loading profile…")
                    : full.about == null || full.about.isEmpty() ? text("Описание не добавлено", "No bio yet") : full.about;
            addProfileInfo(about, widgets, text("О себе", "Bio"), biography);
            if (full != null && full.birthday != null) addProfileInfo(about, widgets,
                    LocaleController.getString(R.string.ContactBirthday), org.telegram.ui.UserInfoActivity.birthdayString(full.birthday));
            section.addView(about, widgets.full());
        } else if ("career".equals(profileTab)) {
            section.addView(page.career(), widgets.full());
        } else if ("spaces".equals(profileTab)) {
            int shown = 0;
            for (TLRPC.Chat chat : getMessagesController().getJoinedCommunities()) {
                if (ChatObject.isNotInChat(chat) || !MaraLocalProfiles.allowsSpace(currentAccount, -chat.id)) continue;
                ui().add(section, ui().entry(chat.title, text("Сообщество", "Community"),
                        "›", drawable("peer:" + (-chat.id)), () -> openSpace(-chat.id)), 8);
                shown++;
            }
            if (shown == 0) {
                String empty = profileCommunitiesLoading ? text("Загрузка сообществ…", "Loading communities…")
                        : profileCommunitiesFailed ? text("Не удалось загрузить сообщества · Повторить", "Could not load communities · Retry")
                        : MaraLocalProfiles.isAll(currentAccount) ? text("У вас пока нет сообществ", "You have no communities yet")
                        : text("В этом субпрофиле нет сообществ", "No communities in this subprofile");
                TextView state = widgets.text(empty, 14, MaraProfilePalette.SECONDARY, false);
                if (profileCommunitiesFailed && !profileCommunitiesLoading) state.setOnClickListener(view -> {
                    loadCommunities();
                    refresh();
                });
                section.addView(state, widgets.full());
            }
        } else {
            section.addView(page.composer(self, channel == 0 ? null : () -> openPeer(-channel, 0)), widgets.spaced(3, 8));
            addGifts(section, id);
            boolean hasPosts = false;
            List<TLRPC.Message> publications = channel != 0 && wallPeer == -channel ? wall : Collections.emptyList();
            for (TLRPC.Message message : publications) {
                MessageObject object = new MessageObject(currentAccount, message, false, false);
                boolean nativeOnly = object.isSecretMedia() || message.ttl_period > 0 || object.hasMediaSpoilers()
                        || object.isHiddenSensitive() || message.noforwards || getMessagesController().isPeerNoForwards(-channel);
                String copy = message.message == null ? "" : message.message;
                if (nativeOnly) copy = text("Открыть публикацию в канале", "Open publication in channel");
                Drawable photo = nativeOnly ? null : messagePhoto(message);
                if (copy.isEmpty() && photo == null) continue;
                View card = PublicationCard.createWall(getContext(), publicationSource(id, message.date), "", "", copy, photo, Collections.emptyList(),
                        MaraProfilePalette.SURFACE, MaraProfilePalette.PRIMARY, MaraProfilePalette.SECONDARY,
                        () -> openPeer(-channel, message.id), null, null, false);
                section.addView(card, widgets.spaced(8, 0));
                hasPosts = true;
            }
            if (!hasPosts) {
                String empty = full == null || wallLoading ? text("Загрузка публикаций…", "Loading publications…")
                        : channel == 0 ? text("Привяжите личный канал в настройках профиля, чтобы здесь появилась стена.", "Link a personal channel in profile settings to show your wall here.")
                        : wallFailed ? text("Не удалось загрузить публикации", "Could not load publications") : page.label("no_posts");
                TextView state = widgets.text(empty, 14, MaraProfilePalette.SECONDARY, false);
                if (wallFailed && channel != 0) {
                    state.setText(empty + text(" · Повторить", " · Retry"));
                    state.setOnClickListener(v -> loadWall(-channel));
                }
                section.addView(state, widgets.spaced(8, 0));
            }
        }
        scroll.post(() -> {
            scroll.scrollTo(0, scrollY);
            scroll.setOnScrollChangeListener((view, x, y, oldX, oldY) -> scrollY = y);
        });
        return root;
    }

    private void loadWall(long dialogId) {
        if (wallPeer != dialogId) wall.clear();
        wallLoading = true;
        wallFailed = false;
        wallPeer = dialogId;
        TLRPC.TL_messages_getHistory request = new TLRPC.TL_messages_getHistory();
        request.peer = getMessagesController().getInputPeer(dialogId);
        request.limit = 12;
        int requestId = getConnectionsManager().sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            wallLoading = false;
            wallFailed = !(response instanceof TLRPC.messages_Messages);
            if (response instanceof TLRPC.messages_Messages) {
                TLRPC.messages_Messages messages = (TLRPC.messages_Messages) response;
                getMessagesController().putUsers(messages.users, false);
                getMessagesController().putChats(messages.chats, false);
                wall.clear();
                for (TLRPC.Message message : messages.messages) if (message.ttl_period == 0 && !message.noforwards) wall.add(message);
            }
            refresh();
        }));
        getConnectionsManager().bindRequestToGuid(requestId, classGuid);
    }

    private void addGifts(LinearLayout body, long dialogId) {
        StarsController.GiftsList list = StarsController.getInstance(currentAccount).getProfileGiftsList(dialogId);
        list.resetFilters();
        if (list.gifts.isEmpty() && !list.loading && !list.endReached) list.load();
        if (list.gifts.isEmpty()) {
            ui().add(body, MaraGiftEmptyCard.create(this, dialogId, list, this::refresh), "profile".equals(mode) ? 6 : 17);
            return;
        }
        MaraGiftEmptyCard.populated(list);
        giftsAdapter = new TelegramGiftShowcaseAdapter(currentAccount, getResourceProvider());
        GiftShowcaseView view = new GiftShowcaseView(getContext());
        ShowcaseTheme nativeTheme = TelegramGiftTheme.from(getResourceProvider());
        view.setTheme(new ShowcaseTheme(MaraColors.surface(), nativeTheme.textColor,
                nativeTheme.secondaryTextColor, nativeTheme.rippleColor, android.graphics.Color.TRANSPARENT));
        view.setLabels(text("Все подарки", "All gifts"), text("Автор", "Author"), "");
        view.setHeading(text("Подарки", "Gifts"));
        view.setArtworkProvider(giftsAdapter);
        view.setGifts(giftsAdapter.snapshot(list.gifts));
        TelegramGiftShowcaseAdapter current = giftsAdapter;
        view.setListener(new GiftShowcaseView.Listener() {
            @Override
            public void onGiftClick(String id) {
                if (current.findGift(id) != null) new StarGiftSheet(getContext(), currentAccount, dialogId, getResourceProvider()).set(current.findGift(id), list).show();
            }
            @Override
            public void onViewAll() {
                show(new MaraGiftsActivity(dialogId));
            }
        });
        view.setOnClickListener(clicked -> show(new MaraGiftsActivity(dialogId)));
        view.setContentDescription(text("Все подарки", "All gifts"));
        ui().add(body, view, "profile".equals(mode) ? 6 : 17);
    }

    private SpaceViews ui() {
        return new SpaceViews(getContext(), MaraColors.background(), MaraColors.accent(), ConceptTypography.family(getContext()), MaraColors.spaces());
    }

    private Drawable icon(int resource) {
        Drawable result = getContext().getDrawable(resource).mutate();
        result.setTint(MaraColors.accent());
        return result;
    }

    private IdentityPresentation identity(long dialogId) {
        return new IdentityPresentation(dialogId == getUserConfig().getClientUserId() ? UserObject.getUserName(getUserConfig().getCurrentUser()) : peerName(dialogId), "peer:" + dialogId, "", "", "", MaraColors.selected());
    }

    private String peerName(long dialogId) {
        if (dialogId == getUserConfig().getClientUserId()) return text("Избранное", "Saved Messages");
        TLObject peer = peerForDialog(dialogId);
        if (peer instanceof TLRPC.User) return UserObject.getUserName((TLRPC.User) peer);
        TLRPC.Chat chat = peer instanceof TLRPC.Chat ? (TLRPC.Chat) peer : null;
        return chat == null ? "" : chat.title;
    }

    private TLObject peerForDialog(long dialogId) {
        if (DialogObject.isEncryptedDialog(dialogId)) {
            TLRPC.EncryptedChat secret = getMessagesController().getEncryptedChat(DialogObject.getEncryptedChatId(dialogId));
            return secret == null ? null : getMessagesController().getUser(secret.user_id);
        }
        return dialogId > 0 ? getMessagesController().getUser(dialogId) : getMessagesController().getChat(-dialogId);
    }

    private Drawable drawable(String key) {
        if (key == null) return null;
        if (!key.startsWith("peer:")) {
            String resource = "market_banner".equals(key) ? "home_market_puzzle" : key;
            if (!Arrays.asList("home_cocoon", "home_market_puzzle").contains(resource)) return null;
            int id = getContext().getResources().getIdentifier(resource, "drawable", getContext().getPackageName());
            return id == 0 ? null : getContext().getDrawable(id);
        }
        long dialogId;
        try { dialogId = Long.parseLong(key.substring(5)); } catch (NumberFormatException ignored) { return null; }
        TLObject peer = peerForDialog(dialogId);
        if (peer == null) return null;
        PeerDrawable image = new PeerDrawable(peer);
        artwork.add(image.receiver);
        return image;
    }

    private Drawable communityAvatar(TLRPC.Chat chat) {
        TLRPC.Chat current = getMessagesController().getChat(chat.id);
        if (current != null) chat = current;
        String version = heroVersion(chat) + ":" + (chat.access_hash != 0)
                + ":" + (chat.photo != null && chat.photo.photo_small != null);
        PeerDrawable image = communityAvatars.get(chat.id);
        if (image != null && version.equals(image.sourceVersion)) return image;
        if (image != null) {
            image.receiver.onDetachedFromWindow();
            artwork.remove(image.receiver);
        }
        image = new PeerDrawable(chat);
        image.sourceVersion = version;
        communityAvatars.put(chat.id, image);
        artwork.add(image.receiver);
        return image;
    }

    private View publicationSource(long dialogId, int date) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        IdentityPresentation author = identity(dialogId);
        row.addView(dev.enodia.spaces.ui.identity.IdentityMark.avatar(getContext(), author, this::drawable, 28),
                new LinearLayout.LayoutParams(AndroidUtilities.dp(28), AndroidUtilities.dp(28)));
        TextView name = new TextView(getContext());
        name.setText(author.name);
        name.setTextSize(12);
        name.setTextColor(MaraColors.text());
        name.setPadding(AndroidUtilities.dp(8), 0, AndroidUtilities.dp(8), 0);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextView time = new TextView(getContext());
        time.setText(LocaleController.getInstance().getFormatterDay().format((long) date * 1000));
        time.setTextSize(10);
        time.setTextColor(MaraColors.muted());
        row.addView(time, new LinearLayout.LayoutParams(-2, -2));
        return row;
    }

    private Drawable messagePhoto(TLRPC.Message message) {
        if (message.media == null || message.media.photo == null) return null;
        TLRPC.Photo photo = message.media.photo;
        TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, 800);
        if (size == null) return null;
        ImageReceiver receiver = new ImageReceiver(content);
        receiver.setCurrentAccount(currentAccount);
        receiver.setImage(ImageLocation.getForPhoto(size, photo), "800_800", null, null,
                new MessageObject(currentAccount, message, false, false), 0);
        receiver.onAttachedToWindow();
        artwork.add(receiver);
        Drawable picture = new Drawable() {
            private final android.graphics.Paint hint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override public void draw(Canvas canvas) {
                if (receiver.getBitmap() == null) {
                    hint.setColor(MaraColors.muted());
                    hint.setTextSize(AndroidUtilities.dp(14));
                    hint.setTextAlign(android.graphics.Paint.Align.CENTER);
                    canvas.drawText(text("Фото · открыть", "Photo · open"), getBounds().exactCenterX(), getBounds().exactCenterY(), hint);
                }
                receiver.setImageCoords(getBounds().left, getBounds().top, getBounds().width(), getBounds().height());
                receiver.draw(canvas);
            }
            @Override public void setAlpha(int alpha) { receiver.setAlpha(alpha / 255f); }
            @Override public void setColorFilter(ColorFilter filter) {}
            @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
            @Override public int getIntrinsicWidth() { return Math.max(1, size.w); }
            @Override public int getIntrinsicHeight() { return Math.max(1, size.h); }
        };
        receiver.setDelegate((image, set, thumb, memory) -> picture.invalidateSelf());
        return picture;
    }

    private void openPeer(long dialogId, int messageId) {
        if (getMessagesController().isCommunity(dialogId)) {
            openSpace(dialogId);
            return;
        }
        Bundle args = new Bundle();
        if (DialogObject.isEncryptedDialog(dialogId)) args.putInt("enc_id", DialogObject.getEncryptedChatId(dialogId));
        else args.putLong(dialogId > 0 ? "user_id" : "chat_id", Math.abs(dialogId));
        if (messageId > 0) args.putInt("message_id", messageId);
        if (getMessagesController().checkCanOpenChat(args, this)) show(new ChatActivity(args));
    }

    private void nativeProfile(long dialogId) {
        Bundle args = new Bundle();
        args.putLong(dialogId > 0 ? "user_id" : "chat_id", Math.abs(dialogId));
        if (dialogId == getUserConfig().getClientUserId()) args.putBoolean("my_profile", true);
        show(new ProfileActivity(args));
    }

    void openScene(String scene, long dialogId) {
        mode = scene;
        peerId = dialogId;
        scrollY = 0;
        spaceTab = "overview";
        if ("space".equals(scene)) getMessagesController().loadFullChat(Math.abs(dialogId), classGuid, false);
        render();
    }

    private MainTabsActivity mainTabs() {
        BaseFragment root = LaunchActivity.getLastFragment();
        return root instanceof MainTabsActivity ? (MainTabsActivity) root : null;
    }

    private void openSpace(long dialogId) {
        MainTabsActivity tabs = mainTabs();
        if (tabs != null) tabs.openMaraCommunication(true, dialogId);
        else openScene("space", dialogId);
    }

    private List<TLRPC.Dialog> communityDialogs(long id) {
        LinkedHashMap<Long, TLRPC.Dialog> result = new LinkedHashMap<>();
        for (TLRPC.Dialog dialog : getMessagesController().getDialogsByCommunity(id)) result.put(dialog.id, dialog);
        MessagesController.CommunityPeersDialog peers = getMessagesController().buildCommunityPeers(id);
        ArrayList<MessagesController.CommunityPeerDialog> available = new ArrayList<>();
        available.addAll(peers.chatsYouAreIn);
        available.addAll(peers.chatsYouCanView);
        available.addAll(peers.chatsYouCanJoin);
        for (MessagesController.CommunityPeerDialog peer : available) {
            if (peer.dialogId == 0) continue;
            TLRPC.Dialog dialog = peer.dialog;
            if (dialog == null) {
                dialog = new TLRPC.TL_dialog();
                dialog.id = peer.dialogId;
            }
            result.put(peer.dialogId, dialog);
        }
        return new ArrayList<>(result.values());
    }

    private void openMarket() {
        DialogsActivity catalog = new DialogsActivity(null);
        catalog.setCurrentAccount(currentAccount);
        catalog.setInitialAppsSearch();
        presentFragment(catalog);
    }

    private void show(BaseFragment next) {
        next.setCurrentAccount(currentAccount);
        presentFragment(next);
    }

    private void back() {
        if ("space".equals(mode)) {
            if (communicationHost != null) communicationHost.showSpaces(true);
            else openScene("spaces", 0);
            return;
        }
        if ("spaces".equals(mode) && communicationHost != null) { communicationHost.showSpaces(false); return; }
        MainTabsActivity tabs = mainTabs();
        if (mainTab && tabs != null) tabs.openMaraHome();
        else finishFragment();
    }

    private void route(String route) {
        if (route.startsWith("peer:")) {
            try { openPeer(Long.parseLong(route.substring(5)), 0); } catch (NumberFormatException ignored) {}
            return;
        }
        switch (route) {
            case "saved": MaraSavedChatActivity.open(this); break;
            case "profile":
                if (mainTabs() != null) mainTabs().openMaraProfile(); else openScene("profile", 0);
                break;
            case "chats":
                if (communicationHost != null) communicationHost.showSpaces(false);
                else if (mainTabs() != null) mainTabs().openMaraCommunication(false, 0);
                else show(new MaraDialogsActivity(new Bundle()));
                break;
            case "spaces":
                if (communicationHost != null) communicationHost.showSpaces(true);
                else if (mainTabs() != null) mainTabs().openMaraCommunication(true, 0);
                else openScene("spaces", 0);
                break;
            case "market": openMarket(); break;
            case "news": show(new MaraLiveHost(false)); break;
            case "gifts":
                MaraGiftEntry.open(this, getUserConfig().getClientUserId());
                break;
            case "calls": show(new CallLogActivity()); break;
            case "wallet": show(new org.telegram.ui.Wallet.WalletActivity()); break;
            case "contacts": show(new ContactsActivity(new Bundle())); break;
            case "settings": show(new SettingsActivity(new Bundle())); break;
            case "bots": show(new MaraSurfaceFragment("bots", false)); break;
            case "premium": show(new org.telegram.ui.PremiumPreviewFragment("mara_home")); break;
            case "stars": show(new org.telegram.ui.Stars.StarsIntroActivity()); break;
            case "fragment": org.telegram.messenger.browser.Browser.openUrl(getContext(), "https://fragment.com"); break;
            case "updates": getMessagesController().openByUserName("telegram", this, 1); break;
            case "personal_chat": if (personalDialog() != 0) openPeer(personalDialog(), 0); break;
            case "assistant": show(new MaraTelegramBotCatalogActivity()); break;
            case "cocoon": org.telegram.ui.Components.TranslateButton.showCocoonAlert(getContext(), getResourceProvider()); break;
            default: return;
        }
    }

    private void menu() {
        if (overflowItem != null) overflowItem.toggleSubMenu();
    }

    private void loadCommunities() {
        profileCommunitiesLoading = true;
        profileCommunitiesFailed = false;
        getMessagesController().fetchJoinedCommunities(chats -> {
            profileCommunitiesLoading = false;
            profileCommunitiesFailed = chats == null;
            refresh();
        }, classGuid);
    }

    @Override
    public void perform(String action, String id) {
        switch (action) {
            case HomeViews.MARKET:
            case HomeViews.CATEGORY:
                if (isAvailable(action, id)) openMarket();
                break;
            case HomeViews.CUSTOMIZE:
                show(new MaraHomeShortcutsEditor(shortcutOptions, selected, values -> {
                    selected.clear();
                    selected.addAll(values);
                    preferences().edit().putString("shortcut_order", new org.json.JSONArray(new ArrayList<>(selected)).toString()).apply();
                    render();
                }));
                break;
            case HomeViews.CUSTOMIZE_TOGGLE:
                if (!selected.add(id)) selected.remove(id);
                render();
                break;
            case HomeViews.CUSTOMIZE_SAVE:
                preferences().edit().putString("shortcut_order", new org.json.JSONArray(new ArrayList<>(selected)).toString()).apply();
                render();
                break;
            case HomeViews.MENU: menu(); break;
            case HomeViews.BACK: back(); break;
            default:
                if (isAvailable(action, id) && !id.isEmpty()) route(id);
                break;
        }
    }

    @Override
    public void search(String value) { query = value; }

    private String label(String key) {
        if ("market_banner_title".equals(key)) return homeStructure().optJSONObject("marketBanner").optString("title");
        if ("market_banner_subtitle".equals(key)) return homeStructure().optJSONObject("marketBanner").optString("subtitle");
        String source = homeStructure().optJSONObject("labels").optString(key, "");
        if (!source.isEmpty()) return source;
        switch (key) {
            case "home_title": return text("Обзор", "Overview");
            case "customize": return text("Настроить", "Customize");
            case "quick_access": return text("Быстрый доступ", "Quick access");
            case "add_shortcuts": return text("Добавить", "Add shortcuts");
            case "telegram_features": return text("Возможности Telegram", "Telegram features");
            case "extension_market": return text("Маркет расширений", "Extension market");
            case "market_banner_title": return text("Telegram под ваши задачи", "Telegram for your tasks");
            case "market_banner_subtitle": return text("Боты, мини-аппы и ассистенты", "Bots, mini-apps and assistants");
            case "communication": return text("Общение", "Communication");
            case "chat_filters": return text("Фильтры", "Filters");
            case "chats_menu":
            case "menu": return text("Меню", "Menu");
            case "back": return text("Назад", "Back");
            case "create": return text("Создать", "Create");
            case "save":
            case "customize_save": return text("Сохранить", "Save");
            case "open_market": return text("Открыть инструменты", "Open tools");
            case "customize_title": return text("Быстрый доступ", "Quick access");
            case "customize_description": return text("Выберите нужное в «Обзоре»", "Choose your overview shortcuts");
            case "unread": return text("Непрочитанные", "Unread");
            case "open": return text("Открыть", "Open");
            case "pinned": return text("Закреплено", "Pinned");
            default: return "";
        }
    }

    private String text(String ru, String en) {
        return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en;
    }

    private void refresh() {
        if (!active || content == null || refreshPending) return;
        if (content.findFocus() instanceof android.widget.EditText) return;
        refreshPending = true;
        AndroidUtilities.runOnUIThread(() -> {
            refreshPending = false;
            if (active && content != null) {
                if (content.findFocus() instanceof android.widget.EditText) return;
                if ("space".equals(mode) && spaceSection != null) refreshSpaceSection();
                else if ("home".equals(mode)) refreshHome();
                else render();
            }
        }, 120);
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (account != currentAccount) return;
        if (active && content != null && "space".equals(mode) && "overview".equals(spaceTab)
                && spaceSectionPeer == peerId && roomPanel != null
                && content.findFocus() instanceof android.widget.EditText) {
            TLRPC.ChatFull full = getMessagesController().getChatFull(-peerId);
            syncRoomSources(communityDialogs(-peerId), full != null);
            return;
        }
        refresh();
    }

    @Override
    public void onResume() {
        super.onResume();
        active = true;
        glassEngine.invalidate();
        MaraLocalProfileAvatars.resume(this);
        if (spaceFeed != null) spaceFeed.setActive("feed".equals(spaceTab));
        if (spaceLibrary != null) spaceLibrary.setActive("materials".equals(spaceTab));
        if (fragmentView != null) fragmentView.post(() -> MaraDockMenu.install(this));
        if ("profile".equals(mode) && !wallLoading) wallPeer = 0;
        refresh();
    }

    @Override
    public void onPause() {
        MaraLocalProfileAvatars.pause(this);
        active = false;
        if (spaceFeed != null) spaceFeed.setActive(false);
        if (spaceLibrary != null) spaceLibrary.setActive(false);
        super.onPause();
    }

    @Override
    public void onParentTabAppear() { refresh(); }

    @Override
    public void onParentScrollToTop() {
        scrollY = 0;
        if ("home".equals(mode) && homeScroll != null) homeScroll.smoothScrollTo(0, 0);
        else render();
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if ("space".equals(mode)) {
            if (invoked) {
                if (communicationHost != null) communicationHost.showSpaces(true);
                else openScene("spaces", 0);
            }
            return false;
        }
        return true;
    }

    private void releaseArtwork() {
        for (ImageReceiver image : artwork) image.onDetachedFromWindow();
        artwork.clear();
        communityAvatars.clear();
        if (giftsAdapter != null) { giftsAdapter.releaseArtwork(); giftsAdapter = null; }
    }

    @Override
    public void onFragmentDestroy() {
        MaraLocalProfileAvatars.cancel(this);
        active = false;
        MaraLocalProfiles.removeListener(currentAccount, localProfileChanged);
        if (officialNews != null) officialNews.dispose();
        if (spaceFeed != null) spaceFeed.dispose();
        if (spaceLibrary != null) spaceLibrary.dispose();
        NotificationCenter center = getNotificationCenter();
        center.removeObserver(this, NotificationCenter.dialogsNeedReload);
        center.removeObserver(this, NotificationCenter.userInfoDidLoad);
        center.removeObserver(this, NotificationCenter.chatInfoDidLoad);
        center.removeObserver(this, NotificationCenter.updateInterfaces);
        center.removeObserver(this, NotificationCenter.starUserGiftsLoaded);
        releaseArtwork();
        clearRoomViews();
        watchGlassScroll(null);
        primaryScroll = null;
        baseScrollPadding.clear();
        baseOverlayBottom.clear();
        homeScroll = null;
        content = null;
        super.onFragmentDestroy();
    }

    private final class PeerDrawable extends Drawable {
        final ImageReceiver receiver;
        String sourceVersion;
        PeerDrawable(TLObject peer) {
            AvatarDrawable fallback = new AvatarDrawable();
            fallback.setInfo(currentAccount, peer);
            receiver = new ImageReceiver(content);
            receiver.setDelegate((image, set, thumb, memory) -> invalidateSelf());
            receiver.setCurrentAccount(currentAccount);
            receiver.setRoundRadius(AndroidUtilities.dp(40));
            ImageLocation location = peer instanceof TLRPC.User
                    ? ImageLocation.getForUser((TLRPC.User) peer, ImageLocation.TYPE_SMALL)
                    : ImageLocation.getForChat((TLRPC.Chat) peer, ImageLocation.TYPE_SMALL);
            receiver.setImage(location, "50_50", fallback, null, peer, 0);
            receiver.onAttachedToWindow();
        }
        @Override public void draw(Canvas canvas) {
            receiver.setImageCoords(getBounds().left, getBounds().top, getBounds().width(), getBounds().height());
            receiver.draw(canvas);
        }
        @Override public void setAlpha(int alpha) { receiver.setAlpha(alpha / 255f); }
        @Override public void setColorFilter(ColorFilter filter) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public int getIntrinsicWidth() { return AndroidUtilities.dp(48); }
        @Override public int getIntrinsicHeight() { return AndroidUtilities.dp(48); }
    }
}
