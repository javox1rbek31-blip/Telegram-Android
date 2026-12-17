package uz.addon.ohang;

import android.text.Editable;
import android.text.TextUtils;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.ChatActivityEnterView;
import org.telegram.ui.Components.EditTextCaption;

import java.util.WeakHashMap;

import uz.addon.common.AiClient;
import uz.addon.common.Opt;

/**
 * 65: before a message goes, the AI reads its tone. A rude or harsh message gets a warning
 * and a softer version; anything else goes at once. If the AI is slow or off, the message just goes.
 */
public final class Ohang {

    private static final long BUDGET = 4000;
    private static final String SYS = "You check the tone of one chat message before it is sent. "
            + "Reply with JSON only: {\"ok\":true} when it is fine, or {\"ok\":false,\"why\":\"...\",\"soft\":\"...\"} "
            + "only when it is clearly rude, insulting, aggressive or likely to hurt the reader. Casual, short, joking or direct messages are fine. "
            + "\"why\" is one short sentence in Uzbek (Latin). \"soft\" is the same message rewritten politely, in the message's own language and script, same meaning, no additions.";

    private static boolean bypass;
    private static ChatActivityEnterView checking;
    private static final WeakHashMap<ChatActivityEnterView, String> APPROVED = new WeakHashMap<>();

    private Ohang() {
    }

    /** True: the message is held while its tone is checked (it is sent afterwards if fine). */
    public static boolean interceptSend(ChatActivityEnterView view, Runnable sendAgain) {
        try {
            if (bypass || view == null || !Opt.on(Opt.TONE_CHECK) || !AiClient.anyOn()) return false;
            if (uz.addon.tarjimon.Tarjimon.sending()) return false; // the translation of a message already checked
            ChatActivity fragment = view.getParentFragment();
            if (fragment == null || view.isEditingMessage() || view.hasAudioToSend()) return false;
            EditTextCaption field = view.getEditField();
            if (field == null) return false;
            Editable ed = field.getText();
            String original = ed == null ? "" : ed.toString();
            String text = original.trim();
            if (text.length() < 6 || text.startsWith("/") || text.split("\\s+").length < 2) return false;
            if (original.equals(APPROVED.get(view))) return false;
            if (checking == view) return true;
            checking = view;
            field.setAlpha(0.5f);
            AiClient.POOL.execute(() -> {
                JSONObject verdict = null;
                try {
                    verdict = new JSONObject(AiClient.translateCall(SYS, "<message>\n" + text + "\n</message>", 1500, true, BUDGET, null));
                } catch (Throwable ignored) {
                    // slow or failed: the message goes as it is
                }
                final JSONObject v = verdict;
                AndroidUtilities.runOnUIThread(() -> {
                    checking = null;
                    field.setAlpha(1f);
                    Editable now = field.getText();
                    if (now == null || !original.equals(now.toString())) return; // changed meanwhile: leave it
                    if (v == null || v.optBoolean("ok", true)) {
                        send(view, original, sendAgain);
                        return;
                    }
                    warn(fragment, view, original, v.optString("why", ""), v.optString("soft", "").trim(), sendAgain);
                });
            });
            return true;
        } catch (Throwable e) {
            checking = null;
            return false;
        }
    }

    private static void warn(ChatActivity fragment, ChatActivityEnterView view, String original, String why, String soft, Runnable sendAgain) {
        if (fragment.getParentActivity() == null) return;
        AlertDialog.Builder b = new AlertDialog.Builder(fragment.getParentActivity());
        b.setTitle("Xabar qo‘pol eshitilishi mumkin");
        StringBuilder m = new StringBuilder();
        if (!TextUtils.isEmpty(why)) m.append(why);
        if (!soft.isEmpty()) {
            if (m.length() > 0) m.append("\n\n");
            m.append("Yumshoqroq varianti:\n«").append(soft).append("»");
        }
        b.setMessage(m.toString());
        if (!soft.isEmpty()) b.setPositiveButton("Yumshog‘ini yuborish", (d, w) -> send(view, soft, sendAgain));
        b.setNeutralButton("Baribir yuborish", (d, w) -> send(view, original, sendAgain));
        b.setNegativeButton("Tahrirlash", null);
        fragment.showDialog(b.create());
    }

    private static void send(ChatActivityEnterView view, String text, Runnable sendAgain) {
        String current = view.getEditField() != null && view.getEditField().getText() != null ? view.getEditField().getText().toString() : "";
        if (!text.equals(current)) view.setFieldText(text);
        APPROVED.put(view, text);
        bypass = true;
        try {
            sendAgain.run();
        } finally {
            bypass = false;
        }
    }
}
