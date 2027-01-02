package dev.zht.einkreader;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

import java.io.InputStream;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.util.HashMap;
import java.util.Map;

/**
 * TTS 表演标签分类：MiniRBT-H256 多任务模型（ONNX int8，resources/tts/style_model_int8.onnx）。
 * 输入与训练一致：[类型] 对话/旁白 + [前文] + [当前] + [后文]；
 * 输出：情感 7 类（平静/开心/愤怒/恐惧/悲伤/冷漠/紧张）、强弱 3 类、快慢 3 类。
 */
final class StyleClassifier {
    private static final int MAX_LEN = 512;
    static final String[] EMOTIONS = {"平静", "开心", "愤怒", "恐惧", "悲伤", "冷漠", "紧张"};
    static final String[] INTENSITIES = {"弱", "中", "强"};
    static final String[] PACES = {"慢", "中", "快"};

    static final class Result {
        String emotion;
        float emotionConf;
        String intensity;
        float intensityConf;
        String pace;
        float paceConf;
    }

    private final QwenStyleClassifier qwen;
    private final BertTokenizer tok;
    private final OrtEnvironment env;
    private final OrtSession session;
    private static StyleClassifier inst;

    private StyleClassifier() throws Exception {
        // Qwen 联合模型（7 头，音色+表演）优先：只要能加载，就用它走表演头
        if (QwenJointClassifier.tryLoad() != null) { qwen = null; tok = null; env = null; session = null; return; }
        qwen = QwenStyleClassifier.tryLoad();
        if (qwen != null) {
            tok = null; env = null; session = null;
            return;
        }
        try (InputStream vin = StyleClassifier.class.getResourceAsStream("/tts/vocab.txt")) {
            if (vin == null) throw new Exception("缺少 /tts/vocab.txt");
            tok = new BertTokenizer(vin);
        }
        env = OrtEnvironment.getEnvironment();
        try (InputStream min = StyleClassifier.class.getResourceAsStream("/tts/style_model_int8.onnx")) {
            if (min == null) throw new Exception("缺少 /tts/style_model_int8.onnx");
            byte[] buf = readAll(min);
            session = env.createSession(buf, new OrtSession.SessionOptions());
        }
    }

    boolean usingQwen() { return qwen != null; }

    static synchronized StyleClassifier get() {
        if (inst == null) {
            try {
                inst = new StyleClassifier();
            } catch (Throwable e) {
                inst = null;
            }
        }
        return inst;
    }

    private static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream(16 * 1024 * 1024);
        byte[] b = new byte[65536];
        int n;
        while ((n = in.read(b)) > 0) bos.write(b, 0, n);
        in.close();
        return bos.toByteArray();
    }

    Result classify(boolean dialogue, String before, String current, String after) {
        if (qwen != null) return qwen.classify(dialogue, before, current, after);
        if (session == null || tok == null) return null;
        StringBuilder sb = new StringBuilder();
        sb.append("[类型] ").append(dialogue ? "对话" : "旁白");
        if (before != null && !before.trim().isEmpty()) sb.append("\n[前文] ").append(before.trim());
        sb.append("\n[当前] ").append(current == null ? "" : current.trim());
        if (after != null && !after.trim().isEmpty()) sb.append("\n[后文] ").append(after.trim());
        try {
            BertTokenizer.Enc e = tok.encode(sb.toString(), MAX_LEN);
            long[] shape = {1, e.len};
            OnnxTensor tIds = OnnxTensor.createTensor(env, LongBuffer.wrap(e.ids), shape);
            OnnxTensor tMask = OnnxTensor.createTensor(env, LongBuffer.wrap(e.mask), shape);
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
                Result out = new Result();
                out.emotion = labelAt(EMOTIONS, ei, "平静");
                out.emotionConf = softmaxAt(logitsEmotion, ei);
                out.intensity = labelAt(INTENSITIES, ii, "中");
                out.intensityConf = softmaxAt(logitsIntensity, ii);
                out.pace = labelAt(PACES, pi, "中");
                out.paceConf = softmaxAt(logitsPace, pi);
                return out;
            } finally {
                tIds.close();
                tMask.close();
            }
        } catch (Throwable ex) {
            return null;
        }
    }

    private static String labelAt(String[] labels, int idx, String fallback) {
        return idx >= 0 && idx < labels.length ? labels[idx] : fallback;
    }

    private static float[] readFloats(ai.onnxruntime.OnnxValue v) {
        try {
            Object o = v.getValue();
            if (o instanceof float[][][]) return ((float[][][]) o)[0][0];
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
