package dev.zht.einkreader;

import javax.swing.JComponent;
import javax.swing.Scrollable;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.ArrayList;
import java.util.List;

/** 终端风自绘列表：支持标题行/两行文本、键盘与鼠标、滚轮、点击激活 */
final class TerminalList<T> extends JComponent implements Scrollable {
    static final class Row<T> {
        String text = "";
        String sub = "";
        String right = "";
        Color color;
        Color rightColor;
        boolean header;
        boolean dim;
        boolean selectable = true;
        T data;
        Runnable action;
        java.util.function.Supplier<javax.swing.JPopupMenu> popup;

        Row<T> text(String s) { text = s; return this; }
        Row<T> sub(String s) { sub = s; return this; }
        Row<T> right(String s) { right = s; return this; }
        Row<T> color(Color c) { color = c; return this; }
        Row<T> rightColor(Color c) { rightColor = c; return this; }
        Row<T> header(boolean b) { header = b; return this; }
        Row<T> dim(boolean b) { dim = b; return this; }
        Row<T> selectable(boolean b) { selectable = b; return this; }
        Row<T> data(T d) { data = d; return this; }
        Row<T> popup(java.util.function.Supplier<javax.swing.JPopupMenu> p) { popup = p; return this; }
    }

    interface Listener<T> {
        void onSelect(Row<T> row, int index);
        void onActivate(Row<T> row, int index);
        /** 返回 true 表示该键已处理 */
        boolean onKey(int keyCode);
    }

    private List<Row<T>> rows = new ArrayList<>();
    private int[] heights;
    private int selected = -1;
    private int scroll = 0;
    private int pendingVisible = -1;
    private Listener<T> listener;
    private boolean showIndex = true;
    private boolean singleClick;
    private final int padX = 14;

    TerminalList() {
        setOpaque(true);
        Ui.bg(this, "bg");
        setFocusable(true);
        TerminalList<T> self = this;
        MouseAdapter ma = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                int idx = indexAt(e.getY());
                if (idx < 0 || !isSelectable(idx)) return;
                select(idx, false);
                if (listener != null) listener.onSelect(rows.get(idx), idx);
                if (javax.swing.SwingUtilities.isRightMouseButton(e)) {
                    Row<T> row = rows.get(idx);
                    if (row.popup != null) {
                        javax.swing.JPopupMenu pm = row.popup.get();
                        if (pm != null) pm.show(self, e.getX(), e.getY());
                    }
                }
            }

            @Override public void mouseClicked(MouseEvent e) {
                if (javax.swing.SwingUtilities.isRightMouseButton(e)) return;
                int idx = indexAt(e.getY());
                if (idx < 0 || !isSelectable(idx)) return;
                Row<T> row = rows.get(idx);
                if (row.header) {
                    // 标题行单击即可进入
                    activate(idx);
                } else if (e.getClickCount() >= 2 || (singleClick && row.action != null)) {
                    activate(idx);
                }
            }

            @Override public void mouseWheelMoved(MouseWheelEvent e) {
                scrollByPixels((int) Math.round(e.getPreciseWheelRotation() * 56));
                e.consume();
            }
        };
        addMouseListener(ma);
        addMouseWheelListener(ma);
        addKeyListener(new java.awt.event.KeyAdapter() {
            @Override public void keyPressed(java.awt.event.KeyEvent e) {
                if (handleKey(e.getKeyCode())) e.consume();
            }
        });
    }

    void setListener(Listener<T> l) { listener = l; }

    void setShowIndex(boolean b) { showIndex = b; }

    /** 单击即触发 action（用于选择器 / 目录 / 搜索结果等列表） */
    void setSingleClick(boolean b) { singleClick = b; }

    void setRows(List<Row<T>> list) {
        rows = list == null ? new ArrayList<>() : list;
        heights = null;
        setSelectedSilently(firstSelectable());
        scroll = 0;
        pendingVisible = -1;
        clampScroll();
        revalidate();
        repaint();
    }

    void setSelectedSilently(int idx) {
        selected = idx;
    }

    int selectedIndex() { return selected; }

    Row<T> selectedRow() {
        if (selected < 0 || selected >= rows.size()) return null;
        return rows.get(selected);
    }

    void select(int idx, boolean notify) {
        if (idx < 0 || idx >= rows.size()) return;
        selected = idx;
        ensureVisible(idx);
        repaint();
        if (notify && listener != null) listener.onSelect(rows.get(idx), idx);
    }

    void selectFirst() { select(firstSelectable(), true); }
    void selectLast() { select(lastSelectable(), true); }

    private int firstSelectable() {
        for (int i = 0; i < rows.size(); i++) if (isSelectable(i)) return i;
        return -1;
    }

    private int lastSelectable() {
        for (int i = rows.size() - 1; i >= 0; i--) if (isSelectable(i)) return i;
        return -1;
    }

    private boolean isSelectable(int idx) {
        return idx >= 0 && idx < rows.size() && rows.get(idx).selectable;
    }

    void activate(int idx) {
        if (idx < 0 || idx >= rows.size()) return;
        Row<T> r = rows.get(idx);
        if (r.action != null) r.action.run();
        else if (listener != null) listener.onActivate(r, idx);
    }

    void move(int delta) {
        if (rows.isEmpty()) return;
        int idx = selected;
        if (idx < 0) idx = firstSelectable();
        else {
            int dir = delta > 0 ? 1 : -1;
            int step = Math.abs(delta);
            while (step > 0) {
                int n = idx + dir;
                while (n >= 0 && n < rows.size() && !isSelectable(n)) n += dir;
                if (n < 0 || n >= rows.size()) break;
                idx = n;
                step--;
            }
        }
        select(idx, true);
    }

    /** 按像素滚动列表内容（滚轮/键盘） */
    void scrollByPixels(int px) {
        if (px == 0) return;
        scroll += px;
        clampScroll();
        repaint();
    }

    void pageMove(int dir) {
        int vis = Math.max(1, getHeight() / 48);
        move(dir * Math.max(1, vis - 1));
    }

    /** 返回 true 表示按键已消费 */
    boolean handleKey(int keyCode) {
        if (listener != null && listener.onKey(keyCode)) return true;
        switch (keyCode) {
            case KeyEvent.VK_UP:
            case KeyEvent.VK_K: move(-1); return true;
            case KeyEvent.VK_DOWN:
            case KeyEvent.VK_J: move(1); return true;
            case KeyEvent.VK_PAGE_UP: pageMove(-1); return true;
            case KeyEvent.VK_PAGE_DOWN: pageMove(1); return true;
            case KeyEvent.VK_HOME: selectFirst(); return true;
            case KeyEvent.VK_END: selectLast(); return true;
            case KeyEvent.VK_ENTER: if (selected >= 0) activate(selected); return true;
            default: return false;
        }
    }

    private void ensureVisible(int idx) {
        computeHeights();
        if (idx < 0 || heights.length == 0) return;
        int viewH = getHeight();
        if (viewH <= 0) {
            // 尚未布局：记下来，等首次绘制有尺寸后再定位
            pendingVisible = idx;
            return;
        }
        pendingVisible = -1;
        int y = topOf(idx);
        int h = heights[idx];
        if (y < scroll) scroll = y;
        else if (y + h > scroll + viewH) scroll = y + h - viewH;
        clampScroll();
    }

    private void clampScroll() {
        int total = totalHeight();
        int max = Math.max(0, total - getHeight());
        if (scroll > max) scroll = max;
        if (scroll < 0) scroll = 0;
    }

    private int[] computeHeights() {
        if (heights != null && heights.length == rows.size()) return heights;
        heights = new int[rows.size()];
        FontMetrics fm = getFontMetrics(Theme.ui(15));
        FontMetrics fs = getFontMetrics(Theme.ui(13));
        int h1 = fm.getHeight();
        int h2 = fs.getHeight();
        for (int i = 0; i < rows.size(); i++) {
            Row<T> r = rows.get(i);
            if (r.header) heights[i] = 14 + fm.getHeight() + 8;
            else {
                boolean hasSub = r.sub != null && !r.sub.isEmpty();
                heights[i] = hasSub ? 10 + h1 + 2 + h2 + 10 : 10 + h1 + 10;
            }
        }
        return heights;
    }

    private int totalHeight() {
        computeHeights();
        int t = 0;
        for (int h : heights) t += h;
        return t;
    }

    private int topOf(int idx) {
        computeHeights();
        int t = 0;
        for (int i = 0; i < idx && i < heights.length; i++) t += heights[i];
        return t;
    }

    private int indexAt(int y) {
        computeHeights();
        int py = scroll + y;
        int acc = 0;
        for (int i = 0; i < heights.length; i++) {
            acc += heights[i];
            if (py < acc) return i;
        }
        return -1;
    }

    void ensureIndexVisible(int idx) {
        ensureVisible(idx);
    }

    @Override public Dimension getPreferredSize() {
        return new Dimension(600, 100);
    }

    @Override public Dimension getPreferredScrollableViewportSize() {
        return new Dimension(600, 300);
    }

    @Override public int getScrollableUnitIncrement(java.awt.Rectangle visibleRect, int orientation, int direction) {
        return 48;
    }

    @Override public int getScrollableBlockIncrement(java.awt.Rectangle visibleRect, int orientation, int direction) {
        return Math.max(48, getHeight() - 48);
    }

    @Override public boolean getScrollableTracksViewportWidth() { return true; }

    @Override public boolean getScrollableTracksViewportHeight() { return true; }

    @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int w = getWidth(), h = getHeight();
        g2.setColor(Theme.BG);
        g2.fillRect(0, 0, w, h);
        computeHeights();
        if (pendingVisible >= 0) ensureVisible(pendingVisible);
        clampScroll();

        FontMetrics fm = g2.getFontMetrics(Theme.ui(15));
        FontMetrics fs = g2.getFontMetrics(Theme.ui(13));
        int y = 0;
        for (int i = 0; i < rows.size(); i++) {
            Row<T> r = rows.get(i);
            int rh = heights[i];
            int ry = y - scroll;
            y += rh;
            if (ry + rh < 0) continue;
            if (ry > h) break;

            if (r.header) {
                g2.setFont(Theme.uiBold(15));
                FontMetrics fh = g2.getFontMetrics();
                g2.setColor(r.color == null ? Theme.ACCENT : r.color);
                int ty = ry + 14 + fh.getAscent();
                g2.drawString(Chrome.ellipsize(r.text, fh, w - padX * 2 - 160), padX, ty);
                if (r.right != null && !r.right.isEmpty()) {
                    int tw = fh.stringWidth(r.right);
                    g2.setColor(Theme.FG_DIM);
                    g2.drawString(r.right, w - padX - tw, ty);
                }
                g2.setColor(Theme.BORDER);
                g2.drawLine(padX, ry + rh - 3, w - padX, ry + rh - 3);
                continue;
            }

            boolean sel = i == selected;
            if (sel) {
                g2.setColor(Theme.SEL_BG);
                g2.fillRect(0, ry, w, rh);
                g2.setColor(Theme.ACCENT);
                g2.fillRect(0, ry, 3, rh);
            }

            boolean hasSub = r.sub != null && !r.sub.isEmpty();
            g2.setFont(Theme.ui(15));
            int ty = ry + 10 + fm.getAscent();
            Color tc = r.dim ? Theme.FG_DIM : (r.color == null ? (sel ? Theme.TITLE : Theme.FG) : r.color);
            g2.setColor(tc);
            String idxPrefix = showIndex && sel ? "› " : "  ";
            String prefix = idxPrefix;
            int rightW = 0;
            if (r.right != null && !r.right.isEmpty()) {
                g2.setFont(Theme.ui(13));
                rightW = g2.getFontMetrics().stringWidth(r.right);
                g2.setColor(r.rightColor == null ? Theme.ACCENT : r.rightColor);
                g2.setFont(Theme.ui(13));
                int rt = hasSub ? ry + 10 + fs.getAscent() : ty;
                g2.drawString(r.right, w - padX - rightW, rt);
                g2.setFont(Theme.ui(15));
                g2.setColor(tc);
                rightW += 18;
            }
            g2.drawString(Chrome.ellipsize(prefix + r.text, fm, Math.max(40, w - padX * 2 - rightW)), padX, ty);

            if (hasSub) {
                g2.setFont(Theme.ui(13));
                g2.setColor(r.dim && sel ? Theme.FG_DIM : Theme.FG_DIM);
                g2.drawString(Chrome.ellipsize(r.sub, fs, Math.max(40, w - padX * 2 - (r.right != null ? rightW : 0))),
                        padX, ty + 2 + fs.getHeight());
            }
            g2.setColor(Theme.BORDER);
            g2.drawLine(padX, ry + rh - 1, w - padX, ry + rh - 1);
        }
        g2.dispose();
    }
}
