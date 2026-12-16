package uz.addon.tarjimon;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.ChatActivityEnterView;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.EditTextCaption;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/**
 * The bar above the message field (the web app's "ctBar"), shown while the chat's
 * messages are sent translated:
 * - the title ("Ruschaga tarjima ⌄"): a tap picks the language;
 * - under it, the translation of what is typed, shortly after typing stops;
 * - the pen: the translation goes into the field, to be corrected by hand
 *   (then ✕ brings the Uzbek back);
 * - ✕: translation off for this chat.
 * Only the translation is sent; when it is not ready or failed, nothing is sent.
 */
public final class CtBar extends FrameLayout {

    private static final WeakHashMap<ChatActivity, CtBar> BARS = new WeakHashMap<>();

    static final String[] TITLES = {"", "Ruschaga tarjima", "Inglizchaga tarjima", "Kirill yozuviga o'girish"};

    private final WeakReference<ChatActivity> fragment;
    private final LinearLayout titleRow;
    private final TextView title;
    private final ImageView chevron;
    private final TextView preview;
    private final ImageView pen;
    private final ImageView off;

    private EditTextCaption field;
    private boolean shown;
    private float shownT;
    private float lastMargin;

    /** The text in the field, translated: {src, lang} and the result (or failed). */
    String prevSrc, prevLang, prevText;
    boolean prevFailed;
    /** The translation is in the field, being corrected by hand: the Uzbek it came from. */
    String manualOrig;

    private final Runnable translateSoon = this::translateNow;
    private final Runnable sync = this::update;

    private CtBar(Context context, ChatActivity f) {
        super(context);
        fragment = new WeakReference<>(f);
        setPadding(dp(14), dp(7), dp(6), dp(8));
        setClickable(true);

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        addView(column, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 0, 0, 80, 0));

        titleRow = new LinearLayout(context);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        column.addView(titleRow, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));

        title = new TextView(context);
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        title.setTypeface(AndroidUtilities.bold());
        title.setSingleLine(true);
        titleRow.addView(title, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));

        chevron = new ImageView(context);
        chevron.setImageResource(R.drawable.arrow_more);
        chevron.setScaleType(ImageView.ScaleType.CENTER);
        titleRow.addView(chevron, LayoutHelper.createLinear(16, 16, Gravity.CENTER_VERTICAL, 3, 1, 0, 0));

        preview = new TextView(context);
        preview.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        preview.setMaxLines(3);
        preview.setEllipsize(TextUtils.TruncateAt.END);
        column.addView(preview, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

        pen = icon(context, R.drawable.msg_edit);
        addView(pen, LayoutHelper.createFrame(40, 40, Gravity.RIGHT | Gravity.CENTER_VERTICAL, 0, 0, 40, 0));
        off = icon(context, R.drawable.input_clear);
        addView(off, LayoutHelper.createFrame(40, 40, Gravity.RIGHT | Gravity.CENTER_VERTICAL));

        titleRow.setOnClickListener(v -> onTitle());
        preview.setOnClickListener(v -> onTitle());
        pen.setOnClickListener(v -> onPen());
        off.setOnClickListener(v -> onOff());

        setVisibility(GONE);
        setAlpha(0f);
        updateColors();
    }

    private static ImageView icon(Context context, int res) {
        ImageView v = new ImageView(context);
        v.setImageResource(res);
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_CIRCLE_20DP));
        return v;
    }

    private int color(int key) {
        ChatActivity f = fragment.get();
        return f != null ? f.getThemedColor(key) : Theme.getColor(key);
    }

    private void updateColors() {
        int bg = color(Theme.key_chat_messagePanelBackground);
        setBackground(Theme.createRoundRectDrawable(dp(18), bg));
        int accent = color(Theme.key_windowBackgroundWhiteBlueText);
        title.setTextColor(accent);
        chevron.setColorFilter(new PorterDuffColorFilter(accent, PorterDuff.Mode.SRC_IN));
        int icons = color(Theme.key_chat_messagePanelIcons);
        pen.setColorFilter(new PorterDuffColorFilter(icons, PorterDuff.Mode.SRC_IN));
        off.setColorFilter(new PorterDuffColorFilter(icons, PorterDuff.Mode.SRC_IN));
        setElevation(dp(1));
    }

    // --- called by the chat ----------------------------------------------------------------

    /** ChatActivity.createView, right after the input's container is added. */
    public static void attach(ChatActivity f, FrameLayout contentView, int index) {
        try {
            if (f == null || contentView == null || f.getParentActivity() == null) return;
            CtBar old = BARS.get(f);
            if (old != null && old.getParent() != null) ((android.view.ViewGroup) old.getParent()).removeView(old);
            CtBar bar = new CtBar(f.getParentActivity(), f);
            contentView.addView(bar, index < 0 ? contentView.getChildCount() : index,
                    LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.LEFT | Gravity.BOTTOM, 7, 0, 7, 0));
            BARS.put(f, bar);
            bar.hook();
        } catch (Throwable ignored) {
            // a missing bar only means no preview: sending still translates
        }
    }

    static CtBar of(ChatActivity f) {
        return f == null ? null : BARS.get(f);
    }

    /** The chat moved the input (keyboard, height): the bar stays right above it. */
    public static void position(ChatActivity f, float margin) {
        CtBar bar = of(f);
        if (bar != null) {
            bar.lastMargin = margin;
            bar.setTranslationY(-margin + dp(8) * (1f - bar.shownT));
            bar.removeCallbacks(bar.sync);
            bar.post(bar.sync);
        }
    }

    /** How much higher the chat's last message and the "down" button go while the bar shows. */
    public static float extra(ChatActivity f) {
        CtBar bar = of(f);
        if (bar == null || bar.getVisibility() != VISIBLE) return 0;
        return (bar.getMeasuredHeight() + dp(6)) * bar.shownT;
    }

    /** Settings changed (the chat's menu): look again. */
    static void refresh(ChatActivity f) {
        CtBar bar = of(f);
        if (bar != null) {
            bar.prevSrc = null;
            bar.manualOrig = null;
            bar.update();
            bar.scheduleTranslate(true);
        }
    }

    private void hook() {
        ChatActivity f = fragment.get();
        ChatActivityEnterView view = f == null ? null : f.getChatActivityEnterView();
        field = view == null ? null : view.getEditField();
        if (field == null) return;
        field.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                onInput();
            }
        });
        update();
    }

    // --- state ------------------------------------------------------------------------------

    String src() {
        Editable e = field == null ? null : field.getText();
        return e == null ? "" : e.toString().trim();
    }

    /** Is the field written with translation right now? */
    private String lang() {
        ChatActivity f = fragment.get();
        if (f == null) return "off";
        ChatActivityEnterView view = f.getChatActivityEnterView();
        if (view == null || view.getVisibility() != VISIBLE || view.isEditingMessage() || view.hasAudioToSend()) return "off";
        return Tarjimon.effectiveOutLang(f);
    }

    private boolean ready(String src, String lang) {
        return !TextUtils.isEmpty(src) && src.equals(prevSrc) && lang.equals(prevLang);
    }

    private void onInput() {
        AndroidUtilities.cancelRunOnUIThread(translateSoon);
        if (manualOrig != null && src().isEmpty()) manualOrig = null; // emptied: start again
        update();
        scheduleTranslate(false);
    }

    private void scheduleTranslate(boolean now) {
        AndroidUtilities.cancelRunOnUIThread(translateSoon);
        String lang = lang();
        String src = src();
        if (manualOrig != null || "off".equals(lang) || src.isEmpty() || src.startsWith("/")) return;
        if (ready(src, lang) && !prevFailed) return;
        AndroidUtilities.runOnUIThread(translateSoon, now ? 0 : 450);
    }

    private void translateNow() {
        final String lang = lang();
        final String src = src();
        ChatActivity f = fragment.get();
        if (f == null || manualOrig != null || "off".equals(lang) || src.isEmpty()) return;
        Tarjimon.outgoing(f, src, lang, (text, failed) -> {
            if (!src.equals(src()) || !lang.equals(lang())) return; // typed on meanwhile
            prevSrc = src;
            prevLang = lang;
            prevText = text;
            prevFailed = failed;
            update();
        });
    }

    /** The translation of exactly this text, when it is ready (null otherwise). */
    String readyText(String src, String lang) {
        return ready(src, lang) && !prevFailed ? prevText : null;
    }

    /** The send button was tapped; the field had this text. */
    void sent() {
        prevSrc = null;
        prevText = null;
        manualOrig = null;
        AndroidUtilities.runOnUIThread(this::update);
    }

    private void update() {
        final String lang = lang();
        final boolean on = !"off".equals(lang);
        if (on) {
            final String src = src();
            title.setText(manualOrig != null ? "Tarjimani tuzatish" : TITLES[Tarjimon.langIndex(lang)]);
            chevron.setVisibility(manualOrig != null ? GONE : VISIBLE);
            String txt;
            int col = color(Theme.key_chat_messagePanelText);
            if (manualOrig != null) {
                txt = "uz: " + manualOrig;
                col = color(Theme.key_chat_messagePanelHint);
            } else if (ready(src, lang)) {
                if (prevFailed) {
                    txt = "Tarjima qilinmadi · qayta urinish uchun bosing";
                    col = color(Theme.key_text_RedRegular);
                } else {
                    txt = prevText;
                }
            } else if (!src.isEmpty() && !src.startsWith("/")) {
                txt = "Tarjima qilinmoqda…";
                col = color(Theme.key_chat_messagePanelHint);
            } else {
                txt = "";
            }
            preview.setText(txt);
            preview.setTextColor(col);
            preview.setVisibility(txt.isEmpty() ? GONE : VISIBLE);
            pen.setVisibility(manualOrig == null && ready(src, lang) && !prevFailed ? VISIBLE : GONE);
        }
        show(on);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (h != oldh) post(this::changed);
    }

    private void show(boolean on) {
        if (shown == on) return;
        shown = on;
        animate().cancel();
        if (on) {
            setVisibility(VISIBLE);
            if (src().length() > 0 && manualOrig == null) scheduleTranslate(true); // on with text already typed
        }
        final float from = shownT;
        android.animation.ValueAnimator va = android.animation.ValueAnimator.ofFloat(from, on ? 1f : 0f);
        va.setDuration(220);
        va.setInterpolator(CubicBezierInterpolator.DEFAULT);
        va.addUpdateListener(a -> {
            shownT = (float) a.getAnimatedValue();
            setAlpha(shownT);
            setTranslationY(-lastMargin + dp(8) * (1f - shownT));
            changed();
        });
        va.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator animation) {
                if (!shown) setVisibility(GONE);
                changed();
            }
        });
        va.start();
    }

    private void changed() {
        ChatActivity f = fragment.get();
        if (f != null) f.addonInputExtraChanged();
    }

    // --- taps ---------------------------------------------------------------------------------

    private void onTitle() {
        ChatActivity f = fragment.get();
        if (f == null || manualOrig != null) return;
        String src = src();
        String lang = lang();
        if (ready(src, lang) && prevFailed) { // failed: tap to try again
            prevSrc = null;
            update();
            scheduleTranslate(true);
            return;
        }
        final int cur = Tarjimon.langIndex(lang);
        ItemOptions o = ItemOptions.makeOptions(f, this);
        for (int i = 1; i < Tarjimon.LANGS.length; i++) {
            final int which = i;
            o.add(i == cur ? R.drawable.msg_text_check : 0, Tarjimon.LANG_NAMES[i], () -> {
                if (which != cur) {
                    Tarjimon.setOutLang(f.getCurrentAccount(), f.getDialogId(), Tarjimon.LANGS[which]);
                    refresh(f);
                }
            });
        }
        o.show();
    }

    private void onPen() {
        String src = src();
        String lang = lang();
        if (!ready(src, lang) || prevFailed || field == null) return;
        String tr = prevText;
        manualOrig = src;
        prevSrc = null;
        field.setText(tr);
        field.setSelection(field.length());
        field.requestFocus();
        AndroidUtilities.showKeyboard(field);
        update();
    }

    private void onOff() {
        ChatActivity f = fragment.get();
        if (f == null) return;
        if (manualOrig != null) { // back to the Uzbek
            String orig = manualOrig;
            manualOrig = null;
            if (field != null) {
                field.setText(orig);
                field.setSelection(field.length());
            }
            update();
            scheduleTranslate(true);
            return;
        }
        Tarjimon.setOutLang(f.getCurrentAccount(), f.getDialogId(), "off");
        update();
        Tarjimon.bulletin(f, "Tarjima o'chirildi. Qayta yoqish: chat menyusi → Tarjima", false);
    }

    boolean isManual() {
        return manualOrig != null;
    }
}
