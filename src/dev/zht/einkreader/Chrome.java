package dev.zht.einkreader;

import javax.swing.JComponent;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.event.KeyEvent;
import java.util.List;

/** 终端风公共绘制与文本帮助 */
final class Chrome {
    private Chrome() {}

    static void bg(Graphics2D g, int w, int h) {
        g.setColor(Theme.BG);
        g.fillRect(0, 0, w, h);
    }

    /** 顶部标题栏：左标题，右为快捷键提示 */
    static void header(Graphics2D g, int w, String title, String right) {
        int h = 34;
        g.setColor(Theme.PANEL);
        g.fillRect(0, 0, w, h);
        g.setColor(Theme.BORDER);
        g.drawLine(0, h - 1, w, h - 1);
        g.setFont(Theme.uiBold(16));
        FontMetrics fm = g.getFontMetrics();
        g.setColor(Theme.ACCENT);
        g.drawString("▍", 10, (h + fm.getAscent() - fm.getDescent()) / 2);
        g.setColor(Theme.TITLE);
        g.drawString(title, 22, (h + fm.getAscent() - fm.getDescent()) / 2);
        if (right != null && !right.isEmpty()) {
            g.setFont(Theme.ui(13));
            FontMetrics fr = g.getFontMetrics();
            int tw = fr.stringWidth(right);
            g.setColor(Theme.FG_DIM);
            g.drawString(right, w - tw - 12, (h + fr.getAscent() - fr.getDescent()) / 2);
        }
    }

    /** 底部状态栏 */
    static void footer(Graphics2D g, int w, int h, String left, String right) {
        int fh = 28;
        int y = h - fh;
        g.setColor(Theme.PANEL);
        g.fillRect(0, y, w, fh);
        g.setColor(Theme.BORDER);
        g.drawLine(0, y, w, y);
        g.setFont(Theme.ui(13));
        FontMetrics fm = g.getFontMetrics();
        int ty = y + (fh + fm.getAscent() - fm.getDescent()) / 2;
        g.setColor(Theme.FG_DIM);
        g.drawString(left == null ? "" : left, 12, ty);
        if (right != null && !right.isEmpty()) {
            int tw = fm.stringWidth(right);
            g.setColor(Theme.GREEN);
            g.drawString(right, w - tw - 12, ty);
        }
    }

    static void hint(Graphics2D g, int w, int y, String text) {
        g.setFont(Theme.ui(13));
        g.setColor(Theme.FG_DIM);
        g.drawString(text == null ? "" : text, 12, y);
    }

    static String ellipsize(String s, FontMetrics fm, int maxW) {
        if (s == null) return "";
        if (fm.stringWidth(s) <= maxW) return s;
        StringBuilder sb = new StringBuilder();
        int w = fm.stringWidth("…");
        for (int i = 0; i < s.length(); i++) {
            int cw = fm.charWidth(s.charAt(i));
            if (w + cw > maxW) break;
            sb.append(s.charAt(i));
            w += cw;
        }
        return sb + "…";
    }

    static String pct(Book b) {
        if (b == null) return "";
        if (b.chars <= 0) return "未读";
        return "已读 " + b.percent() + "%";
    }

    static String size(long bytes) {
        if (bytes >= 1024L * 1024L) return String.format(java.util.Locale.US, "%.1f MB", bytes / 1048576.0);
        if (bytes >= 1024L) return String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0);
        return bytes + " B";
    }

    /** 列表选中行背景 + 标记 */
    static void selectedRow(Graphics2D g, int x, int y, int w, int h) {
        g.setColor(Theme.SEL_BG);
        g.fillRect(x, y, w, h);
        g.setColor(Theme.ACCENT);
        g.fillRect(x, y, 3, h);
    }

    /** 把键盘方向按成统一逻辑键 */
    static boolean isUp(int code) { return code == KeyEvent.VK_UP || code == KeyEvent.VK_K; }
    static boolean isDown(int code) { return code == KeyEvent.VK_DOWN || code == KeyEvent.VK_J; }
    static boolean isLeft(int code) { return code == KeyEvent.VK_LEFT || code == KeyEvent.VK_H; }
    static boolean isRight(int code) { return code == KeyEvent.VK_RIGHT || code == KeyEvent.VK_L; }

    static String join(List<String> list, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(list.get(i));
        }
        return sb.toString();
    }
}
