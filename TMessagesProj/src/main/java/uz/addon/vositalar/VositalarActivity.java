package uz.addon.vositalar;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

import uz.addon.bugun.Bugun;
import uz.addon.bugun.Stats;
import uz.addon.common.Opt;
import uz.addon.common.Press;

/** The add-ons' home: today's card on top (rates, weather, prayer times, day's numbers), then every tool as a tile. */
public class VositalarActivity extends BaseFragment {

    /** One tile. Each feature adds itself to TOOLS. */
    public static final class Tool {
        final String title;
        final int icon;
        final int color;
        final Opener open;

        public Tool(String title, int icon, int color, Opener open) {
            this.title = title;
            this.icon = icon;
            this.color = color;
            this.open = open;
        }
    }

    public interface Opener {
        void open(BaseFragment from);
    }

    public static final ArrayList<Tool> TOOLS = new ArrayList<>();

    static {
        TOOLS.add(new Tool("Ilova galereyasi", R.drawable.msg_media, 0xff3e9df5, f -> f.presentFragment(new uz.addon.vault.VaultActivity())));
        TOOLS.add(new Tool("AI bilan gaplashish", R.drawable.msg_voice_unmuted, 0xff7b61ff, f -> f.presentFragment(new uz.addon.ai.OvozliSuhbat())));
        TOOLS.add(new Tool("Rasmni AI bilan o‘zgartirish", R.drawable.msg_photo_settings, 0xffaf52de, f -> f.presentFragment(new uz.addon.ai.RasmAi())));
        TOOLS.add(new Tool("YouTube", R.drawable.msg_video, 0xffff0033, f -> f.presentFragment(new uz.addon.youtube.YouTube())));
        TOOLS.add(new Tool("Rus tili kartalari", R.drawable.msg_translate, 0xffff9f0a, f -> f.presentFragment(new uz.addon.rus.Kartalar())));
        TOOLS.add(new Tool("O‘yinlar", R.drawable.msg_emoji_activities, 0xffff375f, f -> f.presentFragment(new uz.addon.oyin.Oyinlar())));
        TOOLS.add(new Tool("Parollar daftari", R.drawable.msg_secret, 0xff5e5ce6, f -> f.presentFragment(new uz.addon.parol.Parol())));
        TOOLS.add(new Tool("Ekranni yozish", R.drawable.msg_screencast, 0xffff453a, f -> f.presentFragment(new uz.addon.ekran.Ekran())));
        TOOLS.add(new Tool("O‘g‘ri tuzog‘i", R.drawable.msg_location, 0xffff453a, f -> f.presentFragment(new uz.addon.tuzoq.TuzoqPage())));
        TOOLS.add(new Tool("Havolani tekshirish", R.drawable.msg_link, 0xff30b0c7, f -> f.presentFragment(new uz.addon.xavf.Havola())));
        TOOLS.add(new Tool("APK tekshiruvi", R.drawable.msg_info, 0xff34c759, f -> f.presentFragment(new uz.addon.xavf.ApkCheck())));
        TOOLS.add(new Tool("Sozlamalar", R.drawable.msg_settings, 0xff8e8e93, f -> f.presentFragment(new uz.addon.sozlama.SozlamaActivity())));
    }

    private LinearLayout column;
    private LinearLayout today;

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle("Vositalar");
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) finishFragment();
            }
        });
        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(14), dp(12), dp(14), dp(24));
        scroll.addView(column, new ScrollView.LayoutParams(-1, -2));

        today = new LinearLayout(context);
        today.setOrientation(LinearLayout.VERTICAL);
        column.addView(today, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        column.addView(grid(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));
        fragmentView = root;
        return root;
    }

    @Override
    public void onResume() {
        super.onResume();
        fillToday();
        boolean rates = Opt.on(Opt.LIVE_RATES), sky = Opt.on(Opt.PRAYER_WEATHER);
        if (rates || sky) Bugun.refresh(rates, sky, this::fillToday);
    }

    // --- today's card ------------------------------------------------------------------------------

    private void fillToday() {
        if (today == null) return;
        Context c = today.getContext();
        today.removeAllViews();
        boolean stats = Opt.on(Opt.DAILY_STATS), rates = Opt.on(Opt.LIVE_RATES), sky = Opt.on(Opt.PRAYER_WEATHER);
        if (!stats && !rates && !sky) return;

        LinearLayout card = card(c);
        TextView head = text(c, "Bugun, " + new SimpleDateFormat("d MMMM", new Locale("uz")).format(new Date()), 13, Theme.key_windowBackgroundWhiteGrayText, false);
        card.addView(head, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        if (sky) {
            JSONObject w = Bugun.weather();
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            String temp = w == null ? "…" : Math.round(w.optDouble("t")) + "°";
            row.addView(text(c, temp, 34, Theme.key_windowBackgroundWhiteBlackText, true));
            LinearLayout side = new LinearLayout(c);
            side.setOrientation(LinearLayout.VERTICAL);
            side.addView(text(c, w == null ? "Ob-havo yuklanmoqda" : Bugun.sky(w.optInt("code")), 15, Theme.key_windowBackgroundWhiteBlackText, true));
            String sub = Bugun.REGIONS[Bugun.region()] + (w == null ? "" : " · " + Math.round(w.optDouble("max")) + "° / " + Math.round(w.optDouble("min")) + "°");
            side.addView(text(c, sub + "  ›", 13, Theme.key_windowBackgroundWhiteBlueText, false));
            row.addView(side, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 12, 0, 0, 0));
            row.setOnClickListener(v -> pickRegion());
            card.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));

            JSONObject pr = Bugun.prayer();
            if (pr != null) card.addView(prayerRow(c, pr), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 12, 0, 0));
        }
        if (rates) {
            JSONObject r = Bugun.rates();
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (String k : new String[]{"USD", "EUR", "RUB"}) {
                String v = r == null ? "…" : money(r.optDouble(k), "RUB".equals(k));
                row.addView(pill(c, k, v + " so‘m"), LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, k.equals("USD") ? 0 : 6, 0, 0, 0));
            }
            card.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 12, 0, 0));
        }
        if (stats) {
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            long m = Stats.minutes();
            row.addView(pill(c, "Ilovada", m >= 60 ? (m / 60) + " soat " + (m % 60) + " daq" : m + " daqiqa"), LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
            row.addView(pill(c, "Yuborilgan", Stats.sentToday() + " ta xabar"), LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 6, 0, 0, 0));
            row.addView(pill(c, "Tarjima", Stats.wordsToday() + " so‘z"), LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, 6, 0, 0, 0));
            card.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 12, 0, 0));
        }
        today.addView(card, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));
    }

    private View prayerRow(Context c, JSONObject pr) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        String now = new SimpleDateFormat("HH:mm", Locale.US).format(new Date());
        int next = -1;
        for (int i = 0; i < Bugun.PRAYER_KEYS.length; i++) {
            if (pr.optString(Bugun.PRAYER_KEYS[i]).compareTo(now) > 0) {
                next = i;
                break;
            }
        }
        for (int i = 0; i < Bugun.PRAYER_KEYS.length; i++) {
            LinearLayout cell = new LinearLayout(c);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(0, dp(6), 0, dp(6));
            boolean hl = i == next;
            if (hl) {
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(dp(10));
                bg.setColor(Theme.multAlpha(Theme.getColor(Theme.key_featuredStickers_addButton), 0.15f));
                cell.setBackground(bg);
            }
            TextView n = text(c, Bugun.PRAYER_NAMES[i], 11, hl ? Theme.key_featuredStickers_addButton : Theme.key_windowBackgroundWhiteGrayText, hl);
            n.setGravity(Gravity.CENTER);
            TextView t = text(c, pr.optString(Bugun.PRAYER_KEYS[i]), 14, hl ? Theme.key_featuredStickers_addButton : Theme.key_windowBackgroundWhiteBlackText, true);
            t.setGravity(Gravity.CENTER);
            cell.addView(n);
            cell.addView(t);
            row.addView(cell, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        }
        return row;
    }

    private void pickRegion() {
        if (getParentActivity() == null) return;
        AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity());
        b.setTitle("Hududni tanlang");
        b.setItems(Bugun.REGIONS, (d, which) -> {
            Bugun.setRegion(which);
            fillToday();
            Bugun.refresh(false, true, this::fillToday);
        });
        showDialog(b.create());
    }

    private static String money(double v, boolean small) {
        if (Double.isNaN(v) || v <= 0) return "…";
        if (small) return String.format(Locale.US, "%.1f", v);
        return String.format(Locale.US, "%,d", Math.round(v)).replace(',', ' ');
    }

    // --- tiles ------------------------------------------------------------------------------------

    private View grid(Context c) {
        GridLayout g = new GridLayout(c);
        g.setColumnCount(3);
        g.setUseDefaultMargins(false);
        int gap = dp(5);
        for (Tool t : TOOLS) {
            LinearLayout tile = new LinearLayout(c);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(dp(6), dp(14), dp(6), dp(12));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(18));
            bg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            tile.setBackground(bg);

            ImageView icon = new ImageView(c);
            icon.setScaleType(ImageView.ScaleType.CENTER);
            icon.setImageResource(t.icon);
            icon.setColorFilter(new PorterDuffColorFilter(0xffffffff, PorterDuff.Mode.SRC_IN));
            GradientDrawable ib = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{lighter(t.color), t.color});
            ib.setCornerRadius(dp(14));
            icon.setBackground(ib);
            tile.addView(icon, LayoutHelper.createLinear(48, 48));

            TextView label = text(c, t.title, 13, Theme.key_windowBackgroundWhiteBlackText, false);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(2);
            label.setEllipsize(TextUtils.TruncateAt.END);
            tile.addView(label, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 0));

            tile.setOnClickListener(v -> t.open.open(this));
            Press.apply(tile, 0.94f);

            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
            lp.width = 0;
            lp.setMargins(gap, gap, gap, gap);
            g.addView(tile, lp);
        }
        return g;
    }

    private static int lighter(int color) {
        int r = (color >> 16) & 0xff, g = (color >> 8) & 0xff, b = color & 0xff;
        r = r + (255 - r) / 4;
        g = g + (255 - g) / 4;
        b = b + (255 - b) / 4;
        return 0xff000000 | (r << 16) | (g << 8) | b;
    }

    // --- small parts --------------------------------------------------------------------------------

    private static LinearLayout card(Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(20));
        bg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        card.setBackground(bg);
        return card;
    }

    private static View pill(Context c, String title, String value) {
        LinearLayout p = new LinearLayout(c);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(Theme.getColor(Theme.key_windowBackgroundGray));
        p.setBackground(bg);
        p.addView(text(c, title, 11, Theme.key_windowBackgroundWhiteGrayText, false));
        TextView v = text(c, value, 13, Theme.key_windowBackgroundWhiteBlackText, true);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        p.addView(v);
        return p;
    }

    private static TextView text(Context c, String s, int sp, int colorKey, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sp);
        t.setTextColor(Theme.getColor(colorKey));
        if (bold) t.setTypeface(AndroidUtilities.bold());
        return t;
    }

    /** Four rounded squares: the tools button in the AI tab's header. */
    public static final class GridIcon extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        @Override
        public void draw(Canvas canvas) {
            paint.setColor(Theme.getColor(Theme.key_actionBarDefaultIcon));
            float s = dp(7.5f), g = dp(3), rad = dp(2.4f);
            float x0 = getBounds().centerX() - s - g / 2, y0 = getBounds().centerY() - s - g / 2;
            for (int i = 0; i < 4; i++) {
                float x = x0 + (i % 2) * (s + g), y = y0 + (i / 2) * (s + g);
                r.set(x, y, x + s, y + s);
                canvas.drawRoundRect(r, rad, rad, paint);
            }
        }

        @Override
        public int getIntrinsicWidth() {
            return dp(24);
        }

        @Override
        public int getIntrinsicHeight() {
            return dp(24);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
