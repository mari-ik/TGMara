package org.telegram.ui.mara;

import android.content.Context;
import android.graphics.PorterDuff;
import android.text.InputFilter;
import android.text.InputType;
import android.text.method.DigitsKeyListener;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.DateFormatSymbols;
import java.util.Calendar;
import java.util.Locale;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.RadioCell;
import org.telegram.ui.Components.EditTextBoldCursor;

final class MaraProfileQuiet {
    private MaraProfileQuiet() {}

    static View bell(BaseFragment host) { return new Bell(host); }

    private static boolean valid(BaseFragment host, int account, long userId) {
        return userId != 0 && !host.isFinished && host.getParentActivity() != null
                && host.getCurrentAccount() == account && host.getUserConfig().getClientUserId() == userId;
    }

    private static final class Bell extends FrameLayout {
        final BaseFragment host;
        final int account;
        final long userId;
        final ImageView icon, clock;
        final Runnable refresh = this::refresh;

        Bell(BaseFragment host) {
            super(host.getParentActivity());
            this.host = host;
            account = host.getCurrentAccount();
            userId = host.getUserConfig().getClientUserId();
            setBackground(Theme.getSelectorDrawable(false));
            icon = new ImageView(getContext());
            icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            icon.setPadding(dp(8), dp(8), dp(8), dp(8));
            icon.setAlpha(.72f);
            icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(icon, new FrameLayout.LayoutParams(-1, -1));
            clock = new ImageView(getContext());
            clock.setImageDrawable(MaraArtwork.drawable(getContext(), "space_ui_clock"));
            clock.setPadding(dp(1), dp(1), dp(1), dp(1));
            clock.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams marker = new FrameLayout.LayoutParams(dp(12), dp(12), Gravity.BOTTOM | Gravity.END);
            marker.setMargins(0, 0, dp(2), dp(2));
            addView(clock, marker);
            setOnClickListener(view -> {
                if (valid(host, account, userId)) new QuietDialog(host).show();
            });
            refresh();
        }

        private void refresh() {
            AndroidUtilities.cancelRunOnUIThread(refresh);
            if (!valid(host, account, userId)) { setEnabled(false); return; }
            setEnabled(true);
            MaraLocalProfiles.Quiet quiet = MaraLocalProfiles.quiet(account, MaraLocalProfiles.activeId(account));
            boolean muted = quiet.activeNow();
            icon.setImageResource(muted ? R.drawable.notifications_off : R.drawable.notifications_on);
            icon.setColorFilter(MaraColors.muted(), PorterDuff.Mode.MULTIPLY);
            clock.setColorFilter(MaraColors.muted(), PorterDuff.Mode.MULTIPLY);
            clock.setBackground(Theme.createRoundRectDrawable(dp(6), androidx.core.graphics.ColorUtils.setAlphaComponent(MaraColors.surface(), 220)));
            clock.setVisibility(quiet.mode == 2 ? View.VISIBLE : View.GONE);
            String state = muted ? text("Без звука", "Muted") : text("Обычный режим", "Normal mode");
            if (quiet.mode == 2) state = text("По расписанию: ", "Scheduled: ") + state;
            setContentDescription(text("Уведомления · ", "Notifications · ") + MaraLocalProfiles.activeName(account) + ": " + state);
            if (isAttachedToWindow() && quiet.mode == 2) AndroidUtilities.runOnUIThread(refresh,
                    60_000L - System.currentTimeMillis() % 60_000L + 50L);
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (valid(host, account, userId)) MaraLocalProfiles.addListener(account, refresh);
            refresh();
        }

        @Override protected void onDetachedFromWindow() {
            AndroidUtilities.cancelRunOnUIThread(refresh);
            MaraLocalProfiles.removeListener(account, refresh);
            super.onDetachedFromWindow();
        }
    }

    private static final class QuietDialog {
        final BaseFragment host;
        final int account;
        final long userId;
        final String role;
        final MaraLocalProfiles.Quiet original;
        final RadioCell[] modes = new RadioCell[3];
        final TextView[] days = new TextView[7];
        int mode, dayBits;
        LinearLayout schedule;
        TextView dayTitle;
        EditTextBoldCursor start, end;
        AlertDialog dialog;
        boolean saved;

        QuietDialog(BaseFragment host) {
            this.host = host;
            account = host.getCurrentAccount();
            userId = host.getUserConfig().getClientUserId();
            role = MaraLocalProfiles.activeId(account);
            original = MaraLocalProfiles.quiet(account, role);
            mode = original.mode;
            dayBits = original.days;
        }

        void show() {
            if (!valid(host, account, userId)) return;
            Context context = host.getParentActivity();
            LinearLayout body = new LinearLayout(context);
            body.setOrientation(LinearLayout.VERTICAL);
            String[] labels = {text("Обычный режим", "Normal mode"), text("Всегда без звука", "Always muted"), text("По расписанию", "Scheduled")};
            for (int i = 0; i < modes.length; i++) {
                final int choice = i;
                RadioCell row = modes[i] = new RadioCell(context, true, 20, host.getResourceProvider());
                row.setText(labels[i], mode == i, false);
                row.setBackground(Theme.getSelectorDrawable(false));
                row.setOnClickListener(view -> { mode = choice; render(); });
                body.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            schedule = new LinearLayout(context);
            schedule.setOrientation(LinearLayout.VERTICAL);
            schedule.setPadding(dp(18), 0, dp(18), dp(8));
            dayTitle = new TextView(context);
            dayTitle.setText(text("Дни недели", "Days of the week"));
            dayTitle.setTextSize(13);
            dayTitle.setTextColor(color(Theme.key_dialogTextGray2));
            schedule.addView(dayTitle, new LinearLayout.LayoutParams(-1, dp(26)));
            LinearLayout weekdayRow = new LinearLayout(context);
            String[] weekdayNames = new DateFormatSymbols(LocaleController.getInstance().getCurrentLocale()).getShortWeekdays();
            for (int i = 0; i < days.length; i++) {
                final int bit = 1 << i;
                TextView day = days[i] = new TextView(context);
                day.setText(weekdayNames[(i + 1) % 7 + Calendar.SUNDAY]);
                day.setTextSize(12);
                day.setGravity(Gravity.CENTER);
                day.setOnClickListener(view -> { dayBits ^= bit; dayTitle.setError(null); render(); });
                weekdayRow.addView(day, new LinearLayout.LayoutParams(0, dp(32), 1));
            }
            schedule.addView(weekdayRow, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout hours = new LinearLayout(context);
            start = timeField(context, original.start);
            end = timeField(context, original.end);
            hours.addView(start, new LinearLayout.LayoutParams(0, dp(38), 1));
            TextView separator = new TextView(context);
            separator.setText("–");
            separator.setGravity(Gravity.CENTER);
            separator.setTextColor(color(Theme.key_dialogTextGray2));
            hours.addView(separator, new LinearLayout.LayoutParams(dp(20), dp(38)));
            hours.addView(end, new LinearLayout.LayoutParams(0, dp(38), 1));
            schedule.addView(hours, new LinearLayout.LayoutParams(-1, -2));
            schedule.setVisibility(mode == 2 ? View.VISIBLE : View.GONE);
            body.addView(schedule, new LinearLayout.LayoutParams(-1, -2));
            dialog = new AlertDialog.Builder(context, host.getResourceProvider())
                    .setTitle(text("Уведомления · ", "Notifications · ") + MaraLocalProfiles.activeName(account))
                    .setView(body)
                    .setPositiveButton(LocaleController.getString(R.string.Save), null)
                    .setNegativeButton(LocaleController.getString(R.string.Cancel), null).create();
            if (host.showDialog(dialog, dismissed -> AndroidUtilities.hideKeyboard(start)) == null) return;
            View save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (save != null) save.setOnClickListener(view -> save());
            render();
        }

        int color(int key) { return Theme.getColor(key, host.getResourceProvider()); }

        private EditTextBoldCursor timeField(Context context, int minute) {
            EditTextBoldCursor field = new EditTextBoldCursor(context);
            field.setSingleLine(true);
            field.setGravity(Gravity.CENTER);
            field.setTextSize(15);
            field.setTextColor(color(Theme.key_dialogTextBlack));
            field.setHintTextColor(color(Theme.key_dialogTextHint));
            field.setHint("00:00");
            field.setPadding(0, 0, 0, 0);
            field.setBackground(null);
            field.setInputType(InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_TIME);
            field.setKeyListener(DigitsKeyListener.getInstance("0123456789:"));
            field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(5)});
            field.setText(String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60));
            return field;
        }

        private void render() {
            for (int i = 0; i < modes.length; i++) modes[i].setChecked(mode == i, true);
            schedule.setVisibility(mode == 2 ? View.VISIBLE : View.GONE);
            for (int i = 0; i < days.length; i++) {
                boolean selected = (dayBits & (1 << i)) != 0;
                days[i].setTextColor(color(selected ? Theme.key_dialogTextLink : Theme.key_dialogTextGray2));
                days[i].setBackground(Theme.createRoundRectDrawable(dp(13), selected ? color(Theme.key_dialogSearchBackground) : android.graphics.Color.TRANSPARENT));
                days[i].setSelected(selected);
            }
        }

        private void save() {
            if (saved || !valid(host, account, userId) || !dialog.isShowing()) return;
            int from = minutes(start.getText().toString()), until = minutes(end.getText().toString());
            if (mode == 2) {
                if (dayBits == 0) { dayTitle.setError(text("Выберите дни", "Choose days")); return; }
                if (from < 0 || until < 0) {
                    (from < 0 ? start : end).setError(text("Формат 00:00–23:59", "Use 00:00–23:59"));
                    return;
                }
            }
            MaraLocalProfiles.Quiet quiet = new MaraLocalProfiles.Quiet(mode, dayBits,
                    from < 0 ? original.start : from, until < 0 ? original.end : until);
            saved = MaraLocalProfiles.setQuiet(account, userId, role, quiet);
            dialog.dismiss();
        }
    }

    private static int minutes(String value) {
        String[] parts = value.trim().split(":", -1);
        if (parts.length != 2) return -1;
        try {
            int hour = Integer.parseInt(parts[0]), minute = Integer.parseInt(parts[1]);
            return hour >= 0 && hour <= 23 && minute >= 0 && minute <= 59 ? hour * 60 + minute : -1;
        } catch (NumberFormatException ignored) { return -1; }
    }

    private static int dp(int value) { return AndroidUtilities.dp(value); }
    private static String text(String ru, String en) { return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en; }
}
