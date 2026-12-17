package org.telegram.ui.mara;

import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.LineHeightSpan;
import android.text.style.MetricAffectingSpan;
import android.text.style.StyleSpan;
import java.util.Locale;
import java.util.regex.Pattern;
import org.telegram.ui.Components.QuoteSpan;
import org.telegram.ui.Components.TextStyleSpan;
import org.telegram.ui.Components.URLSpanMono;
import org.telegram.utils.code.highlight.CodeHighlighting;

public final class MaraLiveTextLayout {
    public enum Type { TEXT, MEDIA_CAPTION, LONGREAD, LIST, CHECKLIST, POLL }

    public static final class Analysis {
        public final Type type;
        public final int headingEnd, paragraphs, bulletItems, numberedItems, checklistItems;
        public final boolean hasMedia;

        private Analysis(Type type, int headingEnd, int paragraphs, int bullets, int numbers, int checks, boolean hasMedia) {
            this.type = type; this.headingEnd = headingEnd; this.paragraphs = paragraphs;
            bulletItems = bullets; numberedItems = numbers; checklistItems = checks; this.hasMedia = hasMedia;
        }
    }

    private static final Pattern LABEL = Pattern.compile("^(источник|автор|source|author|ссылка|link|реклама|advertisement|дата|date|видео|video|фото|photo)\\s*[:：].*");
    private static final Pattern FOOTER = Pattern.compile("источник|source|подписаться|subscribe|читать далее|read more");
    private static final Pattern MENTION = Pattern.compile("@[\\p{L}\\p{N}_]{3,}");
    private static final Pattern DOMAIN = Pattern.compile("[\\p{L}\\p{N}-]+(?:\\.[\\p{L}\\p{N}-]+)*\\.[a-z]{2,}(?:/\\S*)?[.!?]?");

    private MaraLiveTextLayout() {}

    public static Analysis analyze(CharSequence text, boolean actualPoll, boolean actualMedia) {
        CharSequence source = text == null ? "" : text;
        int paragraphs = 0, bullets = 0, numbers = 0, checks = 0;
        for (int start = 0; start < source.length();) {
            int end = lineEnd(source, start);
            int first = leading(source, start, end);
            if (first < end) {
                paragraphs++;
                if (!protectedRange(source, first, end)) {
                    Marker marker = marker(source, first, end);
                    if (marker.kind == 1) bullets++;
                    else if (marker.kind == 2) numbers++;
                    else if (marker.kind == 3) checks++;
                }
            }
            start = end < source.length() ? end + 1 : source.length();
        }
        Type type = actualPoll ? Type.POLL : checks >= 2 ? Type.CHECKLIST : bullets + numbers + checks >= 2 ? Type.LIST
                : source.length() >= 1200 || paragraphs >= 5 && source.length() >= 700 ? Type.LONGREAD
                : actualMedia && source.length() > 0 ? Type.MEDIA_CAPTION : Type.TEXT;
        return new Analysis(type, headingEnd(source), paragraphs, bullets, numbers, checks, actualMedia);
    }

    public static CharSequence format(CharSequence text, float baseTextSizePx, int accentColor) {
        return format(text, baseTextSizePx, accentColor, analyze(text, false, false));
    }

    public static CharSequence format(CharSequence text, float baseTextSizePx, int accentColor, Analysis analysis) {
        SpannableStringBuilder out = new SpannableStringBuilder(text == null ? "" : text);
        for (Object span : out.getSpans(0, out.length(), Object.class)) {
            if (span instanceof Heading || span instanceof ParagraphSpace || span instanceof ListIndent || span instanceof MarkerTone || span instanceof QuoteItalic) out.removeSpan(span);
        }
        if (!(baseTextSizePx > 0) || Float.isInfinite(baseTextSizePx)) return out;
        Analysis content = analysis == null ? analyze(out, false, false) : analysis;
        TextPaint markerPaint = null;
        int heading = headingEnd(out);
        if (heading > 0) out.setSpan(new Heading(baseTextSizePx * 1.125f, Math.round(baseTextSizePx * .25f)),
                leading(out, 0, heading), heading, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        for (QuoteSpan quote : out.getSpans(0, out.length(), QuoteSpan.class)) {
            int start = out.getSpanStart(quote), end = out.getSpanEnd(quote);
            if (start >= 0 && end > start && !protectedRange(out, start, end, false))
                out.setSpan(new QuoteItalic(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        boolean blankBefore = true;
        for (int start = 0; start < out.length();) {
            int end = lineEnd(out, start), first = leading(out, start, end);
            if (first < end && !protectedRange(out, first, end)) {
                Marker marker = marker(out, first, end);
                int spanEnd = end < out.length() ? end + 1 : end;
                if (marker.kind != 0) {
                    if (markerPaint == null) {
                        markerPaint = new TextPaint();
                        markerPaint.setTypeface(Typeface.DEFAULT);
                        markerPaint.setTextSize(baseTextSizePx);
                    }
                    int margin = Math.round(markerPaint.measureText(out, first, leading(out, marker.end, end)));
                    out.setSpan(new ListIndent(margin), start, spanEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    if ((accentColor >>> 24) != 0) out.setSpan(new MarkerTone(accentColor), first, marker.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
                float gap = marker.kind == 0 ? content.type == Type.LONGREAD ? .27f : .2f
                        : content.type == Type.CHECKLIST ? .16f : .12f;
                if (start > 0 && !blankBefore) out.setSpan(new ParagraphSpace(Math.round(baseTextSizePx * gap)),
                        start, spanEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            blankBefore = first == end;
            start = end < out.length() ? end + 1 : out.length();
        }
        return out;
    }

    public static int headingEnd(CharSequence text) {
        if (text == null || text.length() == 0) return 0;
        int start = leading(text, 0, text.length());
        if (start == text.length()) return 0;
        int end = lineEnd(text, start);
        boolean paragraph = end < text.length();
        if (!paragraph) end = sentenceEnd(text, start);
        if (end <= start) return 0;
        while (end > start && space(Character.codePointBefore(text, end))) end -= Character.charCount(Character.codePointBefore(text, end));
        int count = Character.codePointCount(text, start, end);
        if (count < 5 || count > 160 || !meaningful(text, end) || protectedRange(text, start, end)
                || marker(text, start, end).kind != 0) return 0;
        String title = text.subSequence(start, end).toString().trim();
        String lower = title.toLowerCase(Locale.ROOT);
        if (bareLink(title) || LABEL.matcher(lower).matches()
                || FOOTER.matcher(lower).matches()) return 0;
        return end;
    }

    private static boolean meaningful(CharSequence text, int start) {
        int letters = 0, words = 0;
        for (int i = start; i < text.length();) {
            while (i < text.length() && space(Character.codePointAt(text, i))) i += Character.charCount(Character.codePointAt(text, i));
            int end = i;
            while (end < text.length() && !space(Character.codePointAt(text, end))) end += Character.charCount(Character.codePointAt(text, end));
            if (end > i) {
                String token = text.subSequence(i, end).toString();
                if (!bareLink(token) && token.charAt(0) != '#' && token.charAt(0) != '@') {
                    int word = 0;
                    for (int at = i; at < end;) {
                        int point = Character.codePointAt(text, at);
                        if (Character.isLetterOrDigit(point)) word++;
                        at += Character.charCount(point);
                    }
                    letters += word;
                    if (word >= 2) words++;
                }
            }
            if (letters >= 18 && words >= 3) return true;
            i = end;
        }
        return false;
    }

    private static boolean bareLink(String value) {
        String token = value.toLowerCase(Locale.ROOT);
        if (token.indexOf(' ') >= 0 || token.indexOf('\n') >= 0 || token.indexOf('\t') >= 0) return false;
        return token.startsWith("https://") || token.startsWith("http://") || token.startsWith("tg://")
                || token.startsWith("www.") || token.startsWith("t.me/") || token.startsWith("telegram.me/")
                || token.startsWith("@") && MENTION.matcher(token).matches()
                || token.indexOf('.') >= 0 && DOMAIN.matcher(token).matches();
    }

    private static int sentenceEnd(CharSequence text, int start) {
        for (int i = start; i < text.length(); i++) {
            char point = text.charAt(i);
            if (point != '.' && point != '!' && point != '?' && point != '。' && point != '！' && point != '？') continue;
            if (point == '.' && (i == start || text.charAt(i - 1) == '.' || i + 1 < text.length() && text.charAt(i + 1) == '.')) continue;
            int next = i + 1;
            while (next < text.length() && "\"'”’»)]}".indexOf(text.charAt(next)) >= 0) next++;
            if (next < text.length() && !space(Character.codePointAt(text, next))) continue;
            if (point == '.') {
                int word = i;
                while (word > start && (Character.isLetter(text.charAt(word - 1)) || text.charAt(word - 1) == '.')) word--;
                String abbreviation = text.subSequence(word, i).toString().toLowerCase(Locale.ROOT);
                if ("|mr|mrs|ms|dr|prof|sr|jr|vs|etc|e.g|i.e|т.д|т.п|т.е|рис|стр|см|им|ул|г|гг|др|".contains("|" + abbreviation + "|")) continue;
            }
            return next;
        }
        return 0;
    }

    private static boolean protectedRange(CharSequence source, int start, int end) {
        return protectedRange(source, start, end, true);
    }

    private static boolean protectedRange(CharSequence source, int start, int end, boolean includeQuotes) {
        if (!(source instanceof Spanned)) return false;
        Spanned text = (Spanned) source;
        for (Object span : text.getSpans(start, end, Object.class)) {
            if (includeQuotes && (span instanceof QuoteSpan || span instanceof QuoteSpan.QuoteStyleSpan)) return true;
            if (span instanceof CodeHighlighting.Span || span instanceof URLSpanMono) return true;
            if (span instanceof TextStyleSpan) {
                int flags = ((TextStyleSpan) span).getStyleFlags();
                if ((flags & (TextStyleSpan.FLAG_STYLE_MONO | TextStyleSpan.FLAG_STYLE_CODE | TextStyleSpan.FLAG_STYLE_SPOILER)) != 0) return true;
            }
        }
        return false;
    }

    private static Marker marker(CharSequence text, int start, int end) {
        if (start >= end) return Marker.NONE;
        int point = Character.codePointAt(text, start), next = start + Character.charCount(point), kind = 0;
        if ("☐☑☒✅✔✘❎□▢".indexOf(point) >= 0) kind = 3;
        else if ("•·▪▫◦‣∙-–—*".indexOf(point) >= 0) kind = 1;
        if (kind != 0) {
            if (next < end && text.charAt(next) == '\ufe0f') next++;
            return next < end && space(Character.codePointAt(text, next)) && leading(text, next, end) < end ? new Marker(kind, next) : Marker.NONE;
        }
        next = start;
        if (text.charAt(next) == '(') next++;
        int digits = next;
        while (next < end && Character.isDigit(text.charAt(next)) && next - digits < 4) next++;
        if (next == digits || next - digits > 3 || next >= end || text.charAt(next) != '.' && text.charAt(next) != ')') return Marker.NONE;
        next++;
        return next < end && space(Character.codePointAt(text, next)) && leading(text, next, end) < end ? new Marker(2, next) : Marker.NONE;
    }

    private static int lineEnd(CharSequence text, int start) {
        int end = start;
        while (end < text.length() && text.charAt(end) != '\n' && text.charAt(end) != '\r') end++;
        return end;
    }

    private static int leading(CharSequence text, int start, int end) {
        while (start < end && space(Character.codePointAt(text, start))) start += Character.charCount(Character.codePointAt(text, start));
        return start;
    }

    private static boolean space(int point) { return Character.isWhitespace(point) || Character.isSpaceChar(point); }

    private static final class Marker {
        static final Marker NONE = new Marker(0, 0);
        final int kind, end;
        Marker(int kind, int end) { this.kind = kind; this.end = end; }
    }

    private static final class Heading extends MetricAffectingSpan implements LineHeightSpan {
        private final float size;
        private final int gap;
        Heading(float size, int gap) { this.size = size; this.gap = gap; }
        private void apply(TextPaint paint) {
            Typeface current = paint.getTypeface();
            paint.setTypeface(Typeface.create(current, (current == null ? 0 : current.getStyle()) | Typeface.BOLD));
            paint.setTextSize(size);
        }
        @Override public void updateDrawState(TextPaint paint) { apply(paint); }
        @Override public void updateMeasureState(TextPaint paint) { apply(paint); }
        @Override public void chooseHeight(CharSequence text, int start, int end, int spanStart, int vertical, Paint.FontMetricsInt metrics) {
            if (text instanceof Spanned && end >= ((Spanned) text).getSpanEnd(this)) { metrics.descent += gap; metrics.bottom += gap; }
        }
    }

    private static final class ParagraphSpace implements LineHeightSpan {
        private final int gap;
        ParagraphSpace(int gap) { this.gap = gap; }
        @Override public void chooseHeight(CharSequence text, int start, int end, int spanStart, int vertical, Paint.FontMetricsInt metrics) {
            if (text instanceof Spanned && start <= ((Spanned) text).getSpanStart(this)) { metrics.ascent -= gap; metrics.top -= gap; }
        }
    }

    private static final class ListIndent extends LeadingMarginSpan.Standard { ListIndent(int margin) { super(0, margin); } }
    private static final class MarkerTone extends ForegroundColorSpan { MarkerTone(int color) { super(color); } }
    private static final class QuoteItalic extends StyleSpan { QuoteItalic() { super(Typeface.ITALIC); } }
}
