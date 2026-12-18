package uz.addon.ghost;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import uz.addon.common.Opt;

/**
 * Ghost mode (37). Messages still turn read on this phone, but Telegram's servers
 * are not told, so the other side keeps seeing them as unread, sees no "typing…"
 * and no "online". One switch for one-to-one chats, one for groups and channels.
 */
public final class Ghost {
    private Ghost() {}

    /** True when this chat's "read", "typing" and "listened" signals stay on the phone. */
    public static boolean hides(long dialogId) {
        if (dialogId == 0) return false;
        boolean privateChat = dialogId > 0 || DialogObject.isEncryptedDialog(dialogId);
        return Opt.on(privateChat ? Opt.GHOST_PRIVATE : Opt.GHOST_GROUPS);
    }

    /** True when "online" should not be sent at all. */
    public static boolean hidesOnline() {
        return Opt.on(Opt.GHOST_PRIVATE) || Opt.on(Opt.GHOST_GROUPS);
    }

    private static final android.util.LongSparseArray<Long> lastReply = new android.util.LongSparseArray<>();

    /** True for the requests that put a new message of his into a chat. */
    public static boolean isSend(TLObject req) {
        return req instanceof TLRPC.TL_messages_sendMessage || req instanceof TLRPC.TL_messages_sendMedia
                || req instanceof TLRPC.TL_messages_sendMultiMedia || req instanceof TLRPC.TL_messages_forwardMessages
                || req instanceof TLRPC.TL_messages_sendInlineBotResult;
    }

    /**
     * He wrote in a ghost chat. A reply shows he has seen the chat anyway, so, as Telegram
     * itself does on a reply, Telegram's servers are now told the chat is read. Otherwise the
     * servers still count it unread and the chat turns unread again on this phone.
     */
    public static void replied(int account, long dialogId) {
        if (dialogId == 0 || DialogObject.isEncryptedDialog(dialogId) || !hides(dialogId)) return;
        AndroidUtilities.runOnUIThread(() -> {
            long now = System.currentTimeMillis();
            long key = dialogId * 16 + account;
            Long last = lastReply.get(key);
            if (last != null && now - last < 2000) return;
            lastReply.put(key, now);
            // At this moment the new message still has its temporary (negative) number, so the
            // chat's newest number is only known once Telegram's servers have taken the message.
            markRead(account, dialogId, 0);
        });
    }

    private static void markRead(int account, long dialogId, int tries) {
        MessagesController mc = MessagesController.getInstance(account);
        TLRPC.Dialog d = mc.dialogs_dict.get(dialogId);
        if (d == null) return;
        if (d.top_message <= 0) {
            if (tries < 30) AndroidUtilities.runOnUIThread(() -> markRead(account, dialogId, tries + 1), 1000);
            return;
        }
        int max = Math.max(d.top_message, d.read_inbox_max_id);
        TLRPC.InputPeer peer = mc.getInputPeer(dialogId);
        if (peer == null) return;
        TLObject req;
        if (peer instanceof TLRPC.TL_inputPeerChannel) {
            TLRPC.TL_channels_readHistory r = new TLRPC.TL_channels_readHistory();
            r.channel = mc.getInputChannel(-dialogId);
            r.max_id = max;
            req = r;
        } else {
            TLRPC.TL_messages_readHistory r = new TLRPC.TL_messages_readHistory();
            r.peer = peer;
            r.max_id = max;
            req = r;
        }
        ConnectionsManager.getInstance(account).sendRequest(req, (res, err) -> {
            if (res instanceof TLRPC.TL_messages_affectedMessages) {
                TLRPC.TL_messages_affectedMessages a = (TLRPC.TL_messages_affectedMessages) res;
                AndroidUtilities.runOnUIThread(() -> mc.processNewDifferenceParams(-1, a.pts, -1, a.pts_count));
            }
        });
    }
}
