package uz.addon.hidden;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

import uz.addon.common.Opt;

/**
 * Hidden chats (35). A hidden chat leaves the chat list and the folders; it is reached
 * from Settings > Maxfiylik > Yashirin chatlar. After the decoy code (33) everything
 * hidden stays hidden and the Maxfiylik page is not shown at all.
 */
public final class Hidden {
    private Hidden() {}

    /** Set by the entry screen: true after the decoy code, false after the real one or a fingerprint. */
    public static volatile boolean decoy;

    public static final int MENU_ID = 177;

    private static Set<String> ids;

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("addon_hidden", Context.MODE_PRIVATE);
    }

    private static synchronized Set<String> ids() {
        if (ids == null) ids = new HashSet<>(prefs().getStringSet("ids", new HashSet<>()));
        return ids;
    }

    private static String key(int account, long dialogId) {
        return account + ":" + dialogId;
    }

    /** True when hidden chats should be left out of lists right now. */
    public static boolean active() {
        if (!decoy && !Opt.on(Opt.HIDDEN_CHATS)) return false;
        synchronized (Hidden.class) {
            return !ids().isEmpty();
        }
    }

    public static boolean canHide() {
        return Opt.on(Opt.HIDDEN_CHATS) && !decoy;
    }

    public static boolean isHidden(int account, long dialogId) {
        if (!active()) return false;
        synchronized (Hidden.class) {
            return ids().contains(key(account, dialogId));
        }
    }

    public static void hide(int account, Collection<Long> dialogIds) {
        synchronized (Hidden.class) {
            for (Long d : dialogIds) if (d != null && d != 0) ids().add(key(account, d));
            save();
        }
        refresh(account);
    }

    public static void unhide(int account, long dialogId) {
        synchronized (Hidden.class) {
            ids().remove(key(account, dialogId));
            save();
        }
        refresh(account);
    }

    public static ArrayList<Long> list(int account) {
        ArrayList<Long> out = new ArrayList<>();
        String prefix = account + ":";
        synchronized (Hidden.class) {
            for (String s : ids()) {
                if (s.startsWith(prefix)) {
                    try {
                        out.add(Long.parseLong(s.substring(prefix.length())));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return out;
    }

    private static final android.util.SparseArray<HashSet<Long>> byAccount = new android.util.SparseArray<>();

    /** Hidden dialog ids of one account, cached until the next change. */
    private static synchronized HashSet<Long> setOf(int account) {
        HashSet<Long> set = byAccount.get(account);
        if (set == null) {
            set = new HashSet<>(list(account));
            byAccount.put(account, set);
        }
        return set;
    }

    /** The same list without hidden chats; the list itself when nothing is hidden. */
    public static synchronized ArrayList<TLRPC.Dialog> filter(int account, ArrayList<TLRPC.Dialog> in) {
        if (in == null || in.isEmpty() || !active()) return in;
        HashSet<Long> set = setOf(account);
        if (set.isEmpty()) return in;
        // The chat list asks for this many times a frame: a list that has not changed gets the
        // same filtered copy back, so no new list is made each time (that made scrolling stutter).
        long sig = 17;
        boolean any = false;
        for (int i = 0, n = in.size(); i < n; i++) {
            TLRPC.Dialog d = in.get(i);
            sig = sig * 31 + System.identityHashCode(d);
            if (d != null && set.contains(d.id)) any = true;
        }
        if (!any) return in;
        sig = sig * 31 + set.hashCode();
        if (cacheIn == in && cacheSig == sig && cacheOut != null) return cacheOut;
        ArrayList<TLRPC.Dialog> out = new ArrayList<>(in.size());
        for (int i = 0, n = in.size(); i < n; i++) {
            TLRPC.Dialog d = in.get(i);
            if (d == null || !set.contains(d.id)) out.add(d);
        }
        cacheIn = in;
        cacheSig = sig;
        cacheOut = out;
        return out;
    }

    private static ArrayList<TLRPC.Dialog> cacheIn, cacheOut;
    private static long cacheSig;

    private static void save() {
        byAccount.clear();
        prefs().edit().putStringSet("ids", new HashSet<>(ids())).apply();
    }

    private static void refresh(int account) {
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(account)
                .postNotificationName(NotificationCenter.dialogsNeedReload));
    }

    /** A chat's name for the hidden list. */
    public static String title(int account, long dialogId) {
        MessagesController mc = MessagesController.getInstance(account);
        if (dialogId > 0) {
            TLRPC.User u = mc.getUser(dialogId);
            return u != null ? org.telegram.messenger.UserObject.getUserName(u) : "Chat";
        }
        TLRPC.Chat c = mc.getChat(-dialogId);
        return c != null && c.title != null ? c.title : "Chat";
    }
}
