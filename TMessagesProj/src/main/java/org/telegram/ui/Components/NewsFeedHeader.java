package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MotionEvent;
import android.view.View;
import androidx.core.graphics.ColorUtils;
import java.util.function.Consumer;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.SimpleActionBar;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.utils.glass.BaseFragmentSimpleGlass;

public final class NewsFeedHeader {
    private NewsFeedHeader() {}

    public static int height(SimpleActionBar bar) {
        return bar == null ? ActionBar.getCurrentActionBarHeight()
                : (bar.getOccupyStatusBar() ? AndroidUtilities.statusBarHeight : 0)
                + ActionBar.getCurrentActionBarHeight() + bar.getExtraHeight();
    }

    public static int searchTop(SimpleActionBar bar) { return height(bar) - dp(9); }

    public static View createFade(Context context, Theme.ResourcesProvider resourcesProvider) {
        return new Fade(context, resourcesProvider);
    }

    private static final class Fade extends View implements ItemOptions.ScrimOverlay {
        private final Theme.ResourcesProvider resourcesProvider;
        Fade(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            this.resourcesProvider = resourcesProvider;
        }
        private final Paint fadePaint = new Paint();
        private int fadeColor, fadeHeight;
        @Override protected void onDraw(Canvas canvas) {
            int color = Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider);
            if (fadePaint.getShader() == null || fadeColor != color || fadeHeight != getHeight()) {
                fadeColor = color;
                fadeHeight = getHeight();
                int alpha = Color.alpha(color);
                fadePaint.setShader(new LinearGradient(0, Math.max(0, getHeight() - dp(60)), 0, getHeight(), new int[] {
                    ColorUtils.setAlphaComponent(color, 0xE8 * alpha / 285),
                    ColorUtils.setAlphaComponent(color, 0xB0 * alpha / 285),
                    ColorUtils.setAlphaComponent(color, 0x60 * alpha / 285),
                    ColorUtils.setAlphaComponent(color, 0),
                }, null, Shader.TileMode.CLAMP));
            }
            canvas.drawRect(0, 0, getWidth(), getHeight(), fadePaint);
        }
    }

    public static FragmentSearchField createSearchField(Context context, Theme.ResourcesProvider provider,
            BaseFragmentSimpleGlass glass, Runnable focus, Runnable close, Consumer<CharSequence> changed) {
        FragmentSearchField field = new FragmentSearchField(context, provider) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_DOWN && getAlpha() < .25f) return false;
                return super.dispatchTouchEvent(event);
            }
        };
        field.setPadding(dp(4), dp(4), dp(4), dp(4));
        field.setPivotX(0);
        field.setPivotY(0);
        field.editText.setHint(LocaleController.getString(R.string.Search));
        field.editText.setContentDescription(LocaleController.getString(R.string.Search));
        field.setupBlurredBackground(glass.factory.create(field).setColorProvider(NewsFeedTabs.colors(provider, false)));
        field.setBlurredBackgroundVisibility(0f);
        field.editText.setOnFocusChangeListener((view, hasFocus) -> { if (hasFocus && focus != null) focus.run(); });
        field.setCloseButtonOnClickListener(close == null ? () -> {} : close);
        field.setCloseButtonHideDuration(80);
        if (changed != null) field.editText.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable value) { changed.accept(value); }
        });
        return field;
    }
}
