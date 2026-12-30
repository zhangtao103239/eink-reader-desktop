package dev.zht.einkreader;

import java.awt.Font;
import java.util.List;

/** 页面模型标注后端测试（headless）：标注切分/锚点 + Paginator 偏移定位。
 *  运行：java -Djava.awt.headless=true -cp dist/eink-reader.jar:/tmp/dtest/out dev.zht.einkreader.AnnotTest */
public class AnnotTest {
    public static void main(String[] args) {
        String text = "第一章 开端\n"
                + "“你今天怎么来了？”少女抬起头，眼睛亮亮的。\n"
                + "“哼，来看看你死了没有。”少年冷哼一声。\n"
                + "“爷爷，我要吃糖！”小女孩拉着他的衣角。\n"
                + "旁白继续说：“好。”他说。\n"
                + "“我乃青云宗弟子，今日奉命前来取你性命，还不速速束手就擒？”黑衣修士冷冷说道。\n";
        List<ModelAnnotation> as = TtsPlayer.annotateChapter(text);
        if (as.isEmpty()) throw new RuntimeException("没有生成任何模型标注");
        for (ModelAnnotation a : as) {
            if (a.start < 0 || a.end > text.length() || a.end <= a.start) throw new RuntimeException("标注偏移非法");
            if (a.anchor < a.start || a.anchor > text.length()) throw new RuntimeException("锚点非法");
            if (a.tag == null || a.tag.isEmpty()) throw new RuntimeException("标注文本为空");
            if (a.anchor > 0 && text.charAt(a.anchor - 1) != '\u201d') {
                // 引文闭引号存在时应落在闭引号之后
                if (text.substring(a.end).startsWith("\u201d")) throw new RuntimeException("锚点应在闭引号之后");
            }
        }

        Font font = new Font("SansSerif", Font.PLAIN, 22);
        Paginator.PageLayout pl = Paginator.build(text, font, 760, 520, true, 1.55f, 12);
        if (pl.lineHeight != Math.round(22 * 1.55f) + 12) throw new RuntimeException("预留行高未生效");
        for (ModelAnnotation a : as) {
            int li = Paginator.lineForOffset(pl, a.anchor);
            if (li < 0) throw new RuntimeException("找不到标注所在行");
            float x = Paginator.xForOffset(pl.lines.get(li), a.anchor);
            if (x < 0 || x > 900) throw new RuntimeException("水平定位异常：" + x);
        }
        System.out.println("annots=" + as.size() + " lines=" + pl.lines.size() + " lineHeight=" + pl.lineHeight);
        for (ModelAnnotation a : as) System.out.println("  anchor=" + a.anchor + " kind=" + a.kind + " tag=" + a.tag);
        System.out.println("ANNOT TESTS PASSED");
    }
}
