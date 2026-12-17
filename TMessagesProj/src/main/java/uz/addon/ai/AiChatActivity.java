package uz.addon.ai;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.BackgroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.SizeNotifierFrameLayout;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import uz.addon.common.AiClient;

/**
 * The AI section (ai.py, templates/ai.html), drawn like a Telegram chat: the chat
 * wallpaper, message bubbles, the floating input island. Chats are kept on the phone
 * (AiStore) and listed under "Suhbatlar"; a picture can go with a question; the
 * answer appears piece by piece and the send button stops it while it is written.
 * The free models answer first, Claude through OpenRouter when they all fail.
 */
public class AiChatActivity extends BaseFragment {

    public static final int SETTINGS_ID = 77101;

    private static final int MENU_LIST = 1;
    private static final int MENU_NEW = 2;
    private static final int MENU_TOOLS = 3;
    private static final int MENU_VOICE = 4;
    private static final int PICK_PHOTO = 77102;
    private static final int CTX_MSGS = 40;      // earlier messages sent with each question
    private static final int CTX_CHARS = 60000;
    private static final int CTX_PICS = 4;       // of them, the last few pictures go along as pictures
    private static final int MAX_TEXT = 16000;   // one message from the owner
    private static final int PIC_SIDE = 1280;    // longest side of a kept picture

    // --- answers being written (they go on when the screen is closed) -------------------
    private static final class Writing {
        AiStore.Msg answer;
        final AtomicBoolean cancel = new AtomicBoolean();
        boolean stopped;
    }

    private static final Map<String, Writing> WRITING = new HashMap<>();
    private static final ArrayList<AiChatActivity> SHOWN = new ArrayList<>();
    private static final LruCache<String, Bitmap> THUMBS = new LruCache<>(24);

    private String chatId;

    // --- views ----------------------------------------------------------------------------
    private ScrollView scrollView;
    private LinearLayout list;
    private EditTextBoldCursor input;
    private ImageView sendButton;
    private ImageView attachButton;
    private FrameLayout picPreview;
    private ImageView picPreviewImage;
    private LinearLayout emptyView;
    private LinearLayout column;
    private final ArrayList<View> bubbles = new ArrayList<>();
    private final ArrayList<AiStore.Msg> bubbleMsgs = new ArrayList<>();
    private boolean redrawPosted;
    private final StopDrawable stopDrawable = new StopDrawable();
    private boolean showingStop;

    /** The picture chosen for the next question: JPEG bytes and a small preview. */
    private byte[] pendingPic;
    private Bitmap pendingThumb;

    public AiChatActivity() {
        super();
    }

    /** Shown as a page of the bottom tabs (in place of Contacts). */
    public interface TabsHost {
        void setTabsVisible(boolean visible);
    }

    private boolean inTabs;
    private TabsHost tabsHost;
    private boolean tabsShown = true;

    public AiChatActivity(TabsHost host) {
        super();
        inTabs = true;
        tabsHost = host;
    }

    public AiChatActivity(String chatId) {
        super();
        this.chatId = chatId;
    }

    String chatId() {
        return chatId;
    }

    void openChat(String id) {
        chatId = id;
        clearPendingPic();
        updateTitle();
        rebuild(true);
        updateSendButton();
    }

    private AiStore.Chat chat() {
        return AiStore.get(chatId);
    }

    static boolean isWriting(String id) {
        return WRITING.get(id) != null;
    }

    @Override
    public View createView(Context context) {
        AiStore.load();
        if (chatId != null && AiStore.get(chatId) == null) chatId = null;

        if (!inTabs) actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    if (!inTabs) finishFragment();
                } else if (id == MENU_VOICE) {
                    presentFragment(new OvozliSuhbat());
                } else if (id == MENU_TOOLS) {
                    presentFragment(new uz.addon.vositalar.VositalarActivity());
                } else if (id == MENU_LIST) {
                    presentFragment(new AiChatsActivity(AiChatActivity.this));
                } else if (id == MENU_NEW) {
                    openChat(null);
                    if (input != null) {
                        input.requestFocus();
                        AndroidUtilities.showKeyboard(input);
                    }
                }
            }
        });
        ActionBarMenu menu = actionBar.createMenu();
        menu.addItem(MENU_VOICE, R.drawable.msg_voice_unmuted).setContentDescription("AI bilan gaplashish");
        menu.addItem(MENU_TOOLS, new uz.addon.vositalar.VositalarActivity.GridIcon()).setContentDescription("Vositalar");
        menu.addItem(MENU_LIST, R.drawable.msg_list).setContentDescription("Suhbatlar");
        menu.addItem(MENU_NEW, R.drawable.msg_edit).setContentDescription("Yangi suhbat");
        updateTitle();

        SizeNotifierFrameLayout root = new SizeNotifierFrameLayout(context) {
            @Override
            protected boolean isActionBarVisible() {
                return false; // this screen starts under the header: the wallpaper starts at its top
            }
        };
        root.setOccupyStatusBar(false);
        root.setBackgroundImage(Theme.getCachedWallpaper(), Theme.isWallpaperMotion());
        fragmentView = root;

        column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        root.addView(column, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        FrameLayout listBox = new FrameLayout(context);
        column.addView(listBox, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));

        scrollView = new ScrollView(context);
        scrollView.setFillViewport(true);
        scrollView.setClipToPadding(false);
        scrollView.setVerticalScrollBarEnabled(false);
        listBox.addView(scrollView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setGravity(Gravity.BOTTOM);
        list.setPadding(0, dp(8), 0, dp(8));
        scrollView.addView(list, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        emptyView = makeEmptyView(context);
        listBox.addView(emptyView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 20, 0, 20, 0));

        column.addView(makeInputIsland(context), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 7, 0, 7, 9));

        // the island stays above the navigation bar and the keyboard, counted once:
        // what the window already took off this screen's bottom is not added again
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            fitBottom(root, insets);
            return insets;
        });
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b != ob && Build.VERSION.SDK_INT >= 23 && root.getRootWindowInsets() != null) fitBottom(root, root.getRootWindowInsets());
        });

        if (!SHOWN.contains(this)) SHOWN.add(this);
        bubbles.clear();
        bubbleMsgs.clear();
        showingStop = false;
        rebuild(true);
        updateSendButton();
        return fragmentView;
    }

    private LinearLayout makeEmptyView(Context context) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);

        OrbView orb = new OrbView(context);
        box.addView(orb, LayoutHelper.createLinear(150, 150, Gravity.CENTER_HORIZONTAL));

        String name = null;
        try {
            org.telegram.tgnet.TLRPC.User me = org.telegram.messenger.UserConfig.getInstance(currentAccount).getCurrentUser();
            if (me != null) name = me.first_name;
        } catch (Throwable ignored) {
        }
        TextView title = new TextView(context);
        title.setText(TextUtils.isEmpty(name) ? "Salom!" : "Salom, " + name + "!");
        title.setTypeface(AndroidUtilities.bold());
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 24);
        title.setTextColor(Theme.getColor(Theme.key_chat_serviceText));
        title.setGravity(Gravity.CENTER);
        title.setShadowLayer(dp(6), 0, dp(1), 0x40000000);
        box.addView(title, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 4, 0, 0));

        TextView sub = new TextView(context);
        sub.setText("Bugun nimada yordam beray?");
        sub.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        sub.setTextColor(Theme.getColor(Theme.key_chat_serviceText));
        sub.setAlpha(0.85f);
        sub.setGravity(Gravity.CENTER);
        sub.setShadowLayer(dp(6), 0, dp(1), 0x40000000);
        box.addView(sub, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 6, 0, 18));

        String[][] ideas = {
                {"✍️", "Xat yozib ber", "Menga xat yozishda yordam ber: "},
                {"🌐", "Tarjima qil", "Shu matnni ruschaga tarjima qil: "},
                {"💡", "G‘oya ber", "Menga shu haqida qiziqarli g‘oyalar ber: "},
                {"📷", "Rasmni tushuntir", null},
        };
        for (int row = 0; row < 2; row++) {
            LinearLayout line = new LinearLayout(context);
            line.setOrientation(LinearLayout.HORIZONTAL);
            for (int col = 0; col < 2; col++) {
                final String[] idea = ideas[row * 2 + col];
                LinearLayout card = new LinearLayout(context);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setPadding(dp(14), dp(12), dp(14), dp(12));
                card.setBackground(Theme.createRoundRectDrawable(dp(18), Theme.getColor(Theme.key_chat_serviceBackground)));
                TextView em = new TextView(context);
                em.setText(idea[0]);
                em.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 22);
                card.addView(em);
                TextView lbl = new TextView(context);
                lbl.setText(idea[1]);
                lbl.setTypeface(AndroidUtilities.bold());
                lbl.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                lbl.setTextColor(Theme.getColor(Theme.key_chat_serviceText));
                lbl.setSingleLine(true);
                card.addView(lbl, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 6, 0, 0));
                uz.addon.common.Press.apply(card, 0.95f);
                card.setOnClickListener(v -> {
                    if (idea[2] == null) {
                        pickPhoto();
                        return;
                    }
                    if (input == null) return;
                    input.setText(idea[2]);
                    input.setSelection(input.length());
                    input.requestFocus();
                    AndroidUtilities.showKeyboard(input);
                });
                line.addView(card, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, col == 0 ? 0 : 5, 0, col == 0 ? 5 : 0, 0));
            }
            box.addView(line, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, row == 0 ? 0 : 10, 0, 0));
        }
        box.setAlpha(0f);
        box.setTranslationY(dp(16));
        box.animate().alpha(1f).translationY(0).setStartDelay(60).setDuration(420).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
        return box;
    }

    private static ViewOutlineProvider rounded(final int radius) {
        return new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        };
    }

    /** The input, like the chat's floating island: attach, the field (with the chosen picture), send / stop. */
    private View makeInputIsland(Context context) {
        LinearLayout island = new LinearLayout(context);
        island.setOrientation(LinearLayout.HORIZONTAL);
        island.setGravity(Gravity.BOTTOM);
        island.setBackground(Theme.createRoundRectDrawable(dp(22), Theme.getColor(Theme.key_chat_messagePanelBackground)));
        island.setElevation(dp(2));
        island.setMinimumHeight(dp(44));

        attachButton = new ImageView(context);
        attachButton.setScaleType(ImageView.ScaleType.CENTER);
        attachButton.setImageResource(R.drawable.input_attach);
        attachButton.setColorFilter(new PorterDuffColorFilter(Theme.getColor(Theme.key_chat_messagePanelIcons), PorterDuff.Mode.SRC_IN));
        attachButton.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_CIRCLE_20DP));
        attachButton.setContentDescription("Rasm");
        attachButton.setOnClickListener(v -> pickPhoto());
        island.addView(attachButton, LayoutHelper.createLinear(44, 44, Gravity.BOTTOM));

        LinearLayout middle = new LinearLayout(context);
        middle.setOrientation(LinearLayout.VERTICAL);
        island.addView(middle, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.BOTTOM));

        picPreview = new FrameLayout(context);
        picPreview.setVisibility(View.GONE);
        middle.addView(picPreview, LayoutHelper.createLinear(66, 66, Gravity.LEFT, 0, 8, 0, 0));
        picPreviewImage = new ImageView(context);
        picPreviewImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
        picPreviewImage.setClipToOutline(true);
        picPreviewImage.setOutlineProvider(rounded(dp(10)));
        picPreview.addView(picPreviewImage, LayoutHelper.createFrame(58, 58, Gravity.LEFT | Gravity.BOTTOM));
        ImageView remove = new ImageView(context);
        remove.setScaleType(ImageView.ScaleType.CENTER);
        remove.setImageResource(R.drawable.msg_close);
        remove.setColorFilter(new PorterDuffColorFilter(0xffffffff, PorterDuff.Mode.SRC_IN));
        remove.setBackground(Theme.createCircleDrawable(dp(22), 0xaa000000));
        remove.setScaleX(0.85f);
        remove.setScaleY(0.85f);
        remove.setContentDescription("Rasmni olib tashlash");
        remove.setOnClickListener(v -> clearPendingPic());
        picPreview.addView(remove, LayoutHelper.createFrame(22, 22, Gravity.RIGHT | Gravity.TOP));

        input = new EditTextBoldCursor(context);
        input.setHint("Xabar");
        input.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        input.setTextColor(Theme.getColor(Theme.key_chat_messagePanelText));
        input.setHintColor(Theme.getColor(Theme.key_chat_messagePanelHint));
        input.setHintTextColor(Theme.getColor(Theme.key_chat_messagePanelHint));
        input.setCursorColor(Theme.getColor(Theme.key_chat_messagePanelCursor));
        input.setCursorSize(dp(20));
        input.setCursorWidth(1.5f);
        input.setBackground(null);
        input.setMaxLines(6);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setPadding(dp(4), dp(11), dp(4), dp(11));
        middle.addView(input, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        sendButton = new ImageView(context);
        sendButton.setScaleType(ImageView.ScaleType.CENTER);
        sendButton.setImageResource(R.drawable.msg_send);
        sendButton.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_CIRCLE_20DP));
        sendButton.setOnClickListener(v -> {
            if (WRITING.get(chatId) != null) stop();
            else send(false);
        });
        island.addView(sendButton, LayoutHelper.createLinear(44, 44, Gravity.BOTTOM));

        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateSendButton();
            }
        });
        return island;
    }

    private void fitBottom(View root, WindowInsets insets) {
        if (column == null) return;
        int covered;
        if (Build.VERSION.SDK_INT >= 30) {
            covered = Math.max(insets.getInsets(WindowInsets.Type.ime()).bottom, insets.getInsets(WindowInsets.Type.navigationBars()).bottom);
        } else {
            covered = insets.getSystemWindowInsetBottom();
        }
        int[] loc = new int[2];
        root.getLocationInWindow(loc);
        int below = Math.max(0, root.getRootView().getHeight() - (loc[1] + root.getHeight())); // already off this screen
        int bottom = Math.max(0, covered - below);
        if (inTabs) {
            // the tab bar sits over this page; while typing it steps aside for the keyboard
            boolean ime = Build.VERSION.SDK_INT >= 30
                    ? insets.isVisible(WindowInsets.Type.ime())
                    : insets.getSystemWindowInsetBottom() > dp(120);
            if (!ime) bottom += dp(org.telegram.ui.DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS);
            if (tabsHost != null && tabsShown == ime) {
                tabsShown = !ime;
                tabsHost.setTabsVisible(!ime);
            }
        }
        if (column.getPaddingBottom() != bottom) {
            column.setPadding(0, 0, 0, bottom);
            scrollToEnd(false);
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        AndroidUtilities.requestAdjustResize(getParentActivity(), classGuid);
        if (!SHOWN.contains(this)) SHOWN.add(this);
        if (chatId != null && AiStore.get(chatId) == null) chatId = null; // deleted in the list
        updateTitle();
        rebuild(false);
        updateSendButton();
    }

    @Override
    public void onPause() {
        super.onPause();
        AndroidUtilities.removeAdjustResize(getParentActivity(), classGuid);
    }

    @Override
    public void onFragmentDestroy() {
        super.onFragmentDestroy();
        SHOWN.remove(this); // an answer keeps being written; it is there when the chat opens again
    }

    private void updateTitle() {
        if (actionBar == null) return;
        AiStore.Chat c = chat();
        actionBar.setTitle(c == null || TextUtils.isEmpty(c.title) ? "AI" : c.title);
        actionBar.setSubtitle(WRITING.get(chatId) != null ? "yozmoqda…" : c == null ? "yangi suhbat" : null);
    }

    private void updateSendButton() {
        if (sendButton == null || input == null) return;
        final boolean busy = WRITING.get(chatId) != null;
        if (busy != showingStop || sendButton.getDrawable() == null) {
            showingStop = busy;
            sendButton.animate().cancel();
            sendButton.setScaleX(0.6f);
            sendButton.setScaleY(0.6f);
            if (busy) {
                sendButton.clearColorFilter();
                sendButton.setImageDrawable(stopDrawable);
            } else {
                sendButton.setImageResource(R.drawable.msg_send);
            }
            sendButton.animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
            sendButton.setContentDescription(busy ? "To'xtatish" : "Yuborish");
        }
        final boolean can = busy || input.length() > 0 || pendingPic != null;
        final int color = Theme.getColor(can ? Theme.key_chat_messagePanelSend : Theme.key_chat_messagePanelIcons);
        if (busy) stopDrawable.setColor(color);
        else sendButton.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
        sendButton.setAlpha(can ? 1f : 0.5f);
        attachButton.setEnabled(!busy);
        attachButton.setAlpha(busy ? 0.4f : 1f);
        updateTitle();
    }

    // --- a picture for the question ---------------------------------------------------------

    private void pickPhoto() {
        try {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.setType("image/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(i, "Rasm"), PICK_PHOTO);
        } catch (Throwable e) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.error, "Rasmni ochib bo'lmadi").show();
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        super.onActivityResultFragment(requestCode, resultCode, data);
        if (requestCode != PICK_PHOTO || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        AiClient.POOL.execute(() -> {
            byte[] jpeg = null;
            Bitmap thumb = null;
            try {
                Bitmap full = decode(uri, PIC_SIDE);
                if (full != null) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    full.compress(Bitmap.CompressFormat.JPEG, 85, out);
                    jpeg = out.toByteArray();
                    thumb = scaled(full, dp(240));
                }
            } catch (Throwable ignored) {
            }
            final byte[] j = jpeg;
            final Bitmap t = thumb;
            AndroidUtilities.runOnUIThread(() -> {
                if (j == null) {
                    BulletinFactory.of(this).createSimpleBulletin(R.raw.error, "Bu rasmni o'qib bo'lmadi").show();
                    return;
                }
                pendingPic = j;
                pendingThumb = t;
                if (picPreview == null) return;
                picPreviewImage.setImageBitmap(t);
                picPreview.setVisibility(View.VISIBLE);
                picPreview.setAlpha(0f);
                picPreview.setScaleX(0.8f);
                picPreview.setScaleY(0.8f);
                picPreview.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
                updateSendButton();
            });
        });
    }

    private void clearPendingPic() {
        pendingPic = null;
        pendingThumb = null;
        if (picPreview != null) {
            picPreview.setVisibility(View.GONE);
            picPreviewImage.setImageDrawable(null);
        }
        updateSendButton();
    }

    /** The picture at most `side` on its longest side, turned upright. Background thread. */
    private static Bitmap decode(Uri uri, int side) throws Exception {
        android.content.ContentResolver cr = AiStore.ctx().getContentResolver();
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        try (InputStream in = cr.openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, o);
        }
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;
        int sample = 1;
        while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= side) sample *= 2;
        BitmapFactory.Options o2 = new BitmapFactory.Options();
        o2.inSampleSize = sample;
        Bitmap b;
        try (InputStream in = cr.openInputStream(uri)) {
            b = BitmapFactory.decodeStream(in, null, o2);
        }
        if (b == null) return null;
        int rotate = 0;
        if (Build.VERSION.SDK_INT >= 24) {
            try (InputStream in = cr.openInputStream(uri)) {
                if (in != null) {
                    android.media.ExifInterface exif = new android.media.ExifInterface(in);
                    int or = exif.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL);
                    rotate = or == android.media.ExifInterface.ORIENTATION_ROTATE_90 ? 90
                            : or == android.media.ExifInterface.ORIENTATION_ROTATE_180 ? 180
                            : or == android.media.ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
                }
            } catch (Throwable ignored) {
            }
        }
        float k = Math.min(1f, side / (float) Math.max(b.getWidth(), b.getHeight()));
        if (k < 1f || rotate != 0) {
            Matrix m = new Matrix();
            m.postScale(k, k);
            m.postRotate(rotate);
            Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            if (r != b) b.recycle();
            b = r;
        }
        return b;
    }

    private static Bitmap scaled(Bitmap b, int side) {
        float k = Math.min(1f, side / (float) Math.max(b.getWidth(), b.getHeight()));
        if (k >= 1f) return b;
        return Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * k)), Math.max(1, Math.round(b.getHeight() * k)), true);
    }

    private static Bitmap thumbOf(AiStore.Msg m) {
        Bitmap b = THUMBS.get(m.id);
        if (b != null) return b;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 2;
            b = BitmapFactory.decodeFile(AiStore.picFile(m.id).getAbsolutePath(), o);
            if (b != null) {
                b = scaled(b, dp(240));
                THUMBS.put(m.id, b);
            }
        } catch (Throwable ignored) {
        }
        return b;
    }

    // --- asking -------------------------------------------------------------------------------

    private void send(boolean regen) {
        if (input == null || WRITING.get(chatId) != null) return;
        String text = input.getText() == null ? "" : input.getText().toString().trim();
        if (!regen && text.isEmpty() && pendingPic == null) return;
        if (text.length() > MAX_TEXT) text = text.substring(0, MAX_TEXT);
        if (!AiClient.anyOn()) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.error, "AI kalitlari qo'yilmagan").show();
            return;
        }
        AiStore.Chat c = chat();
        final boolean isNew = c == null;
        if (regen) {
            if (c == null) return;
            while (!c.msgs.isEmpty() && !c.msgs.get(c.msgs.size() - 1).mine) c.msgs.remove(c.msgs.size() - 1);
            if (c.msgs.isEmpty()) return;
        } else {
            if (c == null) {
                c = AiStore.create(text);
                chatId = c.id;
            } else {
                // an answer that failed before: its question stays, the failure goes
                while (!c.msgs.isEmpty()) {
                    AiStore.Msg last = c.msgs.get(c.msgs.size() - 1);
                    if (!last.mine && last.failed) c.msgs.remove(c.msgs.size() - 1);
                    else break;
                }
            }
            AiStore.Msg q = new AiStore.Msg();
            q.id = AiStore.newId();
            q.mine = true;
            q.text = text;
            final byte[] pic = pendingPic;
            if (pic != null) {
                q.pic = true;
                if (pendingThumb != null) THUMBS.put(q.id, pendingThumb);
                final File f = AiStore.picFile(q.id);
                try (FileOutputStream out = new FileOutputStream(f)) {
                    out.write(pic);
                } catch (Throwable e) {
                    q.pic = false;
                }
            }
            c.msgs.add(q);
            input.setText("");
            clearPendingPic();
        }
        final AiStore.Chat chat = c;
        final AiStore.Msg answer = new AiStore.Msg();
        answer.id = AiStore.newId();
        chat.msgs.add(answer);
        chat.updated = System.currentTimeMillis();
        AiStore.changed();

        final Writing w = new Writing();
        w.answer = answer;
        WRITING.put(chat.id, w);
        final ArrayList<AiStore.Msg> snapshot = new ArrayList<>(chat.msgs);
        snapshot.remove(answer);
        updateTitle();
        rebuild(true);
        updateSendButton();
        if (isNew && !text.isEmpty()) makeTitle(chat, text);

        AiClient.POOL.execute(() -> {
            String error = null;
            try {
                JSONArray context = contextFor(snapshot);
                AiClient.chatStream(context, w.cancel, new AiClient.StreamListener() {
                    @Override
                    public void onReset() {
                        AndroidUtilities.runOnUIThread(() -> {
                            if (w.stopped) return;
                            answer.text = "";
                            redraw(chat.id);
                        });
                    }

                    @Override
                    public void onDelta(String piece) {
                        AndroidUtilities.runOnUIThread(() -> {
                            if (w.stopped) return;
                            answer.text += piece;
                            redraw(chat.id);
                        });
                    }
                });
            } catch (AiClient.Fail e) {
                error = "no_keys".equals(e.getMessage()) ? "AI kalitlari qo'yilmagan." : "Javob olib bo'lmadi.";
            } catch (Throwable e) {
                error = "Javob olib bo'lmadi.";
            }
            final String err = error;
            AndroidUtilities.runOnUIThread(() -> {
                if (WRITING.get(chat.id) == w) WRITING.remove(chat.id);
                if (!w.stopped && err != null) {
                    answer.text = err;
                    answer.failed = true;
                } else if (!w.stopped && AiStore.isEmptyText(answer.text)) {
                    answer.text = "Javob olib bo'lmadi.";
                    answer.failed = true;
                }
                if (w.stopped && AiStore.isEmptyText(answer.text)) chat.msgs.remove(answer);
                chat.updated = System.currentTimeMillis();
                AiStore.changed();
                for (AiChatActivity s : new ArrayList<>(SHOWN)) {
                    if (TextUtils.equals(s.chatId, chat.id)) {
                        s.rebuild(false);
                        s.updateSendButton();
                    }
                }
            });
        });
    }

    /** The send button while the answer is written: it stops, keeping what was written. */
    private void stop() {
        Writing w = WRITING.get(chatId);
        if (w == null) return;
        w.stopped = true;
        w.cancel.set(true);
        WRITING.remove(chatId);
        AiStore.Chat c = chat();
        if (c != null && AiStore.isEmptyText(w.answer.text)) c.msgs.remove(w.answer);
        AiStore.changed();
        rebuild(false);
        updateSendButton();
    }

    /** ai.py _make_title: a short title from the first message, by the model in the background. */
    private static void makeTitle(AiStore.Chat chat, String text) {
        final String first = text.length() > 1500 ? text.substring(0, 1500) : text;
        AiClient.POOL.execute(() -> {
            try {
                String t = AiClient.translateCall(Prompts.TITLE_SYS, first, 200, false, 20_000, null);
                String line = t == null ? "" : t.trim().split("\n")[0];
                line = line.replaceAll("[\"'«»“”*#`]+", "").trim();
                while (line.endsWith(".")) line = line.substring(0, line.length() - 1).trim();
                if (line.isEmpty()) return;
                final String title = line.length() > AiStore.TITLE_CHARS ? line.substring(0, AiStore.TITLE_CHARS) : line;
                AndroidUtilities.runOnUIThread(() -> {
                    if (chat.autoTitle) return;
                    chat.title = title;
                    chat.autoTitle = true;
                    AiStore.changed();
                    for (AiChatActivity s : new ArrayList<>(SHOWN)) {
                        if (TextUtils.equals(s.chatId, chat.id)) s.updateTitle();
                    }
                });
            } catch (Throwable ignored) {
                // the quick title stays
            }
        });
    }

    /** ai.py _context: the system prompt with today's date, then the latest messages that fit. Background thread. */
    private static JSONArray contextFor(ArrayList<AiStore.Msg> msgs) throws Exception {
        ArrayList<JSONObject> rev = new ArrayList<>();
        int chars = 0, pics = 0;
        for (int i = msgs.size() - 1; i >= 0; i--) {
            AiStore.Msg m = msgs.get(i);
            if (!m.mine && (m.failed || AiStore.isEmptyText(m.text))) continue;
            String text = m.text == null ? "" : m.text;
            if (!rev.isEmpty() && (chars + text.length() > CTX_CHARS || rev.size() >= CTX_MSGS)) break;
            Object content = null;
            if (m.mine && m.pic && pics < CTX_PICS) {
                String b64 = AiStore.picBase64(m.id);
                if (b64 != null) {
                    pics++;
                    content = new JSONArray()
                            .put(new JSONObject().put("type", "image_url").put("image_url", new JSONObject().put("url", "data:image/jpeg;base64," + b64)))
                            .put(new JSONObject().put("type", "text").put("text", text.isEmpty() ? "Bu rasmga qarab ber." : text));
                }
            }
            if (content == null) {
                if (m.pic || m.hadPic) text = "[rasm] " + text;
                content = text;
            }
            chars += text.length();
            rev.add(new JSONObject().put("role", m.mine ? "user" : "assistant").put("content", content));
        }
        // the conversation starts with a question
        while (!rev.isEmpty() && !"user".equals(rev.get(rev.size() - 1).optString("role"))) rev.remove(rev.size() - 1);
        JSONArray out = new JSONArray();
        String sys = Prompts.SYSTEM.replace("{date}", new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()));
        out.put(new JSONObject().put("role", "system").put("content", sys));
        for (int i = rev.size() - 1; i >= 0; i--) out.put(rev.get(i));
        return out;
    }

    // --- drawing -------------------------------------------------------------------------

    private static void redraw(String id) {
        for (AiChatActivity s : new ArrayList<>(SHOWN)) {
            if (!TextUtils.equals(s.chatId, id) || s.redrawPosted) continue;
            s.redrawPosted = true;
            AndroidUtilities.runOnUIThread(() -> {
                s.redrawPosted = false;
                s.rebuild(false);
            }, 50);
        }
    }

    private void rebuild(boolean jump) {
        if (list == null) return;
        Context context = list.getContext();
        AiStore.Chat c = chat();
        ArrayList<AiStore.Msg> msgs = c == null ? new ArrayList<>() : c.msgs;
        Writing w = WRITING.get(chatId);
        boolean atEnd = scrollView.getScrollY() + scrollView.getHeight() >= list.getHeight() - dp(80);
        // bubbles of messages that are gone are dropped; the rest are kept and updated
        int same = 0;
        while (same < msgs.size() && same < bubbleMsgs.size() && msgs.get(same) == bubbleMsgs.get(same)) same++;
        while (bubbles.size() > same) {
            list.removeView(bubbles.remove(bubbles.size() - 1));
            bubbleMsgs.remove(bubbleMsgs.size() - 1);
        }
        final boolean animateNew = !jump || same > 0;
        for (int i = 0; i < msgs.size(); i++) {
            AiStore.Msg m = msgs.get(i);
            View bubble;
            if (i < bubbles.size()) {
                bubble = bubbles.get(i);
            } else {
                bubble = makeBubble(context, m, animateNew && i >= same);
                list.addView(bubble);
                bubbles.add(bubble);
                bubbleMsgs.add(m);
            }
            bind(bubble, m, w != null && w.answer == m, i == msgs.size() - 1);
        }
        emptyView.setVisibility(msgs.isEmpty() ? View.VISIBLE : View.GONE);
        if (jump || atEnd) scrollToEnd(!jump);
    }

    private void scrollToEnd(boolean smooth) {
        if (scrollView == null) return;
        scrollView.post(() -> {
            int y = Math.max(0, list.getHeight() - scrollView.getHeight() + scrollView.getPaddingBottom());
            if (smooth) scrollView.smoothScrollTo(0, y);
            else scrollView.scrollTo(0, y);
        });
    }

    private View makeBubble(Context context, AiStore.Msg m, boolean animate) {
        LinearLayout b = new LinearLayout(context);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setPadding(dp(3), dp(3), dp(3), dp(3));
        GradientDrawable bg = new GradientDrawable();
        float r = dp(17), small = dp(6);
        bg.setCornerRadii(m.mine
                ? new float[]{r, r, r, r, small, small, r, r}
                : new float[]{r, r, r, r, r, r, small, small});
        bg.setColor(Theme.getColor(m.mine ? Theme.key_chat_outBubble : Theme.key_chat_inBubble));
        b.setBackground(bg);
        b.setElevation(dp(0.6f));

        ImageView pic = new ImageView(context);
        pic.setAdjustViewBounds(true);
        pic.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pic.setClipToOutline(true);
        pic.setOutlineProvider(rounded(dp(14)));
        pic.setVisibility(View.GONE);
        b.addView(pic, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));

        TextView tv = new TextView(context);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        tv.setLineSpacing(dp(1.5f), 1f);
        tv.setTextColor(Theme.getColor(m.mine ? Theme.key_chat_messageTextOut : Theme.key_chat_messageTextIn));
        tv.setLinkTextColor(Theme.getColor(m.mine ? Theme.key_chat_messageLinkOut : Theme.key_chat_messageLinkIn));
        tv.setPadding(dp(9), dp(4), dp(9), dp(5));
        tv.setMaxWidth((int) (Math.min(AndroidUtilities.displaySize.x, AndroidUtilities.displaySize.y) * 0.8f));
        b.addView(tv, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));

        ImageView dots = new ImageView(context);
        dots.setImageDrawable(new TypingDots(Theme.getColor(Theme.key_chat_inTimeText)));
        dots.setVisibility(View.GONE);
        b.addView(dots, LayoutHelper.createLinear(48, 28, Gravity.CENTER_VERTICAL, 4, 2, 4, 2));
        uz.addon.common.Press.apply(b, 0.97f);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = m.mine ? Gravity.RIGHT : Gravity.LEFT;
        lp.setMargins(dp(m.mine ? 56 : 8), dp(2), dp(m.mine ? 8 : 56), dp(2));
        b.setLayoutParams(lp);

        b.setOnLongClickListener(v -> {
            onBubbleMenu(v, m);
            return true;
        });
        b.setOnClickListener(v -> {
            AiStore.Chat c = chat();
            if (!m.mine && m.failed && c != null && !c.msgs.isEmpty() && c.msgs.get(c.msgs.size() - 1) == m) send(true);
        });
        if (animate) {
            b.setAlpha(0f);
            b.setTranslationY(dp(12));
            b.animate().alpha(1f).translationY(0).setDuration(220).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
        }
        return b;
    }

    private void bind(View bubble, AiStore.Msg m, boolean writingNow, boolean last) {
        LinearLayout b = (LinearLayout) bubble;
        ImageView pic = (ImageView) b.getChildAt(0);
        TextView tv = (TextView) b.getChildAt(1);
        Bitmap thumb = m.mine && m.pic ? thumbOf(m) : null;
        if (thumb != null) {
            if (pic.getTag() != thumb) {
                pic.setImageBitmap(thumb);
                pic.setTag(thumb);
            }
            pic.setVisibility(View.VISIBLE);
        } else {
            pic.setVisibility(View.GONE);
        }
        View dots = b.getChildAt(2);
        boolean waiting = writingNow && AiStore.isEmptyText(m.text);
        dots.setVisibility(waiting ? View.VISIBLE : View.GONE);
        CharSequence shownText;
        if (waiting) {
            shownText = "";
        } else if (m.failed) {
            shownText = m.text + (last ? "\nQayta urinish uchun bosing." : "");
        } else if (m.mine) {
            shownText = m.text.isEmpty() && m.hadPic ? "[rasm]" : m.text;
        } else {
            shownText = markdown(m.text);
        }
        if (!TextUtils.equals(tv.getText(), shownText)) tv.setText(shownText);
        tv.setVisibility(TextUtils.isEmpty(shownText) ? View.GONE : View.VISIBLE);
        tv.setAlpha(m.failed || (writingNow && AiStore.isEmptyText(m.text)) ? 0.6f : 1f);
    }

    private void onBubbleMenu(View v, AiStore.Msg m) {
        AiStore.Chat c = chat();
        boolean lastAnswer = !m.mine && c != null && !c.msgs.isEmpty() && c.msgs.get(c.msgs.size() - 1) == m && WRITING.get(chatId) == null;
        ItemOptions o = ItemOptions.makeOptions(this, v);
        if (!AiStore.isEmptyText(m.text) && !m.failed) {
            o.add(R.drawable.msg_copy, "Nusxa olish", () -> {
                if (AndroidUtilities.addToClipboard(m.text)) {
                    BulletinFactory.of(this).createSimpleBulletin(R.raw.copy, "Nusxa olindi").show();
                }
            });
        }
        if (lastAnswer) o.add(R.drawable.msg_retry, "Qayta yozish", () -> send(true));
        o.show();
    }

    /** The send button's "stop": a rounded square. */
    private static final class StopDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();

        void setColor(int c) {
            paint.setColor(c);
            invalidateSelf();
        }

        @Override
        public void draw(Canvas canvas) {
            float cx = getBounds().centerX(), cy = getBounds().centerY(), h = dp(7);
            r.set(cx - h, cy - h, cx + h, cy + h);
            canvas.drawRoundRect(r, dp(3), dp(3), paint);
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
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    // --- Markdown, the parts the answers use ---------------------------------------------------
    private static final Pattern BOLD = Pattern.compile("\\*\\*(.+?)\\*\\*|__(.+?)__");
    private static final Pattern CODE = Pattern.compile("`([^`\\n]+)`");
    private static final Pattern ITALIC = Pattern.compile("(?<![*\\w])\\*(?!\\s)([^*\\n]+?)\\*(?!\\w)");
    private static final Pattern HEADING = Pattern.compile("^#{1,6}\\s+(.*)$");

    static CharSequence markdown(String src) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        String[] lines = src.split("\n", -1);
        boolean inCode = false;
        for (int li = 0; li < lines.length; li++) {
            String line = lines[li];
            if (line.trim().startsWith("```")) {
                inCode = !inCode;
                continue;
            }
            int start = out.length();
            if (inCode) {
                out.append(line);
                out.setSpan(new TypefaceSpan("monospace"), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                out.setSpan(new BackgroundColorSpan(0x22808080), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                String l = line;
                boolean heading = false;
                Matcher h = HEADING.matcher(l);
                if (h.matches()) {
                    l = h.group(1);
                    heading = true;
                } else if (l.matches("^\\s*([-*_]\\s*){3,}$")) {
                    l = "———";
                } else if (l.matches("^\\s*[-*+]\\s+.*")) {
                    l = l.replaceFirst("^(\\s*)[-*+]\\s+", "$1• ");
                } else if (l.matches("^\\s*\\|?\\s*:?-{2,}.*")) {
                    continue; // a table's |---|---| line
                } else if (l.trim().startsWith("|")) {
                    l = l.trim().replaceAll("^\\||\\|$", "").replaceAll("\\s*\\|\\s*", "  ·  ").trim();
                }
                appendInline(out, l);
                if (heading) {
                    out.setSpan(new StyleSpan(Typeface.BOLD), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    out.setSpan(new RelativeSizeSpan(1.1f), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                }
            }
            if (li < lines.length - 1) out.append('\n');
        }
        return out;
    }

    private static void appendInline(SpannableStringBuilder out, String text) {
        // code first (nothing inside it is formatting), then bold, then italic
        int pos = 0;
        Matcher m = CODE.matcher(text);
        while (m.find()) {
            appendEmphasis(out, text.substring(pos, m.start()));
            int s = out.length();
            out.append(m.group(1));
            out.setSpan(new TypefaceSpan("monospace"), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            out.setSpan(new BackgroundColorSpan(0x22808080), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            pos = m.end();
        }
        appendEmphasis(out, text.substring(pos));
    }

    private static void appendEmphasis(SpannableStringBuilder out, String text) {
        int pos = 0;
        Matcher m = BOLD.matcher(text);
        while (m.find()) {
            appendItalic(out, text.substring(pos, m.start()));
            int s = out.length();
            appendItalic(out, m.group(1) != null ? m.group(1) : m.group(2));
            out.setSpan(new StyleSpan(Typeface.BOLD), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            pos = m.end();
        }
        appendItalic(out, text.substring(pos));
    }

    private static void appendItalic(SpannableStringBuilder out, String text) {
        int pos = 0;
        Matcher m = ITALIC.matcher(text);
        while (m.find()) {
            out.append(text, pos, m.start());
            int s = out.length();
            out.append(m.group(1));
            out.setSpan(new StyleSpan(Typeface.ITALIC), s, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            pos = m.end();
        }
        out.append(text.substring(pos));
    }
}
