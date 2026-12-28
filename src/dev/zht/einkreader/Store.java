package dev.zht.einkreader;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** 通用存储路径 + 阅读设置（settings.json） */
final class Store {
    private static final Map<String, Object> SETTINGS = new LinkedHashMap<>();
    private static boolean loaded;
    private static File configDir;
    private static File defaultBooksDir;

    private Store() {}

    static synchronized void init() {
        if (loaded) return;
        loaded = true;
        String home = System.getProperty("user.home", ".");
        configDir = new File(home, ".config/eink-reader");
        if (!configDir.isDirectory()) configDir.mkdirs();
        defaultBooksDir = new File(home, "Books");
        loadSettings();
        Fonts.init();
    }

    static File configDir() {
        init();
        return configDir;
    }

    static File fontsDir() {
        return new File(configDir(), "fonts");
    }

    static File settingsFile() {
        return new File(configDir(), "settings.json");
    }

    static File shelfFile() {
        return new File(configDir(), "shelf.json");
    }

    /** 书库目录：默认 ~/Books，可在 settings.json 里用 booksDir 覆盖 */
    static File booksDir() {
        init();
        String p = Json.str(SETTINGS, "booksDir", "");
        if (p != null && !p.isEmpty()) {
            File f = new File(p);
            if (f.isDirectory() || f.mkdirs()) return f;
        }
        if (!defaultBooksDir.isDirectory()) defaultBooksDir.mkdirs();
        return defaultBooksDir;
    }

    static File progressFile() {
        return new File(booksDir(), "progress.json");
    }

    /** 修改书库目录（写入 settings.json，并创建目录） */
    static void setBooksDir(String path) {
        init();
        if (path == null) return;
        String p = path.trim();
        if (p.startsWith("~")) p = System.getProperty("user.home", ".") + p.substring(1);
        put("booksDir", p);
        File dir = new File(p);
        if (!dir.isDirectory()) dir.mkdirs();
    }

    private static void loadSettings() {
        SETTINGS.clear();
        try {
            File f = settingsFile();
            if (f.isFile() && f.length() < 4L * 1024 * 1024) {
                Map<String, Object> m = Json.obj(Json.parse(readText(f)));
                if (m != null) SETTINGS.putAll(m);
            }
        } catch (Throwable ignored) {
        }
    }

    static synchronized void saveSettings() {
        try {
            writeTextAtomic(settingsFile(), Json.stringify(SETTINGS));
        } catch (Throwable ignored) {
        }
    }

    private static void put(String k, Object v) {
        SETTINGS.put(k, v);
        saveSettings();
    }

    static String readText(File f) throws Exception {
        if (f.length() > 64L * 1024 * 1024) throw new Exception("文件过大");
        byte[] data = new byte[(int) f.length()];
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            raf.readFully(data);
        }
        return new String(data, StandardCharsets.UTF_8);
    }

    static void writeTextAtomic(File f, String text) throws Exception {
        File parent = f.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new Exception("无法创建目录");
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        File tmp = new File(f.getPath() + ".tmp");
        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(tmp)) {
            fos.write(data);
        }
        if (!tmp.renameTo(f)) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            if (!tmp.renameTo(f)) {
                try (java.io.FileOutputStream fos = new java.io.FileOutputStream(f)) {
                    fos.write(data);
                }
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }

    // ---------------- 阅读设置 ----------------

    static int fontSize() { return Json.i(SETTINGS, "fontSize", 22); }
    static void setFontSize(int v) { put("fontSize", Math.max(10, Math.min(64, v))); }

    static float lineSpacing() { return Json.f(SETTINGS, "lineSpacing", 1.55f); }
    static void setLineSpacing(float v) { put("lineSpacing", Math.max(1.0f, Math.min(2.6f, Math.round(v * 100) / 100f))); }

    static int weight() { return Json.i(SETTINGS, "weight", 0); }
    static void setWeight(int v) { put("weight", Math.max(0, Math.min(100, v))); }

    static int marginLeft() { return Json.i(SETTINGS, "marginLeft", 48); }
    static void setMarginLeft(int v) { put("marginLeft", Math.max(0, Math.min(400, v))); }

    static int marginRight() { return Json.i(SETTINGS, "marginRight", 48); }
    static void setMarginRight(int v) { put("marginRight", Math.max(0, Math.min(400, v))); }

    static int marginTop() { return Json.i(SETTINGS, "marginTop", 44); }
    static void setMarginTop(int v) { put("marginTop", Math.max(0, Math.min(400, v))); }

    static int marginBottom() { return Json.i(SETTINGS, "marginBottom", 28); }
    static void setMarginBottom(int v) { put("marginBottom", Math.max(0, Math.min(400, v))); }

    static boolean indent() { return Json.b(SETTINGS, "indent", true); }
    static void setIndent(boolean v) { put("indent", v); }

    /** 全局主题：true=深色终端风，false=白底浅色（默认，与系统浅色标题栏一致） */
    static boolean darkTheme() { return Json.b(SETTINGS, "darkReader", false); }
    static void setDarkTheme(boolean v) { put("darkReader", v); }

    static String fontKey() { return Json.str(SETTINGS, "fontKey", ""); }
    static void setFontKey(String v) { put("fontKey", v == null ? "" : v); }

    /** 阅读页两侧点击都下一页（默认关：左侧上一页/右侧下一页） */
    static boolean tapBothNext() { return Json.b(SETTINGS, "tapBothNext", false); }
    static void setTapBothNext(boolean v) { put("tapBothNext", v); }

    static boolean swipeBothNext() { return Json.b(SETTINGS, "swipeBothNext", false); }
    static void setSwipeBothNext(boolean v) { put("swipeBothNext", v); }

    /** 书库排序：0 最近阅读 / 1 标题 / 2 大小 / 3 文件时间 */
    static int shelfSort() { return Json.i(SETTINGS, "shelfSort", 0); }
    static void setShelfSort(int v) { put("shelfSort", v); }

    /** 听书：MiMo TTS API Key（用户自行填写，不内置） */
    static String ttsKey() { return Json.str(SETTINGS, "ttsKey", ""); }
    static void setTtsKey(String v) { put("ttsKey", v == null ? "" : v.trim()); }

    /** 听书：DeepSeek TTS API Key（用户自行填写） */
    static String ttsKeyDeepSeek() { return Json.str(SETTINGS, "ttsKeyDeepSeek", ""); }
    static void setTtsKeyDeepSeek(String v) { put("ttsKeyDeepSeek", v == null ? "" : v.trim()); }

    /** 听书提供商：0 MiMo / 1 DeepSeek / 2 混用（旁白 DeepSeek tide，对话 MiMo） */
    static final int TTS_MIMO = 0, TTS_DEEPSEEK = 1, TTS_HYBRID = 2;
    static String[] ttsProviderNames() { return new String[]{"MiMo TTS", "DeepSeek TTS", "MiMo+DeepSeek 混用"}; }
    static int ttsProvider() {
        int p = Json.i(SETTINGS, "ttsProvider", TTS_MIMO);
        return (p < 0 || p > 2) ? TTS_MIMO : p;
    }
    static void setTtsProvider(int v) { put("ttsProvider", Math.max(0, Math.min(2, v))); }

    /** 听书：全章读完自动翻下一章续播 */
    static boolean ttsAutoNext() { return Json.b(SETTINGS, "ttsAutoNext", true); }
    static void setTtsAutoNext(boolean v) { put("ttsAutoNext", v); }
}
