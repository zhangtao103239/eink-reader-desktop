package dev.zht.einkreader;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

/** 内置背景音乐（纯音乐，循环播放，低音量铺底）。
 *  全局单例：只暂停不重置，再次开始听书时从暂停处继续播（不从头开始）。
 *  与听书同进同退：听书开始→播；暂停/继续/停止→只 pause 或 start，不重新打开音频设备。 */
final class BgmPlayer {
    private static final float VOLUME = 0.16f;
    private static final Object LOCK = new Object();

    private static SourceDataLine line;
    private static Thread thread;
    private static byte[] pcm;
    private static AudioFormat format;
    private static int pos;
    private static boolean loaded;
    private static boolean running;
    private static volatile boolean paused = true;
    private static boolean active;   // 当前是否处于听书状态（用于设置开关切换时恢复）

    private BgmPlayer() {}

    /** 由 TtsPlayer 状态变化调用：S_WORKING/S_PLAYING → 播；其它 → 暂停（不重置位置）。 */
    static void onTtsState(int state) {
        synchronized (LOCK) {
            boolean want = state == TtsPlayer.S_WORKING || state == TtsPlayer.S_PLAYING;
            active = want;
            if (want && Store.bgmOn()) {
                startLocked();
            } else {
                pauseLocked();
            }
        }
    }

    /** 设置里的背景音乐开关变化时调用。 */
    static void onSettingChanged(boolean on) {
        synchronized (LOCK) {
            if (on && active) startLocked();
            else if (!on) pauseLocked();
        }
    }

    static boolean isPlaying() {
        synchronized (LOCK) {
            return line != null && line.isRunning() && !paused;
        }
    }

    private static void startLocked() {
        if (!loadLocked()) return;
        try {
            if (line == null) {
                line = AudioSystem.getSourceDataLine(format);
                int buf = Math.max(2048, format.getFrameSize() * Math.round(format.getSampleRate() / 10f));
                line.open(format, buf);
            }
            paused = false;
            if (!line.isRunning()) line.start();
            if (!running) {
                running = true;
                thread = new Thread(new Runnable() {
                    @Override public void run() { loop(); }
                }, "bgm-play");
                thread.setDaemon(true);
                thread.start();
            }
        } catch (Throwable ignored) {
            paused = true;
        }
    }

    private static void pauseLocked() {
        paused = true;
        try {
            if (line != null && line.isRunning()) line.stop();
        } catch (Throwable ignored) {
        }
    }

    private static boolean loadLocked() {
        if (loaded) return pcm != null && pcm.length > 0;
        loaded = true;
        try (InputStream in = BgmPlayer.class.getResourceAsStream("/tts/bgm_loop.wav")) {
            if (in == null) return false;
            byte[] raw = readAll(in);
            try (AudioInputStream ais = AudioSystem.getAudioInputStream(new ByteArrayInputStream(raw))) {
                format = ais.getFormat();
                ByteArrayOutputStream bos = new ByteArrayOutputStream(raw.length);
                byte[] buf = new byte[8192];
                int n;
                while ((n = ais.read(buf)) > 0) bos.write(buf, 0, n);
                pcm = bos.toByteArray();
                pos = 0;
            }
            return pcm != null && pcm.length > 0;
        } catch (Throwable e) {
            pcm = null;
            return false;
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream(8 * 1024 * 1024);
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) bos.write(b, 0, n);
        return bos.toByteArray();
    }

    private static void loop() {
        byte[] chunk = new byte[2048];
        while (true) {
            SourceDataLine l;
            int len;
            synchronized (LOCK) {
                while (running && (paused || pcm == null || line == null)) {
                    try {
                        LOCK.wait(200);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (!running || pcm == null || line == null) return;
                l = line;
                if (pos >= pcm.length) pos = 0;
                len = Math.min(chunk.length, pcm.length - pos);
                len &= ~1; // 保持 16bit 对齐
                if (len <= 0) { pos = 0; continue; }
                for (int i = 0; i + 1 < len; i += 2) {
                    int s = (short) ((pcm[pos + i] & 0xff) | (pcm[pos + i + 1] << 8));
                    s = (int) (s * VOLUME);
                    chunk[i] = (byte) (s & 0xff);
                    chunk[i + 1] = (byte) ((s >> 8) & 0xff);
                }
                pos += len;
            }
            try {
                l.write(chunk, 0, len);
            } catch (Throwable ignored) {
                try { Thread.sleep(50); } catch (InterruptedException e) { return; }
            }
        }
    }
}
