package uz.addon.common;

import android.content.SharedPreferences;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SharedConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.utils.proxy.ProxySettings;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * The owner's own MTProto proxy on Railway, switched on at the first start so Telegram sees the
 * server's location. Its address comes from the owner's AI server, so nothing about it is in the
 * source. It is set once; after that the normal proxy settings let it be turned off or changed.
 */
public final class BuiltInProxy {

    private BuiltInProxy() {
    }

    public static void apply() {
        String base = AddonKeys.aiServer().trim();
        String token = AddonKeys.openrouterKey().trim();
        if (base.isEmpty() || token.isEmpty()) return;
        new Thread(() -> {
            for (int attempt = 0; attempt < 3; attempt++) {
                try {
                    JSONObject cfg = fetch(base + "/config", token);
                    if (cfg != null) {
                        String host = cfg.optString("tgProxyHost", "").trim();
                        String secret = cfg.optString("tgProxySecret", "").trim();
                        int port = Integer.parseInt(cfg.optString("tgProxyPort", "0").trim());
                        AndroidUtilities.runOnUIThread(() -> set(host, port, secret));
                        return;
                    }
                } catch (Throwable ignore) {
                }
                try {
                    Thread.sleep(3000);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "addon-proxy").start();
    }

    private static JSONObject fetch(String url, String token) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setUseCaches(false);
            c.setRequestProperty("Authorization", "Bearer " + token);
            if (c.getResponseCode() != 200) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
            return new JSONObject(sb.toString());
        } finally {
            c.disconnect();
        }
    }

    private static void set(String host, int port, String secret) {
        try {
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
