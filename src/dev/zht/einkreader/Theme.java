package dev.zht.einkreader;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;

/** 主题配色：白底（默认，与系统浅色标题栏一致）/ 深色终端风，可全局实时切换 */
final class Theme {
    // 当前生效配色（随主题切换；组件通过 Ui.bg/Ui.fg 打标签，切换时自动刷新）
    static Color BG, PANEL, BORDER, FG, FG_DIM, TITLE, ACCENT, GREEN, YELLOW, RED, SEL_BG;

    // 深色（终端风：稍灰的炭灰色，不刺眼也不纯黑）
    private static final Color D_BG = new Color(0x2b2e34);
    private static final Color D_PANEL = new Color(0x34383f);
    private static final Color D_BORDER = new Color(0x4a505b);
    private static final Color D_FG = new Color(0xd8dce2);
    private static final Color D_FG_DIM = new Color(0x979ea9);
    private static final Color D_TITLE = new Color(0xf0f3f7);
    private static final Color D_ACCENT = new Color(0x5fc9d6);
    private static final Color D_GREEN = new Color(0x86e08f);
    private static final Color D_YELLOW = new Color(0xdcb251);
    private static final Color D_RED = new Color(0xf37a70);
    private static final Color D_SEL_BG = new Color(0x3f4551);

    // 浅色（白底纸张，默认）
    private static final Color L_BG = new Color(0xffffff);
    private static final Color L_PANEL = new Color(0xf3f4f6);
    private static final Color L_BORDER = new Color(0xd0d7de);
    private static final Color L_FG = new Color(0x1f2328);
    private static final Color L_FG_DIM = new Color(0x656d76);
    private static final Color L_TITLE = new Color(0x0a0c10);
    private static final Color L_ACCENT = new Color(0x0969da);
    private static final Color L_GREEN = new Color(0x1a7f37);
    private static final Color L_YELLOW = new Color(0x9a6700);
    private static final Color L_RED = new Color(0xcf222e);
    private static final Color L_SEL_BG = new Color(0xe8edf3);

    private static boolean darkMode;
    private static final List<Runnable> listeners = new ArrayList<>();

    static {
        applyPalette(false);
    }

    private Theme() {}

    /** 切换全局主题并刷新所有窗口 */
    static void apply(boolean dark) {
        darkMode = dark;
        applyPalette(dark);
        for (Window w : Window.getWindows()) {
            refreshTree(w);
            w.repaint();
        }
        for (Runnable r : new ArrayList<>(listeners)) r.run();
    }

    private static void applyPalette(boolean dark) {
        if (dark) {
            BG = D_BG; PANEL = D_PANEL; BORDER = D_BORDER; FG = D_FG; FG_DIM = D_FG_DIM;
            TITLE = D_TITLE; ACCENT = D_ACCENT; GREEN = D_GREEN; YELLOW = D_YELLOW;
            RED = D_RED; SEL_BG = D_SEL_BG;
        } else {
            BG = L_BG; PANEL = L_PANEL; BORDER = L_BORDER; FG = L_FG; FG_DIM = L_FG_DIM;
            TITLE = L_TITLE; ACCENT = L_ACCENT; GREEN = L_GREEN; YELLOW = L_YELLOW;
            RED = L_RED; SEL_BG = L_SEL_BG;
        }
    }

    static boolean isDark() { return darkMode; }

    static void onChange(Runnable r) { listeners.add(r); }

    static Color colorOf(String kind) {
        switch (kind) {
            case "bg": return BG;
            case "panel": return PANEL;
            case "border": return BORDER;
            case "fg": return FG;
            case "dim": return FG_DIM;
            case "title": return TITLE;
            case "accent": return ACCENT;
            case "green": return GREEN;
            case "yellow": return YELLOW;
            case "red": return RED;
            case "sel": return SEL_BG;
            default: return FG;
        }
    }

    static void refreshTree(Component c) {
        if (c instanceof javax.swing.JComponent) {
            javax.swing.JComponent jc = (javax.swing.JComponent) c;
            Object bg = jc.getClientProperty("th.bg");
            if (bg != null) jc.setBackground(colorOf(String.valueOf(bg)));
            Object fg = jc.getClientProperty("th.fg");
            if (fg != null) jc.setForeground(colorOf(String.valueOf(fg)));
        }
        if (c instanceof Container) {
            for (Component ch : ((Container) c).getComponents()) refreshTree(ch);
        }
    }

    // 兼容旧调用：按传入 dark 取对应页面配色
    static Color bg(boolean dark) { return dark ? D_BG : L_BG; }
    static Color fg(boolean dark) { return dark ? D_FG : L_FG; }
    static Color dim(boolean dark) { return dark ? D_FG_DIM : L_FG_DIM; }
    static Color border(boolean dark) { return dark ? D_BORDER : L_BORDER; }
    static Color sel(boolean dark) { return dark ? D_SEL_BG : L_SEL_BG; }
    static Color accent(boolean dark) { return dark ? D_ACCENT : L_ACCENT; }
    static Color title(boolean dark) { return dark ? D_TITLE : L_TITLE; }

    static Font ui(int size) { return Fonts.uiFont(Font.PLAIN, size); }
    static Font uiBold(int size) { return Fonts.uiFont(Font.BOLD, size); }

    /** 阅读字体（按当前设置） */
    static Font reader(boolean bold) {
        return Fonts.readerFont(Store.fontKey(), bold ? Font.BOLD : Font.PLAIN, Store.fontSize());
    }
}
