package dev.zht.einkreader;

/** 阅读页模型标注：一段对话引文的分类结果（用于页面上角标显示）。
 *  start/end/anchor 都是「章内原文」偏移；anchor 是上角标绘制锚点（通常为闭引号之后）。 */
final class ModelAnnotation {
    static final int KIND_FEMALE = 0;     // 冰糖（女声）
    static final int KIND_MALE = 1;       // 苏打（男声/未知/低置信）
    static final int KIND_NARRATOR = 2;   // 非角色 → 合回旁白（白桦）
    static final int KIND_UNCERTAIN = 3;  // uncertain / 未识别
    static final int KIND_STYLE = 4;      // 新表演模型：情感/强弱/快慢

    final int start;
    final int end;
    final int anchor;
    final String tag;
    final int kind;

    ModelAnnotation(int start, int end, int anchor, String tag, int kind) {
        this.start = start;
        this.end = end;
        this.anchor = anchor;
        this.tag = tag;
        this.kind = kind;
    }
}
