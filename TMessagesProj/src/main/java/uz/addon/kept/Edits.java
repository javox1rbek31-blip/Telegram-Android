package uz.addon.kept;

import android.content.Context;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.graphics.Typeface;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.SQLite.SQLiteCursor;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesStorage;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

import uz.addon.common.Opt;

/**
 * Edit history (43). Before an edited message is saved, its old text is copied aside,
 * so the message menu can show every earlier version.
 */
public final class Edits {
    private Edits() {}

    public static final int OPTION_ID = 77003;
    private static final int MAX_VERSIONS = 30;

    private static File dir() {
        File d = new File(ApplicationLoader.applicationContext.getFilesDir(), "addon_edits");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    private static File file(int account, long dialogId, int mid) {
        return new File(dir(), account + "_" + dialogId + "_" + mid + ".json");
    }

    /** Called with the new version of a message, before it replaces the stored one. */
    public static void onEdit(int account, TLRPC.Message edited) {
        if (edited == null || edited.id <= 0 || !Opt.on(Opt.EDIT_HISTORY)) return;
        final long dialogId = MessageObject.getDialogId(edited);
        final int mid = edited.id;
        final String newText = edited.message == null ? "" : edited.message;
        final MessagesStorage storage = MessagesStorage.getInstance(account);
        storage.getStorageQueue().postRunnable(() -> {
            String oldText = null;
            int oldDate = 0;
            SQLiteCursor cursor = null;
            try {
                cursor = storage.getDatabase().queryFinalized("SELECT data FROM messages_v2 WHERE uid = " + dialogId + " AND mid = " + mid + " LIMIT 1");
                if (cursor.next()) {
                    NativeByteBuffer data = cursor.byteBufferValue(0);
                    if (data != null) {
                        TLRPC.Message old = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
                        data.reuse();
                        if (old != null) {
                            oldText = old.message;
                            oldDate = old.edit_date != 0 ? old.edit_date : old.date;
                        }
                    }
                }
            } catch (Throwable e) {
                FileLog.e(e);
            } finally {
                if (cursor != null) cursor.dispose();
            }
            if (oldText == null || oldText.equals(newText)) return;
            append(account, dialogId, mid, oldText, oldDate);
        });
    }

    private static synchronized void append(int account, long dialogId, int mid, String text, int date) {
        File f = file(account, dialogId, mid);
        try {
            JSONArray arr = read(f);
            if (arr.length() > 0) {
                JSONObject last = arr.getJSONObject(arr.length() - 1);
                if (text.equals(last.optString("t"))) return;
            }
            JSONObject o = new JSONObject();
            o.put("t", text);
            o.put("d", date);
            arr.put(o);
            while (arr.length() > MAX_VERSIONS) arr.remove(0);
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(arr.toString().getBytes(StandardCharsets.UTF_8));
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
    }

    private static JSONArray read(File f) {
        if (!f.exists()) return new JSONArray();
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int off = 0;
            while (off < b.length) {
                int n = in.read(b, off, b.length - off);
                if (n < 0) break;
                off += n;
            }
            return new JSONArray(new String(b, 0, off, StandardCharsets.UTF_8));
        } catch (Throwable e) {
            return new JSONArray();
        }
    }

    public static boolean has(MessageObject m) {
        if (m == null || m.messageOwner == null || m.getId() <= 0) return false;
        return file(m.currentAccount, m.getDialogId(), m.getId()).exists();
    }

    public static void show(BaseFragment fragment, MessageObject m) {
        if (fragment == null || fragment.getParentActivity() == null || m == null) return;
        JSONArray arr = read(file(m.currentAccount, m.getDialogId(), m.getId()));
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int grey = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (sb.length() > 0) sb.append("\n\n");
            int start = sb.length();
            long date = o.optLong("d") * 1000L;
            sb.append(date > 0 ? LocaleController.formatDateAudio(date / 1000, false) : "Avvalgi");
            sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(grey), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.append("\n");
            String t = o.optString("t");
            sb.append(TextUtils.isEmpty(t) ? "(matnsiz)" : t);
        }
        if (sb.length() > 0) sb.append("\n\n");
        int start = sb.length();
        sb.append("Hozir");
        sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new ForegroundColorSpan(grey), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append("\n");
        sb.append(m.messageOwner.message == null ? "" : m.messageOwner.message);

        Context ctx = fragment.getParentActivity();
        AlertDialog.Builder b = new AlertDialog.Builder(ctx, fragment.getResourceProvider());
        b.setTitle("Tahrir tarixi");
        b.setMessage(sb);
        b.setPositiveButton("Yopish", null);
        fragment.showDialog(b.create());
    }

    /** Remove every saved version (used by "clear" in settings). */
    public static synchronized void clear() {
        File[] files = dir().listFiles();
        if (files == null) return;
        for (File f : files) f.delete();
    }
}
