package uz.addon.tarjimon;

import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Telegram's own translation (messages.translateText), used when it is chosen in the settings. */
final class TgTranslate {
    private TgTranslate() {
    }

    /** On a background thread. Null when Telegram did not translate. */
    static String[] translate(List<String> texts, String toLang, long budgetMs) {
        if (texts.isEmpty()) return new String[0];
        TLRPC.TL_messages_translateText req = new TLRPC.TL_messages_translateText();
        req.flags |= 2;
        for (String t : texts) {
            TLRPC.TL_textWithEntities x = new TLRPC.TL_textWithEntities();
            x.text = t;
            req.text.add(x);
        }
        req.to_lang = toLang;
        final String[][] out = {null};
        CountDownLatch done = new CountDownLatch(1);
        ConnectionsManager.getInstance(UserConfig.selectedAccount).sendRequest(req, (res, err) -> {
            try {
                if (res instanceof TLRPC.TL_messages_translateResult) {
                    List<TLRPC.TL_textWithEntities> r = ((TLRPC.TL_messages_translateResult) res).result;
                    if (r != null && r.size() == texts.size()) {
                        String[] got = new String[r.size()];
                        for (int i = 0; i < got.length; i++) got[i] = r.get(i) == null || r.get(i).text == null ? "" : r.get(i).text.trim();
                        out[0] = got;
                    }
                }
            } finally {
                done.countDown();
            }
        });
        try {
            done.await(budgetMs, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
        }
        return out[0];
    }
}
