package uz.addon.common;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * The owner's own switches for everything the addon adds, in one place
 * (Settings > Maxfiylik). Each switch has a default; nothing here is ever sent anywhere.
 * The Currency entry code set in the app is kept only as a salted, many times repeated
 * SHA-256, never as the code itself.
 */
public final class Opt {

    private Opt() {
    }

    // --- the switches -------------------------------------------------------------------------
    public static final String FINGERPRINT = "fingerprint";       // 34: open with a fingerprint
    public static final String HIDDEN_CHATS = "hidden_chats";     // 35
    public static final String NO_SCREENSHOT = "no_screenshot";      // screenshots and screen video show black
    public static final String PRIVATE_KEYBOARD = "private_keyboard"; // the keyboard does not learn what is typed
    public static final String CLIP_CLEAR = "clip_clear";            // copied text is cleared after a minute
    public static final String SHAKE_HIDE = "shake_hide";         // 36: shake to go back to Currency
    public static final String GHOST_PRIVATE = "ghost_private";   // 37: no "read" / online in one-to-one chats
    public static final String GHOST_GROUPS = "ghost_groups";     // 37: the same in groups and channels
    public static final String INTRUDER = "intruder";             // 39: photo of whoever types wrong codes
    public static final String KEEP_DELETED = "keep_deleted";     // 42
    public static final String EDIT_HISTORY = "edit_history";     // 43
    public static final String CLEANER = "cleaner";               // 49
    public static final String DAILY_STATS = "daily_stats";       // 54
    public static final String LIVE_RATES = "live_rates";         // 56
    public static final String PRAYER_WEATHER = "prayer_weather"; // 57
    public static final String TONE_CHECK = "tone_check";         // 65
    public static final String PRIVATE_GALLERY = "private_gallery"; // downloads go to the app's own gallery
    public static final String THIEF_TRAP = "thief_trap";         // 72: secret word rings the phone and sends its location
    public static final String TG_TRANSLATE = "tg_translate";     // translate with Telegram's own translator, not AI

    private static SharedPreferences p() {
        return ApplicationLoader.applicationContext.getSharedPreferences("addon_opts", Context.MODE_PRIVATE);
    }

    public static boolean on(String key) {
        return p().getBoolean(key, defaultOf(key));
    }

    public static void set(String key, boolean on) {
        p().edit().putBoolean(key, on).apply();
    }

    // --- times (seconds) ------------------------------------------------------------------------
    /** How long the app may be away before the converter asks for the code again. */
    public static final String LOCK_AFTER = "lock_after_sec";
    /** How long the app may stay open with no touch before it locks and closes itself; 0: never. */
    public static final String AUTO_CLOSE = "auto_close_sec";

    /** Which server Mini Apps and in-app pages go through: 0 off, 1 Europe, 2 US. */
    public static final String MINIAPP_SERVER = "miniapp_server";

    public static int seconds(String key) {
        return p().getInt(key, LOCK_AFTER.equals(key) ? 60 : MINIAPP_SERVER.equals(key) ? 1 : 0);
    }

    public static void setSeconds(String key, int sec) {
        p().edit().putInt(key, sec).apply();
    }

    private static boolean defaultOf(String key) {
        switch (key) {
            case NO_SCREENSHOT:
            case PRIVATE_KEYBOARD:
            case CLIP_CLEAR:
            case LIVE_RATES:
            case CLEANER:
            case PRIVATE_GALLERY:
            case KEEP_DELETED:
            case EDIT_HISTORY:
                return true;
            default:
                return false;
        }
    }

    // --- the Currency entry code ------------------------------------------------------------------
    private static final int CODE_ROUNDS = 20_000;

    public static boolean hasCode() {
        return has("code");
    }

    /** Off the main thread: the hash takes a moment on purpose. */
    public static void setCode(String code) {
        put("code", code);
    }

    public static void clearCode() {
        drop("code");
        drop("decoy"); // a decoy code makes no sense without the real one
    }

    /** Off the main thread. */
    public static boolean codeMatches(String code) {
        return matches("code", code);
    }

    // --- the decoy code (33): opens Telegram with the hidden chats kept hidden ----------------------
    public static boolean hasDecoy() {
        return has("decoy");
    }

    /** Off the main thread. */
    public static void setDecoy(String code) {
        put("decoy", code);
    }

    public static void clearDecoy() {
        drop("decoy");
    }

    /** Off the main thread. */
    public static boolean decoyMatches(String code) {
        return matches("decoy", code);
    }

    private static boolean has(String slot) {
        return !p().getString(slot + "_hash", "").isEmpty();
    }

    private static void put(String slot, String code) {
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        p().edit().putString(slot + "_salt", hex(salt)).putString(slot + "_hash", hex(hash(salt, code, CODE_ROUNDS))).apply();
    }

    private static void drop(String slot) {
        p().edit().remove(slot + "_salt").remove(slot + "_hash").apply();
    }

    private static boolean matches(String slot, String code) {
        String h = p().getString(slot + "_hash", "");
        if (h.isEmpty()) return false;
        byte[] salt = unhex(p().getString(slot + "_salt", ""));
        return MessageDigest.isEqual(hash(salt, code, CODE_ROUNDS), unhex(h));
    }

    private static byte[] hash(byte[] salt, String code, int rounds) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(salt);
            md.update(code.getBytes(StandardCharsets.UTF_8));
            byte[] h = md.digest();
            for (int i = 1; i < rounds; i++) {
                md.update(salt);
                md.update(h);
                h = md.digest();
            }
            return h;
        } catch (Exception e) {
            return new byte[0];
        }
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    private static byte[] unhex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return out;
    }
}
