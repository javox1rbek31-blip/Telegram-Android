package uz.addon.ai;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.text.TextUtils;
import android.text.format.DateUtils;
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
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** The AI chats, newest first, like Telegram's chat list: a tap opens one, a long press deletes it. */
public class AiChatsActivity extends BaseFragment {

    private final AiChatActivity opener;
    private LinearLayout list;

    public AiChatsActivity(AiChatActivity opener) {
        super();
        this.opener = opener;
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle("Suhbatlar");
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) finishFragment();
            }
        });

        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        fragmentView = root;

        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        fill();
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        fill();
    }

    private void fill() {
        if (list == null) return;
        Context context = list.getContext();
        list.removeAllViews();

        View newRow = row(context, R.drawable.msg_edit, true, "Yangi suhbat", null, null, false);
        newRow.setOnClickListener(v -> {
            opener.openChat(null);
            finishFragment();
        });
        list.addView(newRow);

        ArrayList<AiStore.Chat> chats = AiStore.chats();
        if (chats.isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText("Hali suhbat yo'q");
            empty.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            empty.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            empty.setGravity(Gravity.CENTER);
            list.addView(empty, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 48, 0, 0));
            return;
        }
        for (int i = 0; i < chats.size(); i++) {
            final AiStore.Chat c = chats.get(i);
            String preview = lastLine(c);
            View r = row(context, R.drawable.msg_bot, false,
                    TextUtils.isEmpty(c.title) ? "AI" : c.title, preview, when(c.updated),
                    i < chats.size() - 1);
            if (TextUtils.equals(opener.chatId(), c.id)) {
                r.setBackgroundColor(Theme.getColor(Theme.key_chats_pinnedOverlay));
            }
            r.setOnClickListener(v -> {
                opener.openChat(c.id);
                finishFragment();
            });
            r.setOnLongClickListener(v -> {
                ItemOptions.makeOptions(this, v)
                        .add(R.drawable.msg_delete, "O'chirish", true, () -> confirmDelete(c))
                        .show();
                return true;
            });
            list.addView(r);
        }
    }

    private void confirmDelete(AiStore.Chat c) {
        if (getParentActivity() == null) return;
        AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity());
        b.setTitle("Suhbatni o'chirish");
        b.setMessage("«" + (TextUtils.isEmpty(c.title) ? "AI" : c.title) + "» suhbati va undagi rasmlar o'chadi.");
        b.setPositiveButton("O'chirish", (d, w) -> {
            if (AiChatActivity.isWriting(c.id)) return;
            AiStore.delete(c);
            if (TextUtils.equals(opener.chatId(), c.id)) opener.openChat(null);
            fill();
        });
        b.setNegativeButton("Bekor qilish", null);
        AlertDialog dialog = b.create();
        showDialog(dialog);
        View button = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
        if (button instanceof TextView) ((TextView) button).setTextColor(Theme.getColor(Theme.key_text_RedBold));
    }

    private static String lastLine(AiStore.Chat c) {
        for (int i = c.msgs.size() - 1; i >= 0; i--) {
            AiStore.Msg m = c.msgs.get(i);
            if (m.failed || AiStore.isEmptyText(m.text)) {
                if (m.mine && (m.pic || m.hadPic)) return "Rasm";
                continue;
            }
            String t = m.text.replaceAll("[*#`_>|]+", "").replaceAll("\\s+", " ").trim();
            return (m.mine ? "Siz: " : "") + t;
        }
        return "";
    }

    private static String when(long t) {
        if (t <= 0) return "";
        if (DateUtils.isToday(t)) return new SimpleDateFormat("HH:mm", Locale.US).format(new Date(t));
        Calendar now = Calendar.getInstance(), then = Calendar.getInstance();
        then.setTimeInMillis(t);
        if (now.get(Calendar.YEAR) == then.get(Calendar.YEAR)) return new SimpleDateFormat("dd.MM", Locale.US).format(new Date(t));
        return new SimpleDateFormat("dd.MM.yy", Locale.US).format(new Date(t));
    }

    /** A row like a chat in Telegram's list: round icon, title (and the last line), the time on the right. */
    private static View row(Context context, int icon, boolean accent, String title, String sub, String time, boolean divider) {
        FrameLayout row = new FrameLayout(context) {
            @Override
            protected void onDraw(android.graphics.Canvas canvas) {
                super.onDraw(canvas);
                if (divider) {
                    canvas.drawLine(dp(72), getHeight() - 1, getWidth(), getHeight() - 1, Theme.dividerPaint);
                }
            }
        };
        row.setWillNotDraw(false);
        row.setBackground(Theme.getSelectorDrawable(false));

        int size = sub == null ? 40 : 52;
        ImageView iv = new ImageView(context);
        iv.setScaleType(ImageView.ScaleType.CENTER);
        iv.setImageResource(icon);
        if (accent) {
            iv.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText), PorterDuff.Mode.SRC_IN));
        } else {
            iv.setColorFilter(new PorterDuffColorFilter(0xffffffff, PorterDuff.Mode.SRC_IN));
            iv.setBackground(Theme.createCircleDrawable(dp(size), Theme.getColor(Theme.key_avatar_backgroundGreen)));
        }
        row.addView(iv, LayoutHelper.createFrame(size, size, Gravity.LEFT | Gravity.CENTER_VERTICAL, 10, 0, 0, 0));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        row.addView(texts, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 72, 0, 14, 0));

        LinearLayout top = new LinearLayout(context);
        top.setOrientation(LinearLayout.HORIZONTAL);
        texts.addView(top, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        TextView t = new TextView(context);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        if (accent) {
            t.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText));
        } else {
            t.setTextColor(Theme.getColor(Theme.key_chats_name));
            t.setTypeface(AndroidUtilities.bold());
        }
        top.addView(t, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL));

        if (!TextUtils.isEmpty(time)) {
            TextView tm = new TextView(context);
            tm.setText(time);
            tm.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
            tm.setTextColor(Theme.getColor(Theme.key_chats_date));
            top.addView(tm, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 8, 0, 0, 0));
        }

        if (sub != null) {
            TextView s = new TextView(context);
            s.setText(sub.isEmpty() ? " " : sub);
            s.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
            s.setTextColor(Theme.getColor(Theme.key_chats_message));
            s.setSingleLine(true);
            s.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(s, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 3, 0, 0));
        }
        row.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(sub == null ? 52 : 72)));
        return row;
    }
}
