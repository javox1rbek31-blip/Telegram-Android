package uz.addon.kept;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;

import uz.addon.common.Opt;

/**
 * Deleted messages (42). When the other side deletes a message, it stays on this
 * phone and gets a small "o‘chirildi" mark next to its time.
 */
public final class Kept {
    private Kept() {}

    /** Bit in NotificationCenter.updateInterfaces that asks open chats to redraw their rows. */
    public static final int UPDATE_MASK = 1 << 29;
    public static final String LABEL = "o‘chirildi · ";

    private static final int MAX = 5000;
    private static final String PREFS = "addon_kept";
    private static final String KEY = "ids";

    private static LinkedHashSet<String> ids;

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static synchronized LinkedHashSet<String> ids() {
        if (ids == null) {
            ids = new LinkedHashSet<>();
            String raw = prefs().getString(KEY, "");
            if (!TextUtils.isEmpty(raw)) {
                for (String s : raw.split(",")) {
                    if (!s.isEmpty()) ids.add(s);
                }
            }
        }
        return ids;
    }

    private static String key(int account, long channelId, int mid) {
        return account + ":" + channelId + ":" + mid;
    }

    /**
     * Called for a "messages deleted" update. Returns true when the messages are kept,
     * in which case the caller must not delete them.
     * @param channelId the channel's id for channels and supergroups, 0 for everything else
     */
    public static boolean keep(int account, long channelId, List<Integer> mids) {
        if (mids == null || mids.isEmpty() || !Opt.on(Opt.KEEP_DELETED)) return false;
        final String joined;
        synchronized (Kept.class) {
            LinkedHashSet<String> set = ids();
            for (Integer mid : mids) {
                if (mid != null) set.add(key(account, channelId, mid));
            }
            Iterator<String> it = set.iterator();
            while (set.size() > MAX && it.hasNext()) {
                it.next();
                it.remove();
            }
            joined = TextUtils.join(",", set);
        }
        prefs().edit().putString(KEY, joined).apply();
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(account)
                .postNotificationName(NotificationCenter.updateInterfaces, UPDATE_MASK));
        return true;
    }

    public static boolean isDeleted(MessageObject m) {
        if (m == null || m.messageOwner == null || m.getId() <= 0) return false;
        LinkedHashSet<String> set = ids();
        if (set.isEmpty()) return false;
        long channelId = m.messageOwner.peer_id != null ? m.messageOwner.peer_id.channel_id : 0;
        synchronized (Kept.class) {
            return set.contains(key(m.currentAccount, channelId, m.getId()));
        }
    }

    /** Forget every mark (used by "clear" in settings). */
    public static void clear() {
        synchronized (Kept.class) {
            ids().clear();
        }
        prefs().edit().remove(KEY).apply();
    }

    public static int count() {
        synchronized (Kept.class) {
            return ids().size();
        }
    }

    static List<String> snapshot() {
        synchronized (Kept.class) {
            return new ArrayList<>(ids());
        }
    }
}
