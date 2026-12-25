package dev.zht.einkreader;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/** 与安卓端 SyncStore 同格式：读写 <书库>/progress.json（schema 1） */
final class SyncStore {
    static final String FILE_NAME = "progress.json";

    private SyncStore() {}

    static File file() {
        return new File(Store.booksDir(), FILE_NAME);
    }

    static String displayPath() {
        return file().getAbsolutePath();
    }

    /** 构建与安卓端一致的 progress 对象 */
    static Map<String, Object> progressObject() {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schema", 1);
        root.put("exportedAt", System.currentTimeMillis());
        root.put("books", ShelfStore.exportBooks());
        return root;
    }

    /** 导出进度到 progress.json；返回书籍数，失败 -1 */
    static synchronized int export() {
        try {
            Store.writeTextAtomic(file(), Json.stringify(progressObject()));
            return ShelfStore.count();
        } catch (Throwable t) {
            return -1;
        }
    }

    /** 从 progress.json 合并（lastRead 新的胜出，书签取并集）；返回变更数，失败 -1 */
    static synchronized int importFromFile() {
        try {
            File f = file();
            if (!f.isFile() || f.length() == 0 || f.length() > 32L * 1024 * 1024) return -1;
            Map<String, Object> root = Json.obj(Json.parse(Store.readText(f)));
            if (root == null || Json.i(root, "schema", 0) != 1) return -1;
            return ShelfStore.merge(Json.arr(root.get("books")));
        } catch (Throwable t) {
            return -1;
        }
    }
}
