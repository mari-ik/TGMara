package org.telegram.ui.mara;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.SimpleTextView;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;

final class MaraRoomCell extends FrameLayout {
    MaraRoomCell(Context context, int account, TLRPC.Dialog dialog, MessageObject message,
                 Theme.ResourcesProvider resources) {
        super(context);
        setMinimumHeight(dp(60));
        setBackground(Theme.getSelectorDrawable(false));

        MessagesController controller = MessagesController.getInstance(account);
        TLObject peer = dialog.id > 0 ? controller.getUser(dialog.id) : controller.getChat(-dialog.id);
        CharSequence title = peer instanceof TLRPC.Chat ? ((TLRPC.Chat) peer).title
                : peer instanceof TLRPC.User ? UserObject.getUserName((TLRPC.User) peer)
                : LocaleController.getString(R.string.HiddenName);
        CharSequence preview = message == null || message.messageText == null ? ""
                : AndroidUtilities.replaceNewLines(message.messageText);

        BackupImageView avatar = new BackupImageView(context);
        avatar.getImageReceiver().setCurrentAccount(account);
        avatar.setRoundRadius(dp(peer instanceof TLRPC.Chat && ((TLRPC.Chat) peer).forum ? 12 : 21));
        AvatarDrawable placeholder = new AvatarDrawable();
        placeholder.setInfo(account, peer);
        avatar.setForUserOrChat(peer, placeholder);
        FrameLayout.LayoutParams portrait = new FrameLayout.LayoutParams(dp(42), dp(42), Gravity.START | Gravity.CENTER_VERTICAL);
        portrait.setMarginStart(dp(10));
        addView(avatar, portrait);

        SimpleTextView name = new SimpleTextView(context);
        name.setTextSize(15);
        name.setTypeface(AndroidUtilities.bold());
        name.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        name.setTextColor(Theme.getColor(Theme.key_chats_name, resources));
        name.setText(title);
        addView(name, textPosition(6));

        SimpleTextView last = new SimpleTextView(context);
        last.setTextSize(13);
        last.setTypeface(Typeface.DEFAULT);
        last.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        last.setTextColor(Theme.getColor(Theme.key_chats_message, resources));
        last.setText(preview);
        addView(last, textPosition(29));

        LinearLayout trailing = new LinearLayout(context);
        trailing.setOrientation(LinearLayout.VERTICAL);
        trailing.setGravity(Gravity.END);
        FrameLayout.LayoutParams end = new FrameLayout.LayoutParams(dp(60), -2, Gravity.END | Gravity.TOP);
        end.topMargin = dp(9);
        end.setMarginEnd(dp(10));
        addView(trailing, end);

        TextView date = new TextView(context);
        date.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        date.setSingleLine(true);
        date.setEllipsize(TextUtils.TruncateAt.END);
        date.setGravity(Gravity.END);
        ThemeBind.textColor(date, Theme.key_chats_date, resources);
        int timestamp = message == null ? dialog.last_message_date : message.messageOwner.date;
        date.setText(timestamp > 0 ? LocaleController.stringForMessageListDate(timestamp) : "");
        trailing.addView(date, new LinearLayout.LayoutParams(-1, dp(15)));

        if (dialog.unread_count > 0 || dialog.unread_mark) {
            TextView counter = new TextView(context);
            counter.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
            counter.setTypeface(AndroidUtilities.bold());
            counter.setGravity(Gravity.CENTER);
            counter.setMinWidth(dp(18));
            counter.setPadding(dp(5), 0, dp(5), 0);
            counter.setText(dialog.unread_count > 0 ? Integer.toString(dialog.unread_count) : " ");
            ThemeBind.textColor(counter, Theme.key_chats_unreadCounterText, resources);
            int fill = controller.isDialogMuted(dialog.id, 0) ? Theme.key_chats_unreadCounterMuted : Theme.key_chats_unreadCounter;
            counter.setBackground(Theme.createRoundRectDrawable(dp(9), Theme.getColor(fill, resources)));
            LinearLayout.LayoutParams badge = new LinearLayout.LayoutParams(-2, dp(18));
            badge.topMargin = dp(4);
            trailing.addView(counter, badge);
        }
        String description = title + (TextUtils.isEmpty(preview) ? "" : ", " + preview);
        if (dialog.unread_count > 0) description += ", " + LocaleController.formatPluralString("NewMessages", dialog.unread_count);
        setContentDescription(description);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    private FrameLayout.LayoutParams textPosition(int top) {
        FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(-1, dp(21), Gravity.START | Gravity.TOP);
        position.setMarginStart(dp(64));
        position.setMarginEnd(dp(78));
        position.topMargin = dp(top);
        return position;
    }

    private int dp(int value) { return AndroidUtilities.dp(value); }
}
