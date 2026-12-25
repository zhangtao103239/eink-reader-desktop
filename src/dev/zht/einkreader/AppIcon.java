package dev.zht.einkreader;

import javax.imageio.ImageIO;
import javax.swing.JFrame;
import java.awt.Image;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** 窗口图标：从 jar 内资源加载（icon-256/64/48.png） */
final class AppIcon {
    private static List<Image> cache;

    private AppIcon() {}

    static synchronized List<Image> images() {
        if (cache != null) return cache;
        List<Image> out = new ArrayList<>();
        for (String name : new String[]{"/icon-256.png", "/icon-64.png", "/icon-48.png"}) {
            try (InputStream in = AppIcon.class.getResourceAsStream(name)) {
                if (in != null) {
                    Image img = ImageIO.read(in);
                    if (img != null) out.add(img);
                }
            } catch (Throwable ignored) {
            }
        }
        // 兜底：从安装目录的图标主题读
        if (out.isEmpty()) {
            try {
                java.io.File f = new java.io.File(System.getProperty("user.home", "."),
                        ".local/share/icons/hicolor/256x256/apps/eink-reader.png");
                if (f.isFile()) {
                    Image img = ImageIO.read(f);
                    if (img != null) out.add(img);
                }
            } catch (Throwable ignored) {
            }
        }
        cache = out;
        return out;
    }

    static void apply(JFrame frame) {
        List<Image> imgs = images();
        if (!imgs.isEmpty()) frame.setIconImages(imgs);
    }
}
