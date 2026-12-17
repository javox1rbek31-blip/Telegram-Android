package uz.addon.rus;

import android.content.Context;
import android.content.SharedPreferences;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;

import java.util.ArrayList;
import java.util.Locale;
import java.util.Random;

import uz.addon.common.AiClient;
import uz.addon.common.Page;
import uz.addon.common.Press;

/** 80: Russian word cards with spaced review. Words you miss come back sooner. */
public class Kartalar extends Page {

    private static final String BUILT_IN =
            "привет|salom;спасибо|rahmat;пожалуйста|iltimos / marhamat;да|ha;нет|yo‘q;хорошо|yaxshi;плохо|yomon;извините|kechirasiz;"
            + "здравствуйте|assalomu alaykum (hurmat bilan);до свидания|xayr;как дела?|ishlar qalay?;меня зовут…|mening ismim…;"
            + "я не понимаю|tushunmayapman;повторите, пожалуйста|iltimos, takrorlang;медленнее|sekinroq;сколько стоит?|qancha turadi?;"
            + "дорого|qimmat;дёшево|arzon;деньги|pul;работа|ish;дом|uy;семья|oila;друг|do‘st;мама|ona;папа|ota;брат|aka / uka;сестра|opa / singil;"
            + "сегодня|bugun;завтра|ertaga;вчера|kecha;сейчас|hozir;потом|keyin;утро|ertalab;вечер|kechqurun;ночь|tun;день|kun;неделя|hafta;"
            + "месяц|oy;год|yil;время|vaqt;где?|qayerda?;когда?|qachon?;почему?|nega?;что?|nima?;кто?|kim?;как?|qanday?;сколько?|qancha?;"
            + "вода|suv;хлеб|non;чай|choy;еда|ovqat;магазин|do‘kon;улица|ko‘cha;город|shahar;машина|mashina;автобус|avtobus;"
            + "остановка|bekat;дорога|yo‘l;направо|o‘ngga;налево|chapga;прямо|to‘g‘riga;рядом|yaqinda;далеко|uzoqda;"
            + "большой|katta;маленький|kichik;новый|yangi;старый|eski;быстро|tez;медленно|sekin;много|ko‘p;мало|kam;"
            + "хочу|xohlayman;могу|qila olaman;надо|kerak;знаю|bilaman;не знаю|bilmayman;люблю|yaxshi ko‘raman;помогите!|yordam bering!;"
            + "больница|kasalxona;врач|shifokor;аптека|dorixona;телефон|telefon;позвоните мне|menga qo‘ng‘iroq qiling;напишите мне|menga yozing;"
            + "договорились|kelishdik;подождите|kutib turing;быстрее|tezroq;зачем?|nima uchun?;конечно|albatta;может быть|balki;"
            + "правильно|to‘g‘ri;неправильно|noto‘g‘ri;вопрос|savol;ответ|javob;слово|so‘z;язык|til;учиться|o‘qimoq;работать|ishlamoq;"
            + "идти|bormoq;прийти|kelmoq;купить|sotib olmoq;продать|sotmoq;платить|to‘lamoq;отдыхать|dam olmoq;спать|uxlamoq;есть|yemoq;"
            + "пить|ichmoq;говорить|gapirmoq;слушать|tinglamoq;смотреть|qaramoq;думать|o‘ylamoq;ждать|kutmoq;начать|boshlamoq;закончить|tugatmoq;"
            + "красивый|chiroyli;интересно|qiziq;скучно|zerikarli;трудно|qiyin;легко|oson;тепло|issiq;холодно|sovuq;дождь|yomg‘ir;снег|qor;"
            + "открыто|ochiq;закрыто|yopiq;вход|kirish;выход|chiqish;касса|kassa;скидка|chegirma;сдача|qaytim;чек|chek;карта|karta;наличные|naqd pul";

    private static final String PREFS = "addon_rus";
    private final Random random = new Random();
    private ArrayList<String[]> words = new ArrayList<>();
    private String[] current;
    private boolean revealed;
    private TextToSpeech tts;
    private boolean ttsReady;

    @Override
    protected String title() {
        return "Rus tili kartalari";
    }

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    @Override
    public boolean onFragmentCreate() {
        loadWords();
        tts = new TextToSpeech(ApplicationLoader.applicationContext, s -> {
            if (s == TextToSpeech.SUCCESS && tts != null) {
                ttsReady = tts.isLanguageAvailable(new Locale("ru")) >= TextToSpeech.LANG_AVAILABLE;
                if (ttsReady) tts.setLanguage(new Locale("ru"));
            }
        });
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        if (tts != null) {
            tts.shutdown();
            tts = null;
        }
    }

    private void loadWords() {
        words.clear();
        for (String pair : BUILT_IN.split(";")) {
            String[] p = pair.split("\\|");
            if (p.length == 2) words.add(p);
        }
        try {
            JSONArray extra = new JSONArray(prefs().getString("extra", "[]"));
            for (int i = 0; i < extra.length(); i++) {
                JSONArray p = extra.optJSONArray(i);
                if (p != null && p.length() == 2) words.add(new String[]{p.optString(0), p.optString(1)});
            }
        } catch (Throwable ignore) {
        }
    }

    /** Leitner box 0..5 per word; due time in days. */
    private int box(String ru) {
        return prefs().getInt("b_" + ru, 0);
    }

    private long due(String ru) {
        return prefs().getLong("d_" + ru, 0);
    }

    private String[] next() {
        long now = System.currentTimeMillis();
        ArrayList<String[]> dueNow = new ArrayList<>();
        ArrayList<String[]> fresh = new ArrayList<>();
        for (String[] w : words) {
            if (prefs().contains("b_" + w[0])) {
                if (due(w[0]) <= now) dueNow.add(w);
            } else {
                fresh.add(w);
            }
        }
        if (!dueNow.isEmpty()) return dueNow.get(random.nextInt(dueNow.size()));
        if (!fresh.isEmpty()) return fresh.get(Math.min(random.nextInt(Math.min(fresh.size(), 5)), fresh.size() - 1));
        return words.get(random.nextInt(words.size()));
    }

    private void answer(boolean knew) {
        if (current == null) return;
        int b = knew ? Math.min(5, box(current[0]) + 1) : 0;
        long[] days = {0, 1, 3, 7, 16, 35};
        long delay = b == 0 ? 60_000L : days[b] * 86_400_000L;
        prefs().edit().putInt("b_" + current[0], b).putLong("d_" + current[0], System.currentTimeMillis() + delay).apply();
        current = null;
        revealed = false;
        rebuild();
    }

    @Override
    protected void build(Context c) {
        if (current == null) current = next();
        int learned = 0;
        for (String[] w : words) if (box(w[0]) >= 3) learned++;

        LinearLayout stats = addCard(c);
        stats.addView(head(c, learned + " / " + words.size() + " so‘z o‘rganildi"));
        add(stats, body(c, "Bilmagan so‘zingiz tezroq qaytadi, bilganingiz kamroq."), 4);

        LinearLayout card = addCard(c);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setMinimumHeight(AndroidUtilities.dp(220));
        TextView ru = text(c, current[0], 30, Theme.key_windowBackgroundWhiteBlackText, true);
        ru.setGravity(Gravity.CENTER);
        add(card, ru, 24);
        if (ttsReady) {
            TextView listen = button(c, "🔊 Eshitish", false, v -> {
                if (tts != null) tts.speak(current == null ? "" : current[0], TextToSpeech.QUEUE_FLUSH, null, "w");
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.topMargin = AndroidUtilities.dp(10);
            card.addView(listen, lp);
        }
        TextView uz = text(c, revealed ? current[1] : " ", 20, Theme.key_featuredStickers_addButton, true);
        uz.setGravity(Gravity.CENTER);
        add(card, uz, 18);
        if (!revealed) {
            add(card, button(c, "Tarjimasini ko‘rish", true, v -> {
                revealed = true;
                rebuild();
            }), 22);
        } else {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(button(c, "Bilmasdim", false, v -> answer(false)), new LinearLayout.LayoutParams(0, -2, 1f));
            row.addView(new android.view.View(c), new LinearLayout.LayoutParams(AndroidUtilities.dp(8), 1));
            row.addView(button(c, "Bilardim", true, v -> answer(true)), new LinearLayout.LayoutParams(0, -2, 1f));
            add(card, row, 22);
        }
        Press.apply(card, 0.98f);

        if (AiClient.anyOn()) {
            LinearLayout more = addCard(c);
            more.addView(head(c, "Yangi so‘zlar"));
            add(more, body(c, "Mavzuni yozing (masalan: bozor, ish, taksi). AI 15 ta foydali so‘z qo‘shadi."), 4);
            EditText topic = input(c, "Mavzu", false);
            add(more, topic, 10);
            add(more, button(c, "So‘z qo‘shish", true, v -> fetch(topic.getText().toString().trim())), 10);
        }
    }

    private void fetch(String topic) {
        if (topic.isEmpty()) return;
        AlertDialog progress = new AlertDialog(getParentActivity(), AlertDialog.ALERT_TYPE_SPINNER);
        showDialog(progress);
        String sys = "You make Russian vocabulary cards for an Uzbek speaker. Reply with JSON only: {\"words\":[[\"russian\",\"uzbek latin translation\"],...]}. "
                + "15 common, useful words or short phrases on the topic. Uzbek in Latin script with o‘ and g‘.";
        AiClient.POOL.execute(() -> {
            int added = 0;
            try {
                String out = AiClient.translateCall(sys, "Topic: " + topic, 900, true, 25000, null);
                JSONArray list = new JSONObject(out.substring(out.indexOf('{'), out.lastIndexOf('}') + 1)).getJSONArray("words");
                JSONArray extra = new JSONArray(prefs().getString("extra", "[]"));
                for (int i = 0; i < list.length(); i++) {
                    JSONArray p = list.optJSONArray(i);
                    if (p == null || p.length() < 2) continue;
                    String a = p.optString(0).trim(), b = p.optString(1).trim();
                    if (a.isEmpty() || b.isEmpty() || a.length() > 60) continue;
                    boolean dup = false;
                    for (String[] w : words) if (w[0].equalsIgnoreCase(a)) dup = true;
                    if (dup) continue;
                    extra.put(new JSONArray().put(a).put(b));
                    added++;
                }
                prefs().edit().putString("extra", extra.toString()).apply();
            } catch (Throwable ignore) {
            }
            final int n = added;
            AndroidUtilities.runOnUIThread(() -> {
                progress.dismiss();
                loadWords();
                rebuild();
                BulletinFactory.of(this).createSimpleBulletin(org.telegram.messenger.R.raw.done, n > 0 ? n + " ta yangi so‘z qo‘shildi" : "So‘z qo‘shib bo‘lmadi, keyinroq urinib ko‘ring").show();
            });
        });
    }
}
