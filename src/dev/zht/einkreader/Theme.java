package dev.zht.einkreader;

import java.awt.Color;
import java.awt.Font;

/** 终端风深色主题：统一配色（阅读页可切纸张浅色主题） */
final class Theme {
    // 深色（默认，终端风）
    static final Color BG = new Color(0x0b0f14);
    static final Color PANEL = new Color(0x11161d);
    static final Color BORDER = new Color(0x263040);
    static final Color FG = new Color(0xc9d1d9);
    static final Color FG_DIM = new Color(0x7d8590);
    static final Color TITLE = new Color(0xe6edf3);
    static final Color ACCENT = new Color(0x39c5cf);
    static final Color GREEN = new Color(0x7ee787);
    static final Color YELLOW = new Color(0xd29922);
    static final Color RED = new Color(0xf85149);
    static final Color SEL_BG = new Color(0x18212b);

    // 浅色（纸张，可选阅读主题）
    static final Color PAPER_BG = new Color(0xffffff);
    static final Color PAPER_FG = new Color(0x101010);
    static final Color PAPER_DIM = new Color(0x666666);
    static final Color PAPER_BORDER = new Color(0xd0d0d0);
    static final Color PAPER_SEL = new Color(0xeeeeee);

    private Theme() {}

    static Color bg(boolean dark) { return dark ? BG : PAPER_BG; }
    static Color fg(boolean dark) { return dark ? FG : PAPER_FG; }
    static Color dim(boolean dark) { return dark ? FG_DIM : PAPER_DIM; }
    static Color border(boolean dark) { return dark ? BORDER : PAPER_BORDER; }
    static Color sel(boolean dark) { return dark ? SEL_BG : PAPER_SEL; }
    static Color accent(boolean dark) { return dark ? ACCENT : new Color(0x0969da); }
    static Color title(boolean dark) { return dark ? TITLE : new Color(0x000000); }

    static Font ui(int size) { return Fonts.uiFont(Font.PLAIN, size); }
    static Font uiBold(int size) { return Fonts.uiFont(Font.BOLD, size); }

    /** 阅读字体（按当前设置） */
    static Font reader(boolean bold) {
        return Fonts.readerFont(Store.fontKey(), bold ? Font.BOLD : Font.PLAIN, Store.fontSize());
    }
}
