package uz.addon.xavf;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.LaunchActivity;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Inflater;

/**
 * Checks a PDF on the phone itself, as soon as it is downloaded and again before it is opened.
 * A PDF is plain data unless it carries active parts: scripts, actions that start on opening,
 * commands that launch other programs, files hidden inside it, or forms that send data out.
 * Those are looked for in the file and inside its packed parts. Nothing leaves the phone.
 */
public final class PdfCheck {

    private PdfCheck() {
    }

    private static final long MAX_FILE = 60L * 1024 * 1024;     // larger files: only the first part is read
    private static final long MAX_UNPACKED = 80L * 1024 * 1024;  // all unpacked parts together
    private static final Pattern STREAM = Pattern.compile("stream\\r?\\n");
    private static final Pattern HEX = Pattern.compile("#([0-9a-fA-F]{2})");

    /** name in the file -> words for the user, and whether it is dangerous (true) or only unusual. */
    private static final Object[][] SIGNS = {
            {"/JavaScript", "Ichida JavaScript kodi bor", true},
            {"/JS", "Ichida JavaScript kodi bor", true},
            {"/Launch", "Boshqa dastur yoki faylni ishga tushirishga urinadi", true},
            {"/EmbeddedFile", "Ichiga boshqa fayl yashirilgan", true},
            {"/SubmitForm", "Ma’lumotni tashqariga yuboradigan forma bor", true},
            {"/ImportData", "Tashqaridan ma’lumot yuklaydi", true},
            {"/RichMedia", "Ichida flash yoki media dastur bor", true},
            {"/XFA", "Ichida faol XFA forma bor", false},
            {"/OpenAction", "Ochilishi bilan o‘zi biror amal bajaradi", false},
            {"/AA", "Sahifa ochilganda o‘zi amal bajaradi", false},
    };

    public static final class Result {
        public final boolean danger;
        public final ArrayList<String> reasons = new ArrayList<>();

        Result(boolean danger) {
            this.danger = danger;
        }
    }

    private static final HashMap<String, Result> cache = new HashMap<>();
    private static final HashSet<String> allowed = new HashSet<>();
    private static boolean watching;

    public static boolean isPdf(File f, String fileName, String mime) {
        String n = fileName != null ? fileName : f != null ? f.getName() : "";
        return n.toLowerCase(Locale.ROOT).endsWith(".pdf") || "application/pdf".equalsIgnoreCase(mime);
    }

    private static String key(File f) {
        return f.getAbsolutePath() + "|" + f.length() + "|" + f.lastModified();
    }

    /** Off the main thread. */
    public static Result check(File f) {
        String k = key(f);
        synchronized (cache) {
            Result r = cache.get(k);
            if (r != null) return r;
        }
        Result r = scan(f);
        synchronized (cache) {
            cache.put(k, r);
        }
        return r;
    }

    private static Result scan(File f) {
        byte[] data;
        try {
            data = read(f, MAX_FILE);
        } catch (Throwable t) {
            Result r = new Result(false);
            r.reasons.add("Faylni o‘qib bo‘lmadi");
            return r;
        }
        HashSet<String> found = new HashSet<>();
        String head = new String(data, 0, Math.min(data.length, 1024), StandardCharsets.ISO_8859_1);
        boolean notPdf = !head.contains("%PDF-");
        look(data, found);
        // the packed (Flate) parts, where scripts are usually hidden
        String all = new String(data, StandardCharsets.ISO_8859_1);
        Matcher m = STREAM.matcher(all);
        long unpacked = 0;
        Inflater inf = new Inflater();
        byte[] buf = new byte[64 * 1024];
        try {
            while (m.find() && unpacked < MAX_UNPACKED) {
                int start = m.end();
                int end = all.indexOf("endstream", start);
                if (end < 0) break;
                inf.reset();
                inf.setInput(data, start, end - start);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                try {
                    while (!inf.finished() && unpacked < MAX_UNPACKED) {
                        int n = inf.inflate(buf);
                        if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break;
                        out.write(buf, 0, n);
                        unpacked += n;
                    }
                } catch (Throwable ignore) {
                    // not a Flate stream
                }
                if (out.size() > 0) look(out.toByteArray(), found);
            }
        } finally {
            inf.end();
        }
        boolean danger = notPdf;
        ArrayList<String> words = new ArrayList<>();
        if (notPdf) words.add("Bu aslida PDF emas, boshqa fayl PDF bo‘lib ko‘rinyapti");
        for (Object[] s : SIGNS) {
            if (!found.contains((String) s[0])) continue;
            if (!words.contains((String) s[1])) words.add((String) s[1]);
            if ((Boolean) s[2]) danger = true;
        }
        // an action on opening that runs a script or a program is dangerous by itself
        if (found.contains("/OpenAction") && (found.contains("/JavaScript") || found.contains("/JS") || found.contains("/Launch"))) danger = true;
        Result r = new Result(danger);
        r.reasons.addAll(words);
        return r;
    }

    private static void look(byte[] d, HashSet<String> found) {
        String s = new String(d, StandardCharsets.ISO_8859_1);
        if (s.indexOf('#') >= 0) { // names can be written in code: /J#61vaScript
            Matcher m = HEX.matcher(s);
            StringBuffer sb = new StringBuffer();
            while (m.find()) m.appendReplacement(sb, Matcher.quoteReplacement(String.valueOf((char) Integer.parseInt(m.group(1), 16))));
            m.appendTail(sb);
            s = sb.toString();
        }
        for (Object[] sign : SIGNS) {
            String name = (String) sign[0];
            int i = -1;
            while ((i = s.indexOf(name, i + 1)) >= 0) {
                int e = i + name.length();
                char next = e < s.length() ? s.charAt(e) : ' ';
                if (!Character.isLetterOrDigit(next)) { // the whole name, not the start of a longer one
                    found.add(name);
                    break;
                }
            }
        }
    }

    private static byte[] read(File f, long max) throws Exception {
        long len = Math.min(f.length(), max);
        byte[] out = new byte[(int) len];
        try (InputStream in = new FileInputStream(f)) {
            int off = 0;
            while (off < len) {
                int n = in.read(out, off, (int) (len - off));
                if (n < 0) break;
                off += n;
            }
        }
        return out;
    }

    // --- before opening --------------------------------------------------------------------------

    /**
     * True when the PDF is being checked: open runs again once it is safe or the user chose to
     * open it anyway. False: not a PDF, or already allowed, so open it now.
     */
    public static boolean gate(File f, String fileName, String mime, Activity activity, Runnable open) {
        if (f == null || !f.exists() || activity == null || !isPdf(f, fileName, mime)) return false;
        String k = key(f);
        synchronized (allowed) {
            if (allowed.remove(k)) return false;
        }
        new Thread(() -> {
            Result r = check(f);
            AndroidUtilities.runOnUIThread(() -> {
                if (activity.isFinishing()) return;
                if (!r.danger) {
                    Toast.makeText(activity, r.reasons.isEmpty() ? "PDF tekshirildi: xavf topilmadi" : "PDF tekshirildi: xavfli kod topilmadi", Toast.LENGTH_SHORT).show();
                    allow(k);
                    open.run();
                    return;
                }
                StringBuilder msg = new StringBuilder("Bu PDF faylda xavfli qismlar topildi:\n");
                for (String w : r.reasons) msg.append("\n• ").append(w);
                msg.append("\n\nUni yuborgan odamni tanimasangiz, ochmang.");
                new AlertDialog.Builder(activity)
                        .setTitle("Diqqat: xavfli PDF")
                        .setMessage(msg)
                        .setPositiveButton("Ochmaslik", null)
                        .setNegativeButton("Baribir ochish", (d, w) -> {
                            allow(k);
                            open.run();
                        })
                        .show();
            });
        }, "addon-pdf-check").start();
        return true;
    }

    private static void allow(String k) {
        synchronized (allowed) {
            allowed.add(k);
        }
    }

    // --- as soon as it arrives -------------------------------------------------------------------

    /** Every downloaded PDF is checked at once; a dangerous one shows a warning. */
    public static void watch() {
        if (watching) return;
        watching = true;
        NotificationCenter.NotificationCenterDelegate d = (id, account, args) -> {
            if (id != NotificationCenter.fileLoaded || args.length < 2 || !(args[1] instanceof File)) return;
            File f = (File) args[1];
            if (!isPdf(f, f.getName(), null)) return;
            new Thread(() -> {
                Result r = check(f);
                if (!r.danger) return;
                AndroidUtilities.runOnUIThread(() -> {
                    BaseFragment top = LaunchActivity.getLastFragment();
                    String text = "Diqqat: kelgan PDF faylda xavfli kod bor (" + (r.reasons.isEmpty() ? "noma’lum" : r.reasons.get(0)) + "). Ochmang.";
                    try {
                        if (top != null) BulletinFactory.of(top).createErrorBulletin(text).show();
                        else BulletinFactory.global().createErrorBulletin(text).show();
                    } catch (Throwable ignore) {
                    }
                });
            }, "addon-pdf-check").start();
        };
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            NotificationCenter.getInstance(a).addObserver(d, NotificationCenter.fileLoaded);
        }
    }
}
