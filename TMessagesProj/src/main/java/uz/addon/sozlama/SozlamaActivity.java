package uz.addon.sozlama;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.ShadowSectionCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.List;

import uz.addon.common.Opt;

/** "Maxfiylik va qo'shimchalar": every switch of the add-ons, and the Currency entry code. */
public class SozlamaActivity extends BaseFragment {

    public static final int SETTINGS_ID = 77102;

    /** One switch: its key in Opt, its name and one line on what it does. */
    public static final class Row {
        final String key, title, info;

        Row(String key, String title, String info) {
            this.key = key;
            this.title = title;
            this.info = info;
        }
    }

    /** The sections, in the order they show. Each feature adds its line here. */
    public static final List<Object> SECTIONS = new ArrayList<>();

    static {
        SECTIONS.add("Ko‘rinish");
        SECTIONS.add("Kirish");
        SECTIONS.add(new Row(Opt.FINGERPRINT, "Barmoq izi bilan kirish", "Currency’da natijani bosib turing"));
        SECTIONS.add(new Row(Opt.SHAKE_HIDE, "Silkitganda yashirish", "Telefonni ikki marta silkitsangiz Currency ochiladi"));
        SECTIONS.add(new Row(Opt.INTRUDER, "Noto‘g‘ri kodda rasm olish", "Ikkinchi noto‘g‘ri koddan keyin old kamera rasmi ilova galereyasiga tushadi"));
        SECTIONS.add(new Row(Opt.WIPE_AFTER_5, "5 marta noto‘g‘ri kodda hammasini o‘chirish", "Kod 5 marta ketma-ket noto‘g‘ri terilsa, ilova akkauntdan chiqadi va barcha ma’lumotlarini o‘chiradi"));
        SECTIONS.add("Ekran va klaviatura");
        SECTIONS.add(new Row(Opt.NO_SCREENSHOT, "Skrinshotni taqiqlash", "Ilova ichida skrinshot va ekran videosi qora chiqadi, oxirgi ilovalar ro‘yxatida ham ko‘rinmaydi. Xato videosini yozish uchun vaqtincha o‘chiring"));
        SECTIONS.add(new Row(Opt.PRIVATE_KEYBOARD, "Maxfiy klaviatura", "Klaviatura bu ilovada yozganlaringizni eslab qolmaydi va o‘rganmaydi"));
        SECTIONS.add(new Row(Opt.CLIP_CLEAR, "Nusxani 1 daqiqada o‘chirish", "Ilovada nusxa olingan matn 1 daqiqadan keyin telefon xotirasidan o‘chadi"));
        SECTIONS.add("Bildirishnomalar");
        SECTIONS.add(new Row(Opt.INAPP_ONLY, "Faqat ilova ichida", "Xabar va qo‘ng‘iroqlar faqat ilova ochiq turganda ko‘rinadi. Ilovadan tashqarida hech narsa chiqmaydi: na yozuv, na ovoz, na belgidagi raqam. Qo‘ng‘iroq qilgan odamda chaqiruv javobsiz tugaydi"));
        SECTIONS.add("Yashirin chatlar");
        SECTIONS.add(new Row(Opt.HIDDEN_CHATS, "Yashirin chatlar", "Chatni bosib turing, yuqoridagi menyudan «Yashirish»ni tanlang. Yashirin chatlardan bildirishnoma kelmaydi"));
        SECTIONS.add("Galereya va xotira");
        SECTIONS.add(new Row(Opt.PRIVATE_GALLERY, "Yuklanganlar ilova galereyasiga", "Saqlagan rasm, video va fayllaringiz telefon galereyasiga emas, faqat shu ilova ichiga tushadi"));
        SECTIONS.add(new Row(Opt.CLEANER, "Avto tozalash", "Chat, guruh va kanallardan yuklangan media bir haftadan keyin o‘zi o‘chadi. Ilova galereyasidagi fayllar o‘chmaydi"));
        SECTIONS.add("Bugun kartasi (AI bo‘limi › Vositalar)");
        SECTIONS.add(new Row(Opt.LIVE_RATES, "Valyuta kursi", "Dollar, yevro va rubl kursi so‘mda, har yarim soatda yangilanadi"));
        SECTIONS.add(new Row(Opt.PRAYER_WEATHER, "Namoz vaqtlari va ob-havo", "Tanlangan hudud bo‘yicha. Joylashuvingiz olinmaydi, hududni o‘zingiz tanlaysiz"));
        SECTIONS.add(new Row(Opt.DAILY_STATS, "Kunlik hisobot", "Bugun ilovada qancha vaqt bo‘ldingiz, nechta xabar yubordingiz va nechta so‘z tarjima qilindi. Faqat shu telefonda"));
        SECTIONS.add("Arvoh rejimi");
        SECTIONS.add(new Row(Opt.GHOST_PRIVATE, "Shaxsiy chatlarda", "O‘qiganingiz, yozayotganingiz va onlayn ekaningiz ko‘rinmaydi. Javob yozsangiz, chat o‘qilgan deb belgilanadi"));
        SECTIONS.add(new Row(Opt.GHOST_GROUPS, "Guruh va kanallarda", "O‘qiganingiz va yozayotganingiz ko‘rinmaydi. Xabar yozsangiz, Telegram o‘zi o‘qilgan deb belgilaydi"));
        SECTIONS.add("Xabarlar");
        SECTIONS.add(new Row(Opt.KEEP_DELETED, "O‘chirilgan xabarlarni saqlash", "Boshqalar o‘chirgan xabar sizda qoladi, yonida «o‘chirildi» yozuvi turadi"));
        SECTIONS.add(new Row(Opt.EDIT_HISTORY, "Tahrir tarixi", "Xabar tahrirlansa, eski matni saqlanadi. Xabarni bosib turib «Tahrir tarixi»ni tanlang"));
        SECTIONS.add(new Row(Opt.TONE_CHECK, "Ohangni tekshirish", "Yuborishdan oldin AI xabarni o‘qiydi. Qo‘pol eshitilsa ogohlantirib, yumshoqroq variantini taklif qiladi. Yoqilsa xabar matni AI xizmatiga yuboriladi"));
        SECTIONS.add("Tarjima");
        SECTIONS.add(new Row(Opt.TG_TRANSLATE, "Telegram’ning o‘z tarjimasi", "Yoqilsa Telegram tarjima qiladi, o‘chiq bo‘lsa AI tarjima qiladi"));
        SECTIONS.add("Mini App’lar");
        SECTIONS.add("Ilova holati");
    }

    private LinearLayout list;
    private TextSettingsCell codeCell, decoyCell, galleryCell, cacheCell, fonCell;
    private FrameLayout rootView;
    private String fonShown = uz.addon.fon.Fon.selected();

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle("Maxfiylik va qo‘shimchalar");
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) finishFragment();
            }
        });

        FrameLayout root = new FrameLayout(context);
        rootView = root;
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ScrollView.LayoutParams(-1, -2));
        build(context);
        fragmentView = root;
        return root;
    }

    private void build(Context context) {
        list.removeAllViews();
        final boolean fon = uz.addon.fon.Fon.active(); // addon:fon: the chosen background behind the page, cards on top
        if (rootView != null) {
            android.graphics.drawable.Drawable bg = fon ? uz.addon.fon.Fon.screen() : null;
            if (bg != null) rootView.setBackground(bg); else rootView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        }
        fonCell = null;
        codeCell = null;
        decoyCell = null;
        galleryCell = null;
        cacheCell = null;
        LinearLayout block = null;
        boolean firstSection = true;
        for (int i = 0; i < SECTIONS.size(); i++) {
            Object o = SECTIONS.get(i);
            if (o instanceof String) {
                if (fon) {
                    block = new LinearLayout(context);
                    block.setOrientation(LinearLayout.VERTICAL);
                    block.setBackground(uz.addon.fon.Fon.card(16));
                    block.setClipToOutline(true);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                    lp.setMargins(AndroidUtilities.dp(12), AndroidUtilities.dp(firstSection ? 12 : 14), AndroidUtilities.dp(12), 0);
                    list.addView(block, lp);
                } else {
                    if (!firstSection) list.addView(new ShadowSectionCell(context));
                    block = new LinearLayout(context);
                    block.setOrientation(LinearLayout.VERTICAL);
                    block.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    list.addView(block, new LinearLayout.LayoutParams(-1, -2));
                }
                firstSection = false;
                HeaderCell h = new HeaderCell(context);
                h.setText((String) o);
                block.addView(h);
                if ("Kirish".equals(o)) {
                    codeCell = new TextSettingsCell(context);
                    codeCell.setBackground(Theme.getSelectorDrawable(false));
                    refreshCode();
                    codeCell.setOnClickListener(v -> askCode(false));
                    block.addView(codeCell);
                    block.addView(timeCell(context, Opt.LOCK_AFTER, "Qachon bloklansin",
                            new int[]{0, 10, 60, 300, 900, 1800},
                            new String[]{"Darhol", "10 soniyadan keyin", "1 daqiqadan keyin", "5 daqiqadan keyin", "15 daqiqadan keyin", "30 daqiqadan keyin"}));
                    block.addView(timeCell(context, Opt.AUTO_CLOSE, "Avtomatik yopish",
                            new int[]{0, 60, 300, 600, 1800, 3600},
                            new String[]{"O‘chiq", "1 daqiqa tegilmasa", "5 daqiqa tegilmasa", "10 daqiqa tegilmasa", "30 daqiqa tegilmasa", "1 soat tegilmasa"}));
                }
                if ("Ko‘rinish".equals(o)) {
                    fonCell = new TextSettingsCell(context);
                    fonCell.setBackground(Theme.getSelectorDrawable(false));
                    fonCell.setTextAndValue("Fon rasmi", uz.addon.fon.FonActivity.currentName(), false);
                    fonCell.setOnClickListener(v -> presentFragment(new uz.addon.fon.FonActivity()));
                    block.addView(fonCell);
                }
                if ("Mini App’lar".equals(o)) {
                    if (uz.addon.miniapp.MiniAppNet.supported()) {
                        block.addView(timeCell(context, Opt.MINIAPP_SERVER, "Mini App serveri",
                                new int[]{0, 1, 2},
                                new String[]{"O‘chiq", "1-server (Yevropa)", "2-server (AQSh)"}));
                    }
                    TextInfoPrivacyCell info = new TextInfoPrivacyCell(context);
                    info.setText(uz.addon.miniapp.MiniAppNet.supported()
                            ? "Mini App va ilova ichida ochilgan saytlar telefoningiz IP manzilini emas, tanlangan server manzilini ko‘radi. Ulardagi soat ham server vaqtida ko‘rinadi. Telegram chatlari bunga kirmaydi. O‘chiq bo‘lsa, saytlar to‘g‘ridan ochiladi."
                            : "Bu telefondagi Android System WebView eski. Play Market’dan yangilasangiz, bu sozlama paydo bo‘ladi.");
                    block.addView(info);
                }
                if ("Ilova holati".equals(o)) {
                    String last = uz.addon.common.CrashReport.lastExitText(context);
                    TextInfoPrivacyCell info = new TextInfoPrivacyCell(context);
                    info.setText("Oxirgi yopilish sababi: " + (last != null ? last : "hali ma’lumot yo‘q"));
                    block.addView(info);
                }
                continue;
            }
            if (block == null) continue;
            Row r = (Row) o;
            boolean last = i + 1 >= SECTIONS.size() || SECTIONS.get(i + 1) instanceof String;
            TextCheckCell c = new TextCheckCell(context);
            c.setBackground(Theme.getSelectorDrawable(false));
            boolean extra = Opt.HIDDEN_CHATS.equals(r.key) || Opt.PRIVATE_GALLERY.equals(r.key) || Opt.CLEANER.equals(r.key);
            c.setTextAndValueAndCheck(r.title, r.info, Opt.on(r.key), true, !last || extra);
            c.setOnClickListener(v -> {
                boolean now = !c.isChecked();
                if (now && Opt.FINGERPRINT.equals(r.key) && !Opt.hasCode()) {
                    BulletinFactory.of(this).createSimpleBulletin(R.drawable.msg_info, "Avval kirish kodini o‘rnating").show();
                    return;
                }
                if (now && Opt.WIPE_AFTER_5.equals(r.key)) {
                    if (!Opt.hasCode()) {
                        BulletinFactory.of(this).createSimpleBulletin(R.drawable.msg_info, "Avval kirish kodini o‘rnating").show();
                        return;
                    }
                    AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity());
                    b.setTitle("Diqqat");
                    b.setMessage("Currency’da kodingiz uzunligidagi noto‘g‘ri son 5 marta ketma-ket terilib natija bosilsa, ilova Telegram akkauntidan chiqadi va ichidagi hamma narsani (sozlamalar, ilova galereyasi, saqlanganlar) o‘chiradi. Buni qaytarib bo‘lmaydi. Kodingizni unutmang.");
                    b.setPositiveButton("Yoqish", (d, w) -> {
                        Opt.resetWrongCodes();
                        Opt.set(r.key, true);
                        c.setChecked(true);
                    });
                    b.setNegativeButton("Bekor", null);
                    showDialog(b.create());
                    return;
                }
                if (now && Opt.INTRUDER.equals(r.key)) askCamera();
                Opt.set(r.key, now);
                if (Opt.CLEANER.equals(r.key)) uz.addon.vault.Cleaner.apply(now);
                if (Opt.SHAKE_HIDE.equals(r.key)) uz.addon.niqob.Niqob.shakeChanged(getParentActivity(), now);
                if (Opt.NO_SCREENSHOT.equals(r.key)) uz.addon.ekran.Secure.changed(getParentActivity(), now);
                if (Opt.INAPP_ONLY.equals(r.key)) {
                    for (int a = 0; a < org.telegram.messenger.UserConfig.MAX_ACCOUNT_COUNT; a++) {
                        if (org.telegram.messenger.UserConfig.isValidAccount(a) && org.telegram.messenger.UserConfig.getInstance(a).isClientActivated()) {
                            org.telegram.messenger.NotificationsController.getInstance(a).updateBadge();
                        }
                    }
                }
                c.setChecked(now);
                if (OnToggle.listener != null) OnToggle.listener.changed(r.key, now);
            });
            block.addView(c);
            if (Opt.PRIVATE_GALLERY.equals(r.key)) {
                galleryCell = new TextSettingsCell(context);
                galleryCell.setBackground(Theme.getSelectorDrawable(false));
                galleryCell.setTextAndValue("Ilova galereyasi", "", true);
                galleryCell.setOnClickListener(v -> presentFragment(new uz.addon.vault.VaultActivity()));
                block.addView(galleryCell);
                continue;
            }
            if (Opt.CLEANER.equals(r.key)) {
                cacheCell = new TextSettingsCell(context);
                cacheCell.setBackground(Theme.getSelectorDrawable(false));
                cacheCell.setTextAndValue("Keshni tozalash", "…", false);
                cacheCell.setOnClickListener(v -> askClear());
                block.addView(cacheCell);
                refreshSizes();
                continue;
            }
            if (extra) {
                TextSettingsCell listCell = new TextSettingsCell(context);
                listCell.setBackground(Theme.getSelectorDrawable(false));
                listCell.setText("Yashirin chatlar ro‘yxati", true);
                listCell.setOnClickListener(v -> presentFragment(new uz.addon.hidden.HiddenListActivity()));
                block.addView(listCell);
                decoyCell = new TextSettingsCell(context);
                decoyCell.setBackground(Theme.getSelectorDrawable(false));
                refreshCode();
                decoyCell.setOnClickListener(v -> {
                    if (!Opt.hasCode()) {
                        BulletinFactory.of(this).createSimpleBulletin(R.drawable.msg_info, "Avval kirish kodini o‘rnating").show();
                        return;
                    }
                    askCode(true);
                });
                block.addView(decoyCell);
                TextInfoPrivacyCell info = new TextInfoPrivacyCell(context);
                info.setText("Soxta kod bilan kirilsa Telegram ochiladi, lekin yashirin chatlar va bu sahifa ko‘rinmaydi.");
                block.addView(info);
            }
        }
        TextInfoPrivacyCell foot = new TextInfoPrivacyCell(context);
        foot.setText("Bu sozlamalar faqat shu telefonda saqlanadi.");
        list.addView(foot);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (list != null && !fonShown.equals(uz.addon.fon.Fon.selected())) { // addon:fon: the background was changed
            fonShown = uz.addon.fon.Fon.selected();
            build(list.getContext());
        }
        refreshSizes();
    }

    /** The gallery's and the cache's sizes, counted off the main thread. */
    private void refreshSizes() {
        if (galleryCell != null) {
            final TextSettingsCell cell = galleryCell;
            org.telegram.messenger.Utilities.globalQueue.postRunnable(() -> {
                long size = uz.addon.vault.Vault.size(org.telegram.messenger.ApplicationLoader.applicationContext);
                org.telegram.messenger.AndroidUtilities.runOnUIThread(() -> {
                    if (cell == galleryCell) cell.setTextAndValue("Ilova galereyasi", size > 0 ? org.telegram.messenger.AndroidUtilities.formatFileSize(size) : "bo‘sh", true);
                });
            });
        }
        if (cacheCell != null) {
            final TextSettingsCell cell = cacheCell;
            uz.addon.vault.Cleaner.size(size -> {
                if (cell == cacheCell) cell.setTextAndValue("Keshni tozalash", size > 0 ? org.telegram.messenger.AndroidUtilities.formatFileSize(size) : "bo‘sh", false);
            });
        }
    }

    private void askClear() {
        if (getParentActivity() == null) return;
        uz.addon.vault.Cleaner.size(size -> {
            if (getParentActivity() == null) return;
            if (size <= 0) {
                BulletinFactory.of(this).createSimpleBulletin(R.drawable.msg_info, "Kesh allaqachon bo‘sh").show();
                return;
            }
            AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity());
            b.setTitle("Keshni tozalash");
            b.setMessage("Chatlardan yuklangan " + org.telegram.messenger.AndroidUtilities.formatFileSize(size) + " o‘chadi. Xabarlar o‘chmaydi, kerak bo‘lsa media qayta yuklanadi. Ilova galereyasidagi fayllar qoladi.");
            b.setPositiveButton("Tozalash", (d, w) -> {
                if (cacheCell != null) cacheCell.setTextAndValue("Keshni tozalash", "tozalanmoqda…", false);
                uz.addon.vault.Cleaner.clear(freed -> {
                    refreshSizes();
                    BulletinFactory.of(this).createSimpleBulletin(R.drawable.msg_delete, org.telegram.messenger.AndroidUtilities.formatFileSize(freed) + " bo‘shatildi").show();
                });
            });
            b.setNegativeButton("Bekor", null);
            showDialog(b.create());
        });
    }

    /** Lets a feature react at once when its switch moves. */
    public static final class OnToggle {
        public interface L {
            void changed(String key, boolean on);
        }

        public static L listener;
    }

    private void refreshCode() {
        if (codeCell == null) {
            if (decoyCell != null) decoyCell.setTextAndValue("Soxta kod", Opt.hasDecoy() ? "o‘rnatilgan" : "yo‘q", false);
            return;
        }
        codeCell.setTextAndValue("Kirish kodi", Opt.hasCode() ? "o‘rnatilgan" : "yo‘q", true);
        if (decoyCell != null) decoyCell.setTextAndValue("Soxta kod", Opt.hasDecoy() ? "o‘rnatilgan" : "yo‘q", false);
    }

    /** A row with a time to choose: the choice is saved at once and works at once. */
    private TextSettingsCell timeCell(Context context, String key, String title, int[] secs, String[] names) {
        TextSettingsCell cell = new TextSettingsCell(context);
        cell.setBackground(Theme.getSelectorDrawable(false));
        Runnable show = () -> {
            int now = Opt.seconds(key), at = 0;
            for (int k = 0; k < secs.length; k++) if (secs[k] == now) at = k;
            cell.setTextAndValue(title, names[at], true);
        };
        show.run();
        cell.setOnClickListener(v -> {
            if (getParentActivity() == null) return;
            AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity());
            b.setTitle(title);
            b.setItems(names, (d, which) -> {
                Opt.setSeconds(key, secs[which]);
                show.run();
                if (Opt.MINIAPP_SERVER.equals(key)) uz.addon.miniapp.MiniAppNet.apply();
                else uz.addon.niqob.Niqob.timesChanged();
            });
            showDialog(b.create());
        });
        return cell;
    }

    private void askCamera() {
        if (Build.VERSION.SDK_INT < 23 || getParentActivity() == null) return;
        if (getParentActivity().checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            getParentActivity().requestPermissions(new String[]{Manifest.permission.CAMERA}, 7711);
        }
    }

    private EditTextBoldCursor field(Context context, String hint) {
        EditTextBoldCursor e = new EditTextBoldCursor(context);
        e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 18);
        e.setTextColor(Theme.getColor(Theme.key_dialogTextBlack));
        e.setHintTextColor(Theme.getColor(Theme.key_dialogTextHint));
        e.setHint(hint);
        e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        e.setSingleLine(true);
        e.setGravity(Gravity.CENTER_HORIZONTAL);
        e.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        e.setLineColors(Theme.getColor(Theme.key_windowBackgroundWhiteInputField), Theme.getColor(Theme.key_windowBackgroundWhiteInputFieldActivated), Theme.getColor(Theme.key_text_RedRegular));
        e.setPadding(0, AndroidUtilities.dp(6), 0, AndroidUtilities.dp(6));
        return e;
    }

    private void askCode(boolean decoy) {
        Context context = getParentActivity();
        if (context == null) return;
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AndroidUtilities.dp(24), AndroidUtilities.dp(4), AndroidUtilities.dp(24), 0);
        EditTextBoldCursor a = field(context, "Yangi kod (kamida 4 raqam)");
        EditTextBoldCursor b = field(context, "Yana bir marta");
        box.addView(a, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44));
        box.addView(b, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 44, 0, 8, 0, 0));
        AlertDialog.Builder bld = new AlertDialog.Builder(context);
        bld.setTitle(decoy ? "Soxta kod" : "Kirish kodi");
        bld.setMessage(decoy
                ? "Currency’da shu sonni yozib, natijani bossangiz Telegram ochiladi, lekin yashirin chatlar ko‘rinmaydi. Kirish kodidan boshqa son bo‘lsin."
                : "Currency’da shu sonni yozib, natijani bossangiz Telegram ochiladi.");
        bld.setView(box);
        bld.setPositiveButton("Saqlash", (d, w) -> {
            String x = a.getText().toString().trim(), y = b.getText().toString().trim();
            if (x.length() < 4 || !x.equals(y)) {
                BulletinFactory.of(this).createSimpleBulletin(R.drawable.msg_info, x.length() < 4 ? "Kod kamida 4 raqam bo‘lsin" : "Ikki kod bir xil emas").show();
                return;
            }
            new Thread(() -> {
                boolean clash = decoy ? Opt.codeMatches(x) : (Opt.hasDecoy() && Opt.decoyMatches(x));
                if (!clash) {
                    if (decoy) Opt.setDecoy(x);
                    else Opt.setCode(x);
                }
                AndroidUtilities.runOnUIThread(() -> {
                    refreshCode();
                    BulletinFactory.of(this).createSimpleBulletin(clash ? R.drawable.msg_info : R.drawable.msg_text_check,
                            clash ? "Kirish kodi va soxta kod bir xil bo‘lmasin" : "Kod saqlandi").show();
                });
            }, "code").start();
        });
        if (decoy ? Opt.hasDecoy() : Opt.hasCode()) {
            bld.setNeutralButton("Kodni o‘chirish", (d, w) -> {
                if (decoy) {
                    Opt.clearDecoy();
                } else {
                    Opt.clearCode();
                    Opt.set(Opt.FINGERPRINT, false);
                }
                build(context);
            });
        }
        bld.setNegativeButton("Bekor", null);
        AlertDialog dlg = bld.create();
        showDialog(dlg);
        a.requestFocus();
        AndroidUtilities.showKeyboard(a);
    }
}
