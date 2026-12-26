package dev.zht.einkreader;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.border.Border;
import javax.swing.plaf.basic.BasicScrollBarUI;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;

/** 终端风 Swing 小组件：扁平按钮、深色输入框、滚动条 */
final class Ui {
    private Ui() {}

    /** 给组件打主题标签，切换主题时自动刷新 */
    static <T extends JComponent> T bg(T c, String kind) {
        c.putClientProperty("th.bg", kind);
        c.setBackground(Theme.colorOf(kind));
        return c;
    }

    static <T extends JComponent> T fg(T c, String kind) {
        c.putClientProperty("th.fg", kind);
        c.setForeground(Theme.colorOf(kind));
        return c;
    }

    /** 扁平终端风按钮 */
    static final class Btn extends JButton {
        private boolean hover;
        private boolean accent;

        Btn(String text) {
            super(text);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setRolloverEnabled(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFont(Theme.ui(14));
            fg(this, "fg");
            setMargin(new java.awt.Insets(0, 0, 0, 0));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { hover = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { hover = false; repaint(); }
            });
            setBorder(BorderFactory.createEmptyBorder(6, 10, 6, 10));
        }

        void setAccent(boolean a) { accent = a; repaint(); }

        @Override public Font getFont() { return Theme.ui(14); }

        @Override public Dimension getPreferredSize() {
            Font f = Theme.ui(14);
            java.awt.FontMetrics fm = getFontMetrics(f);
            String t = getText() == null ? "" : getText();
            int w = fm.stringWidth(t) + 24;
            int h = fm.getHeight() + 12;
            return new Dimension(w, h);
        }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            if (isSelected()) {
                g2.setColor(Theme.SEL_BG);
                g2.fillRoundRect(1, 1, w - 2, h - 2, 6, 6);
                g2.setColor(Theme.ACCENT);
                g2.drawRoundRect(1, 1, w - 3, h - 3, 6, 6);
            } else if (hover) {
                g2.setColor(Theme.SEL_BG);
                g2.fillRoundRect(1, 1, w - 2, h - 2, 6, 6);
            }
            String t = getText() == null ? "" : getText();
            g2.setFont(Theme.ui(14));
            g2.setColor(!isEnabled() ? Theme.FG_DIM : (accent || isSelected() ? Theme.ACCENT : (hover ? Theme.TITLE : Theme.FG)));
            java.awt.FontMetrics fm = g2.getFontMetrics();
            int tx = (w - fm.stringWidth(t)) / 2;
            int ty = (h - fm.getHeight()) / 2 + fm.getAscent();
            g2.drawString(t, tx, ty);
            g2.dispose();
        }
    }

    static Btn btn(String text, Runnable onClick) {
        Btn b = new Btn(text);
        b.addActionListener(e -> { if (onClick != null) onClick.run(); });
        return b;
    }

    static Btn accentBtn(String text, Runnable onClick) {
        Btn b = btn(text, onClick);
        b.setAccent(true);
        return b;
    }

    static JLabel label(String text, Color color, Font font) {
        JLabel l = new JLabel(text);
        l.setForeground(color);
        l.setFont(font);
        l.setOpaque(false);
        return l;
    }

    static JTextField field(String placeholder, int cols) {
        JTextField f = new JTextField(cols);
        bg(f, "panel");
        fg(f, "title");
        f.setCaretColor(Theme.ACCENT);
        f.setSelectionColor(Theme.ACCENT);
        f.setSelectedTextColor(Theme.BG);
        f.setFont(Theme.ui(15));
        f.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER),
                BorderFactory.createEmptyBorder(6, 8, 6, 8)));
        f.putClientProperty("placeholder", placeholder);
        f.setToolTipText(placeholder);
        return f;
    }

    static Border line(Color c) { return BorderFactory.createLineBorder(c); }

    /** 滚动面板：视图若自带内部滚动（如 TerminalList），滚动条由视图自己处理 */
    static JScrollPane scroll(JComponent view) {
        JScrollPane sp = new JScrollPane(view);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.setOpaque(false);
        sp.getViewport().setOpaque(true);
        bg(sp.getViewport(), "bg");
        sp.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_NEVER);
        sp.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        sp.getVerticalScrollBar().setUI(new BasicScrollBarUI() {
            @Override protected void configureScrollBarColors() {
                thumbColor = Theme.BORDER;
                trackColor = Theme.BG;
            }
            @Override protected JButton createDecreaseButton(int o) { return zeroBtn(); }
            @Override protected JButton createIncreaseButton(int o) { return zeroBtn(); }
            @Override protected Dimension getMinimumThumbSize() { return new Dimension(6, 24); }
            @Override protected void paintTrack(Graphics g, JComponent c, java.awt.Rectangle r) {
                g.setColor(Theme.BG);
                g.fillRect(r.x, r.y, r.width, r.height);
            }
            @Override protected void paintThumb(Graphics g, JComponent c, java.awt.Rectangle r) {
                if (r.isEmpty()) return;
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(Theme.BORDER);
                g2.fillRoundRect(r.x + 2, r.y + 2, Math.max(2, r.width - 4), r.height - 4, 4, 4);
                g2.dispose();
            }
            private JButton zeroBtn() {
                JButton b = new JButton();
                b.setPreferredSize(new Dimension(0, 0));
                b.setMinimumSize(new Dimension(0, 0));
                b.setMaximumSize(new Dimension(0, 0));
                return b;
            }
        });
        sp.getVerticalScrollBar().setPreferredSize(new Dimension(10, 10));
        sp.getVerticalScrollBar().setOpaque(false);
        sp.getVerticalScrollBar().setUnitIncrement(40);
        return sp;
    }

    /** 让滚轮每次滚动更多像素 */
    static void wheelSpeed(JScrollPane sp, int px) {
        sp.addMouseWheelListener((MouseWheelEvent e) -> {
            JScrollBar bar = sp.getVerticalScrollBar();
            bar.setValue(bar.getValue() + e.getWheelRotation() * px);
        });
    }

    static JPanel row(java.awt.LayoutManager lm) {
        JPanel p = new JPanel(lm);
        p.setOpaque(false);
        return p;
    }

    static JPanel pad(int top, int left, int bottom, int right) {
        JPanel p = new JPanel(new java.awt.BorderLayout());
        p.setOpaque(false);
        p.setBorder(BorderFactory.createEmptyBorder(top, left, bottom, right));
        return p;
    }
}
