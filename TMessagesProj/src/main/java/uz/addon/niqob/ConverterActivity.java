package uz.addon.niqob;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The currency converter the app opens on (templates/index.html of the web app):
 * the same currencies, live rates (open.er-api.com, kept in memory for 12 hours,
 * the fixed rates below when offline), the same keypad. Tapping the result copies
 * it; when the typed amount is the secret code (or when no code is set), Telegram opens.
 */
public class ConverterActivity extends Activity {

    private static final String[][] CURRENCIES = {
            {"USD", "🇺🇸", "US Dollar", "1.0"},
            {"EUR", "🇪🇺", "Euro", "0.93"},
            {"GBP", "🇬🇧", "British Pound", "0.80"},
            {"RUB", "🇷🇺", "Russian Ruble", "84.0"},
            {"UZS", "🇺🇿", "Uzbek Som", "11900.0"},
            {"AED", "🇦🇪", "UAE Dirham", "3.67"},
            {"TRY", "🇹🇷", "Turkish Lira", "34.0"},
            {"KZT", "🇰🇿", "Kazakh Tenge", "450.0"},
            {"CNY", "🇨🇳", "Chinese Yuan", "7.1"},
            {"JPY", "🇯🇵", "Japanese Yen", "150.0"},
    };
    private static final long RATES_KEEP_MS = 12 * 60 * 60 * 1000L;
    private static Map<String, Double> liveRates;
    private static long liveAt;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean dark;
    private int cBg, cCard, cCard2, cLine, cText, cText2, cText3, cAccent, cKey, cKeyDown, cSheet, cSheetRow, cBlue, cToast;

    private String fromCur = "USD", toCur = "UZS", code = "";
    private TextView fromFlag, fromCode, fromName, toFlag, toCode, toName, amountView, resultView, rateNote, copied;
    private FrameLayout overlay;
    private LinearLayout sheet;
    private TextView swapBtn;
    private boolean checking;
    /** How many converter screens exist now: Telegram puts no second one over the first. */
    static volatile int alive;
    private static long lastShotAt;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        uz.addon.ekran.Secure.apply(getWindow());
        alive++;
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        colors();
        Window w = getWindow();
        w.setBackgroundDrawable(new ColorDrawable(cBg));
        w.setStatusBarColor(cBg);
        w.setNavigationBarColor(cBg);
        int flags = 0;
        if (!dark) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        w.getDecorView().setSystemUiVisibility(flags);
        if (Build.VERSION.SDK_INT >= 33) {
            setRecentsScreenshotEnabled(false);
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::goHome);
        }
        setContentView(build());
        render();
        loadRates();
    }

    private void colors() {
        if (dark) {
            cBg = 0xFF000000; cCard = 0xFF1C1C1E; cCard2 = 0xFF2C2C2E; cLine = 0x99545458;
            cText = 0xFFFFFFFF; cText2 = 0x99EBEBF5; cText3 = 0x4DEBEBF5; cAccent = 0xFF30D158;
            cKey = 0xFF1C1C1E; cKeyDown = 0xFF3A3A3C; cSheet = 0xFF1C1C1E; cSheetRow = 0xFF2C2C2E;
            cBlue = 0xFF0A84FF; cToast = 0xF2464648;
        } else {
            cBg = 0xFFFFFFFF; cCard = 0xFFF2F2F7; cCard2 = 0xFFE5E5EA; cLine = 0x2E3C3C43;
            cText = 0xFF000000; cText2 = 0x993C3C43; cText3 = 0x4D3C3C43; cAccent = 0xFF248A3D;
            cKey = 0xFFF2F2F7; cKeyDown = 0xFFD1D1D6; cSheet = 0xFFF2F2F7; cSheetRow = 0xFFFFFFFF;
            cBlue = 0xFF007AFF; cToast = 0xE61E1E1E;
        }
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    private TextView text(float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    // --- the screen ------------------------------------------------------------------------

    private View build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(cBg);

        LinearLayout screen = new LinearLayout(this);
        screen.setOrientation(LinearLayout.VERTICAL);
        root.addView(screen, new FrameLayout.LayoutParams(-1, -1));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                top = insets.getInsets(WindowInsets.Type.systemBars()).top;
                bottom = insets.getInsets(WindowInsets.Type.systemBars()).bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            screen.setPadding(0, top, 0, Math.max(bottom, dp(12)));
            if (sheet != null) sheet.setPadding(0, 0, 0, bottom);
            return insets;
        });

        TextView header = text(34, cText, false);
        header.setTypeface(Typeface.DEFAULT_BOLD);
        header.setText("Currency Converter");
        header.setPadding(dp(20), dp(14), dp(20), dp(10));
        screen.addView(header);

        // the two rows in one card, the swap button on the line between them
        FrameLayout cardBox = new FrameLayout(this);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
        cardLp.setMargins(dp(16), dp(6), dp(16), 0);
        screen.addView(cardBox, cardLp);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(cCard, dp(20)));
        cardBox.addView(card, new FrameLayout.LayoutParams(-1, -2));

        TextView[] f = new TextView[3];
        amountView = text(34, cText3, true);
        card.addView(row(f, amountView, () -> openPicker(true)));
        fromFlag = f[0];
        fromCode = f[1];
        fromName = f[2];
        View line = new View(this);
        line.setBackgroundColor(cLine);
        card.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.5f))));
        resultView = text(34, cAccent, true);
        card.addView(row(f, resultView, () -> openPicker(false)));
        toFlag = f[0];
        toCode = f[1];
        toName = f[2];
        resultView.setOnClickListener(v -> onResultTap());
        resultView.setOnLongClickListener(v -> askFinger());
        resultView.setBackground(null);

        swapBtn = text(17, Color.WHITE, true);
        swapBtn.setText("⇅");
        swapBtn.setGravity(Gravity.CENTER);
        GradientDrawable sw = new GradientDrawable();
        sw.setShape(GradientDrawable.OVAL);
        sw.setColor(cBlue);
        sw.setStroke(dp(3), cBg);
        swapBtn.setBackground(sw);
        swapBtn.setOnClickListener(v -> swap());
        cardBox.addView(swapBtn, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));

        rateNote = text(13, cText2, true);
        rateNote.setBackground(round(cCard, dp(999)));
        rateNote.setPadding(dp(12), dp(6), dp(12), dp(6));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
        rlp.gravity = Gravity.CENTER_HORIZONTAL;
        rlp.topMargin = dp(14);
        screen.addView(rateNote, rlp);

        FrameLayout spacer = new FrameLayout(this);
        screen.addView(spacer, new LinearLayout.LayoutParams(-1, 0, 1f));
        copied = text(14, Color.WHITE, true);
        copied.setText("✓ Copied");
        copied.setPadding(dp(16), dp(9), dp(16), dp(9));
        copied.setBackground(round(cToast, dp(999)));
        copied.setAlpha(0f);
        spacer.addView(copied, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        screen.addView(keypad());

        overlay = new FrameLayout(this);
        overlay.setBackgroundColor(0x66000000);
        overlay.setVisibility(View.GONE);
        overlay.setOnClickListener(v -> closePicker());
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        return root;
    }

    private interface Tap {
        void run();
    }

    private View row(TextView[] out, TextView value, Tap pick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(88));
        row.setPadding(dp(16), dp(14), dp(16), dp(14));

        LinearLayout sel = new LinearLayout(this);
        sel.setOrientation(LinearLayout.HORIZONTAL);
        sel.setGravity(Gravity.CENTER_VERTICAL);
        sel.setPadding(0, dp(6), dp(8), dp(6));
        sel.setOnClickListener(v -> pick.run());
        pressFade(sel);

        TextView flag = text(26, cText, false);
        flag.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(cCard2);
        flag.setBackground(circle);
        sel.addView(flag, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.leftMargin = dp(10);
        sel.addView(texts, tlp);
        TextView codeV = text(19, cText, true);
        texts.addView(codeV);
        TextView nameV = text(13, cText2, false);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-2, -2);
        nlp.topMargin = dp(2);
        texts.addView(nameV, nlp);
        row.addView(sel, new LinearLayout.LayoutParams(-2, -2));

        value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        value.setSingleLine(true);
        value.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(0, -2, 1f);
        vlp.leftMargin = dp(12);
        row.addView(value, vlp);
        value.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol) fit((TextView) v);
        });

        out[0] = flag;
        out[1] = codeV;
        out[2] = nameV;
        return row;
    }

    private void pressFade(View v) {
        v.setOnTouchListener((view, e) -> {
            if (e.getAction() == MotionEvent.ACTION_DOWN) view.setAlpha(0.5f);
            else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) view.setAlpha(1f);
            return false;
        });
    }

    private View keypad() {
        LinearLayout pad = new LinearLayout(this);
        pad.setOrientation(LinearLayout.VERTICAL);
        pad.setPadding(dp(16), 0, dp(16), 0);
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", ".", "0", "back"};
        int h = (int) Math.max(dp(52), Math.min(dp(72), getResources().getDisplayMetrics().heightPixels * 0.086f));
        for (int r = 0; r < 4; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, h);
            if (r > 0) rowLp.topMargin = dp(10);
            pad.addView(row, rowLp);
            for (int c = 0; c < 3; c++) {
                final String k = keys[r * 3 + c];
                final boolean fn = k.equals(".") || k.equals("back");
                TextView key = text(30, cText, false);
                key.setGravity(Gravity.CENTER);
                key.setText(k.equals("back") ? "⌫" : k);
                final GradientDrawable bg = round(fn ? Color.TRANSPARENT : cKey, dp(16));
                key.setBackground(bg);
                key.setOnTouchListener((v, e) -> {
                    if (e.getAction() == MotionEvent.ACTION_DOWN) {
                        bg.setColor(cKeyDown);
                        v.setScaleX(0.96f);
                        v.setScaleY(0.96f);
                        press(k);
                    } else if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                        ui.postDelayed(() -> {
                            bg.setColor(fn ? Color.TRANSPARENT : cKey);
                            v.animate().scaleX(1f).scaleY(1f).setDuration(250).start();
                        }, 110);
                    }
                    return true;
                });
                LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(0, -1, 1f);
                if (c > 0) klp.leftMargin = dp(10);
                row.addView(key, klp);
            }
        }
        return pad;
    }

    // --- converting ------------------------------------------------------------------------------

    private static String[] cur(String c) {
        for (String[] x : CURRENCIES) if (x[0].equals(c)) return x;
        return CURRENCIES[0];
    }

    private static double rate(String c) {
        Map<String, Double> live = liveRates;
        if (live != null && live.containsKey(c)) return live.get(c);
        return Double.parseDouble(cur(c)[3]);
    }

    private static String fmt(double n) {
        DecimalFormat f = new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.US));
        return f.format(n);
    }

    private void press(String k) {
        if (k.equals("back")) {
            if (!code.isEmpty()) code = code.substring(0, code.length() - 1);
        } else if (k.equals(".")) {
            if (!code.contains(".") && code.length() < 10) code += ".";
        } else if (code.length() < 10) {
            code += k;
        }
        render();
    }

    private void render() {
        String[] f = cur(fromCur), t = cur(toCur);
        fromFlag.setText(f[1]);
        fromCode.setText(f[0] + "  ⌄");
        fromName.setText(f[2]);
        toFlag.setText(t[1]);
        toCode.setText(t[0] + "  ⌄");
        toName.setText(t[2]);
        amountView.setText(code.isEmpty() ? "0" : code);
        amountView.setTextColor(code.isEmpty() ? cText3 : cText);
        double amount = 0;
        try {
            amount = code.isEmpty() ? 0 : Double.parseDouble(code);
        } catch (NumberFormatException ignored) {
        }
        double r = amount / rate(fromCur) * rate(toCur);
        resultView.setText(fmt(r) + " ❐");
        rateNote.setText("1 " + fromCur + " = " + fmt(rate(toCur) / rate(fromCur)) + " " + toCur);
        fit(amountView);
        fit(resultView);
    }

    /** Long numbers get a smaller font so they always fit on one line. */
    private void fit(TextView v) {
        int w = v.getWidth() - v.getPaddingLeft() - v.getPaddingRight();
        if (w <= 0) return;
        Paint p = new Paint(v.getPaint());
        float sp = 34;
        float scaled = getResources().getDisplayMetrics().scaledDensity;
        p.setTextSize(sp * scaled);
        String s = v.getText().toString();
        while (p.measureText(s) > w && sp > 12) {
            sp -= 1;
            p.setTextSize(sp * scaled);
        }
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
    }

    private void swap() {
        String x = fromCur;
        fromCur = toCur;
        toCur = x;
        swapBtn.animate().rotation(swapBtn.getRotation() + 180).setDuration(250).start();
        render();
    }

    // --- the result: copy, and quietly the code ------------------------------------------------------

    private void onResultTap() {
        String shownText = resultView.getText().toString().replace(" ❐", "").trim();
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("", shownText));
        } catch (Exception ignored) {
        }
        copied.animate().cancel();
        copied.setAlpha(1f);
        copied.animate().alpha(0f).setStartDelay(900).setDuration(180).start();
        if (Niqob.noCode()) {
            askNewCode();
            return;
        }
        if (code.isEmpty() || checking) return;
        checking = true;
        final String typed = code;
        new Thread(() -> {
            final boolean ok = Niqob.tryCode(typed);
            if (!ok) {
                long now = SystemClock.elapsedRealtime();
                if (now - lastShotAt > 15_000) { // every wrong code, at most one photo in 15 seconds
                    lastShotAt = now;
                    Intruder.shoot(this);
                }
            }
            ui.post(() -> {
                checking = false;
                if (ok) open();
            });
        }, "converter").start();
    }

    /** Long press on the result: the fingerprint, when it is switched on in the app's settings. */
    private boolean askFinger() {
        if (Build.VERSION.SDK_INT < 28 || Niqob.noCode() || !uz.addon.common.Opt.on(uz.addon.common.Opt.FINGERPRINT)) return false;
        try {
            android.hardware.biometrics.BiometricPrompt p = new android.hardware.biometrics.BiometricPrompt.Builder(this)
                    .setTitle("Currency Converter")
                    .setNegativeButton("Bekor", getMainExecutor(), (d, w) -> {
                    })
                    .build();
            p.authenticate(new android.os.CancellationSignal(), getMainExecutor(), new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(android.hardware.biometrics.BiometricPrompt.AuthenticationResult result) {
                    Niqob.unlockByFinger();
                    open();
                }
            });
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    private void open() {
        Niqob.unlock();
        code = "";
        if (isTaskRoot()) { // the app started here (the launcher opens the converter first): start Telegram under it
            Intent i = new Intent(this, org.telegram.ui.LaunchActivity.class);
            i.setAction(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_LAUNCHER);
            i.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(i);
        }
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onDestroy() {
        alive--;
        super.onDestroy();
    }

    /** No entry code yet: it is set here once, before Telegram opens; any other number then stays a calculation. */
    private void askNewCode() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(6), dp(22), 0);
        android.widget.EditText a = codeField("Yangi kod (kamida 4 raqam)");
        android.widget.EditText b = codeField("Yana bir marta");
        box.addView(a, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = dp(8);
        box.addView(b, blp);
        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this,
                dark ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle("Kirish kodi")
                .setMessage("Telegram faqat shu kod bilan ochiladi: kodni yozib, natijani bosasiz. Boshqa son yozilsa, oddiy hisob bo‘lib qoladi.")
                .setView(box)
                .setPositiveButton("Saqlash", null)
                .setNegativeButton("Bekor", null)
                .create();
        dlg.setOnShowListener(d -> dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String x = a.getText().toString().trim(), y = b.getText().toString().trim();
            if (x.length() < 4) {
                a.setError("Kamida 4 raqam");
                return;
            }
            if (!x.equals(y)) {
                b.setError("Ikki kod bir xil emas");
                return;
            }
            dlg.dismiss();
            checking = true;
            new Thread(() -> {
                uz.addon.common.Opt.setCode(x);
                uz.addon.common.Opt.set(uz.addon.common.Opt.INTRUDER, true);
                ui.post(() -> {
                    checking = false;
                    if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        try {
                            requestPermissions(new String[]{android.Manifest.permission.CAMERA}, 7);
                        } catch (Throwable ignored) {
                        }
                    }
                    open();
                });
            }, "code").start();
        }));
        dlg.show();
        a.requestFocus();
    }

    private android.widget.EditText codeField(String hint) {
        android.widget.EditText e = new android.widget.EditText(this);
        e.setHint(hint);
        e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setSingleLine(true);
        e.setGravity(Gravity.CENTER_HORIZONTAL);
        return e;
    }

    // --- leaving: never shows what is under this screen ------------------------------------------------

    private void goHome() {
        if (overlay != null && overlay.getVisibility() == View.VISIBLE) {
            closePicker();
            return;
        }
        moveTaskToBack(true);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        goHome();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        code = "";
        render();
    }

    // --- the currency picker (a sheet from the bottom) ----------------------------------------------------

    private void openPicker(boolean from) {
        sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cSheet);
        float r = dp(14);
        bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        sheet.setBackground(bg);
        sheet.setClickable(true);

        View grabber = new View(this);
        grabber.setBackground(round(cText3, dp(3)));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(36), dp(5));
        glp.gravity = Gravity.CENTER_HORIZONTAL;
        glp.topMargin = dp(6);
        sheet.addView(grabber, glp);

        TextView title = text(17, cText, true);
        title.setText("Select Currency");
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, dp(12), 0, dp(12));
        sheet.addView(title, new LinearLayout.LayoutParams(-1, -2));

        ScrollView sv = new ScrollView(this);
        LinearLayout items = new LinearLayout(this);
        items.setOrientation(LinearLayout.VERTICAL);
        items.setPadding(dp(16), 0, dp(16), dp(16));
        items.setBackground(null);
        sv.addView(items);
        String current = from ? fromCur : toCur;
        for (String[] c : CURRENCIES) {
            LinearLayout it = new LinearLayout(this);
            it.setOrientation(LinearLayout.HORIZONTAL);
            it.setGravity(Gravity.CENTER_VERTICAL);
            it.setPadding(dp(14), dp(10), dp(14), dp(10));
            it.setBackgroundColor(cSheetRow);
            TextView fl = text(24, cText, false);
            fl.setText(c[1]);
            it.addView(fl);
            LinearLayout tx = new LinearLayout(this);
            tx.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1f);
            tl.leftMargin = dp(12);
            it.addView(tx, tl);
            TextView cc = text(17, cText, true);
            cc.setText(c[0]);
            tx.addView(cc);
            TextView nn = text(13, cText2, false);
            nn.setText(c[2]);
            tx.addView(nn);
            if (c[0].equals(current)) {
                TextView check = text(18, cBlue, true);
                check.setText("✓");
                it.addView(check);
            }
            final String code_ = c[0];
            it.setOnClickListener(v -> {
                if (from) fromCur = code_;
                else toCur = code_;
                closePicker();
                render();
            });
            pressFade(it);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
            ilp.topMargin = dp(1);
            items.addView(it, ilp);
        }
        int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.78f);
        sheet.addView(sv, new LinearLayout.LayoutParams(-1, -2));
        overlay.removeAllViews();
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        overlay.addView(sheet, slp);
        sheet.measure(View.MeasureSpec.makeMeasureSpec(getResources().getDisplayMetrics().widthPixels, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST));
        if (sheet.getMeasuredHeight() >= maxH) slp.height = maxH;
        overlay.setAlpha(0f);
        overlay.setVisibility(View.VISIBLE);
        overlay.animate().alpha(1f).setDuration(250).start();
        sheet.setTranslationY(maxH);
        sheet.animate().translationY(0).setDuration(320).setInterpolator(new DecelerateInterpolator(2f)).start();
    }

    private void closePicker() {
        if (overlay == null || overlay.getVisibility() != View.VISIBLE) return;
        overlay.animate().alpha(0f).setDuration(250).withEndAction(() -> overlay.setVisibility(View.GONE)).start();
        if (sheet != null) sheet.animate().translationY(sheet.getHeight()).setDuration(250).start();
    }

    // --- live rates ----------------------------------------------------------------------------------------

    private void loadRates() {
        if (liveRates != null && SystemClock.elapsedRealtime() - liveAt < RATES_KEEP_MS) return;
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL("https://open.er-api.com/v6/latest/USD").openConnection();
                c.setConnectTimeout(5000);
                c.setReadTimeout(5000);
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                } finally {
                    c.disconnect();
                }
                JSONObject all = new JSONObject(sb.toString()).optJSONObject("rates");
                if (all == null) return;
                Map<String, Double> rates = new HashMap<>();
                for (String[] x : CURRENCIES) if (all.has(x[0])) rates.put(x[0], all.getDouble(x[0]));
                rates.put("USD", 1.0);
                if (rates.size() >= 5) {
                    ui.post(() -> {
                        liveRates = rates;
                        liveAt = SystemClock.elapsedRealtime();
                        if (!isFinishing()) render();
                    });
                }
            } catch (Exception ignored) {
                // the fixed rates stay
            }
        }, "rates").start();
    }
}
