package org.telegram.ui.mara;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.Theme;

final class MaraNativeHeader {
    private static final int COMMUNICATION_SWITCH = 730501;

    private MaraNativeHeader() {}

    static void configure(ActionBar bar, Context context) {
        bar.setOccupyStatusBar(false);
        bar.setAddToContainer(false);
        bar.setCastShadows(false);
        bar.setAllowOverlayTitle(true);
        bar.setUseContainerForTitles();
        bar.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        bar.setTitleColor(Theme.getColor(Theme.key_telegram_color_dialogsLogo));
        bar.setItemsColor(Theme.getColor(Theme.key_actionBarDefaultIcon), false);
        bar.setItemsBackgroundColor(Theme.getColor(Theme.key_actionBarDefaultSelector), false);
        compactLogo(bar, context);
        bar.createMenu().setTranslationX(-AndroidUtilities.dp(5));
    }

    static void compactLogo(ActionBar bar, Context context) {
        Drawable status = bar.getTitleTextView() == null ? null : bar.getTitleTextView().getRightDrawable();
        Drawable logo = context.getResources().getDrawable(R.drawable.telegram_logo_2).mutate();
        logo.setBounds(0, AndroidUtilities.dp(2), Math.round(logo.getIntrinsicWidth() * .8f),
                AndroidUtilities.dp(2) + Math.round(logo.getIntrinsicHeight() * .8f));
        logo.setColorFilter(Theme.getColor(Theme.key_telegram_color_dialogsLogo), PorterDuff.Mode.MULTIPLY);
        SpannableStringBuilder title = new SpannableStringBuilder(LocaleController.getString(R.string.AppName));
        int lineHeight = Math.max(logo.getIntrinsicHeight() + AndroidUtilities.dp(2),
                status == null ? 0 : status.getIntrinsicHeight());
        title.setSpan(new ImageSpan(logo) {
            @Override public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt metrics) {
                int width = super.getSize(paint, text, start, end, metrics);
                if (metrics != null) {
                    metrics.ascent = metrics.top = -lineHeight;
                    metrics.descent = metrics.bottom = 0;
                }
                return width;
            }

            @Override public void draw(Canvas canvas, CharSequence text, int start, int end, float x,
                                       int top, int baseline, int bottom, Paint paint) {
                canvas.save();
                canvas.translate(x, top + (bottom - top - logo.getBounds().height()) / 2f - logo.getBounds().top);
                logo.draw(canvas);
                canvas.restore();
            }
        }, 0, title.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        bar.setTitle(title, status);
    }

    static ActionBarMenuItem addCommunicationSwitch(ActionBar bar, boolean spaces, Runnable toggle) {
        return addCommunicationSwitch(bar, spaces, toggle, true);
    }

    static ActionBarMenuItem addCommunicationSwitch(ActionBar bar, boolean spaces, Runnable toggle, boolean spacesEnabled) {
        ActionBarMenu menu = bar.createMenu();
        menu.setTranslationX(-AndroidUtilities.dp(5));
        ActionBarMenuItem item = menu.getItem(COMMUNICATION_SWITCH);
        if (item == null) {
            item = menu.addItemWithWidth(COMMUNICATION_SWITCH, 0, AndroidUtilities.dp(88));
            ViewGroup.LayoutParams layout = item.getLayoutParams();
            menu.removeView(item);
            menu.addView(item, 0, layout);
        }
        item.removeAllViews();
        ViewGroup.LayoutParams layout = item.getLayoutParams();
        if (layout.width != AndroidUtilities.dp(88)) {
            layout.width = AndroidUtilities.dp(88);
            item.setLayoutParams(layout);
        }
        boolean ru = "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage());
        LinearLayout control = new LinearLayout(bar.getContext());
        control.setOrientation(LinearLayout.HORIZONTAL);
        control.setGravity(Gravity.CENTER);
        int inset = AndroidUtilities.dp(4);
        control.setPadding(inset, inset, inset, inset);
        control.setBackground(Theme.createRoundRectDrawable(AndroidUtilities.dp(24), MaraColors.surface()));
        control.addView(sectionButton(bar.getContext(), R.drawable.msg_contacts,
                ru ? "Чаты" : "Chats", !spaces, spaces ? toggle : null),
                new LinearLayout.LayoutParams(AndroidUtilities.dp(40), AndroidUtilities.dp(40)));
        View communities = sectionButton(bar.getContext(), R.drawable.msg_groups,
                ru ? "Сообщества" : "Communities", spaces, spaces ? null : toggle);
        communities.setEnabled(spacesEnabled);
        communities.setAlpha(spacesEnabled ? 1f : .35f);
        control.addView(communities,
                new LinearLayout.LayoutParams(AndroidUtilities.dp(40), AndroidUtilities.dp(40)));
        item.addView(control, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        return item;
    }

    private static View sectionButton(Context context, int icon, String label, boolean selected, Runnable click) {
        ImageButton button = new ImageButton(context);
        button.setImageResource(icon);
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setColorFilter(selected ? MaraColors.accent() : MaraColors.muted(), PorterDuff.Mode.MULTIPLY);
        int inset = AndroidUtilities.dp(9);
        button.setPadding(inset, inset, inset, inset);
        button.setBackground(Theme.createSimpleSelectorCircleDrawable(AndroidUtilities.dp(40),
                selected ? MaraColors.selected() : android.graphics.Color.TRANSPARENT,
                Theme.getColor(Theme.key_actionBarDefaultSelector)));
        button.setSelected(selected);
        button.setContentDescription(label);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) button.setTooltipText(label);
        button.setOnClickListener(view -> { if (click != null) click.run(); });
        return button;
    }
}
