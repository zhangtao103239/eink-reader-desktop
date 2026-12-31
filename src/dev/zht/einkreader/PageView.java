package dev.zht.einkreader;

import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;

/** 阅读页绘制组件：整页自绘、行高×每页行数严格裁剪、页脚状态栏 */
final class PageView extends JComponent {
    interface Listener {
        void onPrev();
        void onNext();
        void onMenu();
        void onScroll(int dir);
        void onResize();
    }

    private Listener listener;
    private Paginator.PageLayout layout;
    private int page;
    private int pageCount = 1;
    private int chapterIdx = 0;
    private String chapterTitle = "";
    private String footerRight = "";
    private Font font;
    private int marginL = 48, marginR = 48, marginTop = 44, marginBottom = 28;
    private int footerHeight = 34;
    private int lineHeight = 30;
    // 模型标注（上角标）
    private List<ModelAnnotation> annots;
    private boolean annotVisible;

    // 交互
    private int downX, downY;
    private boolean moved, longFired;
    private final java.util.Timer longPressTimer = new java.util.Timer(true);
    private java.util.TimerTask pendingLong;
    private long lastWheelTime;

    PageView() {
        setOpaque(true);
        Ui.bg(this, "bg");
        setFocusable(true);
        setPreferredSize(new Dimension(820, 620));

        MouseAdapter ma = new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                downX = e.getX();
                downY = e.getY();
                moved = false;
                longFired = false;
                cancelLong();
                pendingLong = new java.util.TimerTask() {
                    @Override public void run() {
                        if (!moved) SwingUtilities.invokeLater(() -> {
                            if (!moved) {
                                longFired = true;
                                if (listener != null) listener.onMenu();
                            }
                        });
                    }
                };
                longPressTimer.schedule(pendingLong, 500);
            }

            @Override public void mouseReleased(MouseEvent e) {
                cancelLong();
                if (longFired) return;
                int dx = e.getX() - downX;
                int dy = e.getY() - downY;
                if (moved) {
                    // 拖动翻页：左滑下一页 / 右滑上一页（可设“左右滑动都下一页”）
                    if (Math.abs(dx) >= 50 && Math.abs(dx) > Math.abs(dy)) {
                        if (Store.swipeBothNext()) fireNext();
                        else if (dx < 0) fireNext();
                        else firePrev();
                    }
                    return;
                }
                int w = getWidth();
                int x = e.getX();
                if (x < w * 0.3f) {
                    if (Store.tapBothNext()) fireNext(); else firePrev();
                } else if (x > w * 0.7f) {
                    fireNext();
                } else {
                    if (listener != null) listener.onMenu();
                }
            }

            @Override public void mouseExited(MouseEvent e) {
                cancelLong();
            }

            @Override public void mouseWheelMoved(MouseWheelEvent e) {
                long now = System.currentTimeMillis();
                if (now - lastWheelTime < 60) return;
                lastWheelTime = now;
                int rot = e.getWheelRotation();
                if (rot > 0) fireNext();
                else if (rot < 0) firePrev();
            }

            @Override public void mouseDragged(MouseEvent e) {
                if (Math.abs(e.getX() - downX) > 12 || Math.abs(e.getY() - downY) > 12) moved = true;
            }
        };
        addMouseListener(ma);
        addMouseMotionListener(ma);
        addMouseWheelListener(ma);
    }

    void setListener(Listener l) { listener = l; }

    private void cancelLong() {
        if (pendingLong != null) {
            pendingLong.cancel();
            pendingLong = null;
        }
    }

    private void fireNext() { if (listener != null) listener.onNext(); }
    private void firePrev() { if (listener != null) listener.onPrev(); }

    void setStyle(Font font, int marginL, int marginR, int marginTop, int marginBottom) {
        this.font = font;
        this.marginL = marginL;
        this.marginR = marginR;
        this.marginTop = marginTop;
        this.marginBottom = marginBottom;
        int fs = font.getSize();
        this.footerHeight = Math.round(fs * 0.62f * 1.8f) + 8;
        repaint();
    }

    void setContent(Paginator.PageLayout pl, int page, int chapterIdx, String chapterTitle, String footerRight) {
        this.layout = pl;
        this.page = page;
        this.chapterIdx = chapterIdx;
        this.chapterTitle = chapterTitle == null ? "" : chapterTitle;
        this.footerRight = footerRight == null ? "" : footerRight;
        this.pageCount = pl == null ? 1 : pl.pageCount;
        this.lineHeight = pl == null ? 30 : pl.lineHeight;
        repaint();
    }

    int footerHeight() { return footerHeight; }

    /** 设置当前章的模型标注（可见性由 annotVisible 控制） */
    void setAnnotations(List<ModelAnnotation> list, boolean visible) {
        this.annots = list;
        this.annotVisible = visible;
        repaint();
    }

    boolean annotationsVisible() { return annotVisible; }

    private int lastW, lastH;

    @Override public void paint(Graphics g) {
        super.paint(g);
        if (getWidth() != lastW || getHeight() != lastH) {
            lastW = getWidth();
            lastH = getHeight();
            if (listener != null && lastW > 0 && lastH > 0) {
                SwingUtilities.invokeLater(() -> {
                    if (listener != null) listener.onResize();
                });
            }
        }
    }

    @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_OFF);
        int w = getWidth(), h = getHeight();
        g2.setColor(Theme.BG);
        g2.fillRect(0, 0, w, h);
        if (layout == null || font == null) { g2.dispose(); return; }

        int contentLeft = marginL;
        int contentTop = marginTop;
        int contentW = Math.max(60, w - marginL - marginR);
        int contentBottom = h - marginBottom - footerHeight;
        int contentH = contentBottom - contentTop;
        if (contentW <= 0 || contentH <= 0) { g2.dispose(); return; }

        int firstLine = page * layout.pageLines;
        int lastLine = Math.min(layout.lines.size(), firstLine + layout.pageLines);
        int clipBottom = contentTop + Math.min(contentH, layout.pageLines * layout.lineHeight);

        g2.setColor(Theme.FG);
        g2.setFont(font);
        g2.setClip(contentLeft, contentTop, contentW, clipBottom - contentTop);
        float baseline = contentTop + layout.ascent;
        for (int i = firstLine; i < lastLine; i++) {
            Paginator.Line ln = layout.lines.get(i);
            float y = baseline + (i - firstLine) * layout.lineHeight;
            Color c = ln.heading ? Theme.TITLE : Theme.FG;
            g2.setColor(c);
            ln.layout.draw(g2, contentLeft, y);
        }
        g2.setClip(null);

        // 模型标注上角标：绘制在当前行字顶上方预留的行间空隙里（不遮挡正文）
        if (annotVisible && annots != null && !annots.isEmpty()) {
            int supSize = Math.max(9, Math.round(font.getSize2D() * 0.50f));
            Font supFont = font.deriveFont(Font.PLAIN, (float) supSize);
            g2.setFont(supFont);
            FontMetrics sfm = g2.getFontMetrics();
            int slots = lastLine - firstLine;
            int[] lastX = new int[slots];
            for (int i = 0; i < slots; i++) lastX[i] = -1;
            g2.setClip(contentLeft, 0, contentW, contentBottom);
            for (ModelAnnotation an : annots) {
                int li = Paginator.lineForOffset(layout, an.anchor);
                if (li < firstLine || li >= lastLine) continue;
                Paginator.Line ln = layout.lines.get(li);
                float x = contentLeft + Paginator.xForOffset(ln, an.anchor);
                float y = baseline + (li - firstLine) * layout.lineHeight - layout.ascent - 1f;
                int tw = sfm.stringWidth(an.tag);
                int slot = li - firstLine;
                int minX = lastX[slot] < 0 ? contentLeft : lastX[slot] + 4;
                if (x < minX) x = minX;
                if (x + tw > contentLeft + contentW) x = Math.max(contentLeft, contentLeft + contentW - tw);
                lastX[slot] = (int) x + tw;
                g2.setColor(annotColor(an.kind));
                g2.drawString(an.tag, x, y);
            }
            g2.setClip(null);
        }

        // 页脚
        int fy = h - marginBottom - Math.round(footerHeight * 0.28f);
        g2.setFont(Theme.ui(Math.max(12, Math.round(font.getSize() * 0.55f))));
        FontMetrics fm = g2.getFontMetrics();
        g2.setColor(Theme.BORDER);
        g2.drawLine(contentLeft, fy - fm.getAscent() - 6, contentLeft + contentW, fy - fm.getAscent() - 6);
        g2.setColor(Theme.FG_DIM);
        String left = chapterTitle;
        int rightW = fm.stringWidth(footerRight);
        g2.drawString(Chrome.ellipsize(left, fm, Math.max(40, contentW - rightW - 20)), contentLeft, fy);
        g2.setColor(Theme.ACCENT);
        g2.drawString(footerRight, contentLeft + contentW - rightW, fy);
        g2.dispose();
    }

    private static Color annotColor(int kind) {
        switch (kind) {
            case ModelAnnotation.KIND_FEMALE: return Theme.ACCENT;
            case ModelAnnotation.KIND_MALE: return Theme.GREEN;
            case ModelAnnotation.KIND_NARRATOR: return Theme.FG_DIM;
            case ModelAnnotation.KIND_STYLE: return Theme.YELLOW;
            default: return Theme.RED;
        }
    }

    private void writeObject(java.io.ObjectOutputStream o) {
    }
}
