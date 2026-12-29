package dev.zht.einkreader;

import java.util.ArrayList;
import java.util.List;

public class TtsTest {
    public static void main(String[] a) {
        String text = "第一章 开端\n"
                + "“你今天怎么来了？”少女抬起头，眼睛亮亮的。\n"
                + "“哼，来看看你死了没有。”少年冷哼一声。\n"
                + "“爷爷，我要吃糖！”小女孩拉着他的衣角。\n"
                + "旁白继续说：“好。”他说。\n";
        List<TtsPlayer.Unit> us = TtsPlayer.splitUnits(text, 0, text.length());
        System.out.println("units=" + us.size());
        for (TtsPlayer.Unit u : us) {
            System.out.println((u.dialogue ? "对话" : "旁白") + " voice=" + u.voice + " start=" + u.start
                    + " -> [" + u.text.replace("\n", "\\n") + "]");
        }
        int dialogue = 0, narrator = 0;
        boolean hasBing = false, hasMo = false, hasSoda = false, hasBai = false;
        for (TtsPlayer.Unit u : us) {
            if (u.dialogue) dialogue++; else narrator++;
            if (TtsPlayer.CHILD_FEMALE_VOICE.equals(u.voice)) hasBing = true;
            if (TtsPlayer.FEMALE_VOICE.equals(u.voice)) hasMo = true;   // 女声现统一为冰糖
            if (TtsPlayer.MALE_VOICE.equals(u.voice)) hasSoda = true;
            if (TtsPlayer.NARRATOR_VOICE.equals(u.voice)) hasBai = true;
            if (u.text.length() > 100) throw new RuntimeException("单元过长：" + u.text.length());
        }
        if (dialogue != 3 || narrator != 5) throw new RuntimeException("拆分数量不对 dialogue=" + dialogue + " narrator=" + narrator);
        if (!hasBai) throw new RuntimeException("旁白应为白桦");
        System.out.println("voices: 白桦=" + hasBai + " 冰糖=" + hasBing + " 茉莉=" + hasMo + " 苏打=" + hasSoda);

        // 短引号（<3字）不拆
        List<TtsPlayer.Unit> shortU = TtsPlayer.splitUnits("他说“好”，然后走了。", 0, "他说“好”，然后走了。".length());
        System.out.println("short units=" + shortU.size() + " first=" + shortU.get(0).voice);
        if (shortU.size() != 1 || !TtsPlayer.NARRATOR_VOICE.equals(shortU.get(0).voice))
            throw new RuntimeException("短引号应合回旁白");

        // 超长旁白切段
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 40; i++) big.append("这是一段很长的旁白文字，用来测试按句末切分。");
        List<TtsPlayer.Unit> longU = TtsPlayer.splitUnits(big.toString(), 0, big.length());
        for (TtsPlayer.Unit u : longU) if (u.text.length() > 100) throw new RuntimeException("超长未切分");
        System.out.println("long paragraph split into " + longU.size() + " units");

        // 三字以上女性对话 → 冰糖（女声统一用冰糖）
        List<TtsPlayer.Unit> f = TtsPlayer.splitUnits("“你怎么才来呀？”姑娘笑着问。", 0, "“你怎么才来呀？”姑娘笑着问。".length());
        System.out.println("female dialogue voice=" + f.get(0).voice + " text=" + f.get(0).text);
        if (!"冰糖".equals(f.get(0).voice)) throw new RuntimeException("女性对话应为冰糖");

        // 旁白朗读时去除双引号，对话保持原样
        TtsPlayer.Unit narrU = new TtsPlayer.Unit();
        narrU.dialogue = false;
        narrU.text = "他说“好”，然后走了。";
        if (!"他说好，然后走了。".equals(TtsPlayer.speakText(narrU)))
            throw new RuntimeException("旁白应去除双引号：" + TtsPlayer.speakText(narrU));
        TtsPlayer.Unit dialU = new TtsPlayer.Unit();
        dialU.dialogue = true;
        dialU.text = "好";
        if (!"好".equals(TtsPlayer.speakText(dialU)))
            throw new RuntimeException("对话文本不应改动");
        System.out.println("speakText: narrator quote stripped OK");

        // 纯标点/省略号段落不朗读
        String dots = "………………\n——！？……\n正文开始。\n";
        List<TtsPlayer.Unit> dotU = TtsPlayer.splitUnits(dots, 0, dots.length());
        if (dotU.size() != 1 || !"正文开始。".equals(dotU.get(0).text))
            throw new RuntimeException("纯标点段应被跳过，实际 units=" + dotU.size());
        String mixed = "他说：“………………”然后走了。";
        List<TtsPlayer.Unit> mixU = TtsPlayer.splitUnits(mixed, 0, mixed.length());
        for (TtsPlayer.Unit u : mixU) {
            if (!TtsPlayer.hasSpeakable(u.text)) throw new RuntimeException("不应出现纯标点单元：" + u.text);
        }
        System.out.println("punctuation-only units skipped OK");

                // 章节标题独立成单元 + 段落间隔
        String chText = "第一章 开端\n“你今天怎么来了？”少女抬起头。\n“哼。”少年说。\n第二段旁白。\n第二章 后续\n正文开始。\n";
        List<TtsPlayer.Unit> us2 = TtsPlayer.splitUnits(chText, 0, chText.length());
        boolean sawHeading = false;
        for (TtsPlayer.Unit u : us2) {
            System.out.println((u.heading ? "[标题]" : (u.dialogue ? "[对话]" : "[旁白]")) + " voice=" + u.voice
                    + " gap=" + u.gapAfterMs + " -> " + u.text.replace("\n", " "));
            if (u.text.equals("第一章 开端")) {
                sawHeading = true;
                if (!u.heading || u.gapAfterMs != 450) throw new RuntimeException("标题单元间隔应为 450ms");
                if (u.voice == null) throw new RuntimeException("标题应有音色");
            }
        }
        if (!sawHeading) throw new RuntimeException("章节标题应独立成单元");

        System.out.println("TTS TESTS PASSED");
    }
}
