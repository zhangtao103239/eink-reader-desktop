package dev.zht.einkreader;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

import java.io.File;
import java.io.InputStream;
import java.nio.LongBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Qwen3-0.6B LoRA 表演标签分类（ONNX int8，外置模型）。
 *  模型默认路径：~/.config/eink-reader/models/qwen_style_int8.onnx；
 *  分词器资源：/tts/qwen/vocab.json + merges.txt。
 *  输入格式与 MiniRBT 表演模型一致：[类型] + [前文] + [当前] + [后文]；
 *  输出：7 类情感 / 强弱 / 快慢。 */
final class QwenStyleClassifier {
    private static final int MAX_LEN = 512;

    private final QwenTokenizer tok;
    private final OrtEnvironment env;
    private final OrtSession session;

    private QwenStyleClassifier(QwenTokenizer tok, OrtEnvironment env, OrtSession session) {
        this.tok = tok;
        this.env = env;
        this.session = session;
    }

    static File defaultModelFile() {
        String p = System.getProperty("einkreader.qwenStyleModel", "");
        if (p != null && !p.trim().isEmpty()) return new File(p.trim());
        return new File(Store.configDir(), "models/qwen_style_int8.onnx");
    }

    /** 模型不存在或加载失败返回 null，由调用方回退 MiniRBT。 */
    static QwenStyleClassifier tryLoad() {
        try {
            File model = defaultModelFile();
            if (!model.isFile() || model.length() < 1024 * 1024) return null;
            QwenTokenizer tok;
            try (InputStream vin = QwenStyleClassifier.class.getResourceAsStream("/tts/qwen/vocab.json");
                 InputStream min = QwenStyleClassifier.class.getResourceAsStream("/tts/qwen/merges.txt")) {
                if (vin == null || min == null) return null;
                tok = new QwenTokenizer(vin, min);
            }
            OrtEnvironment env = OrtEnvironment.getEnvironment();
            OrtSession session = env.createSession(model.getAbsolutePath(), new OrtSession.SessionOptions());
            return new QwenStyleClassifier(tok, env, session);
        } catch (Throwable e) {
            return null;
        }
    }

    StyleClassifier.Result classify(boolean dialogue, String before, String current, String after) {
        StringBuilder sb = new StringBuilder();
        sb.append("[类型] ").append(dialogue ? "对话" : "旁白");
        if (before != null && !before.trim().isEmpty()) sb.append("\n[前文] ").append(before.trim());
        sb.append("\n[当前] ").append(current == null ? "" : current.trim());
        if (after != null && !after.trim().isEmpty()) sb.append("\n[后文] ").append(after.trim());
        List<Integer> ids = tok.encode(sb.toString(), MAX_LEN);
        if (ids.isEmpty()) return null;
        long[] arr = new long[ids.size()];
        long[] mask = new long[ids.size()];
        for (int i = 0; i < ids.size(); i++) {
            arr[i] = ids.get(i);
            mask[i] = 1;
        }
        long[] shape = {1, ids.size()};
        OnnxTensor tIds = null, tMask = null;
        try {
            tIds = OnnxTensor.createTensor(env, LongBuffer.wrap(arr), shape);
            tMask = OnnxTensor.createTensor(env, LongBuffer.wrap(mask), shape);
            Map<String, OnnxTensor> feed = new HashMap<>();
            feed.put("input_ids", tIds);
            feed.put("attention_mask", tMask);
            try (OrtSession.Result r = session.run(feed)) {
                float[] logitsEmotion = readFloats(r.get(0));
                float[] logitsIntensity = readFloats(r.get(1));
                float[] logitsPace = readFloats(r.get(2));
                int ei = argmax(logitsEmotion);
                int ii = argmax(logitsIntensity);
                int pi = argmax(logitsPace);
                StyleClassifier.Result out = new StyleClassifier.Result();
                out.emotion = labelAt(StyleClassifier.EMOTIONS, ei, "平静");
                out.emotionConf = softmaxAt(logitsEmotion, ei);
                out.intensity = labelAt(StyleClassifier.INTENSITIES, ii, "中");
                out.intensityConf = softmaxAt(logitsIntensity, ii);
                out.pace = labelAt(StyleClassifier.PACES, pi, "中");
                out.paceConf = softmaxAt(logitsPace, pi);
                return out;
            }
        } catch (Throwable e) {
            return null;
        } finally {
            if (tIds != null) try { tIds.close(); } catch (Throwable ignored) {}
            if (tMask != null) try { tMask.close(); } catch (Throwable ignored) {}
        }
    }

    private static String labelAt(String[] labels, int idx, String fallback) {
        return idx >= 0 && idx < labels.length ? labels[idx] : fallback;
    }

    private static float[] readFloats(ai.onnxruntime.OnnxValue v) {
        try {
            Object o = v.getValue();
            if (o instanceof float[][]) return ((float[][]) o)[0];
            if (o instanceof float[]) return (float[]) o;
        } catch (Throwable ignored) {
        }
        return new float[]{0f};
    }

    private static int argmax(float[] a) {
        int b = 0;
        for (int i = 1; i < a.length; i++) if (a[i] > a[b]) b = i;
        return b;
    }

    private static float softmaxAt(float[] a, int idx) {
        float mx = a[0];
        for (float v : a) if (v > mx) mx = v;
        double sum = 0, val = 0;
        for (int i = 0; i < a.length; i++) {
            double e = Math.exp(a[i] - mx);
            sum += e;
            if (i == idx) val = e;
        }
        return (float) (val / sum);
    }
}
