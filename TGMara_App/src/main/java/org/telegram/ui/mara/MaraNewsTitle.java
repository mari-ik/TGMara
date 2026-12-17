package org.telegram.ui.mara;

import java.util.Locale;

final class MaraNewsTitle {
    private MaraNewsTitle() {}

    static String from(String caption) {
        if (caption == null) return "";
        String text = trimEdges(caption.replace("\r\n", "\n").replace('\r', '\n'));
        if (text.isEmpty()) return "";
        int end = -1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '.' && terminal(text, i)) { end = i; break; }
        }
        if (end < 0) {
            end = text.length();
            for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '\n') {
                int next = i + 1;
                while (next < text.length() && text.charAt(next) != '\n' && space(text.codePointAt(next))) next += Character.charCount(text.codePointAt(next));
                if (next < text.length() && text.charAt(next) == '\n') { end = i; break; }
            }
        }
        return trimEdges(text.substring(0, end).replaceAll("[\\s\\p{Z}\\u200B\\uFEFF]+", " "));
    }

    private static boolean terminal(String text, int dot) {
        if (dot == 0 || text.charAt(dot - 1) == '.' || dot + 1 < text.length() && text.charAt(dot + 1) == '.') return false;
        int after = dot + 1;
        while (after < text.length() && "\"'”’»)]}".indexOf(text.charAt(after)) >= 0) after++;
        if (after < text.length() && !space(text.codePointAt(after))) return false;
        int start = dot;
        while (start > 0) {
            char character = text.charAt(start - 1);
            if (!Character.isLetter(character) && character != '.') break;
            start--;
        }
        String word = text.substring(start, dot).toLowerCase(Locale.ROOT);
        return !("|mr|mrs|ms|dr|prof|sr|jr|vs|etc|e.g|i.e|т.д|т.п|т.е|рис|стр|г|").contains("|" + word + "|");
    }

    private static String trimEdges(String value) {
        int start = 0, end = value.length();
        while (start < end) {
            int point = value.codePointAt(start);
            if (space(point)) start += Character.charCount(point);
            else break;
        }
        while (end > start) {
            int point = value.codePointBefore(end);
            if (space(point)) end -= Character.charCount(point); else break;
        }
        return value.substring(start, end);
    }

    private static boolean space(int point) { return Character.isWhitespace(point) || Character.isSpaceChar(point) || point == 0x200b || point == 0xfeff; }
}
