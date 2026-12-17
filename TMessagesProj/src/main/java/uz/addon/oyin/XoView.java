package uz.addon.oyin;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.util.Random;

import uz.addon.common.Page;
import uz.addon.common.Press;

/** Noughts and crosses against the phone. The phone plays well but not perfectly. */
final class XoView {
    final View view;
    private final char[] b = new char[9];
    private final TextView[] cells = new TextView[9];
    private final TextView info;
    private final Random random = new Random();
    private boolean finished;

    XoView(Context c) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(20), dp(24), dp(20), dp(20));
        info = Page.text(c, "Siz: X", 18, Theme.key_windowBackgroundWhiteBlackText, true);
        info.setGravity(Gravity.CENTER);
        box.addView(info, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        GridLayout grid = new GridLayout(c);
        grid.setColumnCount(3);
        int size = Math.min(AndroidUtilities.displaySize.x - dp(40), dp(330)) / 3 - dp(8);
        for (int i = 0; i < 9; i++) {
            final int idx = i;
            TextView cell = new TextView(c);
            cell.setGravity(Gravity.CENTER);
            cell.setTextSize(40);
            cell.setTypeface(AndroidUtilities.bold());
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(18));
            bg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            cell.setBackground(bg);
            cell.setOnClickListener(v -> tap(idx));
            Press.apply(cell, 0.93f);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = size;
            lp.height = size;
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            grid.addView(cell, lp);
            cells[i] = cell;
        }
        box.addView(grid, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 20, 0, 0));
        box.addView(Page.button(c, "Yangi o‘yin", false, v -> reset()), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 24, 0, 0));
        view = box;
        reset();
    }

    private void reset() {
        for (int i = 0; i < 9; i++) {
            b[i] = ' ';
            cells[i].setText("");
        }
        finished = false;
        info.setText("Siz: X");
    }

    private void tap(int i) {
        if (finished || b[i] != ' ') return;
        put(i, 'X');
        if (end()) return;
        AndroidUtilities.runOnUIThread(() -> {
            put(best(), 'O');
            end();
        }, 280);
        finished = true; // lock until the phone moves
        AndroidUtilities.runOnUIThread(() -> {
            if (winner() == ' ' && !full()) finished = false;
        }, 300);
    }

    private void put(int i, char p) {
        b[i] = p;
        cells[i].setText(String.valueOf(p));
        cells[i].setTextColor(p == 'X' ? Theme.getColor(Theme.key_featuredStickers_addButton) : 0xffff7a59);
        cells[i].setScaleX(0.4f);
        cells[i].setScaleY(0.4f);
        cells[i].animate().scaleX(1f).scaleY(1f).setDuration(220).start();
    }

    private boolean end() {
        char w = winner();
        if (w == 'X') info.setText("Siz yutdingiz!");
        else if (w == 'O') info.setText("Telefon yutdi");
        else if (full()) info.setText("Durang");
        else return false;
        finished = true;
        return true;
    }

    private boolean full() {
        for (char ch : b) if (ch == ' ') return false;
        return true;
    }

    private static final int[][] LINES = {{0, 1, 2}, {3, 4, 5}, {6, 7, 8}, {0, 3, 6}, {1, 4, 7}, {2, 5, 8}, {0, 4, 8}, {2, 4, 6}};

    private char winner() {
        for (int[] l : LINES) if (b[l[0]] != ' ' && b[l[0]] == b[l[1]] && b[l[1]] == b[l[2]]) return b[l[0]];
        return ' ';
    }

    private int best() {
        if (random.nextInt(6) == 0) {
            int free;
            do free = random.nextInt(9); while (b[free] != ' ');
            return free;
        }
        int bestMove = -1, bestScore = Integer.MIN_VALUE;
        for (int i = 0; i < 9; i++) {
            if (b[i] != ' ') continue;
            b[i] = 'O';
            int s = minimax(false, 0);
            b[i] = ' ';
            if (s > bestScore) {
                bestScore = s;
                bestMove = i;
            }
        }
        return bestMove;
    }

    private int minimax(boolean phone, int depth) {
        char w = winner();
        if (w == 'O') return 10 - depth;
        if (w == 'X') return depth - 10;
        if (full()) return 0;
        int best = phone ? Integer.MIN_VALUE : Integer.MAX_VALUE;
        for (int i = 0; i < 9; i++) {
            if (b[i] != ' ') continue;
            b[i] = phone ? 'O' : 'X';
            int s = minimax(!phone, depth + 1);
            b[i] = ' ';
            best = phone ? Math.max(best, s) : Math.min(best, s);
        }
        return best;
    }
}
