package org.telegram.ui.mara;

import android.content.Context;
import android.graphics.drawable.Drawable;

final class MaraArtwork {
    static int resource(Context context, String key) {
        int id = context.getResources().getIdentifier(key, "drawable", context.getPackageName());
        if (id == 0 && key.startsWith("identity_ic_")) {
            id = context.getResources().getIdentifier("space_ui_" + key.substring(12), "drawable", context.getPackageName());
        }
        return id;
    }

    static Drawable drawable(Context context, String key) {
        int id = resource(context, key);
        return id == 0 ? null : context.getDrawable(id);
    }
}
