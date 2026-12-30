package dev.zht.einkreader;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.font.LineBreakMeasurer;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.text.AttributedString;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Java2D 分页：按段落 LineBreakMeasurer 折行，行高固定，整页裁剪。
 *  每行记录原文偏移，支持 offset <-> page 映射（与安卓端 Paginator 同思路）。 */
final class Paginator {
    static final FontRenderContext FRC = new FontRenderContext(null, true, true);

    static final class Line {
        final TextLayout layout;
        final int rawStart;      // 章内原始字符偏移
        final boolean heading;
        final int paraStart;     // 所在段落起始的章内原始偏移
        final int dispStart;     // 该行在段落显示串（含缩进）中的起始索引
        final int indentLen;     // 段首缩进字符数（0 或 2）
        final int rawEnd;        // 该行覆盖的章内原始结束偏移（exclusive）

        Line(TextLayout layout, int rawStart, boolean heading,
             int paraStart, int dispStart, int indentLen, int rawEnd) {
            this.layout = layout;
            this.rawStart = rawStart;
            this.heading = heading;
            this.paraStart = paraStart;
            this.dispStart = dispStart;
            this.indentLen = indentLen;
            this.rawEnd = rawEnd;
        }
    }

    static final class PageLayout {
        final List<Line> lines = new ArrayList<>();
        int pageLines;
        int pageCount;
        int lineHeight;
        float ascent;
        float descent;
    }

    private Paginator() {}

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\u3000';
    }

    /** 构建整章分页；width/height 为内容区像素尺寸 */
    static PageLayout build(String raw, Font font, int width, int height,
                            boolean indent, float lineSpacing) {
        return build(raw, font, width, height, indent, lineSpacing, 0);
    }

    /** extraLineHeight：每行额外预留的高度（像素），用于页面标注上角标 */
    static PageLayout build(String raw, Font font, int width, int height,
                            boolean indent, float lineSpacing, int extraLineHeight) {
        PageLayout p = new PageLayout();
        float size = font.getSize2D();
        p.lineHeight = Math.max(1, Math.round(size * lineSpacing)) + Math.max(0, extraLineHeight);
        int wrapW = Math.max(40, width);
        int n = raw.length();
        int pos = 0;
        TextLayout sample = null;
        while (pos <= n) {
            int nl = raw.indexOf('\n', pos);
            int end = nl < 0 ? n : nl;
            int s = pos, e = end;
            while (s < e && isSpace(raw.charAt(s))) s++;
            while (e > s && isSpace(raw.charAt(e - 1))) e--;
            if (s < e) {
                String para = raw.substring(s, e);
                boolean heading = ChapterSplitter.isHeading(para);
                boolean useIndent = indent && !heading;
                StringBuilder disp = new StringBuilder(para.length() + 2);
                if (useIndent) disp.append('\u3000').append('\u3000');
                disp.append(para);
                AttributedString as = new AttributedString(disp.toString());
                as.addAttribute(TextAttribute.FONT, font);
                LineBreakMeasurer m = new LineBreakMeasurer(as.getIterator(),
                        BreakIterator.getLineInstance(Locale.CHINA), FRC);
                int indentLen = useIndent ? 2 : 0;
                while (m.getPosition() < disp.length()) {
                    int lineStart = m.getPosition();
                    TextLayout tl = m.nextLayout(wrapW);
                    int lineEnd = m.getPosition();
                    if (sample == null) sample = tl;
                    int rs = s + Math.max(0, lineStart - indentLen);
                    int re = s + Math.max(0, Math.min(para.length(), lineEnd - indentLen));
                    if (re < rs) re = rs;
                    p.lines.add(new Line(tl, rs, heading, s, lineStart, indentLen, re));
                }
            }
            if (nl < 0) break;
            pos = nl + 1;
        }
        if (sample != null) {
            p.ascent = sample.getAscent();
            p.descent = sample.getDescent();
        } else {
            p.ascent = font.getSize2D();
            p.descent = font.getSize2D() * 0.25f;
        }
        p.pageLines = Math.max(1, height / p.lineHeight);
        p.pageCount = Math.max(1, (p.lines.size() + p.pageLines - 1) / p.pageLines);
        return p;
    }

    /** 章内原始偏移 -> 所在行号（找不到返回 -1） */
    static int lineForOffset(PageLayout p, int rawOffset) {
        if (p == null || p.lines.isEmpty()) return -1;
        int lo = 0, hi = p.lines.size() - 1, ans = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (p.lines.get(mid).rawStart <= rawOffset) {
                ans = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return ans;
    }

    /** 行内某个章内原始偏移对应的水平像素偏移（供上角标定位） */
    static float xForOffset(Line ln, int rawOffset) {
        if (ln == null) return 0f;
        int idx = (rawOffset - ln.paraStart) + ln.indentLen - ln.dispStart;
        int len = ln.layout.getCharacterCount();
        if (idx < 0) idx = 0;
        if (idx > len) idx = len;
        try {
            return (float) ln.layout.getCaretShapes(idx)[0].getBounds2D().getX();
        } catch (Throwable ignored) {
            return 0f;
        }
    }

    /** 章内原始偏移 -> 所在页 */
    static int pageForOffset(PageLayout p, int rawOffset) {
        if (p == null || p.lines.isEmpty()) return 0;
        int lo = 0, hi = p.lines.size() - 1, ans = 0;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (p.lines.get(mid).rawStart <= rawOffset) {
                ans = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        int page = ans / p.pageLines;
        if (page >= p.pageCount) page = p.pageCount - 1;
        if (page < 0) page = 0;
        return page;
    }

    /** 某页第一行的章内原始偏移 */
    static int startOffsetOfPage(PageLayout p, int page) {
        if (p == null || p.lines.isEmpty()) return 0;
        int line = Math.min(Math.max(0, page) * p.pageLines, p.lines.size() - 1);
        return p.lines.get(line).rawStart;
    }

    /** 页数（空章也返回 1） */
    static int pageCount(PageLayout p) { return p == null ? 1 : p.pageCount; }
}
