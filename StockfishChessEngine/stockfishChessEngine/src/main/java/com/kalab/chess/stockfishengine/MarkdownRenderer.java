package com.kalab.chess.stockfishengine;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.LeadingMarginSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.View;

import java.util.Arrays;

public final class MarkdownRenderer {

    private static final int MAX_INPUT_CHARS = 32 * 1024;
    private static final int MAX_LINES = 500;
    private static final int MAX_INLINE_DEPTH = 4;
    private static final int MAX_LIST_NESTING = 4;
    private static final int MAX_URL_LENGTH = 2048;

    private static final int COLOR_HEADING = 0xFFFFFFFF;
    private static final int COLOR_MUTED = 0xFF9999A3;
    private static final int COLOR_QUOTE_TEXT = 0xFFB0B0B8;
    private static final int COLOR_QUOTE_STRIPE = 0xFF5E5E6A;
    private static final int COLOR_RULE = 0xFF55555E;
    private static final int COLOR_CODE_TEXT = 0xFFE4E4EA;
    private static final int COLOR_CODE_BG = 0xFF1B1B20;

    private static final String HORIZONTAL_RULE =
            "\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500\u2500";

    public interface LinkHandler {
        void onLinkClick(String url);
    }

    public static final class RenderResult {
        public final CharSequence text;
        public final boolean truncated;

        RenderResult(CharSequence text, boolean truncated) {
            this.text = text;
            this.truncated = truncated;
        }
    }

    private static final class PolicyLinkSpan extends ClickableSpan {
        private final String url;
        private final LinkHandler linkHandler;
        private final int color;

        PolicyLinkSpan(String url, LinkHandler linkHandler, int color) {
            this.url = url;
            this.linkHandler = linkHandler;
            this.color = color;
        }

        @Override
        public void onClick(View widget) {
            if (isSafeUrl(url)) {
                linkHandler.onLinkClick(url);
            }
        }

        @Override
        public void updateDrawState(TextPaint ds) {
            ds.setColor(color);
            ds.setUnderlineText(true);
        }
    }

    private static final class BlockquoteSpan implements LeadingMarginSpan {
        private final int stripeColor;
        private final int stripeWidthPx;
        private final int gapWidthPx;

        BlockquoteSpan(int stripeColor, int stripeWidthPx, int gapWidthPx) {
            this.stripeColor = stripeColor;
            this.stripeWidthPx = stripeWidthPx;
            this.gapWidthPx = gapWidthPx;
        }

        @Override
        public int getLeadingMargin(boolean first) {
            return stripeWidthPx + gapWidthPx;
        }

        @Override
        public void drawLeadingMargin(Canvas c, Paint p, int x, int dir,
                                      int top, int baseline, int bottom,
                                      CharSequence text, int start, int end,
                                      boolean first, Layout layout) {
            Paint.Style oldStyle = p.getStyle();
            int oldColor = p.getColor();
            p.setStyle(Paint.Style.FILL);
            p.setColor(stripeColor);
            int left = dir >= 0 ? x : x + dir * stripeWidthPx;
            c.drawRect(left, top, left + stripeWidthPx, bottom, p);
            p.setStyle(oldStyle);
            p.setColor(oldColor);
        }
    }

    private MarkdownRenderer() {
    }

    public static CharSequence render(String markdown, LinkHandler linkHandler,
                                      int linkColor, float density) {
        boolean[] inputTruncated = new boolean[1];
        SpannableStringBuilder out = renderInternal(
                markdown, linkHandler, linkColor, density, inputTruncated);
        if (inputTruncated[0]) {
            if (out.length() > 0) {
                out.append("\n\u2026");
            } else {
                out.append('\u2026');
            }
        }
        return out;
    }

    public static RenderResult renderPreview(String markdown, int maxChars, int maxLines,
                                             LinkHandler linkHandler, int linkColor, float density) {
        boolean[] inputTruncated = new boolean[1];
        SpannableStringBuilder full = renderInternal(
                markdown, linkHandler, linkColor, density, inputTruncated);
        if (full.length() == 0) {
            return new RenderResult(full, inputTruncated[0]);
        }

        int lines = 1;
        int cutByLines = full.length();
        for (int i = 0; i < full.length(); i++) {
            if (full.charAt(i) == '\n') {
                if (lines >= maxLines) {
                    cutByLines = i;
                    break;
                }
                lines++;
            }
        }

        int limit = Math.min(full.length(), Math.min(Math.max(0, maxChars), cutByLines));
        if (limit >= full.length() && !inputTruncated[0]) {
            return new RenderResult(full, false);
        }

        int cut = limit;
        if (cut > 0 && cut < full.length() && Character.isLowSurrogate(full.charAt(cut))) {
            cut--;
        }

        if (cut < cutByLines && cut < full.length() && cut > 0
                && !Character.isWhitespace(full.charAt(cut))
                && !Character.isWhitespace(full.charAt(cut - 1))) {
            int minWordCut = Math.max(1, cut - 40);
            for (int i = cut - 1; i >= minWordCut; i--) {
                if (Character.isWhitespace(full.charAt(i))) {
                    cut = i;
                    break;
                }
            }
        }

        if (cut > 0 && cut < full.length()) {
            PolicyLinkSpan[] straddling = full.getSpans(cut, cut, PolicyLinkSpan.class);
            for (PolicyLinkSpan span : straddling) {
                int spanStart = full.getSpanStart(span);
                int spanEnd = full.getSpanEnd(span);
                if (spanStart < cut && spanEnd > cut && spanStart > 0) {
                    cut = spanStart;
                }
            }
        }

        while (cut > 0) {
            while (cut > 0 && Character.isWhitespace(full.charAt(cut - 1))) {
                cut--;
            }
            if (cut > 0 && full.charAt(cut - 1) == '\u2022'
                    && (cut == 1 || full.charAt(cut - 2) == '\n')) {
                cut--;
            } else {
                break;
            }
        }

        full.delete(cut, full.length());
        full.append('\u2026');
        return new RenderResult(full, true);
    }

    private static SpannableStringBuilder renderInternal(String markdown, LinkHandler linkHandler,
                                                         int linkColor, float density,
                                                         boolean[] outInputTruncated) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        if (markdown == null || markdown.isEmpty()) {
            return out;
        }

        String capped = markdown;
        if (capped.length() > MAX_INPUT_CHARS) {
            int cut = MAX_INPUT_CHARS;
            if (Character.isLowSurrogate(capped.charAt(cut))) {
                cut--;
            }
            capped = capped.substring(0, cut);
            if (outInputTruncated != null) {
                outInputTruncated[0] = true;
            }
        }
        String normalized = capped.replace("\r\n", "\n").replace('\r', '\n');

        boolean pendingBlankLine = false;
        boolean inCodeBlock = false;
        char codeFenceChar = 0;
        int codeFenceLen = 0;
        int codeBlockStart = -1;
        boolean codeBlockHasContent = false;

        int lineStart = 0;
        int linesProcessed = 0;
        while (lineStart <= normalized.length()) {
            if (linesProcessed >= MAX_LINES) {
                if (outInputTruncated != null) {
                    outInputTruncated[0] = true;
                }
                break;
            }

            int lineEnd = normalized.indexOf('\n', lineStart);
            boolean isLastLine = lineEnd < 0;
            if (isLastLine) {
                lineEnd = normalized.length();
            }
            String line = normalized.substring(lineStart, lineEnd);
            linesProcessed++;

            int nonSpace = skipSpaces(line, 0);
            int indent = measureIndent(line, nonSpace);

            if (inCodeBlock) {
                if (indent <= 3 && nonSpace < line.length()
                        && isClosingFence(line, nonSpace, codeFenceChar, codeFenceLen)) {
                    if (codeBlockStart >= 0) {
                        applyCodeBlockSpans(out, codeBlockStart, out.length(), density);
                    }
                    inCodeBlock = false;
                    codeBlockStart = -1;
                    codeBlockHasContent = false;
                } else {
                    if (codeBlockStart < 0) {
                        appendLineBreak(out, pendingBlankLine);
                        pendingBlankLine = false;
                        codeBlockStart = out.length();
                    }
                    if (codeBlockHasContent) {
                        out.append('\n');
                    }
                    out.append(line);
                    codeBlockHasContent = true;
                }
            } else if (nonSpace >= line.length()) {
                pendingBlankLine = out.length() > 0;
            } else {
                char first = line.charAt(nonSpace);
                int fenceLen = (indent <= 3 && (first == '`' || first == '~'))
                        ? parseFenceLength(line, nonSpace, first)
                        : 0;

                if (fenceLen > 0) {
                    inCodeBlock = true;
                    codeFenceChar = first;
                    codeFenceLen = fenceLen;
                    codeBlockStart = -1;
                    codeBlockHasContent = false;
                } else if (indent <= 3 && isHorizontalRule(line, nonSpace)) {
                    appendLineBreak(out, pendingBlankLine);
                    pendingBlankLine = false;
                    int ruleStart = out.length();
                    out.append(HORIZONTAL_RULE);
                    out.setSpan(new ForegroundColorSpan(COLOR_RULE),
                            ruleStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    out.setSpan(new RelativeSizeSpan(0.85f),
                            ruleStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                } else {
                    int headingLevel = indent <= 3 ? parseHeadingLevel(line, nonSpace) : 0;
                    if (headingLevel > 0) {
                        String headingText = stripHeadingText(line, nonSpace + headingLevel);
                        if (!headingText.isEmpty()) {
                            appendLineBreak(out, pendingBlankLine);
                            pendingBlankLine = false;
                            int blockStart = out.length();
                            parseInline(out, headingText, 0, headingText.length(),
                                    0, linkHandler, linkColor);
                            if (out.length() > blockStart) {
                                out.setSpan(new StyleSpan(Typeface.BOLD),
                                        blockStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                                float scale = headingScale(headingLevel);
                                if (scale != 1.0f) {
                                    out.setSpan(new RelativeSizeSpan(scale),
                                            blockStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                                }
                                applyForegroundOutsideLinks(out, blockStart, out.length(), COLOR_HEADING);
                            }
                        }
                    } else if (indent <= 3 && first == '>') {
                        int quoteLevels = 0;
                        int pos = nonSpace;
                        while (pos < line.length() && line.charAt(pos) == '>' && quoteLevels < MAX_LIST_NESTING) {
                            quoteLevels++;
                            pos++;
                            if (pos < line.length() && line.charAt(pos) == ' ') {
                                pos++;
                            }
                        }
                        appendLineBreak(out, pendingBlankLine);
                        pendingBlankLine = false;
                        int blockStart = out.length();
                        int quoteEnd = trimTrailingSpaces(line, pos);
                        if (quoteEnd > pos) {
                            parseInline(out, line, pos, quoteEnd, 0, linkHandler, linkColor);
                        } else {
                            out.append(' ');
                        }
                        if (out.length() > blockStart) {
                            out.setSpan(new BlockquoteSpan(
                                            COLOR_QUOTE_STRIPE,
                                            dpToPx(3, density) * quoteLevels,
                                            dpToPx(8, density)),
                                    blockStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                            applyForegroundOutsideLinks(out, blockStart, out.length(), COLOR_QUOTE_TEXT);
                        }
                    } else if (isUnorderedListItem(line, nonSpace)) {
                        int level = Math.min(indent / 2, MAX_LIST_NESTING - 1);
                        int contentStart = skipSpaces(line, nonSpace + 1);
                        int contentEnd = trimTrailingSpaces(line, contentStart);
                        appendLineBreak(out, pendingBlankLine);
                        pendingBlankLine = false;
                        int blockStart = out.length();
                        out.append("\u2022 ");
                        out.setSpan(new ForegroundColorSpan(COLOR_MUTED),
                                blockStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        if (contentEnd > contentStart) {
                            parseInline(out, line, contentStart, contentEnd,
                                    0, linkHandler, linkColor);
                        }
                        int firstMargin = dpToPx(level * 14, density);
                        int restMargin = dpToPx(level * 14 + 12, density);
                        out.setSpan(new LeadingMarginSpan.Standard(firstMargin, restMargin),
                                blockStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    } else {
                        int sepPos = findOrderedListSeparatorSpace(line, nonSpace);
                        if (sepPos > 0) {
                            int level = Math.min(indent / 2, MAX_LIST_NESTING - 1);
                            String marker = line.substring(nonSpace, sepPos);
                            int contentStart = skipSpaces(line, sepPos + 1);
                            int contentEnd = trimTrailingSpaces(line, contentStart);
                            appendLineBreak(out, pendingBlankLine);
                            pendingBlankLine = false;
                            int blockStart = out.length();
                            out.append(marker).append(' ');
                            out.setSpan(new ForegroundColorSpan(COLOR_MUTED),
                                    blockStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                            if (contentEnd > contentStart) {
                                parseInline(out, line, contentStart, contentEnd,
                                        0, linkHandler, linkColor);
                            }
                            int firstMargin = dpToPx(level * 14, density);
                            int restMargin = dpToPx(level * 14 + 18, density);
                            out.setSpan(new LeadingMarginSpan.Standard(firstMargin, restMargin),
                                    blockStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        } else {
                            int contentEnd = trimTrailingSpaces(line, nonSpace);
                            appendLineBreak(out, pendingBlankLine);
                            pendingBlankLine = false;
                            parseInline(out, line, nonSpace, contentEnd, 0, linkHandler, linkColor);
                        }
                    }
                }
            }

            if (isLastLine) {
                break;
            }
            lineStart = lineEnd + 1;
        }

        if (inCodeBlock && codeBlockStart >= 0) {
            applyCodeBlockSpans(out, codeBlockStart, out.length(), density);
        }
        return out;
    }

    private static void parseInline(SpannableStringBuilder out, String text,
                                    int start, int end, int depth,
                                    LinkHandler linkHandler, int linkColor) {
        int linkMarkerIdx = text.indexOf("](", start);
        boolean hasLinkSyntax = linkMarkerIdx >= 0 && linkMarkerIdx < end;
        boolean[] noBacktick = new boolean[5];
        // Slots: 0..2 for '*' len 1..3, 3..5 for '_' len 1..3, 6 for '~' len 2
        boolean[] noDelim = new boolean[7];

        int i = start;
        while (i < end) {
            char ch = text.charAt(i);

            if (ch == '\\' && i + 1 < end && isEscapable(text.charAt(i + 1))) {
                out.append(text.charAt(i + 1));
                i += 2;
                continue;
            }

            if (ch == '`') {
                int tickLen = countRun(text, i, end, '`');
                int closeIdx = findClosingBacktick(text, i + tickLen, end, tickLen, noBacktick);
                if (closeIdx >= 0) {
                    int codeStart = i + tickLen;
                    int codeEnd = closeIdx;
                    if (codeEnd - codeStart >= 2
                            && text.charAt(codeStart) == ' '
                            && text.charAt(codeEnd - 1) == ' '
                            && !isAllSpaces(text, codeStart, codeEnd)) {
                        codeStart++;
                        codeEnd--;
                    }
                    int spanStart = out.length();
                    out.append(text, codeStart, codeEnd);
                    if (out.length() > spanStart) {
                        out.setSpan(new TypefaceSpan("monospace"),
                                spanStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        out.setSpan(new RelativeSizeSpan(0.90f),
                                spanStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        out.setSpan(new ForegroundColorSpan(COLOR_CODE_TEXT),
                                spanStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        out.setSpan(new BackgroundColorSpan(COLOR_CODE_BG),
                                spanStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                    i = closeIdx + tickLen;
                } else {
                    out.append(text, i, i + tickLen);
                    i += tickLen;
                }
                continue;
            }

            if (ch == '!' && i + 1 < end && text.charAt(i + 1) == '[' && hasLinkSyntax) {
                int closeBracket = findClosingBracket(text, i + 2, end, noBacktick);
                if (closeBracket >= 0 && closeBracket + 1 < end && text.charAt(closeBracket + 1) == '(') {
                    int closeParen = findClosingParen(text, closeBracket + 2, end);
                    if (closeParen >= 0) {
                        if (closeBracket > i + 2) {
                            if (depth < MAX_INLINE_DEPTH) {
                                parseInline(out, text, i + 2, closeBracket, depth + 1, null, linkColor);
                            } else {
                                out.append(text, i + 2, closeBracket);
                            }
                        }
                        i = closeParen + 1;
                        continue;
                    }
                }
            }

            if (ch == '[' && hasLinkSyntax) {
                int closeBracket = findClosingBracket(text, i + 1, end, noBacktick);
                if (closeBracket >= 0 && closeBracket + 1 < end && text.charAt(closeBracket + 1) == '(') {
                    int closeParen = findClosingParen(text, closeBracket + 2, end);
                    if (closeParen >= 0) {
                        String target = extractLinkTarget(text, closeBracket + 2, closeParen);
                        int labelStart = out.length();
                        if (closeBracket > i + 1) {
                            if (depth < MAX_INLINE_DEPTH) {
                                parseInline(out, text, i + 1, closeBracket, depth + 1, null, linkColor);
                            } else {
                                out.append(text, i + 1, closeBracket);
                            }
                        }
                        if (out.length() > labelStart && linkHandler != null && isSafeUrl(target)) {
                            out.setSpan(new PolicyLinkSpan(target, linkHandler, linkColor),
                                    labelStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        }
                        i = closeParen + 1;
                        continue;
                    }
                }
            }

            if ((ch == '*' || ch == '_') && depth < MAX_INLINE_DEPTH) {
                int runLen = countRun(text, i, end, ch);
                if (runLen > 3) {
                    out.append(text, i, i + runLen);
                    i += runLen;
                    continue;
                }
                boolean leftBoundaryOk = ch != '_' || i == start
                        || !Character.isLetterOrDigit(text.charAt(i - 1));
                boolean openFlankOk = i + runLen < end
                        && !Character.isWhitespace(text.charAt(i + runLen));
                if (leftBoundaryOk && openFlankOk) {
                    int matchedLen = 0;
                    int closeIdx = -1;
                    int baseSlot = ch == '*' ? 0 : 3;
                    if (runLen == 3) {
                        closeIdx = findClosingEmphasis(
                                text, i + 3, end, ch, 3, noDelim, baseSlot + 2, noBacktick);
                        if (closeIdx >= 0) {
                            matchedLen = 3;
                        } else {
                            closeIdx = findClosingEmphasis(
                                    text, i + 1, end, ch, 1, noDelim, baseSlot, noBacktick);
                            if (closeIdx >= 0) {
                                matchedLen = 1;
                            }
                        }
                    } else {
                        closeIdx = findClosingEmphasis(
                                text, i + runLen, end, ch, runLen,
                                noDelim, baseSlot + runLen - 1, noBacktick);
                        if (closeIdx >= 0) {
                            matchedLen = runLen;
                        }
                    }
                    if (matchedLen > 0) {
                        int spanStart = out.length();
                        parseInline(out, text, i + matchedLen, closeIdx,
                                depth + 1, linkHandler, linkColor);
                        if (out.length() > spanStart) {
                            int style = matchedLen == 3
                                    ? Typeface.BOLD_ITALIC
                                    : (matchedLen == 2 ? Typeface.BOLD : Typeface.ITALIC);
                            out.setSpan(new StyleSpan(style),
                                    spanStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        }
                        i = closeIdx + matchedLen;
                        continue;
                    }
                }
                out.append(text, i, i + runLen);
                i += runLen;
                continue;
            }

            if (ch == '~' && depth < MAX_INLINE_DEPTH) {
                int runLen = countRun(text, i, end, '~');
                if (runLen == 2 && i + 2 < end && !Character.isWhitespace(text.charAt(i + 2))) {
                    int closeIdx = findClosingEmphasis(
                            text, i + 2, end, '~', 2, noDelim, 6, noBacktick);
                    if (closeIdx >= 0) {
                        int spanStart = out.length();
                        parseInline(out, text, i + 2, closeIdx, depth + 1, linkHandler, linkColor);
                        if (out.length() > spanStart) {
                            out.setSpan(new StrikethroughSpan(),
                                    spanStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        }
                        i = closeIdx + 2;
                        continue;
                    }
                }
                out.append(text, i, i + runLen);
                i += runLen;
                continue;
            }

            if (ch == '<' && i + 9 <= end && text.startsWith("https://", i + 1)) {
                int gt = text.indexOf('>', i + 1);
                if (gt > i + 1 && gt < end) {
                    String url = text.substring(i + 1, gt);
                    if (url.length() <= MAX_URL_LENGTH && !hasUnsafeUrlChars(url)) {
                        int urlStart = out.length();
                        out.append(url);
                        if (linkHandler != null && UrlPolicy.isAllowedHttpsUrl(url)) {
                            out.setSpan(new PolicyLinkSpan(url, linkHandler, linkColor),
                                    urlStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        }
                        i = gt + 1;
                        continue;
                    }
                }
            }

            if (ch == 'h'
                    && (i == start || isAutolinkPrefix(text.charAt(i - 1)))
                    && i + 8 <= end
                    && text.startsWith("https://", i)) {
                int urlEnd = scanBareUrlEnd(text, i, end);
                if (urlEnd > i + 8) {
                    String url = text.substring(i, urlEnd);
                    int urlStart = out.length();
                    out.append(url);
                    if (linkHandler != null && isSafeUrl(url)) {
                        out.setSpan(new PolicyLinkSpan(url, linkHandler, linkColor),
                                urlStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                    i = urlEnd;
                    continue;
                }
            }

            out.append(ch);
            i++;
        }
    }

    private static int findClosingBacktick(String text, int start, int end,
                                           int tickLen, boolean[] noBacktick) {
        if (tickLen > 4 || noBacktick[tickLen]) {
            return -1;
        }
        int pos = start;
        while (pos < end) {
            if (text.charAt(pos) == '`') {
                int run = countRun(text, pos, end, '`');
                if (run == tickLen) {
                    return pos;
                }
                pos += run;
            } else {
                pos++;
            }
        }
        noBacktick[tickLen] = true;
        return -1;
    }

    private static int findClosingEmphasis(String text, int start, int end, char delim, int len,
                                           boolean[] noDelim, int slot, boolean[] noBacktick) {
        if (noDelim[slot]) {
            return -1;
        }
        int pos = start;
        while (pos < end) {
            char ch = text.charAt(pos);
            if (ch == '\\' && pos + 1 < end && isEscapable(text.charAt(pos + 1))) {
                pos += 2;
                continue;
            }
            if (ch == '`') {
                int tickLen = countRun(text, pos, end, '`');
                int closeTick = findClosingBacktick(text, pos + tickLen, end, tickLen, noBacktick);
                pos = closeTick >= 0 ? closeTick + tickLen : pos + tickLen;
                continue;
            }
            if (ch == delim) {
                int runLen = countRun(text, pos, end, delim);
                boolean matchRun = (runLen == len) || (delim != '~' && runLen == 3 && len < 3);
                if (matchRun && pos > start && !Character.isWhitespace(text.charAt(pos - 1))) {
                    int afterRun = pos + runLen;
                    boolean rightOk = delim != '_' || afterRun >= end
                            || !Character.isLetterOrDigit(text.charAt(afterRun));
                    if (rightOk) {
                        return pos + runLen - len;
                    }
                }
                pos += runLen;
                continue;
            }
            pos++;
        }
        noDelim[slot] = true;
        return -1;
    }

    private static int findClosingBracket(String text, int start, int end, boolean[] noBacktick) {
        int bracketDepth = 1;
        int pos = start;
        while (pos < end) {
            char ch = text.charAt(pos);
            if (ch == '\\' && pos + 1 < end && isEscapable(text.charAt(pos + 1))) {
                pos += 2;
                continue;
            }
            if (ch == '`') {
                int tickLen = countRun(text, pos, end, '`');
                int closeTick = findClosingBacktick(text, pos + tickLen, end, tickLen, noBacktick);
                pos = closeTick >= 0 ? closeTick + tickLen : pos + tickLen;
                continue;
            }
            if (ch == '[') {
                bracketDepth++;
            } else if (ch == ']') {
                bracketDepth--;
                if (bracketDepth == 0) {
                    return pos;
                }
            }
            pos++;
        }
        return -1;
    }

    private static int findClosingParen(String text, int start, int end) {
        int parenDepth = 1;
        int pos = start;
        while (pos < end) {
            char ch = text.charAt(pos);
            if (ch == '\\' && pos + 1 < end && isEscapable(text.charAt(pos + 1))) {
                pos += 2;
                continue;
            }
            if (ch == '(') {
                parenDepth++;
            } else if (ch == ')') {
                parenDepth--;
                if (parenDepth == 0) {
                    return pos;
                }
            }
            pos++;
        }
        return -1;
    }

    private static String extractLinkTarget(String text, int start, int end) {
        int s = skipSpaces(text, start);
        int e = end;
        while (e > s && Character.isWhitespace(text.charAt(e - 1))) {
            e--;
        }
        if (s >= e) {
            return "";
        }
        if (text.charAt(s) == '<') {
            int gt = text.indexOf('>', s + 1);
            if (gt > s && gt < e) {
                return text.substring(s + 1, gt);
            }
            return "";
        }
        int pos = s;
        while (pos < e && !Character.isWhitespace(text.charAt(pos))) {
            pos++;
        }
        return text.substring(s, pos);
    }

    private static int scanBareUrlEnd(String text, int start, int end) {
        int pos = start;
        int openParens = 0;
        while (pos < end) {
            char ch = text.charAt(pos);
            if (ch <= 0x20 || ch == 0x7F || ch == '<' || ch == '>'
                    || ch == '"' || ch == '\'' || ch == ']') {
                break;
            }
            if (ch == '(') {
                openParens++;
            } else if (ch == ')') {
                if (openParens == 0) {
                    break;
                }
                openParens--;
            }
            pos++;
        }
        while (pos > start) {
            char last = text.charAt(pos - 1);
            if (last == '.' || last == ',' || last == ';'
                    || last == ':' || last == '!' || last == '?') {
                pos--;
            } else {
                break;
            }
        }
        return pos;
    }

    private static boolean isSafeUrl(String url) {
        return url != null
                && !url.isEmpty()
                && url.length() <= MAX_URL_LENGTH
                && !hasUnsafeUrlChars(url)
                && UrlPolicy.isAllowedHttpsUrl(url);
    }

    private static boolean hasUnsafeUrlChars(String url) {
        for (int i = 0; i < url.length(); i++) {
            char ch = url.charAt(i);
            if (ch <= 0x20 || ch == 0x7F || ch == '\\') {
                return true;
            }
        }
        return false;
    }

    private static boolean isAutolinkPrefix(char ch) {
        return Character.isWhitespace(ch) || ch == '(' || ch == '[';
    }

    private static boolean isEscapable(char ch) {
        switch (ch) {
            case '\\':
            case '`':
            case '*':
            case '_':
            case '{':
            case '}':
            case '[':
            case ']':
            case '(':
            case ')':
            case '#':
            case '+':
            case '-':
            case '.':
            case '!':
            case '~':
            case '>':
            case '|':
                return true;
            default:
                return false;
        }
    }

    private static void applyCodeBlockSpans(SpannableStringBuilder out, int start, int end, float density) {
        if (end <= start) {
            return;
        }
        out.setSpan(new TypefaceSpan("monospace"), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        out.setSpan(new RelativeSizeSpan(0.88f), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        out.setSpan(new ForegroundColorSpan(COLOR_CODE_TEXT), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        out.setSpan(new BackgroundColorSpan(COLOR_CODE_BG), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        out.setSpan(new LeadingMarginSpan.Standard(dpToPx(8, density)),
                start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private static void applyForegroundOutsideLinks(SpannableStringBuilder out, int start, int end, int color) {
        if (end <= start) {
            return;
        }
        PolicyLinkSpan[] links = out.getSpans(start, end, PolicyLinkSpan.class);
        if (links.length == 0) {
            out.setSpan(new ForegroundColorSpan(color), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            return;
        }
        Arrays.sort(links, (a, b) -> Integer.compare(out.getSpanStart(a), out.getSpanStart(b)));
        int cursor = start;
        for (PolicyLinkSpan link : links) {
            int linkStart = Math.max(start, out.getSpanStart(link));
            int linkEnd = Math.min(end, out.getSpanEnd(link));
            if (linkStart > cursor) {
                out.setSpan(new ForegroundColorSpan(color),
                        cursor, linkStart, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            if (linkEnd > cursor) {
                cursor = linkEnd;
            }
        }
        if (cursor < end) {
            out.setSpan(new ForegroundColorSpan(color),
                    cursor, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    private static void appendLineBreak(SpannableStringBuilder out, boolean blankLine) {
        if (out.length() > 0) {
            out.append(blankLine ? "\n\n" : "\n");
        }
    }

    private static int parseFenceLength(String line, int start, char fenceChar) {
        int len = countRun(line, start, line.length(), fenceChar);
        if (len < 3) {
            return 0;
        }
        if (fenceChar == '`') {
            for (int i = start + len; i < line.length(); i++) {
                if (line.charAt(i) == '`') {
                    return 0;
                }
            }
        }
        return len;
    }

    private static boolean isClosingFence(String line, int start, char fenceChar, int openLen) {
        int len = countRun(line, start, line.length(), fenceChar);
        if (len < openLen) {
            return false;
        }
        for (int i = start + len; i < line.length(); i++) {
            if (line.charAt(i) != ' ' && line.charAt(i) != '\t') {
                return false;
            }
        }
        return true;
    }

    private static boolean isHorizontalRule(String line, int start) {
        char ruleChar = line.charAt(start);
        if (ruleChar != '-' && ruleChar != '*' && ruleChar != '_') {
            return false;
        }
        int count = 0;
        for (int i = start; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == ruleChar) {
                count++;
            } else if (ch != ' ' && ch != '\t') {
                return false;
            }
        }
        return count >= 3;
    }

    private static int parseHeadingLevel(String line, int start) {
        int level = 0;
        int pos = start;
        while (pos < line.length() && line.charAt(pos) == '#' && level < 7) {
            level++;
            pos++;
        }
        if (level < 1 || level > 6) {
            return 0;
        }
        if (pos < line.length() && line.charAt(pos) != ' ' && line.charAt(pos) != '\t') {
            return 0;
        }
        return level;
    }

    private static String stripHeadingText(String line, int afterHashes) {
        int s = skipSpaces(line, afterHashes);
        int e = trimTrailingSpaces(line, s);
        int hashEnd = e;
        while (hashEnd > s && line.charAt(hashEnd - 1) == '#') {
            hashEnd--;
        }
        if (hashEnd < e && (hashEnd == s || line.charAt(hashEnd - 1) == ' ' || line.charAt(hashEnd - 1) == '\t')) {
            e = hashEnd;
            while (e > s && (line.charAt(e - 1) == ' ' || line.charAt(e - 1) == '\t')) {
                e--;
            }
        }
        return line.substring(s, e);
    }

    private static float headingScale(int level) {
        switch (level) {
            case 1:
                return 1.28f;
            case 2:
                return 1.16f;
            case 3:
                return 1.07f;
            default:
                return 1.0f;
        }
    }

    private static boolean isUnorderedListItem(String line, int start) {
        if (start + 1 >= line.length()) {
            return false;
        }
        char marker = line.charAt(start);
        char next = line.charAt(start + 1);
        return (marker == '-' || marker == '*' || marker == '+')
                && (next == ' ' || next == '\t');
    }

    private static int findOrderedListSeparatorSpace(String line, int start) {
        int pos = start;
        int digits = 0;
        while (pos < line.length() && line.charAt(pos) >= '0' && line.charAt(pos) <= '9') {
            digits++;
            if (digits > 9) {
                return -1;
            }
            pos++;
        }
        if (digits == 0 || pos >= line.length()) {
            return -1;
        }
        char sep = line.charAt(pos);
        if (sep != '.' && sep != ')') {
            return -1;
        }
        pos++;
        if (pos >= line.length() || (line.charAt(pos) != ' ' && line.charAt(pos) != '\t')) {
            return -1;
        }
        return pos;
    }

    private static int countRun(String text, int start, int end, char ch) {
        int pos = start;
        while (pos < end && text.charAt(pos) == ch) {
            pos++;
        }
        return pos - start;
    }

    private static int skipSpaces(String text, int start) {
        int pos = start;
        while (pos < text.length() && (text.charAt(pos) == ' ' || text.charAt(pos) == '\t')) {
            pos++;
        }
        return pos;
    }

    private static int measureIndent(String line, int nonSpace) {
        int indent = 0;
        for (int i = 0; i < nonSpace; i++) {
            indent += line.charAt(i) == '\t' ? 2 : 1;
        }
        return indent;
    }

    private static int trimTrailingSpaces(String line, int start) {
        int e = line.length();
        while (e > start && (line.charAt(e - 1) == ' ' || line.charAt(e - 1) == '\t')) {
            e--;
        }
        return e;
    }

    private static boolean isAllSpaces(String text, int start, int end) {
        for (int i = start; i < end; i++) {
            if (text.charAt(i) != ' ') {
                return false;
            }
        }
        return true;
    }

    private static int dpToPx(int dp, float density) {
        return Math.round(dp * density);
    }
}
