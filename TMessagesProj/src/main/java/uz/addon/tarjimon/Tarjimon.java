package uz.addon.tarjimon;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ChatActivityEnterView;
import org.telegram.ui.Components.EditTextCaption;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Semaphore;

import uz.addon.common.AiClient;

/**
 * The web app's translator (translate.py) inside Telegram:
 * - the chat's menu: "Tarjima" -> received messages translated by themselves (per chat),
 *   and the language what the owner writes is sent in (per chat);
 * - received messages: the Uzbek translation under the message text;
 * - a message's menu: "Tarjima qilish" (or "Tarjimani yashirish");
 * - sending: the owner's Uzbek is translated first and only the translation goes out;
 *   when that fails nothing is sent (the text stays in the field).
 * Telegram's own translator is not used. Every network call runs on AiClient.POOL.
 * Translations are kept in memory only; the per-chat choices in the app's private settings.
 */
public final class Tarjimon {

    private Tarjimon() {
    }

    public static final int HEADER_ID = 77001;
    public static final int OPTION_ID = 77002;
    public static final String HEADER_TEXT = "Tarjima";

    static final String[] LANGS = {"off", "ru", "en", "uzc"};
    static final String[] LANG_NAMES = {"O'chiq", "Ruscha", "Inglizcha", "O'zbekcha (kirill)"};
    private static final String[] TARGET = {"", "Russian", "English", "Uzbek Cyrillic"};

    private static final long BUDGET_IN = 25_000;   // received messages, in the background
    private static final long BUDGET_TAP = 40_000;  // asked for on purpose: more thinking
    private static final long BUDGET_OUT = 20_000;  // the owner is waiting to send
    private static final long RETRY_AFTER = 10_000; // a failed message is asked again after this long
    private static final int BATCH_MOST = 10;
    private static final int BATCH_CHARS = 4000;

    // --- per-chat choices -------------------------------------------------------------

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("addon_tarjimon", Context.MODE_PRIVATE);
    }

    /**
     * Incoming messages are translated by themselves in one-to-one chats with people (not
     * bots, not Saved Messages); in groups and channels only when the owner turns it on or
     * taps "Tarjima qilish" on a message. The owner's choice for a chat always wins.
     */
    public static boolean incomingOn(int account, long dialogId) {
        final String k = "in_" + account + "_" + dialogId;
        final SharedPreferences p = prefs();
        if (p.contains(k)) return p.getBoolean(k, false);
        return personalChat(account, dialogId);
    }

    private static boolean personalChat(int account, long dialogId) {
        if (dialogId <= 0 || dialogId == org.telegram.messenger.UserConfig.getInstance(account).getClientUserId()) return false;
        TLRPC.User u = MessagesController.getInstance(account).getUser(dialogId);
        return u != null && !u.bot && !UserObject.isReplyUser(u) && !UserObject.isDeleted(u) && u.id != 777000;
    }

    private static void setIncoming(int account, long dialogId, boolean on) {
        prefs().edit().putBoolean("in_" + account + "_" + dialogId, on).apply();
    }

    /** The owner's choice for the chat, or null when they never chose (then it is guessed). */
    public static String outLang(int account, long dialogId) {
        return prefs().getString("out_" + account + "_" + dialogId, null);
    }

    static void setOutLang(int account, long dialogId, String lang) {
        prefs().edit().putString("out_" + account + "_" + dialogId, lang).apply(); // "off" is kept too: never guessed again
        GUESSED.remove(account + "_" + dialogId);
    }

    private static final Map<String, String> GUESSED = new HashMap<>();

    /**
     * The language what the owner writes here goes out in. A chat the owner hasn't chosen for
     * (the web app's ctGuessLang): on when most of the last received messages are not Uzbek
     * (Russian when they are in Cyrillic), otherwise off. Never in a bot's chat or Saved Messages.
     */
    static String effectiveOutLang(ChatActivity f) {
        try {
            final int account = f.getCurrentAccount();
            final long dialogId = f.getDialogId();
            String chosen = outLang(account, dialogId);
            if (chosen != null) return chosen;
            if (dialogId == org.telegram.messenger.UserConfig.getInstance(account).getClientUserId()) return "off";
            if (dialogId > 0) {
                TLRPC.User u = MessagesController.getInstance(account).getUser(dialogId);
                if (u == null || u.bot) return "off";
            }
            final String k = account + "_" + dialogId;
            String g = GUESSED.get(k);
            if (g != null) return g;
            int count = 0, foreign = 0, cyr = 0;
            for (MessageObject m : new ArrayList<>(f.messages)) {
                if (count >= 12) break;
                if (m == null || m.isOut() || !canTranslate(m)) continue;
                String t = textOf(m);
                if (!t.matches("(?s).*\\p{L}\\p{L}.*")) continue;
                String tr = CACHE.get(keyOf(account, m));
                boolean ru = UzText.plainRussian(t);
                if (tr == null && !ru) continue; // not known yet
                count++;
                if ((tr != null && !tr.isEmpty()) || ru) {
                    foreign++;
                    if (UzText.hasCyrillic(t)) cyr++;
                }
            }
            if (count < 2) return "off";
            g = foreign * 2 <= count ? "off" : (cyr * 2 >= foreign ? "ru" : "en");
            GUESSED.put(k, g);
            return g;
        } catch (Throwable e) {
            return "off";
        }
    }

    static int langIndex(String lang) {
        for (int i = 0; i < LANGS.length; i++) if (LANGS[i].equals(lang)) return i;
        return 0;
    }

    // --- received messages --------------------------------------------------------------

    /** key -> the Uzbek translation ("" = nothing to show: Uzbek already, or only emoji/names). Memory only. */
    private static final LruCache<String, String> CACHE = new LruCache<>(5000);
    private static final Map<String, Long> FAILED = new HashMap<>();
    private static final Set<String> INFLIGHT = new HashSet<>();
    private static final Set<String> HIDDEN = new HashSet<>();
    private static final WeakHashMap<MessageObject, String> APPLIED = new WeakHashMap<>();
    private static final Semaphore AUTO_SLOTS = new Semaphore(2);

    private static final class Job {
        WeakReference<ChatActivity> fragment;
        MessageObject obj;
        String key, text, who;
        int account;
    }

    private static final ArrayList<Job> QUEUE = new ArrayList<>();
    private static boolean flushScheduled;

    private static String textOf(MessageObject obj) {
        return obj != null && obj.messageOwner != null ? obj.messageOwner.message : null;
    }

    private static String keyOf(int account, MessageObject obj) {
        String t = textOf(obj);
        return account + ":" + obj.getDialogId() + ":" + obj.getId() + ":" + (t == null ? 0 : t.hashCode());
    }

    /** A plain text message that can get a translation under it. */
    public static boolean canTranslate(MessageObject obj) {
        return obj != null && obj.messageOwner != null && obj.type == MessageObject.TYPE_TEXT
                && !TextUtils.isEmpty(obj.messageOwner.message) && !obj.isSponsored()
                && !obj.translated && !obj.summarized && obj.getId() > 0;
    }

    private static boolean auto(MessageObject obj) {
        return canTranslate(obj) && !obj.isOut();
    }

    /** The message menu's item text. */
    public static CharSequence menuText(MessageObject obj) {
        return obj != null && APPLIED.containsKey(obj) ? "Tarjimani yashirish" : "Tarjima qilish";
    }

    /**
     * Called by the chat right before a message cell is bound: a translation already
     * made is shown at once; in a chat with translation on, a missing one is asked for.
     */
    public static void onBind(ChatActivity fragment, MessageObject obj) {
        try {
            if (fragment == null || !canTranslate(obj)) return;
            final int account = fragment.getCurrentAccount();
            final String key = keyOf(account, obj);
            if (HIDDEN.contains(key)) return;
            final String tr = CACHE.get(key);
            if (tr != null) {
                apply(obj, tr);
                return;
            }
            if (!obj.isOut() && incomingOn(account, fragment.getDialogId())) {
                ask(fragment, obj, account, key, false);
            }
        } catch (Throwable e) {
            // a translation is never worth breaking the chat
        }
    }

    /** The chat asks again for the cell(s) of this message (another MessageObject of it may be shown). */
    public static void sync(ChatActivity fragment, MessageObject obj) {
        if (fragment == null || !canTranslate(obj)) return;
        final String key = keyOf(fragment.getCurrentAccount(), obj);
        final String tr = CACHE.get(key);
        if (HIDDEN.contains(key) || tr == null || tr.isEmpty()) restore(obj);
        else apply(obj, tr);
    }

    private static void ask(ChatActivity fragment, MessageObject obj, int account, String key, boolean tap) {
        if (INFLIGHT.contains(key)) return;
        if (!tap) {
            Long failedAt = FAILED.get(key);
            if (failedAt != null && System.currentTimeMillis() - failedAt < RETRY_AFTER) return;
        }
        final String text = textOf(obj);
        final Boolean need = UzText.needsTranslation(text);
        if (Boolean.FALSE.equals(need)) {
            CACHE.put(key, "");
            if (tap) bulletin(fragment, "Bu xabarni tarjima qilish kerak emas", false);
            return;
        }
        Job j = new Job();
        j.fragment = new WeakReference<>(fragment);
        j.obj = obj;
        j.key = key;
        j.text = text;
        j.account = account;
        j.who = sender(account, obj);
        INFLIGHT.add(key);
        if (tap) {
            final ArrayList<Job> one = new ArrayList<>();
            one.add(j);
            final String ctx = ctxFor(one);
            AiClient.POOL.execute(() -> runBatch(one, true, ctx));
            return;
        }
        QUEUE.add(j);
        if (!flushScheduled) {
            flushScheduled = true;
            AndroidUtilities.runOnUIThread(Tarjimon::flush, 300); // messages bound together go in one request
        }
    }

    private static String sender(int account, MessageObject obj) {
        try {
            long id = obj.getSenderId();
            if (id > 0) {
                TLRPC.User u = MessagesController.getInstance(account).getUser(id);
                if (u != null) return UserObject.getFirstName(u);
            } else if (id < 0) {
                TLRPC.Chat c = MessagesController.getInstance(account).getChat(-id);
                if (c != null && c.title != null) return c.title;
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static void flush() {
        flushScheduled = false;
        ArrayList<Job> batch = new ArrayList<>();
        int chars = 0;
        for (Job j : QUEUE) {
            if (!batch.isEmpty() && (batch.size() >= BATCH_MOST || chars + j.text.length() > BATCH_CHARS)) {
                final ArrayList<Job> b = batch;
                final String ctx = ctxFor(b);
                AiClient.POOL.execute(() -> runBatch(b, false, ctx));
                batch = new ArrayList<>();
                chars = 0;
            }
            batch.add(j);
            chars += j.text.length();
        }
        if (!batch.isEmpty()) {
            final ArrayList<Job> b = batch;
            final String ctx = ctxFor(b);
            AiClient.POOL.execute(() -> runBatch(b, false, ctx));
        }
        QUEUE.clear();
    }

    /** The 8 messages before the oldest of these (UI thread). */
    private static String ctxFor(List<Job> jobs) {
        ChatActivity f = jobs.isEmpty() ? null : jobs.get(0).fragment.get();
        int min = Integer.MAX_VALUE;
        for (Job j : jobs) min = Math.min(min, j.obj.getId());
        return context(f, min, 8);
    }

    /** On a background thread: one request for these messages (translate.py _ai_incoming). */
    private static void runBatch(List<Job> jobs, boolean tap, String ctx) {
        String[] out = null;
        try {
            JSONArray arr = new JSONArray();
            for (int i = 0; i < jobs.size(); i++) {
                Job j = jobs.get(i);
                arr.put(new JSONObject().put("id", i).put("from", TextUtils.isEmpty(j.who) ? "?" : j.who).put("text", j.text));
            }
            if (uz.addon.common.Opt.on(uz.addon.common.Opt.TG_TRANSLATE)) {
                ArrayList<String> texts = new ArrayList<>();
                for (Job j : jobs) texts.add(j.text);
                String[] got = TgTranslate.translate(texts, "uz", tap ? BUDGET_TAP : BUDGET_IN);
                if (got != null) {
                    // Telegram gives back the same text when it is already Uzbek: nothing to show then
                    for (int i = 0; i < got.length; i++) if (got[i].equalsIgnoreCase(texts.get(i).trim())) got[i] = "";
                    out = got;
                }
                throw new Done();
            }
            String user = ctx + "Messages to translate (JSON):\n" + arr.toString();
            String answer;
            if (tap) {
                answer = AiClient.translateCall(Prompts.SYS_IN + Prompts.JSON_RULE, user, 16000, true, BUDGET_TAP, "high");
            } else {
                AUTO_SLOTS.acquire();
                try {
                    answer = AiClient.translateCall(Prompts.SYS_IN + Prompts.JSON_RULE, user, 16000, true, BUDGET_IN, null);
                } finally {
                    AUTO_SLOTS.release();
                }
            }
            JSONArray items = new JSONObject(answer).optJSONArray("items");
            String[] got = new String[jobs.size()];
            if (items != null) {
                for (int i = 0; i < items.length(); i++) {
                    JSONObject it = items.optJSONObject(i);
                    if (it == null || !it.has("id") || !(it.opt("uz") instanceof String)) continue;
                    int id = it.optInt("id", -1);
                    if (id >= 0 && id < got.length) got[id] = it.optString("uz").trim();
                }
            }
            boolean all = true;
            for (String g : got) if (g == null) all = false;
            if (all) out = got;
        } catch (Done ignored) {
            // Telegram's translator answered (or not): out holds it
        } catch (Throwable ignored) {
            // stays untranslated; asked again later
        }
        final String[] result = out;
        AndroidUtilities.runOnUIThread(() -> {
            for (int i = 0; i < jobs.size(); i++) {
                Job j = jobs.get(i);
                INFLIGHT.remove(j.key);
                ChatActivity f = j.fragment.get();
                if (result == null) {
                    FAILED.put(j.key, System.currentTimeMillis());
                    continue;
                }
                FAILED.remove(j.key);
                CACHE.put(j.key, result[i]);
                if (!result[i].isEmpty()) uz.addon.bugun.Stats.words(j.text);
                if (result[i].isEmpty()) {
                    if (tap && f != null) bulletin(f, "Bu xabarni tarjima qilish kerak emas", false);
                    continue;
                }
                if (HIDDEN.contains(j.key)) continue;
                if (apply(j.obj, result[i]) && f != null) f.addonRefreshMessage(j.obj);
            }
            if (result == null && tap && !jobs.isEmpty()) {
                ChatActivity f = jobs.get(0).fragment.get();
                if (f != null) bulletin(f, AiClient.anyOn() ? "Tarjima qilib bo'lmadi, keyinroq urinib ko'ring" : "AI kalitlari qo'yilmagan", true);
            }
        });
    }

    /** The original text, and the translation under it. True: the text changed. */
    private static boolean apply(MessageObject obj, String tr) {
        if (TextUtils.isEmpty(tr) || !canTranslate(obj) || tr.equals(APPLIED.get(obj))) return false;
        SpannableStringBuilder sb = new SpannableStringBuilder(obj.messageOwner.message);
        sb.append("\n");
        int start = sb.length();
        sb.append("🌐 ").append(tr);
        sb.setSpan(new Faint(), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        obj.applyNewText(sb);
        APPLIED.put(obj, tr);
        return true;
    }

    /** The translation under a message: the message's own color, faint (the web app's .tr). */
    private static final class Faint extends android.text.style.CharacterStyle {
        @Override
        public void updateDrawState(android.text.TextPaint tp) {
            tp.setAlpha((int) (tp.getAlpha() * 0.62f));
        }
    }

    private static boolean restore(MessageObject obj) {
        if (obj == null || !APPLIED.containsKey(obj)) return false;
        APPLIED.remove(obj);
        if (obj.messageOwner != null && !TextUtils.isEmpty(obj.messageOwner.message)) {
            obj.applyNewText(obj.messageOwner.message);
        }
        return true;
    }

    /** "Tarjima qilish" / "Tarjimani yashirish" in a message's menu. */
    public static void onMenu(ChatActivity fragment, MessageObject obj) {
        if (fragment == null || !canTranslate(obj)) return;
        final int account = fragment.getCurrentAccount();
        final String key = keyOf(account, obj);
        if (APPLIED.containsKey(obj)) {
            HIDDEN.add(key);
            if (restore(obj)) fragment.addonRefreshMessage(obj);
            return;
        }
        HIDDEN.remove(key);
        final String tr = CACHE.get(key);
        if (tr != null && !tr.isEmpty()) {
            if (apply(obj, tr)) fragment.addonRefreshMessage(obj);
            return;
        }
        if (!AiClient.anyOn()) {
            bulletin(fragment, "AI kalitlari qo'yilmagan", true);
            return;
        }
        ask(fragment, obj, account, key, true);
    }

    // --- the chat's menu ------------------------------------------------------------------

    public static void openChatSettings(ChatActivity fragment) {
        if (fragment == null || fragment.getParentActivity() == null) return;
        final int account = fragment.getCurrentAccount();
        final long dialogId = fragment.getDialogId();
        final boolean in = incomingOn(account, dialogId);
        final String out = effectiveOutLang(fragment);
        CharSequence[] items = {
                "Kelgan xabarlar tarjimasi: " + (in ? "yoqilgan" : "o'chiq"),
                "Yozganim qaysi tilda ketadi: " + LANG_NAMES[langIndex(out)]
        };
        AlertDialog.Builder b = new AlertDialog.Builder(fragment.getParentActivity());
        b.setTitle("Tarjima");
        b.setItems(items, (dialog, which) -> {
            if (which == 0) {
                setIncoming(account, dialogId, !in);
                if (!in) {
                    for (MessageObject m : fragment.addonVisibleMessages()) onBind(fragment, m);
                    bulletin(fragment, "Kelgan xabarlar o'zbekchaga tarjima qilinadi", false);
                } else {
                    for (MessageObject m : new ArrayList<>(fragment.messages)) {
                        if (m != null && m.isOut()) continue;
                        if (restore(m)) fragment.addonRefreshMessage(m);
                    }
                    bulletin(fragment, "Kelgan xabarlar tarjimasi o'chirildi", false);
                }
            } else {
                chooseOutLang(fragment, account, dialogId);
            }
        });
        fragment.showDialog(b.create());
    }

    private static void chooseOutLang(ChatActivity fragment, int account, long dialogId) {
        final int cur = langIndex(effectiveOutLang(fragment));
        CharSequence[] items = new CharSequence[LANG_NAMES.length];
        for (int i = 0; i < items.length; i++) items[i] = (i == cur ? "✓ " : "") + LANG_NAMES[i];
        AlertDialog.Builder b = new AlertDialog.Builder(fragment.getParentActivity());
        b.setTitle("Yozganim qaysi tilda ketadi");
        b.setItems(items, (dialog, which) -> {
            setOutLang(account, dialogId, LANGS[which]);
            CtBar.refresh(fragment);
            bulletin(fragment, which == 0 ? "Yuborishda tarjima o'chirildi" : "Yozganingiz " + LANG_NAMES[which].toLowerCase() + " yuboriladi", false);
        });
        fragment.showDialog(b.create());
    }

    static void bulletin(ChatActivity fragment, String text, boolean error) {
        try {
            BulletinFactory.of(fragment).createSimpleBulletin(error ? R.raw.error : R.raw.info, text).show();
        } catch (Throwable ignored) {
        }
    }

    // --- context: the last messages before, only for the AI to get who is who and the tone ----------

    /** On the UI thread (translate.py ctx / _ctx_block): beforeId 0 = the newest. */
    private static String context(ChatActivity f, int beforeId, int most) {
        try {
            if (f == null) return "";
            final int account = f.getCurrentAccount();
            ArrayList<String> lines = new ArrayList<>();
            for (MessageObject m : new ArrayList<>(f.messages)) { // newest first
                if (lines.size() >= most) break;
                if (m == null || m.getId() <= 0 || m.type != MessageObject.TYPE_TEXT) continue;
                if (beforeId > 0 && m.getId() >= beforeId) continue;
                String t = textOf(m);
                if (TextUtils.isEmpty(t) || t.trim().isEmpty()) continue;
                t = t.trim();
                if (t.length() > 300) t = t.substring(0, 300);
                String who = m.isOut() ? "Me (the owner)" : sender(account, m);
                if (TextUtils.isEmpty(who)) who = "?";
                if (who.length() > 40) who = who.substring(0, 40);
                lines.add(0, "[" + who + "]: " + t);
            }
            if (lines.isEmpty()) return "";
            return "Earlier messages in this chat, only to resolve what is unclear (who is who, what a word refers to, "
                    + "the tone). Do not translate them, do not include them in your answer, do not add anything from "
                    + "them to a translation:\n" + TextUtils.join("\n", lines) + "\n\n";
        } catch (Throwable e) {
            return "";
        }
    }

    // --- sending ------------------------------------------------------------------------------

    interface OutDone {
        void done(String text, boolean failed);
    }

    private static final class Out {
        String text;
        boolean done, failed;
        final ArrayList<OutDone> waiters = new ArrayList<>();
    }

    /** "lang\ntext" -> the translation on its way or done: the bar and the send button share it. */
    private static final LruCache<String, Out> OUT_MEMO = new LruCache<>(300);

    /** On the UI thread; cb is called on the UI thread. */
    static void outgoing(ChatActivity f, String text, String lang, OutDone cb) {
        final String k = lang + "\n" + text;
        Out o = OUT_MEMO.get(k);
        if (o != null) {
            if (!o.done) {
                o.waiters.add(cb);
                return;
            }
            if (!o.failed) {
                cb.done(o.text, false);
                return;
            }
        }
        if (!AiClient.anyOn() && !"uzc".equals(lang)) {
            cb.done(null, true);
            return;
        }
        final Out out = new Out();
        out.waiters.add(cb);
        OUT_MEMO.put(k, out);
        final String ctx = context(f, 0, 6);
        AiClient.POOL.execute(() -> {
            String res = null;
            try {
                res = translateOut(text, lang, ctx);
            } catch (Throwable ignored) {
            }
            final String result = res;
            AndroidUtilities.runOnUIThread(() -> {
                out.done = true;
                out.text = result;
                out.failed = result == null;
                if (out.failed && OUT_MEMO.get(k) == out) OUT_MEMO.remove(k); // asked again next time
                for (OutDone w : new ArrayList<>(out.waiters)) {
                    try {
                        w.done(result, result == null);
                    } catch (Throwable ignored) {
                    }
                }
                out.waiters.clear();
            });
        });
    }

    private static boolean bypass;
    private static ChatActivityEnterView sendingView;
    private static final WeakHashMap<ChatActivityEnterView, String> LAST_OUT = new WeakHashMap<>();

    /**
     * Called first thing when the field's text is about to be sent. True: Tarjimon took it
     * (the translation is sent, now or as soon as it is ready; or nothing, when it failed);
     * false: Telegram sends as usual. Never sends the Uzbek or half a translation.
     */
    public static boolean interceptSend(ChatActivityEnterView view, Runnable sendAgain) {
        try {
            if (bypass || view == null) return false;
            final ChatActivity fragment = view.getParentFragment();
            if (fragment == null || view.isEditingMessage() || view.hasAudioToSend()) return false;
            final String lang = effectiveOutLang(fragment);
            if ("off".equals(lang)) return false;
            final EditTextCaption field = view.getEditField();
            if (field == null) return false;
            final Editable ed = field.getText();
            final String original = ed == null ? "" : ed.toString();
            final String src = original.trim();
            if (src.isEmpty() || src.startsWith("/")) return false;
            if (original.equals(LAST_OUT.get(view))) return false; // already the translation (a confirmation asked again)
            final CtBar bar = CtBar.of(fragment);
            if (bar != null && bar.isManual()) { // the translation, corrected by hand: as it is
                bar.sent();
                return false;
            }
            if (sendingView == view) return true; // waiting for the translation: taps do nothing
            final String ready = bar != null ? bar.readyText(src, lang) : null;
            if (ready != null) {
                send(view, ready, sendAgain);
                bar.sent();
                return true;
            }
            sendingView = view;
            field.setAlpha(0.5f);
            outgoing(fragment, src, lang, (text, failed) -> {
                sendingView = null;
                field.setAlpha(1f);
                Editable now = field.getText();
                if (now == null || !original.equals(now.toString())) return; // changed meanwhile: never overwrite, never send
                if (failed) {
                    bulletin(fragment, AiClient.anyOn() ? "Tarjima qilib bo'lmadi: xabar yuborilmadi" : "AI kalitlari qo'yilmagan: xabar yuborilmadi", true);
                    return;
                }
                send(view, text, sendAgain);
                if (bar != null) bar.sent();
            });
            return true;
        } catch (Throwable e) {
            sendingView = null;
            return false;
        }
    }

    /** True while Tarjimon itself is sending a translation (the tone check leaves it alone). */
    public static boolean sending() {
        return bypass;
    }

    private static void send(ChatActivityEnterView view, String text, Runnable sendAgain) {
        view.setFieldText(text);
        LAST_OUT.put(view, text);
        bypass = true;
        try {
            sendAgain.run();
        } finally {
            bypass = false;
        }
    }

    /** On a background thread (translate.py outgoing). */
    private static String translateOut(String text, String lang, String ctx) throws Exception {
        final int li = langIndex(lang);
        String res;
        try {
            if (uz.addon.common.Opt.on(uz.addon.common.Opt.TG_TRANSLATE) && !"uzc".equals(lang)) {
                String[] got = TgTranslate.translate(java.util.Collections.singletonList(text), lang, BUDGET_OUT);
                if (got == null || got[0].isEmpty()) throw new AiClient.Fail("telegram");
                uz.addon.bugun.Stats.words(text);
                return UzText.matchPunct(text, got[0]);
            }
            if (!AiClient.anyOn()) throw new AiClient.Fail("no keys");
            String user = ctx + "Translate into " + TARGET[li] + ".\n<message>\n" + text + "\n</message>";
            res = AiClient.translateCall(Prompts.SYS_OUT, user, 4000, false, BUDGET_OUT, null);
            res = res.replaceAll("^\\s*<message>\\s*|\\s*</message>\\s*$", "").trim();
        } catch (AiClient.Fail e) {
            if (!"uzc".equals(lang)) throw e;
            res = UzText.toCyrillic(text); // Cyrillic needs no translator: spelled letter by letter
        }
        res = UzText.matchPunct(text, res);
        if (res.isEmpty()) throw new AiClient.Fail("empty");
        uz.addon.bugun.Stats.words(text);
        return res;
    }

    /** Leaves runBatch early once Telegram's translator has answered. */
    private static final class Done extends RuntimeException {
        Done() {
            super(null, null, false, false);
        }
    }
}
