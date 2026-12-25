package dev.zht.einkreader;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/** 终端风浮层（玻璃面板）：暗化底层，居中卡片，ESC/点击遮罩关闭 */
final class Overlay extends JPanel {
    interface Host {
        void overlayClosed();
    }

    private final JPanel card = new JPanel(new BorderLayout());
    private final JPanel body = new JPanel(new BorderLayout());
    private final JLabel titleLabel = new JLabel();
    private final JLabel hintLabel = new JLabel();
    private final JPanel header = new JPanel(new BorderLayout());
    private Runnable onClose;
    private Host host;
    private boolean active;

    Overlay() {
        super(null);
        setOpaque(false);
        setVisible(false);
        card.setBackground(Theme.BG);
        card.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        titleLabel.setFont(Theme.uiBold(17));
        titleLabel.setForeground(Theme.ACCENT);
        titleLabel.setBorder(BorderFactory.createEmptyBorder(8, 14, 2, 10));
        hintLabel.setFont(Theme.ui(13));
        hintLabel.setForeground(Theme.FG_DIM);
        hintLabel.setBorder(BorderFactory.createEmptyBorder(0, 14, 8, 10));
        JPanel titleRow = new JPanel(new BorderLayout());
        titleRow.setBackground(Theme.PANEL);
        titleRow.add(titleLabel, BorderLayout.WEST);
        JPanel closeRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        closeRow.setBackground(Theme.PANEL);
        closeRow.add(Ui.btn("关闭 ESC", new Runnable() {
            @Override public void run() { close(); }
        }));
        titleRow.add(closeRow, BorderLayout.EAST);
        header.setLayout(new BorderLayout());
        header.setOpaque(false);
        header.add(titleRow, BorderLayout.NORTH);
        header.add(hintLabel, BorderLayout.SOUTH);
        JPanel line = new JPanel();
        line.setBackground(Theme.BORDER);
        line.setPreferredSize(new Dimension(1, 1));
        header.add(line, BorderLayout.CENTER);

        body.setBackground(Theme.BG);
        card.add(header, BorderLayout.NORTH);
        card.add(body, BorderLayout.CENTER);
        add(card);

        addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (!card.getBounds().contains(e.getPoint())) close();
            }
        });
    }

    void setHost(Host h) { host = h; }

    @Override public void doLayout() {
        int w = getWidth(), h = getHeight();
        int cw = Math.min(Math.max(420, (int) (w * 0.78)), 1000);
        int ch = Math.min(Math.max(280, (int) (h * 0.86)), 900);
        card.setBounds((w - cw) / 2, (h - ch) / 2, cw, ch);
    }

    boolean isActive() { return active; }

    void show(String title, String hint, JComponent content, Runnable onClose) {
        this.onClose = onClose;
        this.active = true;
        titleLabel.setText(title == null ? "" : title);
        hintLabel.setText(hint == null ? "" : hint);
        body.removeAll();
        body.add(content, BorderLayout.CENTER);
        setVisible(true);
        revalidate();
        repaint();
        SwingUtilities.invokeLater(() -> {
            requestFocusInWindow();
            body.revalidate();
            repaint();
        });
    }

    void updateHint(String hint) { hintLabel.setText(hint == null ? "" : hint); }

    void close() {
        if (!active) return;
        active = false;
        setVisible(false);
        body.removeAll();
        Runnable cb = onClose;
        onClose = null;
        if (cb != null) cb.run();
        if (host != null) host.overlayClosed();
    }

    @Override protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setColor(new Color(0, 0, 0, 170));
        g2.fillRect(0, 0, getWidth(), getHeight());
        g2.dispose();
    }
}
