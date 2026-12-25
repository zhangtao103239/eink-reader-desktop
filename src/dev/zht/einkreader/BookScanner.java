package dev.zht.einkreader;

import java.io.File;
import java.util.Locale;

/** 书籍文件名判定与标题推导（桌面端） */
final class BookScanner {
    private BookScanner() {}

    static boolean isBookName(String n) {
        if (n == null) return false;
        String l = n.toLowerCase(Locale.ROOT);
        return l.endsWith(".txt") || l.endsWith(".epub");
    }

    static String titleOf(String fileName) {
        String t = fileName == null ? "" : fileName;
        String l = t.toLowerCase(Locale.ROOT);
        if (l.endsWith(".txt")) t = t.substring(0, t.length() - 4);
        else if (l.endsWith(".epub")) t = t.substring(0, t.length() - 5);
        t = t.replaceFirst("_\\d{12,15}$", "");
        t = t.trim();
        if (t.isEmpty()) t = fileName == null ? "" : fileName;
        return t;
    }

    /** 扫描书库目录（递归，跳过隐藏项） */
    static java.util.List<Book> scan(File root) {
        return ShelfStore.scanDir(root);
    }
}
