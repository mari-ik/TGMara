package org.telegram.ui.mara;

import android.graphics.Typeface;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import org.telegram.messenger.AndroidUtilities;

final class MaraTypography {
    private MaraTypography() {}

    static void apply(View view) {
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            Typeface previous = text.getTypeface();
            if (text instanceof EditText) {
                text.setTypeface(Typeface.DEFAULT);
            } else if (previous != null && !previous.equals(Typeface.MONOSPACE)) {
                boolean medium = previous.isBold()
                        || Build.VERSION.SDK_INT >= 28 && previous.getWeight() >= 500;
                if (previous.isItalic()) {
                    text.setTypeface(medium
                            ? AndroidUtilities.getTypeface(AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM_ITALIC)
                            : Typeface.create(Typeface.DEFAULT, Typeface.ITALIC));
                } else {
                    text.setTypeface(medium ? AndroidUtilities.bold() : Typeface.DEFAULT);
                }
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) apply(group.getChildAt(i));
        }
    }
}
