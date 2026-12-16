package uz.addon.ghost;

import org.telegram.messenger.DialogObject;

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
}
