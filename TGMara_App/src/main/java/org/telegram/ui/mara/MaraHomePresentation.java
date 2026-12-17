package org.telegram.ui.mara;

import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.graphics.ColorUtils;
import dev.enodia.spaces.ui.home.HomeViews;
import dev.enodia.spaces.ui.style.ConceptTypography;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;

final class MaraHomePresentation {
    private static final String PRODUCT_ROW = "mara_home_products";
    private MaraHomePresentation() {}

    static void compact(View home) {
        removeBorders(home);
        LinearLayout body = body(home);
        if (body == null) return;
        body.setPaddingRelative(dp(15), 0, dp(15), dp(6));
        View customize = home.findViewWithTag(HomeViews.CUSTOMIZE);
        View firstHeading = customize != null && customize.getParent() instanceof View ? (View) customize.getParent() : null;
        for (int i = 0; i < body.getChildCount(); i++) {
            View child = body.getChildAt(i);
            capMargins(child, 16, 8);
            if (child instanceof HorizontalScrollView) {
                compactStrip((HorizontalScrollView) child);
            } else if (child instanceof LinearLayout) {
                LinearLayout row = (LinearLayout) child;
                if (!compactBanner(row)) {
                    boolean products = false;
                    for (int j = 0; j < row.getChildCount(); j++) {
                        View item = row.getChildAt(j);
                        if (isProduct(item)) {
                            compactProduct((LinearLayout) item);
                            products = true;
                        }
                    }
                    if (products) {
                        normalizeProductRow(row);
                    } else {
                        compactHeading(row);
                        ViewGroup.MarginLayoutParams position = (ViewGroup.MarginLayoutParams) row.getLayoutParams();
                        position.topMargin = row == firstHeading ? 0 : Math.min(position.topMargin, dp(10));
                        position.bottomMargin = row == firstHeading ? 0 : Math.min(position.bottomMargin, dp(8));
                        row.setLayoutParams(position);
                    }
                }
            }
        }
        if (home instanceof FrameLayout) {
            FrameLayout frame = (FrameLayout) home;
            for (int i = frame.getChildCount() - 1; i >= 0; i--) {
                View child = frame.getChildAt(i);
                if (child instanceof ImageButton && !child.isEnabled()
                        && child.getLayoutParams() instanceof FrameLayout.LayoutParams) {
                    int gravity = ((FrameLayout.LayoutParams) child.getLayoutParams()).gravity;
                    if ((gravity & (Gravity.END | Gravity.BOTTOM)) == (Gravity.END | Gravity.BOTTOM)) {
                        frame.removeViewAt(i);
                    }
                }
            }
        }
    }

    static LinearLayout body(View home) {
        return home == null ? null : bodyFromCustomize(home.findViewWithTag(HomeViews.CUSTOMIZE));
    }

    static void removeMarketing(View home) {
        LinearLayout body = body(home);
        if (body == null) return;
        int lastProductRow = -1;
        for (int i = 0; i < body.getChildCount(); i++) {
            if (PRODUCT_ROW.equals(body.getChildAt(i).getTag())) lastProductRow = i;
        }
        if (lastProductRow >= 0) {
            while (body.getChildCount() > lastProductRow + 1) body.removeViewAt(body.getChildCount() - 1);
        }
    }

    static void addMarketTile(LinearLayout body, String title, String subtitle, Runnable open) {
        LinearLayout row = new LinearLayout(body.getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setTag(PRODUCT_ROW);
        LinearLayout cell = new LinearLayout(body.getContext());
        cell.setOrientation(LinearLayout.HORIZONTAL);
        cell.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(body.getContext());
        Drawable symbol = body.getContext().getDrawable(R.drawable.bot_webview).mutate();
        symbol.setTint(MaraColors.onAccent());
        icon.setImageDrawable(symbol);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        GradientDrawable badge = new GradientDrawable();
        badge.setColor(MaraColors.accent());
        badge.setCornerRadius(dp(9));
        icon.setBackground(badge);
        cell.addView(icon, new LinearLayout.LayoutParams(dp(32), dp(32)));
        LinearLayout details = new LinearLayout(body.getContext());
        details.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(body.getContext());
        name.setText(title);
        name.setTextSize(14);
        name.setTextColor(MaraColors.text());
        name.setTypeface(ConceptTypography.weight(ConceptTypography.family(body.getContext()), 620));
        name.setIncludeFontPadding(false);
        name.setLineSpacing(dp(1), 1f);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        details.addView(name, new LinearLayout.LayoutParams(-1, -2));
        TextView description = new TextView(body.getContext());
        description.setText(subtitle);
        description.setTextSize(11);
        description.setTextColor(MaraColors.muted());
        description.setTypeface(ConceptTypography.weight(ConceptTypography.family(body.getContext()), 460));
        description.setIncludeFontPadding(false);
        description.setLineSpacing(dp(1), 1f);
        description.setSingleLine(true);
        description.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams copy = new LinearLayout.LayoutParams(-1, -2);
        copy.topMargin = dp(3);
        details.addView(description, copy);
        cell.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        compactProduct(cell);
        cell.setForeground(Theme.createSimpleSelectorRoundRectDrawable(dp(13), Color.TRANSPARENT, Theme.getColor(Theme.key_listSelector)));
        cell.setContentDescription(title + ". " + subtitle);
        cell.setOnClickListener(view -> open.run());
        row.addView(cell, new LinearLayout.LayoutParams(-1, -1));
        body.addView(row, new LinearLayout.LayoutParams(-1, -2));
        normalizeProductRow(row);
    }

    private static void normalizeProductRow(LinearLayout row) {
        row.setTag(PRODUCT_ROW);
        row.setBaselineAligned(false);
        ViewGroup.MarginLayoutParams position = (ViewGroup.MarginLayoutParams) row.getLayoutParams();
        position.topMargin = 0;
        position.bottomMargin = dp(8);
        row.setLayoutParams(position);
    }

    private static LinearLayout bodyFromCustomize(View customize) {
        for (ViewParent parent = customize == null ? null : customize.getParent(); parent instanceof View; parent = parent.getParent()) {
            if (parent instanceof LinearLayout && ((LinearLayout) parent).getOrientation() == LinearLayout.VERTICAL) {
                return (LinearLayout) parent;
            }
        }
        return null;
    }

    private static void compactStrip(HorizontalScrollView strip) {
        if (strip.getChildCount() != 1 || !(strip.getChildAt(0) instanceof ViewGroup)) return;
        ViewGroup contents = (ViewGroup) strip.getChildAt(0);
        for (int i = 0; i < contents.getChildCount(); i++) {
            View item = contents.getChildAt(i);
            if (!(item instanceof LinearLayout)) continue;
            LinearLayout tile = (LinearLayout) item;
            if (tile.getOrientation() == LinearLayout.VERTICAL) {
                tile.setMinimumHeight(dp(82));
                tile.setPaddingRelative(dp(8), dp(8), dp(8), dp(8));
                tile.setBackground(card(16, .025f));
                ViewGroup.LayoutParams position = tile.getLayoutParams();
                position.width = dp(84);
                if (position instanceof ViewGroup.MarginLayoutParams) {
                    ((ViewGroup.MarginLayoutParams) position).setMarginEnd(dp(10));
                }
                tile.setLayoutParams(position);
                for (int j = 0; j < tile.getChildCount(); j++) {
                    View mark = tile.getChildAt(j);
                    if (mark instanceof FrameLayout) {
                        ViewGroup.LayoutParams size = mark.getLayoutParams();
                        size.width = dp(36);
                        size.height = dp(32);
                        mark.setLayoutParams(size);
                        ViewGroup layers = (ViewGroup) mark;
                        for (int k = 0; k < layers.getChildCount(); k++) {
                            View glyph = layers.getChildAt(k);
                            if (glyph instanceof ImageView) {
                                ImageView image = (ImageView) glyph;
                                boolean portrait = image.getScaleType() == ImageView.ScaleType.CENTER_CROP;
                                ViewGroup.LayoutParams glyphSize = glyph.getLayoutParams();
                                glyphSize.width = glyphSize.height = dp(portrait ? 32 : 24);
                                glyph.setLayoutParams(glyphSize);
                                if (portrait) {
                                    image.setImageTintList(null);
                                    image.clearColorFilter();
                                    image.setAlpha(1f);
                                }
                            }
                        }
                    } else if (mark instanceof TextView) {
                        TextView title = (TextView) mark;
                        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
                        title.setTypeface(android.graphics.Typeface.DEFAULT);
                        title.setMaxLines(2);
                        if (title.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                            ViewGroup.MarginLayoutParams caption = (ViewGroup.MarginLayoutParams) title.getLayoutParams();
                            caption.topMargin = dp(6);
                            title.setLayoutParams(caption);
                        }
                    }
                }
                ViewGroup.MarginLayoutParams stripPosition = (ViewGroup.MarginLayoutParams) strip.getLayoutParams();
                stripPosition.topMargin = dp(6);
                strip.setLayoutParams(stripPosition);
            } else {
                tile.setMinimumHeight(dp(32));
                tile.setBackground(card(12, .02f));
            }
        }
    }

    private static boolean isProduct(View view) {
        if (!(view instanceof LinearLayout)) return false;
        LinearLayout cell = (LinearLayout) view;
        if (cell.getOrientation() != LinearLayout.HORIZONTAL || cell.getMinimumHeight() < dp(70)) return false;
        boolean badge = false, details = false;
        for (int i = 0; i < cell.getChildCount(); i++) {
            View child = cell.getChildAt(i);
            badge |= child instanceof ImageView && child.getBackground() != null;
            details |= child instanceof LinearLayout && ((LinearLayout) child).getOrientation() == LinearLayout.VERTICAL;
        }
        return badge && details;
    }

    private static void compactProduct(LinearLayout cell) {
        cell.setMinimumHeight(dp(64));
        cell.setPaddingRelative(dp(9), dp(7), dp(8), dp(7));
        cell.setBackground(card(13, .045f));
        for (int i = 0; i < cell.getChildCount(); i++) {
            View child = cell.getChildAt(i);
            if (child instanceof ImageView) {
                limitImage(child, 32, 32);
                child.setPadding(dp(6), dp(6), dp(6), dp(6));
            } else if (child instanceof LinearLayout) {
                LinearLayout details = (LinearLayout) child;
                details.setPaddingRelative(dp(7), 0, 0, 0);
                for (int j = 0; j < details.getChildCount(); j++) capMargins(details.getChildAt(j), 3, 0);
            }
        }
    }

    private static boolean compactBanner(LinearLayout row) {
        if (row.getOrientation() != LinearLayout.HORIZONTAL || row.getMinimumHeight() < dp(110)) return false;
        ImageView artwork = null;
        LinearLayout copy = null;
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child instanceof ImageView && child.getLayoutParams().width >= dp(90)) artwork = (ImageView) child;
            else if (child instanceof LinearLayout && ((LinearLayout) child).getOrientation() == LinearLayout.VERTICAL) copy = (LinearLayout) child;
        }
        if (artwork == null || copy == null) return false;
        row.setMinimumHeight(dp(88));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPaddingRelative(dp(13), dp(10), dp(10), dp(10));
        row.setBackground(card(15, .08f));
        copy.setPadding(0, 0, 0, 0);
        for (int i = 0; i < copy.getChildCount(); i++) {
            View text = copy.getChildAt(i);
            capMargins(text, 4, 0);
            if (text instanceof TextView) {
                TextView label = (TextView) text;
                if (label.getTextSize() / label.getResources().getDisplayMetrics().scaledDensity > 16) {
                    label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                }
                label.setMaxLines(2);
            }
        }
        ViewGroup.LayoutParams size = artwork.getLayoutParams();
        size.width = dp(76);
        size.height = dp(61);
        if (size instanceof LinearLayout.LayoutParams) ((LinearLayout.LayoutParams) size).gravity = Gravity.CENTER_VERTICAL;
        artwork.setLayoutParams(size);
        return true;
    }

    private static void compactHeading(LinearLayout row) {
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            if (child instanceof TextView) {
                TextView text = (TextView) child;
                if (text.getTextSize() / text.getResources().getDisplayMetrics().scaledDensity > 16) text.setTextSize(16);
            }
        }
    }

    private static void limitImage(View view, int width, int height) {
        ViewGroup.LayoutParams size = view.getLayoutParams();
        if (size.width > dp(width)) size.width = dp(width);
        if (size.height > dp(height)) size.height = dp(height);
        view.setLayoutParams(size);
    }

    private static void capMargins(View view, int top, int bottom) {
        ViewGroup.LayoutParams size = view.getLayoutParams();
        if (size instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams margin = (ViewGroup.MarginLayoutParams) size;
            margin.topMargin = Math.min(margin.topMargin, dp(top));
            margin.bottomMargin = Math.min(margin.bottomMargin, dp(bottom));
            view.setLayoutParams(margin);
        }
    }

    private static Drawable card(int radius, float accent) {
        int base = Theme.getColor(Theme.key_dialogBackground);
        int tint = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText);
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[] {
                ColorUtils.setAlphaComponent(ColorUtils.blendARGB(base, tint, accent), 164),
                ColorUtils.setAlphaComponent(base, 112)
        });
        fill.setCornerRadius(dp(radius));
        return fill;
    }

    private static void removeBorders(View view) {
        removeStroke(view.getBackground());
        if (view.isClickable()) {
            view.setForeground(Theme.createSimpleSelectorRoundRectDrawable(dp(14), Color.TRANSPARENT, Theme.getColor(Theme.key_listSelector)));
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) removeBorders(group.getChildAt(i));
        }
    }

    private static void removeStroke(Drawable drawable) {
        if (drawable instanceof GradientDrawable) ((GradientDrawable) drawable.mutate()).setStroke(0, Color.TRANSPARENT);
        else if (drawable instanceof LayerDrawable) {
            LayerDrawable layers = (LayerDrawable) drawable;
            for (int i = 0; i < layers.getNumberOfLayers(); i++) removeStroke(layers.getDrawable(i));
        }
    }

    private static int dp(int value) { return AndroidUtilities.dp(value); }
}
