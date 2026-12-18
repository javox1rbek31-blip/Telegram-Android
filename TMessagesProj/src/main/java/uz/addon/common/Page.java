package uz.addon.common;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

/** A simple add-on page: title bar, then rounded cards in a scrolling column. */
public abstract class Page extends BaseFragment {

    protected LinearLayout column;
    protected FrameLayout root;

    protected abstract String title();

    protected abstract void build(Context c);

    protected void onMenu(int id) {
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(title());
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) finishFragment();
                else onMenu(id);
            }
        });
        root = new FrameLayout(context);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        root.addView(scroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(14), dp(12), dp(14), dp(24));
        scroll.addView(column, new ScrollView.LayoutParams(-1, -2));
        build(context);
        fragmentView = root;
        return root;
    }

    protected void rebuild() {
        if (column == null || getParentActivity() == null) return;
        column.removeAllViews();
        build(getParentActivity());
    }

    // --- parts ---------------------------------------------------------------------------------------

    public static LinearLayout card(Context c) {
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(20));
        bg.setColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        card.setBackground(bg);
        return card;
    }

    protected LinearLayout addCard(Context c) {
        LinearLayout card = card(c);
        column.addView(card, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 0, 0, 10));
        return card;
    }

    public static TextView text(Context c, CharSequence s, int sp, int colorKey, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sp);
        t.setTextColor(Theme.getColor(colorKey));
        if (bold) t.setTypeface(AndroidUtilities.bold());
        return t;
    }

    public static TextView head(Context c, CharSequence s) {
        return text(c, s, 16, Theme.key_windowBackgroundWhiteBlackText, true);
    }

    public static TextView body(Context c, CharSequence s) {
        TextView t = text(c, s, 14, Theme.key_windowBackgroundWhiteGrayText, false);
        t.setLineSpacing(dp(2), 1f);
        return t;
    }

    public static TextView button(Context c, CharSequence s, boolean primary, View.OnClickListener l) {
        TextView b = text(c, s, 15, primary ? Theme.key_featuredStickers_buttonText : Theme.key_featuredStickers_addButton, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(14), dp(11), dp(14), dp(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(14));
        int accent = Theme.getColor(Theme.key_featuredStickers_addButton);
        bg.setColor(primary ? accent : Theme.multAlpha(accent, 0.12f));
        b.setBackground(bg);
        b.setOnClickListener(l);
        Press.apply(b, 0.95f);
        return b;
    }

    public static EditText input(Context c, CharSequence hint, boolean multiLine) {
        EditText e = new EditText(c);
        if (android.os.Build.VERSION.SDK_INT >= 26 && Opt.on(Opt.PRIVATE_KEYBOARD)) {
            e.setImeOptions(e.getImeOptions() | android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        }
        e.setHint(hint);
        e.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        e.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        e.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(Theme.getColor(Theme.key_windowBackgroundGray));
        e.setBackground(bg);
        if (multiLine) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setMinLines(2);
            e.setMaxLines(6);
            e.setGravity(Gravity.TOP);
        } else {
            e.setSingleLine(true);
        }
        return e;
    }

    public static void add(LinearLayout parent, View child, int topDp) {
        parent.addView(child, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, topDp, 0, 0));
    }

    /** Green / orange / red dot + text, for verdicts. */
    public static TextView verdict(Context c, int level, CharSequence s) {
        TextView t = text(c, s, 15, Theme.key_windowBackgroundWhiteBlackText, true);
        int color = level == 0 ? 0xff34c759 : level == 1 ? 0xffff9f0a : 0xffff453a;
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(Theme.multAlpha(color, 0.16f));
        t.setBackground(bg);
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
        t.setTextColor(color);
        return t;
    }
}
