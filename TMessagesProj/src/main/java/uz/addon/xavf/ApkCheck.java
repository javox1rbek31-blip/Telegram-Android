package uz.addon.xavf;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.widget.ImageView;
import android.widget.LinearLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.Utilities;
import org.telegram.ui.Components.LayoutHelper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Locale;

import uz.addon.common.Page;

/** 29: looks inside an .apk before you install it. Nothing leaves the phone. */
public class ApkCheck extends Page {

    private static final int PICK = 8101;

    /** permission → [level, plain words] */
    private static final String[][] PERMS = {
            {"android.permission.READ_SMS", "2", "SMS xabarlaringizni o‘qiydi (bank kodlari ham)"},
            {"android.permission.RECEIVE_SMS", "2", "Kelgan SMSlarni ushlaydi (bank kodlari ham)"},
            {"android.permission.SEND_SMS", "2", "Sizning nomingizdan SMS yuboradi"},
            {"android.permission.BIND_ACCESSIBILITY_SERVICE", "2", "Ekraningizni o‘qib, o‘zi tugma bosa oladi"},
            {"android.permission.BIND_DEVICE_ADMIN", "2", "Telefon boshqaruvchisi bo‘lib, o‘chirishni qiyinlashtiradi"},
            {"android.permission.SYSTEM_ALERT_WINDOW", "1", "Boshqa ilovalar ustidan oyna chiqaradi (soxta oyna bo‘lishi mumkin)"},
            {"android.permission.REQUEST_INSTALL_PACKAGES", "1", "Boshqa ilovalarni o‘rnata oladi"},
            {"android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", "2", "Barcha bildirishnomalaringizni o‘qiydi"},
            {"android.permission.READ_CALL_LOG", "1", "Qo‘ng‘iroqlar tarixini o‘qiydi"},
            {"android.permission.CALL_PHONE", "1", "O‘zi qo‘ng‘iroq qila oladi"},
            {"android.permission.READ_CONTACTS", "1", "Kontaktlaringizni o‘qiydi"},
            {"android.permission.RECORD_AUDIO", "1", "Mikrofondan yozadi"},
            {"android.permission.CAMERA", "1", "Kameradan foydalanadi"},
            {"android.permission.ACCESS_FINE_LOCATION", "1", "Aniq joylashuvingizni biladi"},
            {"android.permission.ACCESS_BACKGROUND_LOCATION", "2", "Ilova yopiq bo‘lsa ham joylashuvingizni kuzatadi"},
            {"android.permission.READ_PHONE_STATE", "1", "Telefon raqami va qurilma ma’lumotini oladi"},
            {"android.permission.QUERY_ALL_PACKAGES", "1", "Telefondagi barcha ilovalar ro‘yxatini ko‘radi"},
            {"android.permission.MANAGE_EXTERNAL_STORAGE", "1", "Telefondagi barcha fayllarga kiradi"},
            {"android.permission.RECEIVE_BOOT_COMPLETED", "0", "Telefon yonganda o‘zi ishga tushadi"},
    };
    private static final String[][] KNOWN = {{"telegram", "org.telegram."}, {"whatsapp", "com.whatsapp"}, {"instagram", "com.instagram."},
            {"youtube", "com.google.android.youtube"}, {"payme", "uz.dida.payme"}, {"click", "air.com.ssdsoftwaresolutions.clickuz"},
            {"uzum", "uz.uzum"}, {"google", "com.google."}};

    private LinearLayout result;

    @Override
    protected String title() {
        return "APK tekshiruvi";
    }

    @Override
    protected void build(Context c) {
        LinearLayout card = addCard(c);
        card.addView(head(c, "O‘rnatishdan oldin tekshiring"));
        add(card, body(c, "APK faylni tanlang. Ichidagi ruxsatlar telefonning o‘zida o‘qiladi, fayl hech qayerga yuborilmaydi va o‘rnatilmaydi."), 4);
        add(card, button(c, "APK faylni tanlash", true, v -> pick()), 12);
        ArrayList<File> recent = recentApks();
        if (!recent.isEmpty()) {
            add(card, text(c, "Telegramda yuklanganlar", 13, org.telegram.ui.ActionBar.Theme.key_windowBackgroundWhiteGrayText, true), 14);
            for (File f : recent) {
                add(card, button(c, f.getName(), false, v -> analyse(c, f, f.getName())), 6);
            }
        }
        result = new LinearLayout(c);
        result.setOrientation(LinearLayout.VERTICAL);
        add(column, result, 0);
    }

    private void pick() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/vnd.android.package-archive", "application/octet-stream"});
        try {
            startActivityForResult(i, PICK);
        } catch (Throwable ignore) {
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != PICK || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        Context c = getParentActivity();
        if (c == null) return;
        Uri uri = data.getData();
        Utilities.globalQueue.postRunnable(() -> {
            File tmp = new File(c.getCacheDir(), "addon_check.apk");
            try (InputStream in = c.getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while (in != null && (n = in.read(buf)) > 0) out.write(buf, 0, n);
            } catch (Throwable t) {
                return;
            }
            AndroidUtilities.runOnUIThread(() -> analyse(c, tmp, uri.getLastPathSegment()));
        });
    }

    private static ArrayList<File> recentApks() {
        ArrayList<File> out = new ArrayList<>();
        File[] dirs = {FileLoader.getDirectory(FileLoader.MEDIA_DIR_DOCUMENT), FileLoader.getDirectory(FileLoader.MEDIA_DIR_FILES)};
        for (File d : dirs) {
            File[] list = d == null ? null : d.listFiles();
            if (list == null) continue;
            for (File f : list) {
                if (f.getName().toLowerCase(Locale.ROOT).endsWith(".apk") && out.size() < 6) out.add(f);
            }
        }
        return out;
    }

    private void analyse(Context c, File file, String name) {
        result.removeAllViews();
        LinearLayout card = card(c);
        result.addView(card, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));
        PackageManager pm = c.getPackageManager();
        int flags = PackageManager.GET_PERMISSIONS | PackageManager.GET_SERVICES | PackageManager.GET_RECEIVERS;
        PackageInfo info;
        try {
            info = pm.getPackageArchiveInfo(file.getAbsolutePath(), flags);
        } catch (Throwable t) {
            info = null;
        }
        if (info == null || info.applicationInfo == null) {
            card.addView(verdict(c, 2, "Bu to‘g‘ri APK emas yoki buzilgan"));
            add(card, body(c, "Fayl ochilmadi. Bunday faylni o‘rnatmang."), 8);
            return;
        }
        ApplicationInfo ai = info.applicationInfo;
        ai.sourceDir = file.getAbsolutePath();
        ai.publicSourceDir = file.getAbsolutePath();
        String label;
        try {
            label = String.valueOf(pm.getApplicationLabel(ai));
        } catch (Throwable t) {
            label = info.packageName;
        }

        LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(android.view.Gravity.CENTER_VERTICAL);
        try {
            Drawable icon = pm.getApplicationIcon(ai);
            ImageView iv = new ImageView(c);
            iv.setImageDrawable(icon);
            top.addView(iv, LayoutHelper.createLinear(48, 48, 0, 0, 12, 0));
        } catch (Throwable ignore) {
        }
        LinearLayout names = new LinearLayout(c);
        names.setOrientation(LinearLayout.VERTICAL);
        names.addView(head(c, label));
        names.addView(body(c, info.packageName + "  ·  " + (info.versionName == null ? "?" : info.versionName)));
        top.addView(names);
        card.addView(top);

        ArrayList<String> notes = new ArrayList<>();
        int level = 0;
        String lower = label.toLowerCase(Locale.ROOT);
        for (String[] k : KNOWN) {
            if (lower.contains(k[0]) && !info.packageName.startsWith(k[1])) {
                notes.add("Nomi «" + label + "», lekin u asl " + k[0] + " ilovasi emas. Soxta ilova bo‘lishi mumkin.");
                level = 2;
            }
        }
        boolean installed = false;
        try {
            pm.getPackageInfo(info.packageName, 0);
            installed = true;
        } catch (Throwable ignore) {
        }
        if (installed) notes.add("Bu ilova telefoningizda allaqachon bor, bu fayl uni yangilaydi.");
        if (ai.targetSdkVersion > 0 && ai.targetSdkVersion < 26) {
            notes.add("Juda eski Android uchun yozilgan. Bu himoyani chetlab o‘tish usuli bo‘lishi mumkin.");
            level = Math.max(level, 1);
        }
        if (info.services != null) {
            for (ServiceInfo s : info.services) {
                if ("android.permission.BIND_ACCESSIBILITY_SERVICE".equals(s.permission)) addPerm(notes, s.permission);
                if ("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE".equals(s.permission)) addPerm(notes, s.permission);
            }
        }
        if (info.receivers != null) {
            for (android.content.pm.ActivityInfo r : info.receivers) {
                if ("android.permission.BIND_DEVICE_ADMIN".equals(r.permission)) addPerm(notes, r.permission);
            }
        }
        int dangerous = 0;
        if (info.requestedPermissions != null) {
            for (String p : info.requestedPermissions) addPerm(notes, p);
        }
        for (String n : notes) {
            for (String[] p : PERMS) {
                if (n.equals("• " + p[2])) {
                    int l = Integer.parseInt(p[1]);
                    if (l == 2) dangerous++;
                    level = Math.max(level, l == 2 ? 1 : 0);
                }
            }
        }
        if (dangerous >= 2) level = 2;
        add(card, verdict(c, level, level == 0 ? "Xavfli belgi topilmadi" : level == 1 ? "Ehtiyot bo‘ling" : "O‘rnatmaslik tavsiya etiladi"), 12);
        for (String n : notes) add(card, body(c, n.startsWith("•") ? n : "• " + n), 6);
        String sha = sha256(file);
        if (sha != null) add(card, body(c, "SHA-256: " + sha.substring(0, 16) + "…"), 10);
        add(card, body(c, "Eng xavfsizi: ilovalarni faqat Google Play yoki rasmiy saytdan o‘rnatish."), 8);
    }

    private static void addPerm(ArrayList<String> notes, String perm) {
        for (String[] p : PERMS) {
            if (p[0].equals(perm)) {
                String line = "• " + p[2];
                if (!notes.contains(line)) notes.add(line);
            }
        }
    }

    private static String sha256(File f) {
        try (InputStream in = new java.io.FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format(Locale.ROOT, "%02x", b));
            return sb.toString();
        } catch (Throwable t) {
            return null;
        }
    }
}
