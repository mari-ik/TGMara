package org.telegram.ui.mara;

import java.util.Calendar;

final class MaraQuietHours {
    private MaraQuietHours() { }

    static boolean active(int mode, int days, int start, int end, Calendar now) {
        if (mode == 1) return true;
        if (mode != 2 || (days & 127) == 0) return false;
        int day = (now.get(Calendar.DAY_OF_WEEK) + 5) % 7;
        int minute = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);
        if (start == end) return selected(days, day);
        if (start < end) return selected(days, day) && minute >= start && minute < end;
        return minute >= start ? selected(days, day)
                : minute < end && selected(days, (day + 6) % 7);
    }

    private static boolean selected(int days, int day) { return (days & (1 << day)) != 0; }
}
