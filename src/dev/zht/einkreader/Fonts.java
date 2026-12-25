package dev.zht.einkreader;

import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** 字体管理：自动挑选同时支持中文与 ASCII 的字体；支持从本地导入 .ttf/.otf/.ttc */
final class Fonts {
    private static final Map<String, Font> REGISTERED = new LinkedHashMap<>();
    private static final Map<String, String> ALIAS = new LinkedHashMap<>(); // 用户可见名 -> Java font family 名
    private static String defaultReaderFamily = Font.MONOSPACED;
    private static String defaultUiFamily = Font.MONOSPACED;
    private static boolean inited;

    private Fonts() {}

    static synchronized void init() {
        if (inited) return;
        inited = true;

        // 1) 配置目录已导入字体
        File dir = Store.fontsDir();
        if (dir.isDirectory()) {
            File[] fs = dir.listFiles();
            if (fs != null) {
                for (File f : fs) {
                    String n = f.getName().toLowerCase(Locale.ROOT);
                    if (!(n.endsWith(".ttf") || n.endsWith(".otf") || n.endsWith(".ttc"))) continue;
                    try {
                        Font font = Font.createFont(Font.TRUETYPE_FONT, f);
                        if (font.canDisplay('中')) REGISTERED.put(font.getFontName(), font);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }

        // 2) 默认阅读/界面字体：优先本机等宽中文（要求同时能显示中文与数字/ASCII）
        String[] prefer = {
                "WenQuanYi Micro Hei Mono", "文泉驿等宽微米黑", "文泉驛等寬微米黑",
                "Noto Sans Mono CJK SC", "Noto Sans Mono CJK JP",
                "WenQuanYi Micro Hei", "文泉驿微米黑",
                "Noto Sans CJK SC", "Source Han Sans SC", "思源黑体",
                "Noto Sans CJK JP", "Droid Sans Fallback",
                Font.MONOSPACED, Font.SANS_SERIF
        };
        for (String name : prefer) {
            Font f = tryFont(name);
            if (f != null && okGlyphs(f)) {
                defaultReaderFamily = name;
                break;
            }
        }
        if (defaultReaderFamily == null) defaultReaderFamily = Font.MONOSPACED;
        // 界面字体：同样要求中文+ASCII 等宽，退回逻辑 Monospaced
        defaultUiFamily = defaultReaderFamily;
        for (String name : prefer) {
            Font f = tryFont(name);
            if (f != null && okGlyphs(f)) { defaultUiFamily = name; break; }
        }
    }

    /** 关键：new Font(名字) 能解析（含系统别名），并且同时能画中文和数字才算好字体 */
    private static boolean okGlyphs(Font f) {
        try {
            return f.canDisplay('中') && f.canDisplay('永') && f.canDisplay('1') && f.canDisplay('A')
                    && f.canDisplay('/');
        } catch (Throwable t) {
            return false;
        }
    }

    private static Font tryFont(String name) {
        if (name == null || name.isEmpty()) return null;
        try {
            if (name.equals(Font.MONOSPACED) || name.equals(Font.SANS_SERIF)
                    || name.equals(Font.SERIF) || name.equals(Font.DIALOG)) {
                return new Font(name, Font.PLAIN, 14);
            }
            Font f = new Font(name, Font.PLAIN, 14);
            // 名字不存在时 Java 会返回 Dialog，必须检查
            String fam = f.getFamily();
            String fn = f.getFontName();
            if (fam != null && (fam.equalsIgnoreCase(name) || fn.equalsIgnoreCase(name)
                    || name.equals("文泉驿等宽微米黑") && fn.contains("Mono"))) {
                return f;
            }
            // 中文显示名（本机 locale）匹配
            if (fn != null && (fn.contains(name) || name.contains(fn))) return f;
        } catch (Throwable ignored) {
        }
        return null;
    }

    static synchronized List<String> choices() {
        init();
        Set<String> names = new LinkedHashSet<>();
        names.add(defaultReaderFamily);
        // 本机可用的中文字体（按 Java 显示名，过滤不能画中文的）
        try {
            String[] fams = GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames();
            List<String> cjk = new ArrayList<>();
            for (String fam : fams) {
                Font f = tryFont(fam);
                if (f != null && f.canDisplay('中') && f.canDisplay('1')) cjk.add(fam);
            }
            cjk.sort(Comparator.comparing(String::toLowerCase));
            names.addAll(cjk);
        } catch (Throwable ignored) {
        }
        names.addAll(REGISTERED.keySet());
        return new ArrayList<>(names);
    }

    static synchronized String defaultReaderFamily() {
        init();
        return defaultReaderFamily;
    }

    static synchronized String defaultUiFamily() {
        init();
        return defaultUiFamily;
    }

    static synchronized String label(String key) {
        init();
        if (key == null || key.isEmpty()) return defaultReaderFamily + "（默认）";
        return key;
    }

    static synchronized Font uiFont(int style, int size) {
        init();
        Font base = resolve(defaultUiFamily);
        if (base == null) base = new Font(Font.MONOSPACED, style, size);
        return base.deriveFont(style, (float) size);
    }

    static synchronized Font readerFont(String key, int style, int size) {
        init();
        String fam = (key == null || key.isEmpty()) ? defaultReaderFamily : key;
        Font base = resolve(fam);
        if (base == null) base = resolve(defaultReaderFamily);
        if (base == null) base = new Font(Font.MONOSPACED, style, size);
        return base.deriveFont(style, (float) size);
    }

    private static Font resolve(String fam) {
        if (fam == null) return null;
        if (REGISTERED.containsKey(fam)) return REGISTERED.get(fam);
        Font f = tryFont(fam);
        if (f != null) return f;
        // 已导入字体用名字匹配
        String alias = ALIAS.get(fam);
        if (alias != null && REGISTERED.containsKey(alias)) return REGISTERED.get(alias);
        // 最后兜底：逻辑等宽字体（自带中英文字形回退）
        return new Font(Font.MONOSPACED, Font.PLAIN, 14);
    }

    /** 导入字体文件：复制到配置目录并注册，返回字体名 */
    static synchronized String importFont(File src) throws Exception {
        init();
        if (src == null || !src.isFile()) throw new Exception("文件不存在");
        String lower = src.getName().toLowerCase(Locale.ROOT);
        if (!(lower.endsWith(".ttf") || lower.endsWith(".otf") || lower.endsWith(".ttc"))) {
            throw new Exception("仅支持 .ttf / .otf / .ttc");
        }
        if (src.length() > 64L * 1024 * 1024) throw new Exception("字体文件过大");
        File dir = Store.fontsDir();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new Exception("无法创建字体目录");
        String safeName = src.getName().replaceAll("[\\\\/:*?\"<>|]", "_");
        File dst = new File(dir, safeName);
        if (!dst.getAbsolutePath().equals(src.getAbsolutePath())) {
            try (FileInputStream in = new FileInputStream(src);
                 java.io.FileOutputStream out = new java.io.FileOutputStream(dst)) {
                byte[] buf = new byte[65536];
                int r;
                while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            }
        }
        Font font;
        try {
            font = Font.createFont(Font.TRUETYPE_FONT, dst);
        } catch (FontFormatException e) {
            throw new Exception("无法解析字体文件");
        }
        String name = font.getFontName();
        REGISTERED.put(name, font);
        ALIAS.put(name, name);
        return name;
    }
}
