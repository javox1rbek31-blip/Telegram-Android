package uz.addon.vault;

import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.io.File;
import java.util.ArrayList;

import uz.addon.common.Press;

/** Full screen picker over the app's gallery, used by the chat's attach menu and by mini apps. */
public class VaultPicker extends Dialog {

    private final Utilities.Callback<ArrayList<File>> done;
    private VaultGrid grid;
    private TextView pick;
    private boolean answered;

    public VaultPicker(Context context, Utilities.Callback<ArrayList<File>> done) {
        super(context, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen);
        this.done = done;
    }

    public static void open(Context context, Utilities.Callback<ArrayList<File>> done) {
        new VaultPicker(context, done).show();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        int bg = Theme.getColor(Theme.key_windowBackgroundWhite);
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(bg));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
        Context c = getContext();
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);

        FrameLayout top = new FrameLayout(c);
        TextView cancel = new TextView(c);
        cancel.setText("Bekor");
        cancel.setTextSize(16);
        cancel.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText));
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(AndroidUtilities.dp(16), 0, AndroidUtilities.dp(16), 0);
        cancel.setOnClickListener(v -> finish(null));
        top.addView(cancel, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, Gravity.LEFT));

        TextView title = new TextView(c);
        title.setText("Ilova galereyasi");
        title.setTextSize(17);
        title.setTypeface(AndroidUtilities.bold());
        title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        top.addView(title, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));

        pick = new TextView(c);
        pick.setTextSize(15);
        pick.setTypeface(AndroidUtilities.bold());
        pick.setTextColor(0xffffffff);
        pick.setGravity(Gravity.CENTER);
        pick.setPadding(AndroidUtilities.dp(14), 0, AndroidUtilities.dp(14), 0);
        GradientDrawable pb = new GradientDrawable();
        pb.setCornerRadius(AndroidUtilities.dp(16));
        pb.setColor(Theme.getColor(Theme.key_featuredStickers_addButton));
        pick.setBackground(pb);
        pick.setOnClickListener(v -> {
            ArrayList<File> s = grid.getSelected();
            if (!s.isEmpty()) finish(s);
        });
        Press.apply(pick, 0.95f);
        top.addView(pick, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 34, Gravity.RIGHT | Gravity.CENTER_VERTICAL, 0, 0, 12, 0));
        root.addView(top, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 56, 0, AndroidUtilities.statusBarHeight / AndroidUtilities.density, 0, 0));

        grid = new VaultGrid(c, true, new VaultGrid.Listener() {
            @Override
            public void onOpen(File f) {
            }

            @Override
            public void onSelection(int count) {
                updatePick(count);
            }
        });
        root.addView(grid, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));
        setContentView(root);
        setOnCancelListener(d -> finish(null));
        updatePick(0);
    }

    private void updatePick(int count) {
        if (pick == null) return;
        pick.setText(count > 0 ? "Tanlash (" + count + ")" : "Tanlash");
        pick.setAlpha(count > 0 ? 1f : 0.5f);
        pick.setEnabled(count > 0);
    }

    private void finish(ArrayList<File> files) {
        if (answered) return;
        answered = true;
        try {
            dismiss();
        } catch (Exception ignore) {
        }
        if (done != null) done.run(files);
    }
}
