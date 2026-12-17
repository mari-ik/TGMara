package org.telegram.ui.mara;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.SpannableStringBuilder;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.FilterTabsView;
import org.telegram.ui.Components.NewsFeedTabs;
import org.telegram.ui.Components.NewsFeedHeader;
import org.telegram.ui.Components.FragmentSearchField;
import org.telegram.ui.Components.FeedRefreshLayout;
import org.telegram.ui.Components.RLottieDrawable;
import org.telegram.utils.glass.source.GlassSourceRenderNode;
import org.telegram.ui.Components.blur3.utils.Blur3Utils;
import org.telegram.ui.Cells.FeedPostTextView;
import org.telegram.ui.MainTabsActivity;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.NewsLinks;
import org.telegram.ui.NewsSettings;
import org.telegram.ui.NewsSettingsActivity;
import org.telegram.ui.PhotoViewer;

public final class MaraLiveActivity extends BaseFragment implements MainTabsActivity.TabFragmentDelegate,
        NotificationCenter.NotificationCenterDelegate {
    private final boolean mainTab;
    private boolean fullWindow;
    private boolean closingInvalid;
    private MaraLiveController borrowedController;
    private long entryUserId;
    private final Runnable feedChanged = this::update;
    private MaraLiveController controller;
    private MaraLiveEngagementController engagement;
    private FrameLayout root;
    private LinearLayout column, empty;
    private FilterTabsView feedTabs;
    private FragmentSearchField searchField;
    private View headerFade;
    private FeedRefreshLayout refreshLayout;
    private RecyclerView list;
    private LinearLayoutManager manager;
    private PostsAdapter adapter;
    private TextView status, retry, paginationStatus;
    private ProgressBar progress;
    private boolean resumed, ownsViewer, destroyed;
    private int viewportHeight;
    private int fullscreenLoadBudget = 3;
    private NewsLinks links;
    public BiConsumer<BaseFragment, View> displayModePicker;
    private View modePickerButton;
    private View closeControl;
    private boolean pendingRefresh;
    private String pendingFocusKey;
    private final LinkedHashMap<String, String> selectedMedia = postState();
    private final LinkedHashMap<String, Integer> bodyScroll = postState();
    private final LinkedHashMap<String, Boolean> fullscreenEligibility = postState();

    private static <T> LinkedHashMap<String, T> postState() {
        return new LinkedHashMap<String, T>(16, .75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, T> oldest) { return size() > 256; }
        };
    }

    public MaraLiveActivity() { this(true); }
    public MaraLiveActivity(boolean mainTab) { this.mainTab = mainTab; }

    private MaraLiveActivity(MaraLiveActivity source, MaraLiveController.Post post) {
        this(false);
        setCurrentAccount(source.currentAccount);
        fullWindow = true;
        borrowedController = source.controller;
        entryUserId = source.getUserConfig().getClientUserId();
        pendingFocusKey = post.key;
        selectedMedia.putAll(source.selectedMedia);
    }

    @Override public boolean onFragmentCreate() {
        if (fullWindow && (borrowedController == null || !borrowedController.available()
                || getUserConfig().getClientUserId() != entryUserId)) return false;
        links = new NewsLinks(this, getResourceProvider(), (message, span) -> false);
        controller = fullWindow ? borrowedController : new MaraLiveController(currentAccount, classGuid, this::update);
        if (fullWindow) controller.addListener(feedChanged);
        engagement = new MaraLiveEngagementController(this);
        getNotificationCenter().addObserver(this, NotificationCenter.newsSettingsUpdated);
        getNotificationCenter().addObserver(this, NotificationCenter.channelNewsUpdated);
        if (!fullWindow) {
            controller.open(!NewsSettings.isOpenAdded(currentAccount));
        }
        return super.onFragmentCreate();
    }

    @Override protected boolean useSimpleActionBar() { return !fullWindow; }
    @Override public ActionBar createActionBar(Context context) { return null; }
    @Override public boolean clipsScrimUnderOccluders() { return !fullWindow; }
    @Override public GlassSourceRenderNode getGlassSource() { return fullWindow ? null : getBaseSimpleGlass().getGlassSource(); }
    @Override public GlassSourceRenderNode getFrostedGlassSource() { return fullWindow ? null : getBaseSimpleGlass().getFrostedGlassSource(); }

    @Override public boolean isSupportEdgeToEdge() { return true; }
    @Override public boolean isLightStatusBar() { return androidx.core.graphics.ColorUtils.calculateLuminance(MaraColors.background()) > .7f; }

    @Override public View createView(Context context) {
        root = new FrameLayout(context);
        root.setBackgroundColor(MaraColors.background());
        fragmentView = root;
        column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        root.addView(column, new FrameLayout.LayoutParams(-1, -1));
        if (!fullWindow) {
            simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
                @Override public void onItemClick(int id) {
                    if (id == -1) openSettings();
                    else if (id == 5) requestDisplayMode(modePickerButton);
                }
            });
            simpleActionBar.setBackButtonImage(R.drawable.news_customize);
            simpleActionBar.setBackButtonContentDescription(LocaleController.getString(R.string.NewsSettings));
            ActionBarMenuItem toggle = simpleActionBar.createMenu().addItem(5, R.drawable.news_expanded);
            modePickerButton = toggle;
            modePickerButton.setContentDescription(text("Вид ленты: Персональный", "Feed view: Personal"));
            if (toggle.getIconView() != null) {
                RLottieDrawable icon = new RLottieDrawable(R.raw.media_enlarge, dp(24), dp(24));
                icon.setMasterParent(toggle.getIconView());
                icon.setAllowDecodeSingleFrame(true);
                icon.setPlayInDirectionOfCustomEndFrame(true);
                icon.setAutoRepeat(0);
                icon.setCurrentFrame(icon.getFramesCount() - 1, false);
                toggle.getIconView().setImageDrawable(icon);
            }
        }
        paginationStatus = label(context, text("Не удалось загрузить публикации. Повторить", "Could not load posts. Retry"), 12, MaraColors.accent(), false);
        paginationStatus.setGravity(Gravity.CENTER);
        paginationStatus.setOnClickListener(view -> controller.more());
        paginationStatus.setVisibility(View.GONE);
        column.addView(paginationStatus, new LinearLayout.LayoutParams(-1, dp(36)));
        FrameLayout content = new FrameLayout(context);
        column.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        list = new RecyclerView(context);
        list.setClipChildren(true);
        list.setClipToPadding(fullWindow);
        list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list.setItemAnimator(null);
        manager = new LinearLayoutManager(context);
        list.setLayoutManager(manager);
        adapter = new PostsAdapter();
        list.setAdapter(adapter);
        if (fullWindow) new PagerSnapHelper().attachToRecyclerView(list);
        if (fullWindow) content.addView(list, new FrameLayout.LayoutParams(-1, -1));
        else {
            refreshLayout = new FeedRefreshLayout(context, list, getResourceProvider(), () -> controller.refresh());
            refreshLayout.setIndicatorGlass(getBaseSimpleGlass().factory,
                    org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl.topPanelTabs(getResourceProvider()));
            content.addView(refreshLayout, new FrameLayout.LayoutParams(-1, -1));
        }
        list.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int height = bottom - top;
            if (height > 0 && viewportHeight != height) {
                viewportHeight = height;
                list.post(this::resizePosts);
            }
        });
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrollStateChanged(RecyclerView recycler, int state) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING && fullWindow) fullscreenLoadBudget = 3;
                if (state == RecyclerView.SCROLL_STATE_IDLE) {
                    readVisible();
                    moreFullscreenIfNeeded();
                }
            }
            @Override public void onScrolled(RecyclerView recycler, int dx, int dy) {
                if (!fullWindow) { glassEngine.onScrolled(dx, dy); updateFeedHeader(); }
                if (fullWindow) moreFullscreenIfNeeded();
                else if (resumed && dy >= 0 && !controller.loading() && !controller.error() && adapter.getItemCount() > 0
                        && manager.findLastVisibleItemPosition() >= adapter.getItemCount() - 3) controller.more();
            }
        });
        empty = new LinearLayout(context);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(28), dp(20), dp(28), dp(20));
        progress = new ProgressBar(context);
        empty.addView(progress, new LinearLayout.LayoutParams(dp(32), dp(32)));
        status = label(context, "", 16, MaraColors.muted(), false);
        status.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusSize = new LinearLayout.LayoutParams(-1, -2);
        statusSize.topMargin = dp(18);
        empty.addView(status, statusSize);
        retry = label(context, text("Повторить", "Retry"), 14, MaraColors.accent(), true);
        retry.setGravity(Gravity.CENTER);
        retry.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(16), Color.TRANSPARENT, Theme.getColor(Theme.key_listSelector)));
        retry.setOnClickListener(view -> {
            if (controller.scoped() && !controller.error() && controller.canLoadMore()) controller.more();
            else controller.refresh();
        });
        empty.addView(retry, new LinearLayout.LayoutParams(-1, dp(48)));
        content.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        if (!fullWindow) {
            getBaseSimpleGlass().setViews(root, simpleActionBar, getResourceProvider());
            simpleActionBar.setButtonsGlassColorProvider(NewsFeedTabs.colors(getResourceProvider(), false));
            simpleActionBar.setBackground(null);
            getBaseSimpleGlass().setCapture((canvas, position) ->
                    Blur3Utils.captureRelativeParent((localCanvas, localPosition) -> {
                        int saved = localCanvas.save();
                        localCanvas.clipRect(localPosition);
                        list.draw(localCanvas);
                        localCanvas.restoreToCount(saved);
                    }, canvas, position, list, root));
            list.addOnChildAttachStateChangeListener(new RecyclerView.OnChildAttachStateChangeListener() {
                @Override public void onChildViewAttachedToWindow(View view) { glassEngine.invalidate(); }
                @Override public void onChildViewDetachedFromWindow(View view) { glassEngine.invalidate(); }
            });
            feedTabs = NewsFeedTabs.create(context, getResourceProvider(), getBaseSimpleGlass(), new FilterTabsView.FilterTabsViewDelegate() {
                @Override public void onPageSelected(FilterTabsView.Tab tab, boolean forward) {
                    boolean recommended = tab.id == 0;
                    if (controller.recommendations() == recommended) return;
                    closeViewer();
                    NewsSettings.setSelectedTab(currentAccount, !recommended);
                    controller.open(recommended);
                    list.scrollToPosition(0);
                }
                @Override public void onPageScrolled(float progress) {}
                @Override public void onSamePageSelected() { onParentScrollToTop(); }
                @Override public int getTabCounter(int tabId) { return 0; }
                @Override public boolean didSelectTab(FilterTabsView.TabView tabView, boolean selected) { return false; }
                @Override public boolean isTabMenuVisible() { return false; }
                @Override public void onDeletePressed(int id) {}
                @Override public void onPageReorder(int fromId, int toId) {}
                @Override public boolean canPerformActions() { return resumed && !destroyed; }
            });
            simpleActionBar.addView(feedTabs, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL));
            headerFade = NewsFeedHeader.createFade(context, getResourceProvider());
            headerFade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            root.addView(headerFade, root.indexOfChild(simpleActionBar), new FrameLayout.LayoutParams(-1, 0, Gravity.TOP));
            searchField = NewsFeedHeader.createSearchField(context, getResourceProvider(), getBaseSimpleGlass(), null, null, null);
            searchField.editText.setFocusable(false);
            searchField.editText.setClickable(false);
            searchField.editText.setLongClickable(false);
            searchField.editText.setCursorVisible(false);
            searchField.editText.setOnClickListener(view -> openNativeSearch());
            searchField.setOnClickListener(view -> openNativeSearch());
            FrameLayout.LayoutParams searchPosition = new FrameLayout.LayoutParams(-1, dp(DialogsActivity.SEARCH_FIELD_HEIGHT), Gravity.TOP);
            searchPosition.setMargins(dp(7), 0, dp(7), 0);
            root.addView(searchField, root.indexOfChild(headerFade), searchPosition);
            getBaseSimpleGlass().setClipView(null);
            fillModes();
            updateFeedHeader();
        }
        ViewCompat.setOnApplyWindowInsetsListener(root, this::onInsetsInternal);
        root.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> applyInsets());
        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                ViewCompat.requestApplyInsets(view);
                if (!fullWindow) view.post(() -> MaraDockMenu.install(MaraLiveActivity.this));
            }
            @Override public void onViewDetachedFromWindow(View view) {}
        });
        applyInsets();
        update();
        if (fullWindow) {
            if (pendingFocusKey != null) {
                for (int i = 0; i < adapter.items.size(); i++) {
                    if (pendingFocusKey.equals(adapter.items.get(i).key)) {
                        manager.scrollToPositionWithOffset(i, 0);
                        break;
                    }
                }
                pendingFocusKey = null;
            }
            TextView close = label(context, "×", 28, MaraColors.text(), false);
            close.setGravity(Gravity.CENTER);
            close.setBackground(Theme.createSimpleSelectorCircleDrawable(dp(36), MaraColors.glass(), Theme.getColor(Theme.key_listSelector)));
            close.setContentDescription(text("Закрыть", "Close"));
            close.setOnClickListener(view -> finishFragment());
            FrameLayout.LayoutParams closePosition = new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP | Gravity.END);
            closePosition.topMargin = ((FrameLayout.LayoutParams) column.getLayoutParams()).topMargin + dp(8);
            closePosition.setMarginEnd(dp(12));
            root.addView(close, closePosition);
            closeControl = close;
        }
        return root;
    }

    @Override public void onInsets(int left, int top, int right, int bottom) { applyInsets(); }

    private void applyInsets() {
        if (column == null || root == null) return;
        int top = AndroidUtilities.statusBarHeight, bottom = 0;
        androidx.core.view.WindowInsetsCompat window = ViewCompat.getRootWindowInsets(root);
        if (window != null) {
            androidx.core.graphics.Insets system = AndroidUtilities.getDefaultWindowInsets(window, false);
            int[] position = new int[2];
            root.getLocationOnScreen(position);
            top = Math.max(0, system.top - Math.max(0, position[1]));
            int outside = Math.max(0, root.getRootView().getHeight() - position[1] - root.getHeight());
            bottom = Math.max(0, system.bottom - outside);
        }
        if (mainTab) bottom += dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS);
        if (!fullWindow) top = 0;
        FrameLayout.LayoutParams size = (FrameLayout.LayoutParams) column.getLayoutParams();
        if (size.topMargin != top || size.bottomMargin != bottom) {
            size.topMargin = top;
            size.bottomMargin = bottom;
            column.setLayoutParams(size);
        }
        if (closeControl != null) {
            FrameLayout.LayoutParams closePosition = (FrameLayout.LayoutParams) closeControl.getLayoutParams();
            if (closePosition.topMargin != top + dp(8)) {
                closePosition.topMargin = top + dp(8);
                closeControl.setLayoutParams(closePosition);
            }
        }
        if (!fullWindow) updateFeedHeader();
        if (list != null) list.post(this::resizePosts);
    }

    private void updateFeedHeader() {
        if (fullWindow || list == null || simpleActionBar == null || searchField == null) return;
        int searchTop = NewsFeedHeader.searchTop(simpleActionBar);
        int searchHeight = dp(DialogsActivity.SEARCH_FIELD_HEIGHT);
        int padding = searchTop + searchHeight;
        if (list.getPaddingTop() != padding) list.setPadding(0, padding, 0, 0);
        if (refreshLayout != null) refreshLayout.setIndicatorTop(padding);
        float collapse = 0;
        if (list.getChildCount() > 0) {
            if (manager.findFirstVisibleItemPosition() > 0) collapse = searchHeight;
            else {
                View first = manager.findViewByPosition(0);
                if (first != null) collapse = Math.max(0, Math.min(searchHeight, list.getPaddingTop() - first.getY()));
            }
        }
        searchField.setTranslationY(searchTop - collapse);
        float alpha = 1f - collapse / searchHeight;
        searchField.setAlpha(alpha);
        searchField.setVisibility(alpha > 0 ? View.VISIBLE : View.INVISIBLE);
        int fadeHeight = NewsFeedHeader.height(simpleActionBar) + dp(8);
        if (headerFade != null && headerFade.getLayoutParams().height != fadeHeight) {
            headerFade.getLayoutParams().height = fadeHeight;
            headerFade.requestLayout();
        }
    }

    private void openNativeSearch() {
        if (!resumed || destroyed || !controller.available()) return;
        MaraLiveSearchActivity search = new MaraLiveSearchActivity(currentAccount, getUserConfig().getClientUserId());
        presentFragment(search);
    }

    private void resizePosts() {
        if (destroyed || list == null || adapter == null) return;
        if (list.isComputingLayout()) { list.post(this::resizePosts); return; }
        adapter.resizeVisible();
    }

    private void fillModes() {
        if (feedTabs == null || controller == null) return;
        feedTabs.selectTabWithId(controller.recommendations() ? 0 : 1, 1f);
        glassEngine.invalidate();
    }

    private void openSettings() {
        NewsSettingsActivity settings = new NewsSettingsActivity(() -> controller.refresh());
        settings.setCurrentAccount(currentAccount);
        presentFragment(settings);
    }

    public void requestDisplayMode(View anchor) {
        if (displayModePicker != null) displayModePicker.accept(this, anchor);
        else MaraLiveHost.showPicker(this, anchor, MaraLiveHost.PERSONAL, mode -> {
            if (mode == MaraLiveHost.PERSONAL) return;
            MaraLiveHost host = new MaraLiveHost(false);
            host.setCurrentAccount(currentAccount);
            host.selectMode(mode);
            presentFragment(host);
        });
    }

    private void enterImmersive(MaraLiveController.Post post) {
        if (destroyed || fullWindow || adapter == null || controller == null || !controller.available()) return;
        PostEntry entry = adapter.byKey.get(post.key);
        if (entry == null || !canFillFullscreen(entry.post, entry.content)) return;
        presentFragment(new MaraLiveActivity(this, entry.post));
    }

    private boolean canFillFullscreen(MaraLiveController.Post post, String signature) {
        if (restricted(post.message)) return false;
        int width = list != null && list.getMeasuredWidth() > 0 ? list.getMeasuredWidth() : AndroidUtilities.displaySize.x;
        int height = Math.max(dp(320), AndroidUtilities.displaySize.y - AndroidUtilities.statusBarHeight - dp(24));
        float textSize = AndroidUtilities.dp(SharedConfig.fontSize);
        String key = post.key + ':' + signature.hashCode() + ':' + width + ':' + height + ':' + textSize;
        Boolean cached = fullscreenEligibility.get(key);
        if (cached != null) return cached;
        CharSequence text = contentText(post.message);
        int bodyHeight = 0;
        if (!TextUtils.isEmpty(text)) {
            TextPaint paint = new TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            paint.setTextSize(textSize);
            paint.setTypeface(android.graphics.Typeface.DEFAULT);
            CharSequence measure = text.subSequence(0, Math.min(3000, text.length()));
            StaticLayout layout = StaticLayout.Builder.obtain(measure, 0, measure.length(), paint, Math.max(dp(100), width - dp(82)))
                    .setIncludePad(false).setLineSpacing(dp(3), 1f).setMaxLines(60).build();
            bodyHeight = layout.getHeight();
        }
        int filled = dp(116) + bodyHeight;
        if (!visibleMedia(post).isEmpty()) filled += Math.min(dp(216), Math.round(width * 9f / 16f)) + dp(22);
        boolean audio = post.message.isMusic() || post.message.isVoice();
        for (MessageObject part : post.media) if (part.isMusic() || part.isVoice()) { audio = true; break; }
        if (audio) filled += dp(76);
        if (post.message.messageOwner.media instanceof TLRPC.TL_messageMediaPoll) {
            TLRPC.Poll poll = ((TLRPC.TL_messageMediaPoll) post.message.messageOwner.media).poll;
            if (poll != null) filled += dp(90 + Math.min(10, poll.answers.size()) * 48);
        } else if (hasLinkInfo(webpage(post.message))) filled += dp(96);
        boolean eligible = filled >= height * .65f;
        fullscreenEligibility.put(key, eligible);
        return eligible;
    }

    private String mediaKey(MessageObject message) { return message.getDialogId() + ":" + message.getId(); }

    private int selectedMediaIndex(MaraLiveController.Post post, ArrayList<MessageObject> media) {
        String key = selectedMedia.get(post.key);
        for (int i = 0; i < media.size(); i++) if (mediaKey(media.get(i)).equals(key)) return i;
        return 0;
    }

    private void selectMedia(MaraLiveController.Post post, ArrayList<MessageObject> media, int index) {
        if (index >= 0 && index < media.size()) selectedMedia.put(post.key, mediaKey(media.get(index)));
    }

    private void update() {
        if (destroyed) return;
        if (fullWindow && (controller == null || !controller.available() || getUserConfig().getClientUserId() != entryUserId)) {
            if (root != null) root.setVisibility(View.INVISIBLE);
            if (!closingInvalid) {
                closingInvalid = true;
                AndroidUtilities.runOnUIThread(() -> { if (!destroyed && !isFinished) finishFragment(); }, 1);
            }
            return;
        }
        if (adapter == null) return;
        if (list.isComputingLayout()) { list.post(this::update); return; }
        adapter.updateSnapshot();
        if (refreshLayout != null && !controller.loading()) refreshLayout.setRefreshing(false);
        if (!fullWindow) { glassEngine.invalidate(); updateFeedHeader(); }
        boolean noPosts = adapter.getItemCount() == 0;
        paginationStatus.setVisibility(!fullWindow && !noPosts && controller.error() ? View.VISIBLE : View.GONE);
        list.setVisibility(noPosts ? View.GONE : View.VISIBLE);
        empty.setVisibility(noPosts ? View.VISIBLE : View.GONE);
        if (noPosts) {
            retry.setText(controller.scoped() && !controller.error() && controller.canLoadMore()
                    ? text("Показать ещё", "Show more") : text("Повторить", "Retry"));
            progress.setVisibility(controller.loading() ? View.VISIBLE : View.GONE);
            status.setText(controller.loading() ? text("Загружаем публикации…", "Loading posts…")
                    : controller.error() ? text("Не удалось загрузить ленту", "Could not load the feed")
                    : text("В этой ленте пока нет публикаций", "No posts in this feed yet"));
            retry.setVisibility(controller.loading() ? View.GONE : View.VISIBLE);
        }
        list.post(this::readVisible);
        if (fullWindow) list.post(this::moreFullscreenIfNeeded);
    }

    private void moreFullscreenIfNeeded() {
        if (!fullWindow || destroyed || !resumed || list == null || adapter == null || controller == null
                || fullscreenLoadBudget <= 0 || controller.loading() || controller.error() || !controller.available()) return;
        if (adapter.getItemCount() > 0 && manager.findLastVisibleItemPosition() < adapter.getItemCount() - 2) return;
        fullscreenLoadBudget--;
        controller.more();
    }

    private void readVisible() {
        if (!resumed || list == null || controller.posts().isEmpty() || engagement != null && engagement.isCommentsVisible()) return;
        int index = manager.findFirstVisibleItemPosition();
        if (adapter != null && index >= 0 && index < adapter.items.size()) controller.markRead(adapter.items.get(index).post);
    }

    private void original(MessageObject message) {
        closeViewer();
        long peer = message.getDialogId();
        Bundle args = new Bundle();
        args.putLong(peer < 0 ? "chat_id" : "user_id", Math.abs(peer));
        args.putInt("message_id", message.getId());
        if (!getMessagesController().checkCanOpenChat(args, this)) return;
        ChatActivity chat = new ChatActivity(args);
        chat.setCurrentAccount(currentAccount);
        presentFragment(chat);
    }

    private boolean restricted(MessageObject message) {
        return message.isSecretMedia() || message.messageOwner.ttl_period > 0 || message.hasMediaSpoilers() || message.isHiddenSensitive()
                || message.messageOwner.noforwards || getMessagesController().isPeerNoForwards(message.getDialogId());
    }

    private void gallery(MaraLiveController.Post post, MessageObject selected) {
        ArrayList<MessageObject> previews = visibleMedia(post);
        if (previews.isEmpty()) { original(post.message); return; }
        int index = -1;
        for (int i = 0; i < previews.size(); i++) if (mediaKey(previews.get(i)).equals(mediaKey(selected))) { index = i; break; }
        if (index < 0) { original(post.message); return; }
        PhotoViewer.getInstance().setParentActivity(this);
        ownsViewer = PhotoViewer.getInstance().openPhoto(previews, index,
                post.message.getDialogId(), 0, 0, new PhotoViewer.EmptyPhotoViewerProvider() {
                    @Override public void onClose() { ownsViewer = false; }
                });
        if (!ownsViewer) original(post.message);
    }

    private boolean galleryMedia(MessageObject message) {
        return message.getPhoto() != null || message.isVideo() || message.isGif();
    }

    private ArrayList<MessageObject> visibleMedia(MaraLiveController.Post post) {
        ArrayList<MessageObject> visible = new ArrayList<>();
        for (MessageObject part : post.media) if (galleryMedia(part) && !restricted(part)) visible.add(part);
        return visible;
    }

    private void closeViewer() {
        if (ownsViewer && PhotoViewer.hasInstance()) PhotoViewer.getInstance().closePhoto(false, true);
        ownsViewer = false;
    }

    @Override public void onResume() {
        super.onResume();
        resumed = true;
        if (fullWindow && (!controller.available() || getUserConfig().getClientUserId() != entryUserId)) { update(); return; }
        if (controller != null) controller.setActive(true);
        boolean recommendations = !NewsSettings.isOpenAdded(currentAccount);
        if (!fullWindow && controller != null && controller.recommendations() != recommendations) {
            controller.open(recommendations);
            fillModes();
        }
        if (pendingRefresh && controller != null) { pendingRefresh = false; controller.refresh(); }
        if (list != null) {
            list.post(this::readVisible);
            if (fullWindow) { fullscreenLoadBudget = 3; list.post(this::moreFullscreenIfNeeded); }
        }
    }
    @Override public void onPause() {
        resumed = false;
        if (controller != null) controller.setActive(false);
        closeViewer();
        if (engagement != null) engagement.pause();
        super.onPause();
    }
    @Override public void onFragmentDestroy() {
        destroyed = true;
        closeViewer();
        if (controller != null) {
            if (fullWindow) controller.removeListener(feedChanged);
            else controller.destroy();
        }
        if (engagement != null) engagement.dispose();
        getNotificationCenter().removeObserver(this, NotificationCenter.newsSettingsUpdated);
        getNotificationCenter().removeObserver(this, NotificationCenter.channelNewsUpdated);
        super.onFragmentDestroy();
    }
    @Override public void onThemeColorsChanged() {
        super.onThemeColorsChanged();
        if (root == null) return;
        root.setBackgroundColor(MaraColors.background());
        if (refreshLayout != null) refreshLayout.updateColors();
        if (searchField != null) searchField.updateColors();
        updateFeedHeader();
        fillModes();
        if (adapter != null) adapter.snapshotRevision = -1;
        update();
    }
    @Override public void didReceivedNotification(int id, int account, Object... args) {
        if (controller == null || id == NotificationCenter.newsSettingsUpdated && controller.applyingSettings()) return;
        if (resumed) controller.refresh();
        else pendingRefresh = true;
    }
    @Override public void onParentScrollToTop() { if (list != null) list.smoothScrollToPosition(0); }
    @Override public boolean canParentTabsSlide(MotionEvent event, boolean forward) { return !fullWindow; }

    private final class PostsAdapter extends RecyclerView.Adapter<PostHolder> {
        private HashMap<String, PostEntry> byKey = new HashMap<>();
        private int snapshotRevision = -1;
        private long nextId;
        private ArrayList<PostEntry> items = new ArrayList<>();

        PostsAdapter() {
            setHasStableIds(true);
        }

        void updateSnapshot() {
            if (snapshotRevision == controller.revision()) return;
            snapshotRevision = controller.revision();
            ArrayList<PostEntry> before = items;
            ArrayList<PostEntry> after = new ArrayList<>(controller.posts().size());
            HashMap<String, PostEntry> nextByKey = new HashMap<>();
            boolean unchangedPrefix = true;
            String appearance = MaraColors.background() + "|" + MaraColors.surface() + "|" + MaraColors.text()
                    + "|" + MaraColors.muted() + "|" + MaraColors.accent() + "|" + SharedConfig.fontSize
                    + "|" + LocaleController.getInstance().getCurrentLocale().toLanguageTag() + "|";
            for (MaraLiveController.Post post : controller.posts()) {
                String content = postSignature(post, appearance);
                if (fullWindow && !canFillFullscreen(post, content)) continue;
                PostEntry old = byKey.get(post.key);
                PostEntry entry = old != null && old.post == post && old.content.equals(content) ? old
                        : new PostEntry(post.key, old == null ? ++nextId : old.id, content, post);
                if (after.size() < before.size() && before.get(after.size()) != entry) unchangedPrefix = false;
                after.add(entry);
                nextByKey.put(post.key, entry);
            }
            byKey = nextByKey;
            items = after;
            if (unchangedPrefix && before.size() <= after.size()) {
                if (before.size() < after.size()) notifyItemRangeInserted(before.size(), after.size() - before.size());
                return;
            }
            DiffUtil.DiffResult difference = DiffUtil.calculateDiff(new DiffUtil.Callback() {
                @Override public int getOldListSize() { return before.size(); }
                @Override public int getNewListSize() { return after.size(); }
                @Override public boolean areItemsTheSame(int oldPosition, int newPosition) {
                    return before.get(oldPosition).key.equals(after.get(newPosition).key);
                }
                @Override public boolean areContentsTheSame(int oldPosition, int newPosition) {
                    return before.get(oldPosition).content.equals(after.get(newPosition).content);
                }
            });
            difference.dispatchUpdatesTo(this);
        }

        private void resize(PostHolder holder) {
            int height = (viewportHeight > 0 ? viewportHeight : Math.max(dp(240), list.getMeasuredHeight()))
                    - list.getPaddingTop() - list.getPaddingBottom();
            int wanted = fullWindow ? height : ViewGroup.LayoutParams.WRAP_CONTENT;
            ViewGroup.LayoutParams position = holder.itemView.getLayoutParams();
            if (position == null) holder.itemView.setLayoutParams(new RecyclerView.LayoutParams(-1, wanted));
            else if (position.height != wanted) {
                position.height = wanted;
                holder.itemView.setLayoutParams(position);
            }
            if (holder.cell.heightLimit != height) {
                holder.cell.heightLimit = height;
                holder.cell.requestLayout();
            }
        }

        void resizeVisible() {
            for (int i = 0; i < list.getChildCount(); i++) {
                RecyclerView.ViewHolder holder = list.getChildViewHolder(list.getChildAt(i));
                if (holder instanceof PostHolder) resize((PostHolder) holder);
            }
        }

        @Override public PostHolder onCreateViewHolder(ViewGroup parent, int type) { return new PostHolder(new PostCell(parent.getContext())); }
        @Override public void onBindViewHolder(PostHolder holder, int position) {
            PostEntry item = items.get(position);
            holder.cell.bind(item);
            resize(holder);
        }
        @Override public void onViewAttachedToWindow(PostHolder holder) { resize(holder); }
        @Override public long getItemId(int position) { return items.get(position).id; }
        @Override public int getItemCount() { return items.size(); }
    }

    private static final class PostEntry {
        final String key, content;
        final long id;
        final MaraLiveController.Post post;
        PostEntry(String key, long id, String content, MaraLiveController.Post post) {
            this.key = key;
            this.id = id;
            this.content = content;
            this.post = post;
        }
    }

    private String postSignature(MaraLiveController.Post post, String appearance) {
        StringBuilder value = new StringBuilder(256);
        value.append(appearance);
        TLRPC.Message raw = post.message.messageOwner;
        appendPostSignature(value, post.message);
        for (MessageObject part : post.media) {
            if (part == post.message) value.append("self|");
            else appendPostSignature(value, part);
        }
        if (raw.replies != null) value.append(raw.replies.comments).append('|').append(raw.replies.channel_id)
                .append('|').append(raw.replies.replies).append('|');
        if (raw.reactions != null) for (TLRPC.ReactionCount reaction : raw.reactions.results) {
            value.append(reaction.count).append('|').append(reaction.chosen).append('|');
            if (reaction.reaction instanceof TLRPC.TL_reactionEmoji) value.append(((TLRPC.TL_reactionEmoji) reaction.reaction).emoticon);
            else if (reaction.reaction instanceof TLRPC.TL_reactionCustomEmoji) value.append(((TLRPC.TL_reactionCustomEmoji) reaction.reaction).document_id);
            value.append('|');
        }
        TLObject peer = post.message.getDialogId() < 0 ? getMessagesController().getChat(-post.message.getDialogId())
                : getMessagesController().getUser(post.message.getDialogId());
        if (peer instanceof TLRPC.Chat) {
            TLRPC.Chat chat = (TLRPC.Chat) peer;
            value.append(chat.title).append('|').append(chat.photo == null ? 0 : chat.photo.photo_id);
        } else if (peer instanceof TLRPC.User) {
            TLRPC.User user = (TLRPC.User) peer;
            value.append(UserObject.getUserName(user)).append('|').append(user.photo == null ? 0 : user.photo.photo_id);
        }
        return value.toString();
    }

    private void appendPostSignature(StringBuilder value, MessageObject message) {
        TLRPC.Message raw = message.messageOwner;
        value.append(raw.id).append('|').append(raw.date).append('|').append(raw.edit_date).append('|')
                .append(raw.views).append('|').append(raw.message == null ? 0 : raw.message.hashCode()).append('|')
                .append(message.messageText == null ? 0 : message.messageText.toString().hashCode()).append('|')
                .append(message.type).append('|').append(restricted(message)).append('|');
        TLRPC.Photo photo = message.getPhoto();
        TLRPC.Document document = message.getDocument();
        if (photo != null) value.append(photo.id).append('|').append(photo.sizes.size()).append('|');
        if (document != null) value.append(document.id).append('|').append(document.thumbs.size()).append('|');
        TLRPC.WebPage webpage = webpage(message);
        if (webpage != null) value.append(webpage.id).append('|').append(webpage.title).append('\u0000')
                .append(webpage.site_name).append('\u0000').append(webpage.description == null ? 0 : webpage.description.hashCode()).append('|');
        if (raw.media instanceof TLRPC.TL_messageMediaPoll) {
            TLRPC.TL_messageMediaPoll poll = (TLRPC.TL_messageMediaPoll) raw.media;
            if (poll.poll != null) {
                value.append(poll.poll.closed).append('|').append(poll.poll.hide_results_until_close).append('|')
                        .append(poll.poll.question == null ? null : poll.poll.question.text).append('|');
                for (TLRPC.PollAnswer answer : poll.poll.answers) value.append(Arrays.hashCode(answer.option)).append('|')
                        .append(answer.text == null ? null : answer.text.text).append('|');
            }
            if (poll.results != null) {
                value.append(poll.results.flags).append('|').append(poll.results.total_voters).append('|');
                for (TLRPC.PollAnswerVoters result : poll.results.results) value.append(result.flags).append('|')
                        .append(result.voters).append('|').append(result.chosen).append('|').append(result.correct).append('|');
            }
        }
    }

    private static final class PostHolder extends RecyclerView.ViewHolder {
        final PostCell cell;
        PostHolder(PostCell cell) { super(cell); this.cell = cell; }
    }

    private final class PostCell extends LinearLayout {
        int heightLimit;

        PostCell(Context context) {
            super(context);
            setOrientation(VERTICAL);
            setPadding(fullWindow ? 0 : dp(12), fullWindow ? 0 : dp(8), fullWindow ? 0 : dp(12), fullWindow ? 0 : dp(12));
            setClipChildren(true);
            setClipToPadding(true);
        }

        @Override protected void onMeasure(int width, int height) {
            int limit = heightLimit > 0 ? heightLimit : viewportHeight > 0 ? viewportHeight : Math.max(dp(240), AndroidUtilities.displaySize.y - dp(200));
            if (MeasureSpec.getMode(height) != MeasureSpec.UNSPECIFIED) limit = Math.min(limit, MeasureSpec.getSize(height));
            super.onMeasure(width, MeasureSpec.makeMeasureSpec(limit, fullWindow ? MeasureSpec.EXACTLY : MeasureSpec.AT_MOST));
        }

        void bind(PostEntry entry) {
            MaraLiveController.Post post = entry.post;
            removeAllViews();
            MessageObject message = post.message;
            Context context = getContext();
            boolean protectedPost = restricted(message);
            ArrayList<MessageObject> mediaItems = visibleMedia(post);
            ArrayList<MessageObject> audioItems = new ArrayList<>();
            for (MessageObject part : post.media) if (!restricted(part) && (part.isMusic() || part.isVoice())) audioItems.add(part);
            if (!protectedPost && (message.isMusic() || message.isVoice()) && !audioItems.contains(message)) audioItems.add(message);
            View audio = MaraLiveAudioView.create(MaraLiveActivity.this, audioItems);
            boolean hasMedia = !mediaItems.isEmpty();
            CharSequence content = protectedPost ? text("Эту публикацию можно посмотреть в исходном канале", "View this post in its original channel")
                    : contentText(message);
            boolean poll = !protectedPost && message.messageOwner.media instanceof TLRPC.TL_messageMediaPoll;
            MaraLiveTextLayout.Analysis structure = MaraLiveTextLayout.analyze(content, poll, hasMedia);
            boolean linkPreview = !protectedPost && hasLinkInfo(webpage(message));
            FrameLayout cardFrame = new FrameLayout(context);
            cardFrame.setClipChildren(true);
            cardFrame.setClipToPadding(true);
            cardFrame.setClipToOutline(true);
            cardFrame.setBackground(postSurface());
            boolean opensFullscreen = !fullWindow && canFillFullscreen(post, entry.content);
            if (opensFullscreen) cardFrame.setOnClickListener(view -> enterImmersive(post));
            addView(cardFrame, new LinearLayout.LayoutParams(-1, fullWindow ? -1 : -2));
            LinearLayout panel = new LinearLayout(context);
            panel.setOrientation(VERTICAL);
            panel.setPadding(0, dp(12), 0, dp(42));
            panel.setClipChildren(true);
            panel.setClipToPadding(true);
            cardFrame.addView(panel, new FrameLayout.LayoutParams(-1, fullWindow ? -1 : -2));
            LinearLayout source = new LinearLayout(context);
            source.setGravity(Gravity.CENTER_VERTICAL);
            long dialog = message.getDialogId();
            TLObject peer = dialog < 0 ? getMessagesController().getChat(-dialog) : getMessagesController().getUser(dialog);
            BackupImageView avatar = new BackupImageView(context);
            avatar.getImageReceiver().setCurrentAccount(currentAccount);
            avatar.setRoundRadius(dp(16));
            AvatarDrawable fallback = new AvatarDrawable();
            fallback.setInfo(currentAccount, peer);
            avatar.setForUserOrChat(peer, fallback);
            source.addView(avatar, new LinearLayout.LayoutParams(dp(32), dp(32)));
            LinearLayout captions = new LinearLayout(context);
            captions.setOrientation(VERTICAL);
            String name = peer instanceof TLRPC.Chat ? ((TLRPC.Chat) peer).title
                    : peer instanceof TLRPC.User ? UserObject.getUserName((TLRPC.User) peer) : text("Публикация", "Post");
            TextView author = label(context, name, 14, MaraColors.text(), true);
            author.setMaxLines(1);
            author.setEllipsize(TextUtils.TruncateAt.END);
            captions.addView(author, new LinearLayout.LayoutParams(-1, -2));
            String date = LocaleController.stringForMessageListDate(message.messageOwner.date);
            captions.addView(label(context, date, 11, MaraColors.muted(), false), new LinearLayout.LayoutParams(-1, -2));
            LinearLayout.LayoutParams captionPosition = new LinearLayout.LayoutParams(0, -2, 1);
            captionPosition.setMarginStart(dp(10));
            source.addView(captions, captionPosition);
            source.setOnClickListener(view -> {
                if (!opensFullscreen) original(message);
                else enterImmersive(post);
            });
            LinearLayout.LayoutParams sourcePosition = new LinearLayout.LayoutParams(-1, dp(46));
            sourcePosition.setMarginStart(dp(14));
            sourcePosition.setMarginEnd(dp(66));
            panel.addView(source, sourcePosition);

            LinearLayout bodyContent = new LinearLayout(context);
            bodyContent.setOrientation(VERTICAL);
            bodyContent.setClipChildren(true);
            bodyContent.setClipToPadding(true);
            if (opensFullscreen) bodyContent.setOnClickListener(view -> enterImmersive(post));
            if (hasMedia) {
                FrameLayout media = MaraLiveMediaCarousel.create(context, currentAccount, mediaItems,
                        selectedMediaIndex(post, mediaItems), MaraLiveActivity.this::thumbnail, index -> {
                            selectMedia(post, mediaItems, index);
                            if (!opensFullscreen) gallery(post, mediaItems.get(index));
                            else enterImmersive(post);
                        }, index -> {
                            selectMedia(post, mediaItems, index);
                            gallery(post, mediaItems.get(index));
                        }, index -> selectMedia(post, mediaItems, index));
                media.setContentDescription(text("Открыть медиа публикации", "Open post media"));
                LinearLayout.LayoutParams mediaPosition = new LinearLayout.LayoutParams(-1, mediaHeight(getPaddingLeft() + getPaddingRight()));
                mediaPosition.topMargin = dp(10);
                mediaPosition.bottomMargin = dp(12);
                bodyContent.addView(media, mediaPosition);
            }
            if (audio != null) bodyContent.addView(audio, new LinearLayout.LayoutParams(-1, -2));
            if (!TextUtils.isEmpty(content) || poll || linkPreview) {
                LinearLayout article = new LinearLayout(context);
                article.setOrientation(VERTICAL);
                article.setGravity(Gravity.TOP);
                article.setPadding(dp(16), dp(6), dp(66), dp(10));
                if (!TextUtils.isEmpty(content)) {
                    TextView body = protectedPost ? label(context, content, 16, MaraColors.muted(), false)
                            : postText(context, message, opensFullscreen ? () -> enterImmersive(post) : null, structure);
                    body.setLineSpacing(dp(structure.type == MaraLiveTextLayout.Type.LONGREAD ? 4 : 3), 1f);
                    body.setPadding(0, dp(4), 0, dp(10));
                    body.setTextIsSelectable(false);
                    article.addView(body, new LinearLayout.LayoutParams(-1, -2));
                }
                if (poll) article.addView(poll(context, message), new LinearLayout.LayoutParams(-1, -2));
                if (linkPreview) article.addView(linkPreview(context, message, opensFullscreen ? () -> enterImmersive(post) : null), new LinearLayout.LayoutParams(-1, -2));
                bodyContent.addView(article, new LinearLayout.LayoutParams(-1, -2));
            } else if (!hasMedia && audio == null) {
                TextView unsupported = label(context, text("Открыть публикацию в канале", "Open this post in its channel"), 16, MaraColors.muted(), false);
                unsupported.setGravity(Gravity.CENTER);
                unsupported.setPadding(dp(16), 0, dp(66), 0);
                bodyContent.addView(unsupported, new LinearLayout.LayoutParams(-1, dp(64)));
            }
            ScrollView scroll = captionScroll(context, post.key + ":" + fullWindow);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setClipChildren(true);
            scroll.setClipToPadding(true);
            scroll.addView(bodyContent, new ScrollView.LayoutParams(-1, -2));
            panel.addView(scroll, new LinearLayout.LayoutParams(-1, fullWindow ? 0 : -2, fullWindow ? 1 : 0));
            if (engagement != null) {
                View controls = engagement.view(context, post.message, post.media);
                cardFrame.setMinimumHeight(controls.getMinimumHeight());
                cardFrame.addView(controls, new FrameLayout.LayoutParams(-1, -1));
            }
        }
    }

    private GradientDrawable postSurface() {
        int base = ColorUtils.blendARGB(MaraColors.background(), MaraColors.surface(), .55f);
        GradientDrawable surface = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {
                ColorUtils.blendARGB(base, MaraColors.accent(), .025f),
                ColorUtils.blendARGB(MaraColors.background(), MaraColors.surface(), .32f)
        });
        surface.setCornerRadius(dp(24));
        return surface;
    }

    private CharSequence contentText(MessageObject message) {
        if (!TextUtils.isEmpty(message.messageOwner.message)) return message.messageOwner.message;
        return message.messageOwner.rich_message != null && message.messageText != null ? message.messageText : "";
    }

    private TLRPC.WebPage webpage(MessageObject message) {
        TLRPC.MessageMedia media = MessageObject.getMedia(message.messageOwner);
        return media == null ? null : media.webpage;
    }

    private boolean hasLinkInfo(TLRPC.WebPage webpage) {
        return webpage != null && (!TextUtils.isEmpty(webpage.title) || !TextUtils.isEmpty(webpage.site_name)
                || !TextUtils.isEmpty(webpage.description));
    }

    private View linkPreview(Context context, MessageObject message, Runnable openPost) {
        TLRPC.WebPage webpage = webpage(message);
        LinearLayout preview = new LinearLayout(context);
        preview.setOrientation(LinearLayout.VERTICAL);
        preview.setPadding(dp(12), dp(12), dp(12), dp(12));
        preview.setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(15),
                ColorUtils.setAlphaComponent(MaraColors.accent(), 10), Theme.getColor(Theme.key_listSelector)));
        if (webpage == null) return preview;
        if (!TextUtils.isEmpty(webpage.site_name)) {
            preview.addView(label(context, webpage.site_name, 11, MaraColors.accent(), true), new LinearLayout.LayoutParams(-1, -2));
        }
        if (!TextUtils.isEmpty(webpage.title)) {
            TextView title = label(context, webpage.title, 15, MaraColors.text(), true);
            title.setPadding(0, dp(5), 0, dp(4));
            preview.addView(title, new LinearLayout.LayoutParams(-1, -2));
        }
        if (!TextUtils.isEmpty(webpage.description)) {
            TextView description = label(context, webpage.description, 13, MaraColors.muted(), false);
            description.setMaxLines(3);
            description.setEllipsize(TextUtils.TruncateAt.END);
            preview.addView(description, new LinearLayout.LayoutParams(-1, -2));
        }
        preview.setOnClickListener(view -> { if (openPost != null) openPost.run(); else original(message); });
        return preview;
    }

    private FeedPostTextView postText(Context context, MessageObject message, Runnable plainTap, MaraLiveTextLayout.Analysis structure) {
        FeedPostTextView body = new FeedPostTextView(context, getResourceProvider()) {
            private float downX, downY;
            private boolean plain;
            @Override public boolean onTouchEvent(MotionEvent event) {
                boolean handled = super.onTouchEvent(event);
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    plain = !handled && plainTap != null;
                    downX = event.getX(); downY = event.getY();
                } else if (plain && action == MotionEvent.ACTION_MOVE) {
                    int slop = ViewConfiguration.get(context).getScaledTouchSlop();
                    if (Math.abs(event.getX() - downX) > slop || Math.abs(event.getY() - downY) > slop) {
                        plain = false;
                        getParent().requestDisallowInterceptTouchEvent(false);
                        return false;
                    }
                } else if (plain && action == MotionEvent.ACTION_UP) {
                    plain = false;
                    plainTap.run();
                    return true;
                } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) plain = false;
                return handled || plain;
            }
        };
        body.setTextColor(MaraColors.text());
        body.setTextSize(TypedValue.COMPLEX_UNIT_DIP, SharedConfig.fontSize);
        body.setTypeface(android.graphics.Typeface.DEFAULT);
        body.setAccentColor(MaraColors.accent());
        SpannableStringBuilder formatted = new SpannableStringBuilder(contentText(message));
        MessageObject.addEntitiesToText(formatted, message.messageOwner.entities, false, true, false, false);
        CharSequence emoji = Emoji.replaceEmoji(formatted, body.getPaint().getFontMetricsInt(), false);
        emoji = MessageObject.replaceAnimatedEmoji(emoji, message.messageOwner.entities, body.getPaint().getFontMetricsInt());
        body.setPostText(MaraLiveTextLayout.format(emoji, body.getTextSize(), MaraColors.accent(), structure), false);
        body.setOnLinkPressListener(span -> {
            if (plainTap != null) plainTap.run();
            else links.onClick(body, message, null, span);
        });
        body.setOnLinkLongPressListener(span -> links.onLongClick(body, message, null, span));
        body.setMonoCopier(span -> links.copyMono(message, span));
        return body;
    }

    private View poll(Context context, MessageObject message) {
        View poll = MaraLivePollView.create(this, message, () -> original(message));
        return poll == null ? new View(context) : poll;
    }

    private int mediaHeight(int outerPadding) {
        int width = list.getMeasuredWidth() - list.getPaddingLeft() - list.getPaddingRight();
        if (width <= 0) width = AndroidUtilities.displaySize.x;
        return Math.min(dp(216), Math.max(1, Math.round((width - outerPadding) * 9f / 16f)));
    }

    private ScrollView captionScroll(Context context, String key) {
        int saved = bodyScroll.containsKey(key) ? bodyScroll.get(key) : 0;
        return new ScrollView(context) {
            final int slop = ViewConfiguration.get(context).getScaledTouchSlop();
            float downX, downY, lastY;
            int axis, direction;
            boolean restored;
            @Override protected void onAttachedToWindow() {
                super.onAttachedToWindow();
                if (restored) return;
                post(() -> {
                    if (!isAttachedToWindow()) return;
                    scrollTo(0, saved);
                    restored = true;
                    bodyScroll.put(key, getScrollY());
                });
            }
            @Override protected void onScrollChanged(int left, int top, int oldLeft, int oldTop) {
                super.onScrollChanged(left, top, oldLeft, oldTop);
                if (restored) bodyScroll.put(key, Math.max(0, top));
            }
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    downX = event.getX(); downY = lastY = event.getY(); axis = direction = 0;
                    getParent().requestDisallowInterceptTouchEvent(canScrollVertically(-1) || canScrollVertically(1));
                } else if (action == MotionEvent.ACTION_MOVE) {
                    float dx = Math.abs(event.getX() - downX), dy = Math.abs(event.getY() - downY);
                    if (axis == 0) {
                        if (dy > slop && dy > dx * 1.2f) axis = 2;
                        else if (dx > slop && dx > dy * 1.2f) axis = 1;
                    }
                    if (event.getY() != lastY) direction = event.getY() < lastY ? 1 : -1;
                    if (axis == 2) getParent().requestDisallowInterceptTouchEvent(canScrollVertically(direction));
                    lastY = event.getY();
                }
                boolean handled = super.dispatchTouchEvent(event);
                if (action == MotionEvent.ACTION_MOVE && axis == 2)
                    getParent().requestDisallowInterceptTouchEvent(canScrollVertically(direction));
                else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
                    getParent().requestDisallowInterceptTouchEvent(false);
                return handled;
            }
        };
    }

    private void thumbnail(BackupImageView image, MessageObject message) {
        ImageLocation location = null, small = null;
        TLRPC.Photo photo = message.getPhoto();
        if (photo != null) {
            TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, AndroidUtilities.getPhotoSize());
            TLRPC.PhotoSize tiny = FileLoader.getClosestPhotoSizeWithSize(photo.sizes, 40);
            if (size != null) location = ImageLocation.getForPhoto(size, photo);
            if (tiny != null && tiny != size) small = ImageLocation.getForPhoto(tiny, photo);
        } else if (message.getDocument() != null) {
            TLRPC.Document document = message.getDocument();
            TLRPC.PhotoSize size = FileLoader.getClosestPhotoSizeWithSize(document.thumbs, AndroidUtilities.getPhotoSize());
            if (size != null) location = ImageLocation.getForDocument(size, document);
        }
        image.setImage(location, "640_640", small, "40_40_b", message.strippedThumb, null, 0, 1, message);
    }

    private static TextView label(Context context, CharSequence text, int size, int color, boolean medium) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        view.setTextColor(color);
        view.setTypeface(medium ? AndroidUtilities.bold() : android.graphics.Typeface.DEFAULT);
        return view;
    }

    private static String text(String ru, String en) {
        return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en;
    }
    private static int dp(int value) { return AndroidUtilities.dp(value); }
}
