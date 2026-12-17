package org.telegram.ui.mara;

import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

final class MaraSurfaceStyle {
    private MaraSurfaceStyle() {}

    static void apply(View page) {
        if (!(page instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) page;
        if (!page.isSelected() && !(page instanceof ImageView) && !(page instanceof TextView)) {
            Drawable background = page.getBackground();
            if (background != null) {
                Drawable isolated = background.mutate();
                removePanelStroke(isolated);
                if (isolated != background) page.setBackground(isolated);
            }
        }
        for (int i = 0; i < group.getChildCount(); i++) apply(group.getChildAt(i));
    }

    private static void removePanelStroke(Drawable drawable) {
        if (drawable instanceof GradientDrawable) {
            ((GradientDrawable) drawable).setStroke(0, Color.TRANSPARENT);
        } else if (drawable instanceof LayerDrawable) {
            LayerDrawable layers = (LayerDrawable) drawable;
            for (int i = 0; i < layers.getNumberOfLayers(); i++) {
                if (layers.getId(i) != android.R.id.mask) {
                    Drawable layer = layers.getDrawable(i);
                    if (layer != null) removePanelStroke(layer.mutate());
                }
            }
        }
    }
}
