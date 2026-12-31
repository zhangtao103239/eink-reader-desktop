package dev.zht.einkreader;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/** 终端风设置/同步/字体浮层内容 */
final class SettingsPanel {
    interface Callback {
        void changed();
        void themeChanged();
        void refreshShelf();
    }

    private SettingsPanel() {}

    private static JLabel dim(String text, int size) {
        JLabel l = new JLabel(text);
        l.setFont(Theme.ui(size));
        Ui.fg(l, "dim");
        l.setAlignmentX(JComponent.LEFT_ALIGNMENT);
        return l;
    }

    private static JLabel strong(String text, int size) {
        JLabel l = new JLabel(text);
        l.setFont(Theme.uiBold(size));
        Ui.fg(l, "title");
        l.setAlignmentX(JComponent.LEFT_ALIGNMENT);
        return l;
    }

    private static JPanel rowPanel(JComponent... comps) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        Ui.bg(p, "bg");
        p.setAlignmentX(JComponent.LEFT_ALIGNMENT);
        for (JComponent c : comps) p.add(c);
        return p;
    }

    private static JPanel stepper(String label, IntSupplier get, IntConsumer set, int min, int max, int step,
                                  Callback cb, String suffix) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        Ui.bg(p, "bg");
        p.setAlignmentX(JComponent.LEFT_ALIGNMENT);
        JLabel lab = new JLabel(label);
        lab.setFont(Theme.ui(15));
        Ui.fg(lab, "fg");
        lab.setPreferredSize(new Dimension(190, 26));
        p.add(lab);
        final JLabel val = new JLabel(fmt(get.getAsInt(), suffix));
        val.setFont(Theme.ui(15));
        Ui.fg(val, "accent");
        val.setPreferredSize(new Dimension(110, 26));
        p.add(val);
        p.add(Ui.btn("−", new Runnable() {
            @Override public void run() {
                int nv = Math.max(min, get.getAsInt() - step);
                set.accept(nv);
                val.setText(fmt(nv, suffix));
                cb.changed();
            }
        }));
        p.add(Ui.btn("+", new Runnable() {
            @Override public void run() {
                int nv = Math.min(max, get.getAsInt() + step);
                set.accept(nv);
                val.setText(fmt(nv, suffix));
                cb.changed();
            }
        }));
        return p;
    }

    private static String fmt(int v, String suffix) { return v + (suffix == null ? "" : suffix); }

    private static String maskKey(String k) {
        if (k == null) return "";
        String t = k.trim();
        if (t.length() <= 8) return "****";
        return t.substring(0, 4) + "…" + t.substring(t.length() - 4);
    }

    private static JPanel stepperFloat(String label, Supplier<Float> get, java.util.function.Consumer<Float> set,
                                       float min, float max, float step, Callback cb) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        Ui.bg(p, "bg");
        p.setAlignmentX(JComponent.LEFT_ALIGNMENT);
        JLabel lab = new JLabel(label);
        lab.setFont(Theme.ui(15));
        Ui.fg(lab, "fg");
        lab.setPreferredSize(new Dimension(190, 26));
        p.add(lab);
        final JLabel val = new JLabel(String.format(Locale.US, "%.2f", get.get()));
        val.setFont(Theme.ui(15));
        Ui.fg(val, "accent");
        val.setPreferredSize(new Dimension(110, 26));
        p.add(val);
        p.add(Ui.btn("−", new Runnable() {
            @Override public void run() {
                float nv = Math.max(min, Math.round((get.get() - step) * 100) / 100f);
                set.accept(nv);
                val.setText(String.format(Locale.US, "%.2f", nv));
                cb.changed();
            }
        }));
        p.add(Ui.btn("+", new Runnable() {
            @Override public void run() {
                float nv = Math.min(max, Math.round((get.get() + step) * 100) / 100f);
                set.accept(nv);
                val.setText(String.format(Locale.US, "%.2f", nv));
                cb.changed();
            }
        }));
        return p;
    }

    private static JPanel toggle(String label, Supplier<Boolean> get, java.util.function.Consumer<Boolean> set,
                                 Callback cb, String onText, String offText) {
        return toggle(label, get, set, cb, onText, offText, false);
    }

    private static JPanel toggle(String label, Supplier<Boolean> get, java.util.function.Consumer<Boolean> set,
                                 Callback cb, String onText, String offText, boolean isThemeToggle) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
        Ui.bg(p, "bg");
        p.setAlignmentX(JComponent.LEFT_ALIGNMENT);
        JLabel lab = new JLabel(label);
        lab.setFont(Theme.ui(15));
        Ui.fg(lab, "fg");
        lab.setPreferredSize(new Dimension(300, 26));
        p.add(lab);
        final Ui.Btn btn = new Ui.Btn("");
        btn.setText(get.get() ? onText : offText);
        Ui.fg(btn, get.get() ? "green" : "yellow");
        btn.addActionListener(e -> {
            set.accept(!get.get());
            btn.setText(get.get() ? onText : offText);
            Ui.fg(btn, get.get() ? "green" : "yellow");
            if (isThemeToggle) Theme.apply(get.get());
            cb.changed();
            if (isThemeToggle) cb.themeChanged();
        });
        p.add(btn);
        return p;
    }

    private static JScrollPane wrap(JPanel body) {
        Ui.bg(body, "bg");
        JScrollPane sp = new JScrollPane(body);
        sp.setBorder(BorderFactory.createEmptyBorder());
        Ui.bg(sp.getViewport(), "bg");
        sp.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        // 宽度跟随视口：包一层 Scrollable 面板
        sp.setViewportView(new WidthTrackPanel(body));
        sp.getVerticalScrollBar().setUnitIncrement(48);
        sp.getVerticalScrollBar().setBlockIncrement(300);
        Ui.wheelSpeed(sp, 48);
        bindScrollKeys(sp);
        return sp;
    }

    /** 方向键 / PgUp / PgDn / Home / End 滚动浮层内容 */
    private static void bindScrollKeys(final JScrollPane sp) {
        javax.swing.InputMap im = sp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        javax.swing.ActionMap am = sp.getActionMap();
        bindScrollKey(sp, im, am, KeyEvent.VK_UP, "sk-up", -48);
        bindScrollKey(sp, im, am, KeyEvent.VK_DOWN, "sk-down", 48);
        bindScrollKey(sp, im, am, KeyEvent.VK_K, "sk-k", -48);
        bindScrollKey(sp, im, am, KeyEvent.VK_J, "sk-j", 48);
        bindScrollKey(sp, im, am, KeyEvent.VK_PAGE_UP, "sk-pgup", -300);
        bindScrollKey(sp, im, am, KeyEvent.VK_PAGE_DOWN, "sk-pgdn", 300);
        bindScrollKey(sp, im, am, KeyEvent.VK_HOME, "sk-home", Integer.MIN_VALUE);
        bindScrollKey(sp, im, am, KeyEvent.VK_END, "sk-end", Integer.MAX_VALUE);
    }

    private static void bindScrollKey(final JScrollPane sp, javax.swing.InputMap im,
                                      javax.swing.ActionMap am, int key, String name, final int delta) {
        im.put(javax.swing.KeyStroke.getKeyStroke(key, 0), name);
        am.put(name, new javax.swing.AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent e) {
                javax.swing.JScrollBar bar = sp.getVerticalScrollBar();
                if (delta == Integer.MIN_VALUE) bar.setValue(bar.getMinimum());
                else if (delta == Integer.MAX_VALUE) bar.setValue(bar.getMaximum());
                else bar.setValue(bar.getValue() + delta);
            }
        });
    }

    /** 让内容宽度始终等于滚动视口宽度（避免横向滚动） */
    private static final class WidthTrackPanel extends JPanel implements javax.swing.Scrollable {
        WidthTrackPanel(JComponent inner) {
            super(new BorderLayout());
            Ui.bg(this, "bg");
            add(inner, BorderLayout.CENTER);
        }
        @Override public Dimension getPreferredScrollableViewportSize() { return new Dimension(600, 400); }
        @Override public int getScrollableUnitIncrement(java.awt.Rectangle r, int o, int d) { return 48; }
        @Override public int getScrollableBlockIncrement(java.awt.Rectangle r, int o, int d) { return 300; }
        @Override public boolean getScrollableTracksViewportWidth() { return true; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    // ---------------- 阅读设置 ----------------

    static JComponent buildSettings(final Callback cb, final Overlay overlay) {
        JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        Ui.bg(body, "bg");
        body.setBorder(BorderFactory.createEmptyBorder(14, 16, 20, 16));

        body.add(strong("阅读排版", 15));
        body.add(Box.createVerticalStrut(4));
        body.add(stepper("字号", Store::fontSize, Store::setFontSize, 10, 48, 1, cb, " px"));
        body.add(stepperFloat("行距", Store::lineSpacing, Store::setLineSpacing, 1.0f, 2.6f, 0.05f, cb));
        body.add(stepper("字重（≥50 加粗）", Store::weight, Store::setWeight, 0, 100, 10, cb, ""));
        body.add(stepper("左边距", Store::marginLeft, Store::setMarginLeft, 0, 300, 4, cb, " px"));
        body.add(stepper("右边距", Store::marginRight, Store::setMarginRight, 0, 300, 4, cb, " px"));
        body.add(stepper("上边距", Store::marginTop, Store::setMarginTop, 0, 300, 4, cb, " px"));
        body.add(stepper("下边距", Store::marginBottom, Store::setMarginBottom, 0, 300, 4, cb, " px"));
        body.add(Box.createVerticalStrut(8));
        body.add(toggle("段首缩进两格", Store::indent, Store::setIndent, cb, "开", "关"));
        body.add(toggle("深色主题（终端风）/ 浅色主题（白底）", Store::darkTheme, Store::setDarkTheme, cb, "深色", "浅色", true));
        body.add(toggle("左右点击都翻下一页", Store::tapBothNext, Store::setTapBothNext, cb, "开", "关"));
        body.add(toggle("左右滑动都翻下一页", Store::swipeBothNext, Store::setSwipeBothNext, cb, "开", "关"));
        body.add(toggle("页面显示模型标注上角标（A）", Store::annotVisible, Store::setAnnotVisible, cb, "开", "关"));

        body.add(Box.createVerticalStrut(12));
        body.add(strong("字体", 15));
        final JLabel fontCur = dim("当前阅读字体：" + Fonts.label(Store.fontKey()), 14);
        body.add(fontCur);
        body.add(Box.createVerticalStrut(4));
        JPanel frow = rowPanel(
                Ui.btn("选择字体…", new Runnable() {
                    @Override public void run() { showFontPicker(cb, overlay, fontCur); }
                }),
                Ui.btn("导入字体文件…", new Runnable() {
                    @Override public void run() { importFont(cb, overlay, fontCur); }
                }),
                Ui.btn("恢复默认字体", new Runnable() {
                    @Override public void run() {
                        Store.setFontKey("");
                        fontCur.setText("当前阅读字体：" + Fonts.label(Store.fontKey()));
                        cb.changed();
                    }
                })
        );
        body.add(frow);

        body.add(Box.createVerticalStrut(14));
        body.add(strong("听书（MiMo TTS）", 15));
        body.add(dim("MiMo：白桦(旁白)/冰糖(女声)/苏打(男声)", 13));
        body.add(Box.createVerticalStrut(4));
        final JLabel ttsKeyLabel = dim("MiMo API Key：" + (Store.ttsKey().isEmpty() ? "未填写" : maskKey(Store.ttsKey())), 14);
        body.add(ttsKeyLabel);
        body.add(rowPanel(
                Ui.btn("填写 MiMo Key…", new Runnable() {
                    @Override public void run() {
                        promptText(overlay, "听书 API Key", "MiMo TTS API Key（仅保存在本机 settings.json）",
                                Store.ttsKey(), "保存", new java.util.function.Consumer<String>() {
                                    @Override public void accept(String v) {
                                        Store.setTtsKey(v);
                                        ttsKeyLabel.setText("MiMo API Key：" + (Store.ttsKey().isEmpty() ? "未填写" : maskKey(Store.ttsKey())));
                                    }
                                });
                    }
                }),
                Ui.btn("清空 MiMo Key", new Runnable() {
                    @Override public void run() {
                        Store.setTtsKey("");
                        ttsKeyLabel.setText("MiMo API Key：未填写");
                    }
                })
        ));
        body.add(toggle("读完整章自动翻下一章续播", Store::ttsAutoNext, Store::setTtsAutoNext, cb, "开", "关"));
        body.add(toggle("听书时使用表演标签（情感/语速/强弱）", Store::ttsStyleTags, Store::setTtsStyleTags, cb, "开", "关"));
        body.add(toggle("听书时播放背景音乐（天空之城）", Store::bgmOn, v -> {
            Store.setBgmOn(v);
            BgmPlayer.onSettingChanged(v);
        }, cb, "开", "关"));

        body.add(Box.createVerticalStrut(14));
        body.add(strong("同步（与安卓端同协议）", 15));
        JPanel syncBox = new JPanel(new BorderLayout());
        Ui.bg(syncBox, "bg");
        syncBox.setAlignmentX(JComponent.LEFT_ALIGNMENT);
        syncBox.add(SyncControls.create(new SyncControls.Host() {
            @Override public void refreshShelf() { cb.refreshShelf(); }
            @Override public void showOverlay(String title, String hint, JComponent content, Runnable onClose) {
                overlay.show(title, hint, content, onClose);
            }
        }), BorderLayout.CENTER);
        body.add(syncBox);

        JScrollPane sp = wrap(body);
        SwingUtilities.invokeLater(() -> sp.getVerticalScrollBar().setValue(0));
        return sp;
    }

    // ---------------- 字体选择器 ----------------

    private static void showFontPicker(final Callback cb, final Overlay overlay, final JLabel fontCur) {
        final List<String> choices = Fonts.choices();
        final JPanel body = new JPanel();
        body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
        Ui.bg(body, "bg");
        body.setBorder(BorderFactory.createEmptyBorder(10, 12, 16, 12));
        final String current = Store.fontKey();
        for (int i = 0; i < choices.size(); i++) {
            final String fam = choices.get(i);
            boolean sel = (fam.equals(current) || (current.isEmpty() && fam.equals(Fonts.defaultReaderFamily())));
            final FontRow row = new FontRow((sel ? "● " : "○ ") + fam, fam);
            row.setSelectedRow(sel);
            row.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                    String key = fam.equals(Fonts.defaultReaderFamily()) ? "" : fam;
                    Store.setFontKey(key);
                    fontCur.setText("当前阅读字体：" + Fonts.label(Store.fontKey()));
                    cb.changed();
                    overlay.close();
                }
            });
            body.add(row);
        }
        JScrollPane sp = wrap(body);
        overlay.show("选择字体", "点击字体项选用 · 每条直接预览中文", sp, null);
    }

    /** 一行字体预览（自定义绘制） */
    private static final class FontRow extends JComponent {
        private final String label;
        private final String family;
        private boolean selected;

        FontRow(String label, String family) {
            this.label = label;
            this.family = family;
            setPreferredSize(new Dimension(600, 62));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 62));
            setAlignmentX(JComponent.LEFT_ALIGNMENT);
            setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        }

        void setSelectedRow(boolean b) { selected = b; }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int w = getWidth(), h = getHeight();
            g2.setColor(selected ? Theme.SEL_BG : Theme.BG);
            g2.fillRect(0, 0, w, h);
            if (selected) {
                g2.setColor(Theme.ACCENT);
                g2.fillRect(0, 0, 3, h);
            }
            g2.setFont(Theme.ui(13));
            g2.setColor(Theme.FG_DIM);
            g2.drawString(Chrome.ellipsize(label, g2.getFontMetrics(), w - 24), 14, 20);
            java.awt.Font preview = Fonts.readerFont(family.equals(Fonts.defaultReaderFamily()) ? "" : family,
                    java.awt.Font.PLAIN, 20);
            g2.setFont(preview);
            g2.setColor(Theme.FG);
            g2.drawString(Chrome.ellipsize("永字八法 中文阅读 天地玄黄 123", g2.getFontMetrics(), w - 28), 14, 46);
            g2.setColor(Theme.BORDER);
            g2.drawLine(14, h - 1, w - 14, h - 1);
            g2.dispose();
        }
    }

    private static void importFont(final Callback cb, final Overlay overlay, final JLabel fontCur) {
        javax.swing.JFileChooser fc = new javax.swing.JFileChooser();
        fc.setDialogTitle("选择字体文件（.ttf / .otf / .ttc）");
        fc.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("字体文件", "ttf", "otf", "ttc"));
        if (fc.showOpenDialog(overlay) != javax.swing.JFileChooser.APPROVE_OPTION) return;
        File f = fc.getSelectedFile();
        if (f == null) return;
        try {
            String name = Fonts.importFont(f);
            Store.setFontKey(name);
            fontCur.setText("当前阅读字体：" + Fonts.label(Store.fontKey()));
            cb.changed();
            JPanel okp = new JPanel(new BorderLayout());
            Ui.bg(okp, "bg");
            okp.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
            okp.add(Ui.label("字体已导入并设为阅读字体：" + name, Theme.GREEN, Theme.ui(15)), BorderLayout.CENTER);
            overlay.show("字体已导入", "已选用：" + name, okp, null);
        } catch (Throwable t) {
            javax.swing.JOptionPane.showMessageDialog(overlay, "字体导入失败：" + t.getMessage());
        }
    }

    // ---------------- 文本输入浮层 ----------------

    static void promptText(final Overlay overlay, final String title, final String hint, final String initial,
                           final String okLabel, final java.util.function.Consumer<String> onOk) {
        final JPanel p = new JPanel(new BorderLayout(0, 10));
        Ui.bg(p, "bg");
        p.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        if (hint != null && !hint.isEmpty()) {
            JLabel hl = new JLabel(hint);
            hl.setFont(Theme.ui(14));
            Ui.fg(hl, "dim");
            p.add(hl, BorderLayout.NORTH);
        }
        final JTextField tf = Ui.field("", 24);
        tf.setText(initial == null ? "" : initial);
        tf.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) { tf.selectAll(); }
        });
        p.add(tf, BorderLayout.CENTER);
        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        Ui.bg(btns, "bg");
        btns.add(Ui.btn("取消", new Runnable() {
            @Override public void run() { overlay.close(); }
        }));
        btns.add(Ui.accentBtn(okLabel == null ? "确定" : okLabel, new Runnable() {
            @Override public void run() {
                String v = tf.getText().trim();
                overlay.close();
                if (onOk != null) onOk.accept(v);
            }
        }));
        p.add(btns, BorderLayout.SOUTH);
        tf.addActionListener(e -> {
            String v = tf.getText().trim();
            overlay.close();
            if (onOk != null) onOk.accept(v);
        });
        overlay.show(title, "Enter 确认 · ESC 取消", p, null);
        SwingUtilities.invokeLater(tf::requestFocusInWindow);
    }
}
