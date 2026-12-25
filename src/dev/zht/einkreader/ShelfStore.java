package dev.zht.einkreader;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** 桌面端书架持久化（~/.config/eink-reader/shelf.json），JSON 字段与安卓端 progress.json 完全一致 */
final class ShelfStore {
    private static final ArrayList<Book> BOOKS = new ArrayList<>();
    private static final Set<String> IGNORED = new HashSet<>();
    private static boolean inited;

    private ShelfStore() {}

    static synchronized void init() {
        if (inited) return;
        inited = true;
        Store.init();
        load();
    }

    private static void load() {
        BOOKS.clear();
        IGNORED.clear();
        try {
            File f = Store.shelfFile();
            if (!f.isFile() || f.length() == 0) return;
            Map<String, Object> root = Json.obj(Json.parse(Store.readText(f)));
            if (root == null) return;
            List<Object> arr = Json.arr(root.get("books"));
            if (arr != null) {
                for (Object o : arr) {
                    Book b = fromJson(Json.obj(o));
                    if (b != null) BOOKS.add(b);
                }
            }
            List<Object> ign = Json.arr(root.get("ignored"));
            if (ign != null) for (Object o : ign) if (o != null) IGNORED.add(String.valueOf(o));
        } catch (Throwable ignored) {
        }
        sort();
    }

    private static Book fromJson(Map<String, Object> o) {
        if (o == null) return null;
        String path = Json.str(o, "path", "");
        if (path.isEmpty()) return null;
        Book b = new Book();
        b.path = path;
        b.title = Json.str(o, "title", "");
        b.name = Json.str(o, "name", "");
        b.size = Json.l(o, "size", 0);
        b.mtime = Json.l(o, "mtime", 0);
        b.offset = Math.max(0, Json.i(o, "offset", 0));
        b.chars = Math.max(0, Json.i(o, "chars", 0));
        b.lastRead = Json.l(o, "lastRead", 0);
        b.group = Json.str(o, "group", "");
        b.groupAt = Json.l(o, "groupAt", 0);
        b.bookmarks = bmFromJson(Json.arr(o.get("bookmarks")));
        return b;
    }

    private static List<Integer> bmFromJson(List<Object> arr) {
        Set<Integer> set = new TreeSet<>();
        if (arr != null) {
            for (Object o : arr) {
                if (o instanceof Number) set.add(Math.max(0, ((Number) o).intValue()));
                else if (o instanceof String) {
                    try { set.add(Math.max(0, Integer.parseInt((String) o))); } catch (Throwable ignored) {}
                }
            }
        }
        return new ArrayList<>(set);
    }

    private static void save() {
        try {
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("schema", 1);
            root.put("books", exportBooks());
            root.put("ignored", new ArrayList<>(IGNORED));
            Store.writeTextAtomic(Store.shelfFile(), Json.stringify(root));
        } catch (Throwable ignored) {
        }
    }

    private static void sort() {
        Collections.sort(BOOKS, new Comparator<Book>() {
            @Override public int compare(Book a, Book b) {
                if (a.lastRead != b.lastRead) return Long.compare(b.lastRead, a.lastRead);
                return safe(a.title).compareToIgnoreCase(safe(b.title));
            }
        });
    }

    private static String safe(String s) { return s == null ? "" : s; }

    static synchronized List<Book> books() {
        init();
        return new ArrayList<>(BOOKS);
    }

    static synchronized int count() {
        init();
        return BOOKS.size();
    }

    static synchronized Book find(String path) {
        init();
        if (path == null) return null;
        for (Book b : BOOKS) if (path.equals(b.path)) return b;
        return null;
    }

    /** 与安卓端同字段导出 */
    static synchronized List<Object> exportBooks() {
        init();
        List<Object> arr = new ArrayList<>();
        for (Book b : BOOKS) arr.add(bookJson(b));
        return arr;
    }

    private static Map<String, Object> bookJson(Book b) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("path", b.path);
        o.put("title", b.title);
        o.put("name", b.name);
        o.put("size", b.size);
        o.put("mtime", b.mtime);
        o.put("offset", b.offset);
        o.put("chars", b.chars);
        o.put("lastRead", b.lastRead);
        o.put("group", b.group == null ? "" : b.group);
        o.put("groupAt", b.groupAt);
        o.put("bookmarks", new ArrayList<Object>(b.bookmarks));
        return o;
    }

    /** 合并远端书架/进度（与安卓 ShelfStore.mergeJson 同语义） */
    static synchronized int merge(List<Object> arr) {
        init();
        if (arr == null) return 0;
        int changed = 0;
        for (Object item : arr) {
            Map<String, Object> o = Json.obj(item);
            if (o == null) continue;
            String rPath = Json.str(o, "path", "");
            String rTitle = Json.str(o, "title", "");
            String rName = Json.str(o, "name", "");
            long rSize = Json.l(o, "size", 0);
            long rMtime = Json.l(o, "mtime", 0);
            int rOffset = Json.i(o, "offset", 0);
            int rChars = Json.i(o, "chars", 0);
            long rLastRead = Json.l(o, "lastRead", 0);
            String rGroup = Json.str(o, "group", "");
            long rGroupAt = Json.l(o, "groupAt", 0);
            List<Integer> rBm = bmFromJson(Json.arr(o.get("bookmarks")));
            if (rPath.isEmpty()) continue;

            Book local = find(rPath);
            if (local == null) {
                for (Book b : BOOKS) {
                    if (rSize > 0 && b.size == rSize && b.title != null && b.title.equals(rTitle)) {
                        local = b;
                        break;
                    }
                }
            }
            boolean fallbackNew = false;
            if (local != null) {
                boolean upd = false;
                long oldLocalLastRead = local.lastRead;
                if (rLastRead > oldLocalLastRead) {
                    boolean sameShape = local.chars == 0 || rChars == 0 || local.chars == rChars;
                    if (sameShape) {
                        local.offset = Math.max(0, Math.min(rOffset, rChars > 0 ? rChars : rOffset));
                        local.chars = rChars > 0 ? rChars : local.chars;
                    } else {
                        int pct = Math.max(0, Math.min(100, rChars > 0 ? rOffset * 100 / rChars : 0));
                        local.offset = local.chars > 0 ? local.chars * pct / 100 : rOffset;
                    }
                    local.lastRead = rLastRead;
                    upd = true;
                }
                if (!rPath.equals(local.path) && new File(rPath).isFile()) {
                    local.path = rPath;
                    upd = true;
                }
                if (!rBm.isEmpty()) {
                    Set<Integer> set = new TreeSet<>(local.bookmarks);
                    set.addAll(rBm);
                    if (set.size() != local.bookmarks.size()) {
                        local.bookmarks = new ArrayList<>(set);
                        upd = true;
                    }
                }
                // 分组同步：
                // 1) 远端带 groupAt（新版，含安卓端）：按分组修改时间取较新的一方（允许清空分组）
                // 2) 远端不带 groupAt（旧版安卓端）：远端非空且本地未改过分组、或远端在我改分组后读过
                String localGroup = local.group == null ? "" : local.group;
                boolean groupDiff = !rGroup.equals(localGroup);
                if (rGroupAt > 0) {
                    if (rGroupAt > local.groupAt && groupDiff) {
                        local.group = rGroup;
                        local.groupAt = rGroupAt;
                        upd = true;
                    }
                } else if (!rGroup.isEmpty() && groupDiff
                        && (local.groupAt == 0 || rLastRead > local.groupAt)) {
                    local.group = rGroup;
                    upd = true;
                }
                if (upd) changed++;
            } else if (new File(rPath).isFile()) {
                Book nb = new Book(rPath, rTitle.isEmpty() ? BookScanner.titleOf(rName) : rTitle, rName, rSize, rMtime);
                nb.offset = Math.max(0, rOffset);
                nb.chars = Math.max(0, rChars);
                nb.lastRead = rLastRead;
                nb.group = rGroup == null ? "" : rGroup;
                nb.groupAt = rGroupAt;
                nb.bookmarks = new ArrayList<>(rBm);
                BOOKS.add(nb);
                changed++;
            } else {
                fallbackNew = true;
            }
            if (fallbackNew) continue;
        }
        if (changed > 0) {
            sort();
            save();
        }
        return changed;
    }

    /** 同步收到书籍后加入书架 */
    static synchronized void upsertBook(String path, String title, String name,
                                        long size, long mtime, int offset, int chars, long lastRead) {
        init();
        Book b = find(path);
        if (b == null) {
            b = new Book(path, title == null || title.isEmpty() ? BookScanner.titleOf(name == null ? path : name) : title,
                    name == null ? new File(path).getName() : name, size, mtime);
            BOOKS.add(b);
        } else {
            if (title != null && !title.isEmpty()) b.title = title;
            if (name != null && !name.isEmpty()) b.name = name;
            b.size = size;
            b.mtime = mtime;
        }
        if (lastRead >= b.lastRead) {
            b.offset = Math.max(0, offset);
            b.chars = Math.max(0, chars);
            b.lastRead = lastRead;
        }
        sort();
        save();
    }

    static synchronized void mergeScanned(List<Book> scanned) {
        init();
        boolean changed = false;
        for (Book s : scanned) {
            if (IGNORED.contains(s.path)) continue;
            Book ex = find(s.path);
            if (ex == null) {
                BOOKS.add(s);
                changed = true;
            } else if (ex.size != s.size || ex.mtime != s.mtime || !safe(s.title).equals(ex.title)) {
                ex.size = s.size;
                ex.mtime = s.mtime;
                ex.name = s.name;
                ex.title = s.title;
                changed = true;
            }
        }
        if (changed) {
            sort();
            save();
        }
    }

    static synchronized void updateProgress(String path, int offset, int totalChars, long time) {
        init();
        Book b = find(path);
        if (b == null) return;
        b.offset = Math.max(0, offset);
        b.chars = Math.max(0, totalChars);
        b.lastRead = time;
        save();
    }

    static synchronized void rename(String path, String title) {
        init();
        Book b = find(path);
        if (b == null || title == null || title.trim().isEmpty()) return;
        b.title = title.trim();
        save();
    }

    static synchronized void setGroup(String path, String group) {
        init();
        Book b = find(path);
        if (b == null) return;
        b.group = group == null ? "" : group.trim();
        b.groupAt = System.currentTimeMillis();
        save();
        // 立即写入 progress.json，便于文件夹同步/随时共享
        SyncStore.export();
    }

    static synchronized List<Integer> bookmarks(String path) {
        init();
        Book b = find(path);
        if (b == null) return new ArrayList<>();
        return new ArrayList<>(b.bookmarks);
    }

    static synchronized boolean addBookmark(String path, int offset) {
        init();
        Book b = find(path);
        if (b == null) return false;
        if (b.bookmarks.contains(offset)) return false;
        b.bookmarks.add(offset);
        Collections.sort(b.bookmarks);
        save();
        return true;
    }

    static synchronized boolean removeBookmark(String path, int offset) {
        init();
        Book b = find(path);
        if (b == null) return false;
        if (!b.bookmarks.remove(Integer.valueOf(offset))) return false;
        save();
        return true;
    }

    static synchronized List<String> groupNames() {
        init();
        Set<String> s = new TreeSet<>(java.text.Collator.getInstance(java.util.Locale.CHINA));
        for (Book b : BOOKS) {
            if (b.group != null && !b.group.isEmpty()) s.add(b.group);
        }
        return new ArrayList<>(s);
    }

    static synchronized void remove(String path) {
        init();
        Book b = find(path);
        if (b == null) return;
        BOOKS.remove(b);
        IGNORED.add(path);
        save();
    }

    /** 扫描目录中的 txt/epub（递归，跳过隐藏目录） */
    static List<Book> scanDir(File root) {
        List<Book> out = new ArrayList<>();
        if (root == null || !root.isDirectory()) return out;
        File[] fs = root.listFiles();
        if (fs == null) return out;
        for (File f : fs) {
            String n = f.getName();
            if (n.startsWith(".")) continue;
            if (f.isDirectory()) {
                out.addAll(scanDir(f));
            } else if (BookScanner.isBookName(n)) {
                long len = f.length();
                if (len < 100 || len > 256L * 1024 * 1024) continue;
                out.add(new Book(f.getAbsolutePath(), BookScanner.titleOf(n), n, len, f.lastModified()));
            }
        }
        return out;
    }
}
