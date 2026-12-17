package uz.addon.ovoz;

import android.content.Context;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;
import org.telegram.utils.recorder.audio.AddonOpus;

import java.io.File;
import java.io.RandomAccessFile;
import java.util.Locale;

/** addon:ovoz — turns typed text into a voice message, fully on the phone. */
public final class Ovoz {

    public interface Done {
        /** ogg == null means it failed. */
        void run(File ogg, double durationSec, byte[] waveform);
    }

    private static final int RATE = 48000;
    private static boolean busy;

    private Ovoz() {
    }

    public static boolean busy() {
        return busy;
    }

    public static void make(Context context, String text, Done done) {
        if (busy || text == null || text.trim().isEmpty()) {
            done.run(null, 0, null);
            return;
        }
        busy = true;
        final Context app = context.getApplicationContext();
        final File dir = new File(app.getCacheDir(), "addon_tts");
        dir.mkdirs();
        final File wav = new File(dir, "tts_" + System.currentTimeMillis() + ".wav");
        final boolean[] finished = {false};
        final TextToSpeech[] holder = new TextToSpeech[1];

        final Utilities.Callback<File> finish = ogg -> AndroidUtilities.runOnUIThread(() -> {
            if (finished[0]) return;
            finished[0] = true;
            busy = false;
            try {
                if (holder[0] != null) holder[0].shutdown();
            } catch (Throwable ignore) {
            }
            wav.delete();
            if (ogg == null) {
                done.run(null, 0, null);
            } else {
                double seconds = ogg.length() > 0 ? lastDuration : 0;
                done.run(ogg, seconds, lastWave);
            }
        });

        // Give up if the phone's speech engine never answers.
        AndroidUtilities.runOnUIThread(() -> finish.run(null), 45000);

        holder[0] = new TextToSpeech(app, status -> {
            TextToSpeech tts = holder[0];
            if (status != TextToSpeech.SUCCESS || tts == null) {
                finish.run(null);
                return;
            }
            try {
                pickLanguage(tts, text);
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override
                    public void onStart(String id) {
                    }

                    @Override
                    public void onDone(String id) {
                        Utilities.globalQueue.postRunnable(() -> finish.run(encode(wav)));
                    }

                    @Override
                    public void onError(String id) {
                        finish.run(null);
                    }
                });
                String limited = text.trim();
                int max = TextToSpeech.getMaxSpeechInputLength();
                if (limited.length() > max) {
                    limited = limited.substring(0, max);
                }
                int result = tts.synthesizeToFile(limited, new Bundle(), wav, "addon_ovoz");
                if (result != TextToSpeech.SUCCESS) {
                    finish.run(null);
                }
            } catch (Throwable t) {
                FileLog.e(t);
                finish.run(null);
            }
        });
    }

    private static volatile double lastDuration;
    private static volatile byte[] lastWave;

    private static void pickLanguage(TextToSpeech tts, String text) {
        boolean cyrillic = false;
        for (int i = 0; i < text.length(); i++) {
            Character.UnicodeBlock block = Character.UnicodeBlock.of(text.charAt(i));
            if (block == Character.UnicodeBlock.CYRILLIC) {
                cyrillic = true;
                break;
            }
        }
        String[] tries = cyrillic ? new String[]{"ru"} : new String[]{"uz", "tr"};
        for (String lang : tries) {
            Locale locale = new Locale(lang);
            try {
                if (tts.isLanguageAvailable(locale) >= TextToSpeech.LANG_AVAILABLE) {
                    tts.setLanguage(locale);
                    return;
                }
            } catch (Throwable ignore) {
            }
        }
    }

    /** WAV from the speech engine → 48 kHz mono → Ogg/Opus voice file. */
    private static File encode(File wav) {
        try {
            short[] pcm;
            int rate;
            try (RandomAccessFile f = new RandomAccessFile(wav, "r")) {
                byte[] head = new byte[12];
                f.readFully(head);
                if (head[0] != 'R' || head[1] != 'I' || head[2] != 'F' || head[3] != 'F') return null;
                int channels = 1, bits = 16;
                rate = 0;
                long dataStart = -1, dataSize = 0;
                long pos = 12, length = f.length();
                byte[] chunk = new byte[8];
                while (pos + 8 <= length) {
                    f.seek(pos);
                    f.readFully(chunk);
                    long size = le32(chunk, 4) & 0xFFFFFFFFL;
                    String id = new String(chunk, 0, 4, "US-ASCII");
                    if ("fmt ".equals(id)) {
                        byte[] fmt = new byte[16];
                        f.readFully(fmt);
                        if ((le16(fmt, 0) & 0xFFFF) != 1) return null;
                        channels = Math.max(1, le16(fmt, 2) & 0xFFFF);
                        rate = le32(fmt, 4);
                        bits = le16(fmt, 14) & 0xFFFF;
                    } else if ("data".equals(id)) {
                        dataStart = pos + 8;
                        dataSize = Math.min(size, length - dataStart);
                        break;
                    }
                    pos += 8 + size + (size & 1);
                }
                if (dataStart < 0 || rate <= 0 || bits != 16 || dataSize < 2) return null;
                int frames = (int) (dataSize / (2L * channels));
                byte[] raw = new byte[frames * 2 * channels];
                f.seek(dataStart);
                f.readFully(raw);
                pcm = new short[frames];
                for (int i = 0; i < frames; i++) {
                    int sum = 0;
                    for (int c = 0; c < channels; c++) {
                        int o = (i * channels + c) * 2;
                        sum += (short) ((raw[o] & 0xFF) | (raw[o + 1] << 8));
                    }
                    pcm[i] = (short) (sum / channels);
                }
            }
            short[] out = resample(pcm, rate, RATE);
            File ogg = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_AUDIO), "tts_" + System.currentTimeMillis() + ".ogg");
            if (!AddonOpus.encode(out, RATE, ogg) || ogg.length() == 0) {
                ogg.delete();
                return null;
            }
            lastDuration = out.length / (double) RATE;
            lastWave = AddonOpus.waveform(ogg.getAbsolutePath());
            return ogg;
        } catch (Throwable t) {
            FileLog.e(t);
            return null;
        }
    }

    private static short[] resample(short[] in, int from, int to) {
        if (from == to || in.length < 2) return in;
        int n = (int) ((long) in.length * to / from);
        short[] out = new short[n];
        double step = (double) from / to;
        for (int i = 0; i < n; i++) {
            double x = i * step;
            int a = (int) x;
            int b = Math.min(a + 1, in.length - 1);
            double t = x - a;
            out[i] = (short) Math.round(in[a] * (1 - t) + in[b] * t);
        }
        return out;
    }

    private static int le16(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8);
    }

    private static int le32(byte[] b, int o) {
        return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24);
    }
}
