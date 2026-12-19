package uz.addon.fon;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;

import java.io.File;
import java.util.ArrayList;

/** Choosing the background: none, the four national patterns, and his own pictures. */
public class FonActivity extends BaseFragment {

    private static final int PICK = 7721;
    private static final int COLUMNS = 3;

    private LinearLayout grid;
    private FrameLayout root;

    /** The chosen background's name, for the settings row. */
    public static String currentName() {
        String sel = Fon.selected();
        if (sel.isEmpty()) return "Telegram’niki";
        if (sel.startsWith("o:")) return "O‘z rasmim";
        for (int i = 0; i < Fon.BUILT_IN_IDS.length; i++) if (Fon.BUILT_IN_IDS[i].equals(sel)) return Fon.BUILT_IN_NAMES[i];
        return "Telegram’niki";
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle("Fon rasmi");
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) finishFragment();
            }
        });
        root = new FrameLayout(context);
        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(col, new ScrollView.LayoutParams(-1, -2));
        grid = new LinearLayout(context);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(AndroidUtilities.dp(10), AndroidUtilities.dp(10), AndroidUtilities.dp(10), 0);
        col.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        TextInfoPrivacyCell info = new TextInfoPrivacyCell(context);
        info.setText("Tanlangan fon chatlar orqasida, chatlar ro‘yxati va sozlamalarda xiraroq ko‘rinadi. «Rasm qo‘shish» bilan telefoningizdagi rasmni qo‘shasiz, u faqat shu ilova ichida saqlanadi. O‘z rasmingizni o‘chirish uchun uni bosib turing.");
        col.addView(info);
        build();
        fragmentView = root;
        return root;
    }

    private void build() {
        Context c = getContext();
        if (c == null || grid == null) return;
        android.graphics.drawable.Drawable bg = Fon.screen();
        if (bg != null) root.setBackground(bg); else root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));

        ArrayList<String> ids = new ArrayList<>();
        ArrayList<String> names = new ArrayList<>();
        ids.add("");
        names.add("Telegram’niki");
        for (int i = 0; i < Fon.BUILT_IN_IDS.length; i++) {
            ids.add(Fon.BUILT_IN_IDS[i]);
            names.add(Fon.BUILT_IN_NAMES[i]);
        }
        ArrayList<File> own = Fon.own();
        for (int i = 0; i < own.size(); i++) {
            ids.add("o:" + own.get(i).getName());
            names.add("Mening rasmim " + (own.size() - i));
        }
        ids.add("+");
        names.add("Rasm qo‘shish");

        grid.removeAllViews();
        LinearLayout row = null;
        String sel = Fon.selected();
        for (int i = 0; i < ids.size(); i++) {
            if (i % COLUMNS == 0) {
                row = new LinearLayout(c);
                row.setOrientation(LinearLayout.HORIZONTAL);
                grid.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            row.addView(tile(c, ids.get(i), names.get(i), ids.get(i).equals(sel)), new LinearLayout.LayoutParams(0, -2, 1f));
        }
        if (row != null) {
            for (int k = ids.size() % COLUMNS; k != 0 && k < COLUMNS; k++) row.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));
        }
    }

    private View tile(Context c, String id, String name, boolean chosen) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(AndroidUtilities.dp(6), AndroidUtilities.dp(6), AndroidUtilities.dp(6), AndroidUtilities.dp(10));

        FrameLayout frame = new FrameLayout(c);
        GradientDrawable border = new GradientDrawable();
        border.setCornerRadius(AndroidUtilities.dp(14));
        border.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        border.setStroke(AndroidUtilities.dp(chosen ? 3 : 1), chosen ? Theme.getColor(Theme.key_featuredStickers_addButton) : Theme.multAlpha(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText), 0.15f));
        frame.setBackground(border);
        frame.setPadding(AndroidUtilities.dp(chosen ? 4 : 2), AndroidUtilities.dp(chosen ? 4 : 2), AndroidUtilities.dp(chosen ? 4 : 2), AndroidUtilities.dp(chosen ? 4 : 2));

        int w = (AndroidUtilities.displaySize.x - AndroidUtilities.dp(20)) / COLUMNS - AndroidUtilities.dp(12);
        int h = Math.round(w * 1.75f);
        if ("+".equals(id) || id.isEmpty()) {
            TextView t = new TextView(c);
            t.setGravity(Gravity.CENTER);
            t.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, "+".equals(id) ? 40 : 14);
            t.setText("+".equals(id) ? "+" : "Oddiy");
            frame.addView(t, new FrameLayout.LayoutParams(-1, h));
        } else {
            ImageView iv = new ImageView(c);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setClipToOutline(true);
            GradientDrawable clip = new GradientDrawable();
            clip.setCornerRadius(AndroidUtilities.dp(11));
            clip.setColor(Color.BLACK);
            iv.setBackground(clip);
            frame.addView(iv, new FrameLayout.LayoutParams(-1, h));
            new Thread(() -> {
                Bitmap b = Fon.preview(id, w);
                AndroidUtilities.runOnUIThread(() -> { if (b != null) iv.setImageBitmap(b); });
            }, "addon-fon-tile").start();
        }
        box.addView(frame, new LinearLayout.LayoutParams(-1, -2));

        TextView label = new TextView(c);
        label.setText(name);
        label.setGravity(Gravity.CENTER);
        label.setSingleLine(true);
        label.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        label.setTextColor(Theme.getColor(chosen ? Theme.key_windowBackgroundWhiteBlueText : Theme.key_windowBackgroundWhiteBlackText));
        label.setPadding(0, AndroidUtilities.dp(6), 0, 0);
        box.addView(label);

        box.setOnClickListener(v -> {
            if ("+".equals(id)) {
                pick();
                return;
            }
            v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).withEndAction(() -> v.animate().scaleX(1f).scaleY(1f).setDuration(160).start()).start();
            Fon.select(id);
            AndroidUtilities.runOnUIThread(this::build, 250);
        });
        if (id.startsWith("o:")) {
            box.setOnLongClickListener(v -> {
                AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity());
                b.setTitle("Rasmni o‘chirish");
                b.setMessage("Bu rasm fonlar ro‘yxatidan o‘chiriladi.");
                b.setPositiveButton("O‘chirish", (d, wh) -> {
                    Fon.deleteOwn(new File(Fon.dir(), id.substring(2)));
                    AndroidUtilities.runOnUIThread(this::build, 250);
                });
                b.setNegativeButton("Bekor", null);
                showDialog(b.create());
                return true;
            });
        }
        return box;
    }

    private void pick() {
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(i, "Rasm"), PICK);
        } catch (Throwable e) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.error, "Galereyani ochib bo‘lmadi").show();
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        super.onActivityResultFragment(requestCode, resultCode, data);
        if (requestCode != PICK || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        new Thread(() -> {
            File f = Fon.addOwn(uri);
            AndroidUtilities.runOnUIThread(() -> {
                if (f == null) {
                    BulletinFactory.of(this).createSimpleBulletin(R.raw.error, "Bu rasmni o‘qib bo‘lmadi").show();
                    return;
                }
                Fon.select("o:" + f.getName());
                AndroidUtilities.runOnUIThread(this::build, 250);
            });
        }, "addon-fon-add").start();
    }
}
