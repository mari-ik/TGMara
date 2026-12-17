package org.telegram.ui.mara;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.BaseCell;

import static org.telegram.ui.mara.MaraProfilePalette.ACCENT_STRONG;
import static org.telegram.ui.mara.MaraProfilePalette.blend;

final class MaraProfileWidgets {
    private final Context context;
    final MaraProfilePalette palette;

    MaraProfileWidgets(Context context, MaraProfilePalette palette) {
        this.context = context;
        this.palette = palette;
    }

    ImageView icon(String name, int color) {
        ImageView image = new ImageView(context);
        image.setImageDrawable(glyph(name, color));
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return image;
    }

    Drawable glyph(String name, int color) {
        Drawable drawable = artwork("identity_ic_" + name);
        if (drawable != null) {
            drawable.mutate().setTint(color);
        }
        return drawable;
    }

    Drawable artwork(String key) {
        return MaraArtwork.drawable(context, key);
    }

    TextView center(String value, int size, int color) {
        TextView view = text(value, size, color, false);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    TextView text(String value, int size, int color, boolean strong) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(strong ? AndroidUtilities.bold() : android.graphics.Typeface.DEFAULT);
        return view;
    }

    LinearLayout column() {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    LinearLayout horizontal() {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.HORIZONTAL);
        view.setGravity(Gravity.CENTER_VERTICAL);
        return view;
    }

    LinearLayout.LayoutParams full() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    LinearLayout.LayoutParams fit() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    LinearLayout.LayoutParams spaced(int top, int bottom) {
        LinearLayout.LayoutParams parameters = full();
        parameters.topMargin = dp(top);
        parameters.bottomMargin = dp(bottom);
        return parameters;
    }

    LinearLayout.LayoutParams square(int side) {
        return new LinearLayout.LayoutParams(dp(side), dp(side));
    }

    GradientDrawable panel(int color, int corner) {
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(dp(corner));
        background.setColor(color);
        return background;
    }

    GradientDrawable panel(GradientDrawable.Orientation direction, int[] colors, int corner) {
        GradientDrawable background = new GradientDrawable(direction, colors);
        background.setCornerRadius(dp(corner));
        return background;
    }

    Drawable clickable(int color, int corner) {
        return Theme.createSimpleSelectorRoundRectDrawable(dp(corner), color, Theme.getColor(Theme.key_listSelector));
    }

    Drawable clickable(Drawable fill, int corner) {
        return new BaseCell.RippleDrawableSafe(ColorStateList.valueOf(Theme.getColor(Theme.key_listSelector)), fill, panel(Color.WHITE, corner));
    }

    Drawable primaryAction() {
        if (!palette.tinted) {
            return clickable(ACCENT_STRONG, 24);
        }
        return clickable(panel(GradientDrawable.Orientation.TL_BR, new int[]{
                blend(0xff151b22, palette.accent, .49f), blend(0xff151b22, palette.accent, .32f)
        }, 24), 24);
    }

    int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
