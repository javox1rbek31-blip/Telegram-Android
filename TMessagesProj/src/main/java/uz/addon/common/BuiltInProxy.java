package uz.addon.common;

import android.content.SharedPreferences;

import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SharedConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.utils.proxy.ProxySettings;

/**
 * The owner's own MTProto proxy on Railway, built into the app and switched on at the first start,
 * so Telegram sees the server's location. It is set once; after that the normal proxy settings
 * let it be turned off or changed.
 */
public final class BuiltInProxy {

    private BuiltInProxy() {
    }

    public static void apply() {
        try {
            String host = AddonKeys.tgProxyHost().trim();
            String secret = AddonKeys.tgProxySecret().trim();
            int port;
            try {
                port = Integer.parseInt(AddonKeys.tgProxyPort().trim());
            } catch (Exception e) {
                return;
            }
            if (host.isEmpty() || secret.isEmpty() || port <= 0 || port > 65535) return;
            SharedPreferences prefs = MessagesController.getGlobalMainSettings();
            String sig = host + ":" + port + ":" + secret;
            if (sig.equals(prefs.getString("addon_proxy_sig", ""))) return;
            ProxySettings settings = ProxySettings.builder()
                    .setType(ProxySettings.Type.MTPROTO)
                    .setAddress(host)
                    .setPort(port)
                    .setSecret(secret)
                    .build();
            SharedPreferences.Editor editor = prefs.edit();
            editor.putBoolean("proxy_enabled", true);
            settings.toSharedPreferences(editor);
            editor.putString("addon_proxy_sig", sig);
            editor.commit();
            SharedConfig.currentProxy = SharedConfig.addProxy(new SharedConfig.ProxyInfo(settings));
            ConnectionsManager.setProxySettings(true, settings);
            NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged);
        } catch (Throwable ignore) {
        }
    }
}
