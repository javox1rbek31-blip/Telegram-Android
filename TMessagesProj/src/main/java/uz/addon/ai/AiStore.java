package uz.addon.ai;

import android.content.Context;
import android.text.TextUtils;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The AI chats (ai.py's store), kept in the app's own private storage on the phone:
 * at most 300 chats, the newest 30 pictures (older messages keep "[rasm]" only).
 * Nothing of it leaves the phone but what is sent to the model with a question.
 */
final class AiStore {

    private AiStore() {
    }

    static final int MAX_CHATS = 300;
    static final int KEEP_PICS = 30;
    static final int TITLE_CHARS = 60;

    static final class Msg {
        String id;
        boolean mine;
        String text = "";
        boolean pic;      // a picture file is kept for it
        boolean hadPic;   // it had one, dropped as old
        boolean failed;
    }

    static final class Chat {
        String id;
        String title = "";
        boolean autoTitle;
        long created, updated;
        final ArrayList<Msg> msgs = new ArrayList<>();
    }

    private static final ArrayList<Chat> CHATS = new ArrayList<>();
    private static boolean loaded;
    private static final ExecutorService DISK = Executors.newSingleThreadExecutor();
    private static boolean savePosted;

    static String newId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }

    private static File dir() {
        File d = new File(ApplicationLoader.applicationContext.getFilesDir(), "addon_ai");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    static File picFile(String msgId) {
        File d = new File(dir(), "pics");
        if (!d.exists()) d.mkdirs();
        return new File(d, msgId + ".jpg");
    }

    /** UI thread. */
    static void load() {
        if (loaded) return;
        loaded = true;
        try {
            File f = new File(dir(), "chats.json");
            if (!f.exists()) return;
            byte[] raw;
            try (FileInputStream in = new FileInputStream(f)) {
                raw = new byte[(int) f.length()];
                int off = 0;
                while (off < raw.length) {
                    int n = in.read(raw, off, raw.length - off);
                    if (n < 0) break;
                    off += n;
                }
            }
            JSONArray arr = new JSONArray(new String(raw, StandardCharsets.UTF_8));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Chat c = new Chat();
                c.id = o.getString("id");
                c.title = o.optString("title");
                c.autoTitle = o.optBoolean("auto");
                c.created = o.optLong("created");
                c.updated = o.optLong("updated");
                JSONArray ms = o.optJSONArray("msgs");
                for (int j = 0; ms != null && j < ms.length(); j++) {
                    JSONObject mo = ms.getJSONObject(j);
                    Msg m = new Msg();
                    m.id = mo.getString("id");
                    m.mine = mo.optBoolean("mine");
                    m.text = mo.optString("text");
                    m.pic = mo.optBoolean("pic");
                    m.hadPic = mo.optBoolean("had_pic");
                    m.failed = mo.optBoolean("failed");
                    c.msgs.add(m);
                }
                CHATS.add(c);
            }
        } catch (Throwable e) {
            // a damaged file must not stop the screen: it starts empty
        }
    }

    /** Newest first. */
    static ArrayList<Chat> chats() {
        load();
        ArrayList<Chat> out = new ArrayList<>(CHATS);
        Collections.sort(out, (a, b) -> Long.compare(b.updated, a.updated));
        return out;
    }

    static Chat get(String id) {
        load();
        if (id == null) return null;
        for (Chat c : CHATS) if (c.id.equals(id)) return c;
        return null;
    }

    static Chat create(String firstText) {
        load();
        Chat c = new Chat();
        c.id = newId();
        c.title = quickTitle(firstText);
        c.created = c.updated = System.currentTimeMillis();
        CHATS.add(c);
        while (CHATS.size() > MAX_CHATS) {
            Chat oldest = null;
            for (Chat x : CHATS) if (oldest == null || x.updated < oldest.updated) oldest = x;
            delete(oldest);
        }
        return c;
    }

    static void delete(Chat c) {
        if (c == null) return;
        CHATS.remove(c);
        for (Msg m : c.msgs) {
            if (m.pic) {
                final File f = picFile(m.id);
                DISK.execute(f::delete);
            }
        }
        changed();
    }

    /** ai.py _quick_title. */
    static String quickTitle(String text) {
        String t = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) return "Rasm";
        if (t.length() <= 40) return t;
        String cut = t.substring(0, 40);
        int sp = cut.lastIndexOf(' ');
        if (sp > 0) cut = cut.substring(0, sp);
        return cut + "…";
    }

    /** ai.py _drop_old_pics: the oldest pictures beyond KEEP_PICS are let go. */
    private static void dropOldPics() {
        ArrayList<Msg> withPic = new ArrayList<>();
        ArrayList<Chat> byAge = new ArrayList<>(CHATS);
        Collections.sort(byAge, (a, b) -> Long.compare(b.updated, a.updated));
        for (Chat c : byAge) {
            for (int i = c.msgs.size() - 1; i >= 0; i--) if (c.msgs.get(i).pic) withPic.add(c.msgs.get(i));
        }
        for (int i = KEEP_PICS; i < withPic.size(); i++) {
            Msg m = withPic.get(i);
            m.pic = false;
            m.hadPic = true;
            final File f = picFile(m.id);
            DISK.execute(f::delete);
        }
    }

    /** Saved shortly after (UI thread). */
    static void changed() {
        if (savePosted) return;
        savePosted = true;
        AndroidUtilities.runOnUIThread(() -> {
            savePosted = false;
            dropOldPics();
            final String json = toJson();
            DISK.execute(() -> write(json));
        }, 400);
    }

    private static String toJson() {
        JSONArray arr = new JSONArray();
        try {
            for (Chat c : CHATS) {
                JSONArray ms = new JSONArray();
                for (Msg m : c.msgs) {
                    JSONObject mo = new JSONObject().put("id", m.id).put("mine", m.mine).put("text", m.text);
                    if (m.pic) mo.put("pic", true);
                    if (m.hadPic) mo.put("had_pic", true);
                    if (m.failed) mo.put("failed", true);
                    ms.put(mo);
                }
                arr.put(new JSONObject().put("id", c.id).put("title", c.title).put("auto", c.autoTitle)
                        .put("created", c.created).put("updated", c.updated).put("msgs", ms));
            }
        } catch (Exception ignored) {
        }
        return arr.toString();
    }

    private static void write(String json) {
        try {
            File tmp = new File(dir(), "chats.json.tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(json.getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            }
            tmp.renameTo(new File(dir(), "chats.json"));
        } catch (Throwable ignored) {
        }
    }

    /** Background thread: the picture as base64 JPEG, or null. */
    static String picBase64(String msgId) {
        try {
            File f = picFile(msgId);
            if (!f.exists()) return null;
            byte[] b = new byte[(int) f.length()];
            try (FileInputStream in = new FileInputStream(f)) {
                int off = 0;
                while (off < b.length) {
                    int n = in.read(b, off, b.length - off);
                    if (n < 0) break;
                    off += n;
                }
            }
            return Base64.encodeToString(b, Base64.NO_WRAP);
        } catch (Throwable e) {
            return null;
        }
    }

    static boolean isEmptyText(String s) {
        return TextUtils.isEmpty(s) || s.trim().isEmpty();
    }

    static Context ctx() {
        return ApplicationLoader.applicationContext;
    }
}
