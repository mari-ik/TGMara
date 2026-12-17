package org.telegram.ui.mara;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.SharedAudioCell;
import org.telegram.ui.Cells.TextCell;

public final class MaraLiveAudioView {
    private MaraLiveAudioView() {}

    public static View create(BaseFragment host, List<MessageObject> media) {
        LinkedHashMap<String, MessageObject> unique = new LinkedHashMap<>();
        if (media != null) for (MessageObject message : media) {
            if (message == null || message.messageOwner == null || message.getDocument() == null || !(message.isMusic() || message.isVoice())) continue;
            unique.put(message.currentAccount + ":" + message.getDialogId() + ":" + message.getId() + ":" + message.getDocument().id, message);
        }
        if (unique.isEmpty()) return null;
        int account = host.getCurrentAccount();
        long userId = host.getUserConfig().getClientUserId();
        Context context = host.getParentActivity() == null ? ApplicationLoader.applicationContext : host.getParentActivity();
        ArrayList<MessageObject> audio = new ArrayList<>(unique.values());
        LinearLayout rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPaddingRelative(0, 0, AndroidUtilities.dp(66), 0);
        for (MessageObject message : audio) rows.addView(new AudioRow(context, host, account, userId, message, audio), new LinearLayout.LayoutParams(-1, -2));
        return rows;
    }

    private static boolean allowed(BaseFragment host, int account, long userId, MessageObject message) {
        if (userId == 0 || host.isFinished || host.getParentActivity() == null || host.getCurrentAccount() != account
                || host.getUserConfig().getClientUserId() != userId || UserConfig.selectedAccount != account
                || message.currentAccount != account || message.messageOwner == null) return false;
        TLRPC.Message raw = message.messageOwner;
        TLRPC.MessageMedia media = MessageObject.getMedia(raw);
        return !DialogObject.isEncryptedDialog(message.getDialogId()) && !message.isSecretMedia() && raw.ttl_period == 0
                && raw.ttl == 0 && (media == null || media.ttl_seconds == 0) && !raw.noforwards
                && !message.hasMediaSpoilers() && !message.isHiddenSensitive()
                && !host.getMessagesController().isPeerNoForwards(message.getDialogId());
    }

    private static final class AudioRow extends FrameLayout {
        private final BaseFragment host;
        private final int account;
        private final long userId;
        private final MessageObject message;
        private SharedAudioCell audio;

        AudioRow(Context context, BaseFragment host, int account, long userId, MessageObject message, ArrayList<MessageObject> playlist) {
            super(context);
            this.host = host; this.account = account; this.userId = userId; this.message = message;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (!allowed()) { unavailable(); return; }
            audio = new SharedAudioCell(context, host.getResourceProvider()) {
                @Override public void didPressedButton() {
                    if (AudioRow.this.allowed()) super.didPressedButton();
                    else AudioRow.this.post(AudioRow.this::unavailable);
                }
                @Override public boolean onTouchEvent(MotionEvent event) {
                    if (AudioRow.this.allowed()) return super.onTouchEvent(event);
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.onTouchEvent(cancel);
                    cancel.recycle();
                    AudioRow.this.post(AudioRow.this::unavailable);
                    return false;
                }
            };
            audio.setCheckForButtonPress(true);
            audio.initStreamingIcons();
            audio.setNeedPlayMessageListener(current -> {
                if (!AudioRow.this.allowed()) return false;
                ArrayList<MessageObject> permitted = new ArrayList<>();
                for (MessageObject part : playlist) {
                    if (part.isVoice() == current.isVoice() && MaraLiveAudioView.allowed(host, account, userId, part)) permitted.add(part);
                }
                if (!permitted.contains(current)) return false;
                MediaController controller = MediaController.getInstance();
                if (current.isVoice()) {
                    boolean playing = controller.playMessage(current);
                    controller.setVoiceMessagesPlaylist(playing ? permitted : null, false);
                    return playing;
                }
                return controller.setPlaylist(permitted, current, 0, false, null);
            });
            audio.setMessageObject(message, false);
            addView(audio, new FrameLayout.LayoutParams(-1, -2));
            setOnClickListener(view -> { if (audio != null) audio.didPressedButton(); });
        }

        private boolean allowed() { return MaraLiveAudioView.allowed(host, account, userId, message); }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (!allowed() && audio != null) unavailable();
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            if (audio != null && !allowed()) { post(this::unavailable); return true; }
            return super.onInterceptTouchEvent(event);
        }

        private void unavailable() {
            if (audio == null && getChildCount() != 0) return;
            removeAllViews();
            audio = null;
            setOnClickListener(null);
            setClickable(false);
            TextCell info = new TextCell(getContext(), host.getResourceProvider());
            info.setTextAndIcon(LocaleController.getString(message.isVoice() ? R.string.AttachAudio : R.string.Music), R.drawable.files_music, false);
            boolean sameAccount = userId != 0 && host.getCurrentAccount() == account
                    && host.getUserConfig().getClientUserId() == userId && UserConfig.selectedAccount == account && message.currentAccount == account;
            info.setSubtitle(sameAccount ? text("Доступно в исходной публикации", "Available in the original post")
                    : text("Доступно в своём аккаунте", "Available in its account"));
            addView(info, new FrameLayout.LayoutParams(-1, -2));
        }
    }

    private static String text(String ru, String en) { return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en; }
}
