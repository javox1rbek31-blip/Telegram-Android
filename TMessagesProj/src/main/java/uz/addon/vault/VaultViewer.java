package uz.addon.vault;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.TextView;
import android.widget.VideoView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.Components.LayoutHelper;

import java.io.File;

/** One file full screen, inside the app: a photo, a playing video, or a file's name and size. */
public class VaultViewer extends Dialog {

    public interface Actions {
        void send(File f);

        void delete(File f);
    }

    private final File file;
    private final Actions actions;
    private VideoView video;

    public VaultViewer(Context context, File file, Actions actions) {
        super(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        this.file = file;
        this.actions = actions;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.addFlags(WindowManager.LayoutParams.FLAG_SECURE); // no screenshots of the private gallery
        }
        Context c = getContext();
        FrameLayout root = new FrameLayout(c);
        root.setBackgroundColor(Color.BLACK);

        if (Vault.isVideo(file)) {
            video = new VideoView(c);
            MediaController mc = new MediaController(c);
            mc.setAnchorView(video);
            video.setMediaController(mc);
            video.setVideoPath(file.getAbsolutePath());
            video.setOnPreparedListener(mp -> video.start());
            root.addView(video, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));
        } else if (Vault.isImage(file)) {
            ImageView image = new ImageView(c);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            Bitmap small = Thumbs.get(file);
            if (small != null) image.setImageBitmap(small);
            int target = Math.max(AndroidUtilities.displaySize.x, AndroidUtilities.displaySize.y);
            Utilities.globalQueue.postRunnable(() -> {
                Bitmap b = Thumbs.decode(file, target);
                if (b != null) AndroidUtilities.runOnUIThread(() -> image.setImageBitmap(b));
            });
            root.addView(image, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        } else {
            TextView t = new TextView(c);
            t.setTextColor(Color.WHITE);
            t.setTextSize(16);
            t.setGravity(Gravity.CENTER);
            t.setPadding(AndroidUtilities.dp(32), 0, AndroidUtilities.dp(32), 0);
            t.setText(file.getName() + "\n\n" + AndroidUtilities.formatFileSize(file.length()));
            root.addView(t, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));
        }

        ImageView close = new ImageView(c);
        close.setImageResource(R.drawable.ic_close_white);
        close.setScaleType(ImageView.ScaleType.CENTER);
        close.setBackground(round(0x66000000));
        close.setOnClickListener(v -> dismiss());
        root.addView(close, LayoutHelper.createFrame(40, 40, Gravity.TOP | Gravity.LEFT, 12, 28, 0, 0));

        TextView name = new TextView(c);
        name.setTextColor(0xccffffff);
        name.setTextSize(13);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        name.setText(file.getName());
        root.addView(name, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP | Gravity.LEFT, 64, 38, 16, 0));

        if (actions != null) {
            LinearLayout bar = new LinearLayout(c);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setGravity(Gravity.CENTER);
            bar.addView(button(c, "Yuborish", 0xff3390ec, v -> {
                dismiss();
                actions.send(file);
            }), LayoutHelper.createLinear(0, 44, 1f, 0, 0, 6, 0));
            bar.addView(button(c, "O‘chirish", 0xffe05356, v -> {
                dismiss();
                actions.delete(file);
            }), LayoutHelper.createLinear(0, 44, 1f, 6, 0, 0, 0));
            root.addView(bar, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM, 16, 0, 16, 28));
        }
        setContentView(root);
    }

    private static GradientDrawable round(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    private static TextView button(Context c, String text, int color, View.OnClickListener l) {
        TextView b = new TextView(c);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(15);
        b.setTypeface(AndroidUtilities.bold());
        b.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(12));
        bg.setColor(color);
        b.setBackground(bg);
        b.setOnClickListener(l);
        uz.addon.common.Press.apply(b, 0.95f);
        return b;
    }

    @Override
    public void dismiss() {
        if (video != null) {
            try {
                video.stopPlayback();
            } catch (Exception ignored) {
            }
        }
        super.dismiss();
    }
}
