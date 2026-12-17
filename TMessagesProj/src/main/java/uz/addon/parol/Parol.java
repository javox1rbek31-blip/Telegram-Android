package uz.addon.parol;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.PersistableBundle;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.FlagSecureReason;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

import uz.addon.common.Page;

/** 59: a password notebook. Locked with a key kept in the phone's secure chip; never leaves the phone. */
public class Parol extends Page {

    private static final String ALIAS = "addon_parol_key";
    private FlagSecureReason secure;
    private JSONArray items = new JSONArray();
    private boolean[] shown = new boolean[0];

    @Override
    protected String title() {
        return "Parollar daftari";
    }

    @Override
    public boolean onFragmentCreate() {
        items = load();
        return super.onFragmentCreate();
    }

    @Override
    protected void build(Context c) {
        if (secure == null && getParentActivity() != null) {
            secure = new FlagSecureReason(getParentActivity().getWindow(), () -> true);
            secure.attach();
        }
        if (shown.length != items.length()) shown = new boolean[items.length()];
        LinearLayout top = addCard(c);
        top.addView(head(c, "Parollaringiz shu yerda, shifrlangan"));
        add(top, body(c, "Ular faqat shu telefonda turadi, hech qayerga yuborilmaydi. Ekran rasmini olib bo‘lmaydi."), 4);
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.addView(button(c, "Yangi parol", true, v -> edit(-1)), new LinearLayout.LayoutParams(0, -2, 1f));
        View gap = new View(c);
        row.addView(gap, new LinearLayout.LayoutParams(AndroidUtilities.dp(8), 1));
        row.addView(button(c, "Parol o‘ylab topish", false, v -> {
            String p = generate(16);
            copy(c, p);
        }), new LinearLayout.LayoutParams(0, -2, 1f));
        add(top, row, 12);

        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.optJSONObject(i);
            if (o == null) continue;
            final int index = i;
            LinearLayout card = addCard(c);
            card.addView(head(c, o.optString("site", "—")));
            if (!o.optString("login").isEmpty()) add(card, body(c, o.optString("login")), 2);
            String pass = o.optString("pass");
            TextView p = text(c, shown[i] ? pass : mask(pass), 17, Theme.key_windowBackgroundWhiteBlackText, true);
            p.setTypeface(android.graphics.Typeface.MONOSPACE);
            add(card, p, 8);
            if (!o.optString("note").isEmpty()) add(card, body(c, o.optString("note")), 6);
            LinearLayout actions = new LinearLayout(c);
            actions.setOrientation(LinearLayout.HORIZONTAL);
            actions.addView(button(c, shown[i] ? "Yashirish" : "Ko‘rsatish", false, v -> {
                shown[index] = !shown[index];
                rebuild();
            }), new LinearLayout.LayoutParams(0, -2, 1f));
            actions.addView(new View(c), new LinearLayout.LayoutParams(AndroidUtilities.dp(6), 1));
            actions.addView(button(c, "Nusxa", false, v -> copy(c, pass)), new LinearLayout.LayoutParams(0, -2, 1f));
            actions.addView(new View(c), new LinearLayout.LayoutParams(AndroidUtilities.dp(6), 1));
            actions.addView(button(c, "Tahrir", false, v -> edit(index)), new LinearLayout.LayoutParams(0, -2, 1f));
            add(card, actions, 10);
        }
    }

    private void edit(int index) {
        Context c = getParentActivity();
        if (c == null) return;
        JSONObject o = index >= 0 ? items.optJSONObject(index) : new JSONObject();
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(8), AndroidUtilities.dp(20), 0);
        EditText site = input(c, "Qayerga (masalan: Gmail)", false);
        EditText login = input(c, "Login yoki email", false);
        EditText pass = input(c, "Parol", false);
        EditText note = input(c, "Izoh (ixtiyoriy)", true);
        site.setText(o.optString("site"));
        login.setText(o.optString("login"));
        pass.setText(o.optString("pass"));
        note.setText(o.optString("note"));
        add(box, site, 0);
        add(box, login, 8);
        add(box, pass, 8);
        add(box, note, 8);
        TextView gen = button(c, "Kuchli parol qo‘yish", false, v -> pass.setText(generate(16)));
        add(box, gen, 8);
        AlertDialog.Builder b = new AlertDialog.Builder(c);
        b.setTitle(index >= 0 ? "Tahrirlash" : "Yangi parol");
        b.setView(box);
        b.setPositiveButton("Saqlash", (d, w) -> {
            try {
                JSONObject n = new JSONObject();
                n.put("site", site.getText().toString().trim());
                n.put("login", login.getText().toString().trim());
                n.put("pass", pass.getText().toString());
                n.put("note", note.getText().toString().trim());
                if (n.optString("site").isEmpty() && n.optString("pass").isEmpty()) return;
                if (index >= 0) items.put(index, n);
                else items.put(n);
                save(items);
                rebuild();
            } catch (Throwable t) {
                FileLog.e(t);
            }
        });
        if (index >= 0) {
            b.setNeutralButton("O‘chirish", (d, w) -> {
                items.remove(index);
                save(items);
                rebuild();
            });
        }
        b.setNegativeButton("Bekor", null);
        AlertDialog dialog = b.create();
        showDialog(dialog);
        if (index >= 0) {
            TextView del = (TextView) dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            if (del != null) del.setTextColor(Theme.getColor(Theme.key_text_RedBold));
        }
    }

    private void copy(Context c, String value) {
        ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return;
        ClipData clip = ClipData.newPlainText("", value);
        if (Build.VERSION.SDK_INT >= 33) {
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
            clip.getDescription().setExtras(extras);
        }
        cm.setPrimaryClip(clip);
        BulletinFactory.of(this).createSimpleBulletin(org.telegram.messenger.R.raw.copy, "Nusxalandi. 30 soniyadan keyin o‘chadi.").show();
        AndroidUtilities.runOnUIThread(() -> {
            try {
                ClipData now = cm.getPrimaryClip();
                if (now != null && now.getItemCount() > 0 && value.contentEquals(String.valueOf(now.getItemAt(0).getText()))) {
                    if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip();
                    else cm.setPrimaryClip(ClipData.newPlainText("", ""));
                }
            } catch (Throwable ignore) {
            }
        }, 30000);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (secure != null) secure.attach();
    }

    @Override
    public void onPause() {
        super.onPause();
        if (secure != null) secure.detach();
        shown = new boolean[items.length()];
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        if (secure != null) secure.detach();
    }

    private static String mask(String s) {
        return s.isEmpty() ? "—" : "••••••••••";
    }

    public static String generate(int len) {
        String abc = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789!@#$%&*?";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < len; i++) sb.append(abc.charAt(r.nextInt(abc.length())));
        return sb.toString();
    }

    // --- storage: AES-GCM, key in Android Keystore --------------------------------------------------

    private static File file() {
        File dir = new File(ApplicationLoader.applicationContext.getFilesDir(), "addon");
        dir.mkdirs();
        return new File(dir, "parol.bin");
    }

    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(ALIAS)) return (SecretKey) ks.getKey(ALIAS, null);
        KeyGenerator kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return kg.generateKey();
    }

    private static JSONArray load() {
        File f = file();
        if (!f.exists()) return new JSONArray();
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] all = new byte[(int) f.length()];
            int read = 0;
            while (read < all.length) {
                int n = in.read(all, read, all.length - read);
                if (n < 0) break;
                read += n;
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, all, 0, 12));
            byte[] plain = cipher.doFinal(all, 12, all.length - 12);
            return new JSONArray(new String(plain, StandardCharsets.UTF_8));
        } catch (Throwable t) {
            FileLog.e(t);
            return new JSONArray();
        }
    }

    private static void save(JSONArray items) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            byte[] iv = cipher.getIV();
            byte[] data = cipher.doFinal(items.toString().getBytes(StandardCharsets.UTF_8));
            File tmp = new File(file().getPath() + ".tmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(iv);
                out.write(data);
                out.getFD().sync();
            }
            if (!tmp.renameTo(file())) {
                file().delete();
                tmp.renameTo(file());
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
    }
}
