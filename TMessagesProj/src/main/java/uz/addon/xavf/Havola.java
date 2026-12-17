package uz.addon.xavf;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.Uri;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.EditText;
import android.widget.LinearLayout;

import java.net.IDN;
import java.util.ArrayList;
import java.util.Locale;

import uz.addon.common.Page;

/** 30: checks a link on the phone, without opening it. */
public class Havola extends Page {

    private static final String[] BRANDS = {"telegram", "google", "youtube", "instagram", "facebook", "whatsapp", "apple",
            "icloud", "microsoft", "paypal", "binance", "payme", "click", "uzum", "humo", "uzcard", "kapitalbank", "ipakyuli",
            "agrobank", "anorbank", "tbcbank", "beeline", "ucell", "mobiuz", "olx", "steam", "tiktok", "netflix", "amazon"};
    private static final String[][] OFFICIAL = {{"telegram", "telegram.org", "t.me", "telegram.me", "telegra.ph"},
            {"google", "google.com", "google.co.uz", "goo.gl", "g.co"}, {"youtube", "youtube.com", "youtu.be"},
            {"instagram", "instagram.com"}, {"facebook", "facebook.com", "fb.com", "fb.me"}, {"whatsapp", "whatsapp.com", "wa.me"},
            {"apple", "apple.com"}, {"icloud", "icloud.com"}, {"microsoft", "microsoft.com", "live.com", "office.com"},
            {"paypal", "paypal.com"}, {"binance", "binance.com"}, {"payme", "payme.uz"}, {"click", "click.uz"},
            {"uzum", "uzum.uz", "uzumbank.uz"}, {"humo", "humocard.uz"}, {"uzcard", "uzcard.uz"}, {"kapitalbank", "kapitalbank.uz"},
            {"ipakyuli", "ipakyulibank.uz"}, {"agrobank", "agrobank.uz"}, {"anorbank", "anorbank.uz"}, {"tbcbank", "tbcbank.uz"},
            {"beeline", "beeline.uz"}, {"ucell", "ucell.uz"}, {"mobiuz", "mobi.uz"}, {"olx", "olx.uz"},
            {"steam", "steampowered.com", "steamcommunity.com"}, {"tiktok", "tiktok.com"}, {"netflix", "netflix.com"}, {"amazon", "amazon.com"}};
    private static final String[] SHORTENERS = {"bit.ly", "tinyurl.com", "cutt.ly", "is.gd", "t.co", "rb.gy", "shorturl.at", "clck.ru", "ow.ly", "tiny.cc", "s.id", "v.gd"};
    private static final String[] RISKY_TLDS = {"xyz", "top", "click", "icu", "buzz", "monster", "rest", "cyou", "cfd", "sbs", "quest",
            "gq", "tk", "ml", "ga", "cf", "work", "loan", "zip", "mov", "country", "kim", "support", "live"};

    private LinearLayout result;

    @Override
    protected String title() {
        return "Havolani tekshirish";
    }

    @Override
    protected void build(Context c) {
        LinearLayout card = addCard(c);
        card.addView(head(c, "Havola xavfsizmi?"));
        add(card, body(c, "Havolani shu yerga qo‘ying. U ochilmaydi, faqat telefonning o‘zida tekshiriladi va hech qayerga yuborilmaydi."), 4);
        EditText field = input(c, "https://…", false);
        add(card, field, 12);
        add(card, button(c, "Nusxadan qo‘yish", false, v -> {
            ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip = cm == null ? null : cm.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0 && clip.getItemAt(0).getText() != null) {
                field.setText(clip.getItemAt(0).getText());
            }
        }), 10);
        result = new LinearLayout(c);
        result.setOrientation(LinearLayout.VERTICAL);
        add(column, result, 0);
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int d) { }
            public void onTextChanged(CharSequence s, int a, int b, int d) { }
            public void afterTextChanged(Editable s) {
                show(c, s.toString());
            }
        });
    }

    private void show(Context c, String raw) {
        result.removeAllViews();
        if (raw.trim().isEmpty()) return;
        ArrayList<String> notes = new ArrayList<>();
        int level = check(raw.trim(), notes);
        LinearLayout card = card(c);
        result.addView(card);
        card.addView(verdict(c, level, level == 0 ? "Xavfli belgi topilmadi" : level == 1 ? "Ehtiyot bo‘ling" : "Xavfli bo‘lishi mumkin"));
        for (String n : notes) {
            add(card, body(c, "• " + n), 8);
        }
        if (level == 0) {
            add(card, body(c, "Baribir parol, karta raqami yoki SMS kodni faqat o‘zingiz bilgan rasmiy saytga kiriting."), 8);
        }
    }

    /** 0 fine, 1 careful, 2 danger. */
    public static int check(String raw, ArrayList<String> notes) {
        String s = raw;
        if (!s.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) s = "http://" + s;
        Uri uri;
        try {
            uri = Uri.parse(s);
        } catch (Throwable t) {
            notes.add("Bu havolaga o‘xshamaydi.");
            return 1;
        }
        String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            notes.add("Bu havolaga o‘xshamaydi.");
            return 1;
        }
        host = host.toLowerCase(Locale.ROOT);
        int level = 0;
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (scheme.equals("http") && raw.toLowerCase(Locale.ROOT).startsWith("http://")) {
            notes.add("Shifrlanmagan (http). Bunday saytga parol yoki karta ma’lumotini kiritmang.");
            level = Math.max(level, 1);
        } else if (!scheme.equals("http") && !scheme.equals("https") && !scheme.equals("tg")) {
            notes.add("Odatdagi sayt havolasi emas (" + scheme + ").");
            level = Math.max(level, 1);
        }
        if (raw.contains("@") && uri.getUserInfo() != null) {
            notes.add("Havolada «@» bor. Haqiqiy manzil «@» dan keyingi qism: " + host + ".");
            level = 2;
        }
        if (host.matches("^[0-9.]+$") || host.contains(":")) {
            notes.add("Sayt nomi o‘rniga raqamli manzil ishlatilgan. Rasmiy saytlar bunday qilmaydi.");
            level = 2;
        }
        String unicode = host;
        if (host.contains("xn--")) {
            try {
                unicode = IDN.toUnicode(host);
            } catch (Throwable ignore) {
            }
            notes.add("Nomida boshqa alifbo harflari bor (" + unicode + "). Bu taniqli saytni soxtalashtirish usuli.");
            level = 2;
        }
        for (String sh : SHORTENERS) {
            if (host.equals(sh) || host.endsWith("." + sh)) {
                notes.add("Bu qisqartirilgan havola. Qayerga olib borishi ko‘rinmaydi.");
                level = Math.max(level, 1);
            }
        }
        String[] parts = host.split("\\.");
        String tld = parts[parts.length - 1];
        for (String t : RISKY_TLDS) {
            if (tld.equals(t)) {
                notes.add("«." + tld + "» bilan tugaydigan manzillar firibgarlikda ko‘p ishlatiladi.");
                level = Math.max(level, 1);
            }
        }
        if (parts.length > 4 || host.length() > 45) {
            notes.add("Manzil juda uzun va qatlamli. Asosiy sayt: " + base(parts) + ".");
            level = Math.max(level, 1);
        }
        String flat = host.replace("0", "o").replace("1", "l").replace("3", "e").replace("5", "s").replace("rn", "m");
        for (String brand : BRANDS) {
            if (!java.util.regex.Pattern.compile("(^|[.\\-])" + brand).matcher(flat).find() && !close(base(parts), brand)) continue;
            if (isOfficial(brand, host)) {
                notes.add("Bu " + brand + " ning rasmiy manzili.");
                break;
            }
            notes.add("Nomida «" + brand + "» bor, lekin bu uning rasmiy sayti emas. Soxta sayt bo‘lishi mumkin.");
            level = 2;
            break;
        }
        String path = (uri.getPath() == null ? "" : uri.getPath()).toLowerCase(Locale.ROOT);
        if (path.endsWith(".apk") || path.endsWith(".exe") || path.endsWith(".bat") || path.endsWith(".scr")) {
            notes.add("Bu havola dastur faylini yuklab beradi. Notanish joydan o‘rnatmang.");
            level = 2;
        }
        String full = raw.toLowerCase(Locale.ROOT);
        String[] baits = {"login", "verify", "bonus", "prize", "gift", "free", "yutuq", "sovg", "tasdiq", "parol", "password", "karta", "card", "premium", "airdrop", "wallet"};
        for (String b : baits) {
            if (full.contains(b) && level > 0) {
                notes.add("Havolada «" + b + "» so‘zi bor. Sovg‘a yoki tasdiqlash va’da qilish odatiy aldov.");
                break;
            }
        }
        if (notes.isEmpty()) {
            notes.add("Manzil: " + host);
        }
        return level;
    }

    private static boolean isOfficial(String brand, String host) {
        for (String[] row : OFFICIAL) {
            if (!row[0].equals(brand)) continue;
            for (int i = 1; i < row.length; i++) {
                if (host.equals(row[i]) || host.endsWith("." + row[i])) return true;
            }
        }
        return false;
    }

    private static String base(String[] parts) {
        if (parts.length < 2) return parts[0];
        String two = parts[parts.length - 2] + "." + parts[parts.length - 1];
        if (parts.length >= 3 && parts[parts.length - 2].length() <= 3 && parts[parts.length - 1].length() == 2) {
            return parts[parts.length - 3] + "." + two;
        }
        return two;
    }

    /** The site's own name is one letter off a brand (telegrarn, paypai). */
    private static boolean close(String site, String brand) {
        String name = site.split("\\.")[0];
        if (name.equals(brand) || Math.abs(name.length() - brand.length()) > 1 || brand.length() < 5) return false;
        int[] prev = new int[brand.length() + 1];
        int[] cur = new int[brand.length() + 1];
        for (int j = 0; j <= brand.length(); j++) prev[j] = j;
        for (int i = 1; i <= name.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= brand.length(); j++) {
                int cost = name.charAt(i - 1) == brand.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[brand.length()] == 1;
    }
}
