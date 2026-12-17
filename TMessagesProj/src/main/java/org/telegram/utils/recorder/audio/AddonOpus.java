package org.telegram.utils.recorder.audio;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** addon:ovoz — encodes ready PCM into a Telegram voice file (Ogg/Opus). */
public final class AddonOpus {

    private AddonOpus() {
    }

    /** pcm: mono 16-bit samples at {@code rate} (48000 recommended). */
    public static boolean encode(short[] pcm, int rate, File out) {
        if (pcm == null || pcm.length == 0 || out == null) {
            return false;
        }
        AudioRecorderNative recorder = AudioRecorderNative.create(out, rate, null, 0, 0);
        if (recorder == null) {
            return false;
        }
        try {
            final int chunk = 960;
            ByteBuffer buffer = ByteBuffer.allocateDirect(chunk * 2).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < pcm.length; i += chunk) {
                int n = Math.min(chunk, pcm.length - i);
                buffer.clear();
                for (int j = 0; j < n; j++) {
                    buffer.putShort(pcm[i + j]);
                }
                if (recorder.writeFrame(buffer, n * 2) == 0) {
                    recorder.recycle();
                    return false;
                }
            }
            return recorder.finish();
        } catch (Throwable t) {
            recorder.recycle();
            return false;
        }
    }

    public static byte[] waveform(String path) {
        try {
            return AudioRecorderNative.getWaveform(path);
        } catch (Throwable t) {
            return null;
        }
    }
}
