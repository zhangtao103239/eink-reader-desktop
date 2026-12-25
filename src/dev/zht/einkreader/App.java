package dev.zht.einkreader;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.Color;

/** 桌面端入口：墨水阅读 */
public final class App {
    private App() {}

    public static void main(String[] args) {
        // 统一深色默认值，避免系统 LookAndFeel 覆盖自绘组件
        try {
            UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
        } catch (Throwable ignored) {
        }
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        // 支持 --books <dir> 指定书库目录
        for (int i = 0; i < args.length; i++) {
            if ("--books".equals(args[i]) && i + 1 < args.length) {
                Store.init();
                Store.setBooksDir(args[i]);
            }
        }
        SwingUtilities.invokeLater(new Runnable() {
            @Override public void run() {
                Store.init();
                Theme.apply(Store.darkTheme());
                ShelfStore.init();
                // 启动时合并 progress.json（与安卓端同文件）
                SyncStore.importFromFile();
                MainFrame f = new MainFrame();
                f.setVisible(true);
            }
        });
    }
}
