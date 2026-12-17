package uz.addon.ekran;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.widget.LinearLayout;

import org.telegram.messenger.AndroidUtilities;

import uz.addon.common.Page;

public class Ekran extends Page {

    private static final int ASK = 8102;
    private boolean withMic;
    private final Runnable tick = this::rebuild;

    @Override
    protected String title() {
        return "Ekranni yozish";
    }

    @Override
    protected void build(Context c) {
        LinearLayout card = addCard(c);
        card.addView(head(c, EkranService.running() ? "Yozilmoqda…" : "Ekranni videoga yozish"));
        add(card, body(c, "Video faqat ilova galereyasiga tushadi, telefon galereyasida ko‘rinmaydi. To‘xtatish uchun shu yerga qayting yoki bildirishnomani bosing."), 4);
        if (EkranService.running()) {
            long s = (System.currentTimeMillis() - EkranService.startedAt()) / 1000;
            add(card, verdict(c, 2, String.format(java.util.Locale.ROOT, "● %d:%02d", s / 60, s % 60)), 12);
            add(card, button(c, "To‘xtatish", true, v -> {
                EkranService.stop(c);
                AndroidUtilities.runOnUIThread(this::rebuild, 600);
            }), 10);
            AndroidUtilities.cancelRunOnUIThread(tick);
            AndroidUtilities.runOnUIThread(tick, 1000);
        } else {
            add(card, button(c, withMic ? "Mikrofon: yoqiq" : "Mikrofon: o‘chiq", false, v -> {
                withMic = !withMic;
                if (withMic && Build.VERSION.SDK_INT >= 23 && c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    getParentActivity().requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 7731);
                }
                rebuild();
            }), 12);
            add(card, button(c, "Yozishni boshlash", true, v -> {
                MediaProjectionManager mpm = (MediaProjectionManager) c.getSystemService(Context.MEDIA_PROJECTION_SERVICE);
                try {
                    startActivityForResult(mpm.createScreenCaptureIntent(), ASK);
                } catch (Throwable ignore) {
                }
            }), 10);
            add(card, button(c, "Ilova galereyasini ochish", false, v -> presentFragment(new uz.addon.vault.VaultActivity())), 10);
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != ASK || resultCode != Activity.RESULT_OK || data == null) return;
        Context c = getParentActivity();
        if (c == null) return;
        boolean mic = withMic && (Build.VERSION.SDK_INT < 23 || c.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED);
        Intent i = new Intent(c, EkranService.class);
        i.putExtra(EkranService.EXTRA_CODE, resultCode);
        i.putExtra(EkranService.EXTRA_DATA, data);
        i.putExtra(EkranService.EXTRA_MIC, mic);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
        AndroidUtilities.runOnUIThread(this::rebuild, 700);
    }

    @Override
    public void onResume() {
        super.onResume();
        rebuild();
    }

    @Override
    public void onPause() {
        super.onPause();
        AndroidUtilities.cancelRunOnUIThread(tick);
    }
}
