package uz.addon.tuzoq;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.widget.EditText;
import android.widget.LinearLayout;

import org.telegram.messenger.R;
import org.telegram.ui.Components.BulletinFactory;

import java.util.ArrayList;

import uz.addon.common.Opt;
import uz.addon.common.Page;

public class TuzoqPage extends Page {

    @Override
    protected String title() {
        return "O‘g‘ri tuzog‘i";
    }

    @Override
    protected void build(Context c) {
        LinearLayout about = addCard(c);
        about.addView(head(c, "Telefon yo‘qolsa yoki o‘g‘irlansa"));
        add(about, body(c, "Boshqa telefondan maxfiy so‘zni yuboring:\n"
                + "• SMS orqali shu telefon raqamiga, yoki\n"
                + "• akkauntingiz bilan boshqa qurilmadan Telegramdagi «Saqlangan xabarlar»ga.\n\n"
                + "Telefon 2 daqiqa eng baland ovozda jiringlaydi (ovozni pasaytirib bo‘lmaydi) va joylashuvini yuboradi: SMSga SMS bilan, Telegramga «Saqlangan xabarlar»ga xarita bilan."), 6);
        add(about, body(c, "Telefon o‘chirilgan bo‘lsa ishlamaydi. Telegram orqali ishlashi uchun ilova internetga ulanib turishi kerak. SMS javobi oddiy SMS narxida."), 8);

        LinearLayout set = addCard(c);
        boolean on = Opt.on(Opt.THIEF_TRAP);
        set.addView(verdict(c, Tuzoq.active() ? 0 : 1, Tuzoq.active() ? "Tuzoq yoqilgan" : "Tuzoq o‘chiq"));
        EditText word = input(c, "Maxfiy so‘z (kamida 4 harf)", false);
        word.setText(Tuzoq.secret());
        add(set, word, 12);
        add(set, body(c, "Tasodifan yozilmaydigan so‘z tanlang, masalan: Qayerdasan2026"), 4);
        add(set, button(c, on ? "Saqlash" : "Saqlash va yoqish", true, v -> {
            String w = word.getText().toString().trim();
            if (w.length() < 4) {
                BulletinFactory.of(this).createSimpleBulletin(R.drawable.msg_info, "So‘z kamida 4 harf bo‘lsin").show();
                return;
            }
            Tuzoq.setSecret(w);
            Opt.set(Opt.THIEF_TRAP, true);
            askPermissions();
            rebuild();
        }), 12);
        if (on) {
            add(set, button(c, "O‘chirish", false, v -> {
                Opt.set(Opt.THIEF_TRAP, false);
                Tuzoq.stop();
                rebuild();
            }), 8);
        }
        if (Tuzoq.ringing()) {
            add(set, button(c, "Signalni to‘xtatish", true, v -> {
                Tuzoq.stop();
                rebuild();
            }), 8);
        }
        ArrayList<String> missing = missing(c);
        if (on && !missing.isEmpty()) {
            LinearLayout warn = addCard(c);
            warn.addView(verdict(c, 1, "Ruxsat yetishmaydi"));
            for (String m : missing) add(warn, body(c, "• " + m), 6);
            add(warn, button(c, "Ruxsat berish", true, v -> askPermissions()), 10);
            if (Build.VERSION.SDK_INT >= 29 && c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                add(warn, body(c, "Joylashuv uchun ochilgan oynada «Har doim ruxsat berish»ni tanlang."), 6);
            }
        }
    }

    private static ArrayList<String> missing(Context c) {
        ArrayList<String> out = new ArrayList<>();
        if (c.checkSelfPermission(Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) out.add("SMSni qabul qilish (maxfiy so‘zni ko‘rish uchun)");
        if (c.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) out.add("SMS yuborish (joylashuvni qaytarish uchun)");
        if (c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) out.add("Joylashuv");
        else if (Build.VERSION.SDK_INT >= 29 && c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED) out.add("Joylashuv «har doim» (ilova yopiq paytda ham)");
        return out;
    }

    private void askPermissions() {
        Activity a = getParentActivity();
        if (a == null || Build.VERSION.SDK_INT < 23) return;
        if (a.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                && Build.VERSION.SDK_INT >= 29
                && a.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) != PackageManager.PERMISSION_GRANTED
                && a.checkSelfPermission(Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED) {
            a.requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 7722);
            return;
        }
        a.requestPermissions(new String[]{Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS,
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 7721);
    }

    @Override
    public void onResume() {
        super.onResume();
        rebuild();
    }
}
