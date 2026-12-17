package uz.addon.oyin;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Random;

import uz.addon.common.Page;
import uz.addon.common.Press;

/** 79: small original games. */
public class Oyinlar extends Page {

    @Override
    protected String title() {
        return "O‘yinlar";
    }

    @Override
    protected void build(Context c) {
        game(c, "Nishon", "Aylanayotgan sayyoraga nayza oting, boshqasiga tegmasin", 0xffff7a59, () -> presentFragment(new Full(0)));
        game(c, "Juftlik", "Yashirin kartalardan bir xil juftlarni toping", 0xff5e5ce6, () -> presentFragment(new Full(1)));
        game(c, "X va O", "Telefonga qarshi o‘ynang", 0xff34c759, () -> presentFragment(new Full(2)));
        game(c, "Tezkorlik", "Ekran yashil bo‘lganda imkon qadar tez bosing", 0xff30b0c7, () -> presentFragment(new Full(3)));
    }

    private void game(Context c, String name, String about, int color, Runnable open) {
        LinearLayout card = addCard(c);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(c);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{color | 0x00303030, color});
        g.setCornerRadius(dp(14));
        dot.setBackground(g);
        card.addView(dot, LayoutHelper.createLinear(46, 46, 0, 0, 14, 0));
        LinearLayout t = new LinearLayout(c);
        t.setOrientation(LinearLayout.VERTICAL);
        t.addView(head(c, name));
        t.addView(body(c, about));
        card.addView(t, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));
        card.setOnClickListener(v -> open.run());
        Press.apply(card, 0.97f);
    }

    /** One game, full screen. */
    public static class Full extends BaseFragment {
        private final int kind;

        Full(int kind) {
            this.kind = kind;
        }

        @Override
        public View createView(Context context) {
            actionBar.setBackButtonImage(org.telegram.messenger.R.drawable.ic_ab_back);
            actionBar.setTitle(new String[]{"Nishon", "Juftlik", "X va O", "Tezkorlik"}[kind]);
            actionBar.setActionBarMenuOnItemClick(new org.telegram.ui.ActionBar.ActionBar.ActionBarMenuOnItemClick() {
                @Override
                public void onItemClick(int id) {
                    if (id == -1) finishFragment();
                }
            });
            FrameLayout root = new FrameLayout(context);
            root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
            View game;
            if (kind == 0) game = new NishonView(context);
            else if (kind == 1) game = memory(context);
            else if (kind == 2) game = new XoView(context).view;
            else game = reaction(context);
            root.addView(game, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
            fragmentView = root;
            return root;
        }

        // --- Juftlik ---------------------------------------------------------------------------------

        private View memory(Context c) {
            LinearLayout box = new LinearLayout(c);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            box.setPadding(dp(14), dp(18), dp(14), dp(14));
            TextView info = Page.text(c, "", 16, Theme.key_windowBackgroundWhiteBlackText, true);
            info.setGravity(Gravity.CENTER);
            box.addView(info, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            GridLayout grid = new GridLayout(c);
            grid.setColumnCount(4);
            box.addView(grid, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 16, 0, 0));
            String[] faces = {"🍎", "🚗", "⭐", "🐱", "⚽", "🎧", "🌙", "🍉"};
            ArrayList<String> deck = new ArrayList<>();
            for (String f : faces) {
                deck.add(f);
                deck.add(f);
            }
            Collections.shuffle(deck, new Random());
            final TextView[] cells = new TextView[16];
            final boolean[] done = new boolean[16];
            final int[] open = {-1, -1};
            final int[] moves = {0};
            final int[] found = {0};
            Runnable refresh = () -> info.setText(found[0] == 8 ? "Barakalla! " + moves[0] + " urinishda topdingiz" : "Urinishlar: " + moves[0]);
            int size = (AndroidUtilities.displaySize.x - dp(28)) / 4 - dp(8);
            for (int i = 0; i < 16; i++) {
                final int idx = i;
                TextView cell = new TextView(c);
                cell.setGravity(Gravity.CENTER);
                cell.setTextSize(30);
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(dp(16));
                bg.setColor(Theme.getColor(Theme.key_featuredStickers_addButton));
                cell.setBackground(bg);
                cells[i] = cell;
                cell.setOnClickListener(v -> {
                    if (done[idx] || idx == open[0] || open[1] != -1) return;
                    show(cells[idx], deck.get(idx), true);
                    if (open[0] == -1) {
                        open[0] = idx;
                        return;
                    }
                    open[1] = idx;
                    moves[0]++;
                    if (deck.get(open[0]).equals(deck.get(open[1]))) {
                        done[open[0]] = done[open[1]] = true;
                        found[0]++;
                        open[0] = open[1] = -1;
                        refresh.run();
                    } else {
                        AndroidUtilities.runOnUIThread(() -> {
                            show(cells[open[0]], "", false);
                            show(cells[open[1]], "", false);
                            open[0] = open[1] = -1;
                            refresh.run();
                        }, 650);
                    }
                });
                Press.apply(cell, 0.92f);
                GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
                lp.width = size;
                lp.height = size;
                lp.setMargins(dp(4), dp(4), dp(4), dp(4));
                grid.addView(cell, lp);
            }
            refresh.run();
            return box;
        }

        private static void show(TextView cell, String face, boolean up) {
            cell.animate().scaleX(0f).setDuration(110).withEndAction(() -> {
                cell.setText(face);
                ((GradientDrawable) cell.getBackground()).setColor(up ? Theme.getColor(Theme.key_windowBackgroundWhite) : Theme.getColor(Theme.key_featuredStickers_addButton));
                cell.animate().scaleX(1f).setDuration(110).start();
            }).start();
        }

        // --- Tezkorlik ---------------------------------------------------------------------------------

        private View reaction(Context c) {
            TextView v = Page.text(c, "Boshlash uchun bosing", 22, Theme.key_windowBackgroundWhiteBlackText, true);
            v.setGravity(Gravity.CENTER);
            final int[] state = {0}; // 0 idle, 1 waiting, 2 green, 3 result
            final long[] at = {0};
            final int best = ApplicationLoader.applicationContext.getSharedPreferences("addon_games", Context.MODE_PRIVATE).getInt("react_best", 0);
            final int[] bestNow = {best};
            final Runnable[] go = new Runnable[1];
            go[0] = () -> {
                if (state[0] != 1) return;
                state[0] = 2;
                at[0] = SystemClock.uptimeMillis();
                v.setBackgroundColor(0xff34c759);
                v.setTextColor(0xffffffff);
                v.setText("BOSING!");
            };
            v.setOnClickListener(x -> {
                if (state[0] == 0 || state[0] == 3) {
                    state[0] = 1;
                    v.setBackgroundColor(0xffff453a);
                    v.setTextColor(0xffffffff);
                    v.setText("Yashil bo‘lishini kuting…");
                    AndroidUtilities.runOnUIThread(go[0], 1200 + new Random().nextInt(2600));
                } else if (state[0] == 1) {
                    AndroidUtilities.cancelRunOnUIThread(go[0]);
                    state[0] = 3;
                    v.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
                    v.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
                    v.setText("Erta bosdingiz!\nQayta urinish uchun bosing");
                } else if (state[0] == 2) {
                    int ms = (int) (SystemClock.uptimeMillis() - at[0]);
                    state[0] = 3;
                    if (bestNow[0] == 0 || ms < bestNow[0]) {
                        bestNow[0] = ms;
                        ApplicationLoader.applicationContext.getSharedPreferences("addon_games", Context.MODE_PRIVATE).edit().putInt("react_best", ms).apply();
                    }
                    v.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
                    v.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
                    v.setText(ms + " ms\nRekord: " + bestNow[0] + " ms\n\nYana bosing");
                }
            });
            return v;
        }
    }
}
