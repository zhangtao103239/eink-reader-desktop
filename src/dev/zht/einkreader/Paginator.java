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

        Line(TextLayout layout, int rawStart, boolean heading) {
            this.layout = layout;
            this.rawStart = rawStart;
            this.heading = heading;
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
        PageLayout p = new PageLayout();
        float size = font.getSize2D();
        p.lineHeight = Math.max(1, Math.round(size * lineSpacing));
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
                    if (sample == null) sample = tl;
                    int rs = s + Math.max(0, lineStart - indentLen);
                    p.lines.add(new Line(tl, rs, heading));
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
