package uz.addon.hidden;

import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLObject;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.UserCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;

/** The chats hidden from the main list: tap opens one, a long press brings it back. */
public class HiddenListActivity extends BaseFragment {

    private LinearLayout list;

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle("Yashirin chatlar");
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) finishFragment();
            }
        });
        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        ScrollView scroll = new ScrollView(context);
        root.addView(scroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ScrollView.LayoutParams(-1, -2));
        fragmentView = root;
        return root;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (Hidden.decoy) {
            finishFragment();
            return;
        }
        build();
    }

    private void build() {
        Context context = getContext();
        if (list == null || context == null) return;
        list.removeAllViews();
        ArrayList<Long> ids = Hidden.list(currentAccount);
        MessagesController mc = getMessagesController();
        LinearLayout block = new LinearLayout(context);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        for (int i = 0; i < ids.size(); i++) {
            long did = ids.get(i);
            TLObject obj = did > 0 ? mc.getUser(did) : mc.getChat(-did);
            UserCell cell = new UserCell(context, 12, 0, false);
            cell.setBackground(Theme.getSelectorDrawable(false));
            cell.setData(obj, Hidden.title(currentAccount, did), null, 0, i < ids.size() - 1);
            cell.setOnClickListener(v -> {
                Bundle args = new Bundle();
                if (did > 0) args.putLong("user_id", did);
                else args.putLong("chat_id", -did);
                presentFragment(new ChatActivity(args));
            });
            cell.setOnLongClickListener(v -> {
                AlertDialog.Builder b = new AlertDialog.Builder(context);
                b.setTitle("Chatni ko‘rsatish");
                b.setMessage("«" + Hidden.title(currentAccount, did) + "» yana chatlar ro‘yxatida ko‘rinadi.");
                b.setPositiveButton("Ko‘rsatish", (d, w) -> {
                    Hidden.unhide(currentAccount, did);
                    build();
                });
                b.setNegativeButton("Bekor", null);
                showDialog(b.create());
                return true;
            });
            block.addView(cell);
        }
        if (!ids.isEmpty()) list.addView(block, new LinearLayout.LayoutParams(-1, -2));
        TextInfoPrivacyCell foot = new TextInfoPrivacyCell(context);
        foot.setText(ids.isEmpty()
                ? "Hozircha yashirin chat yo‘q. Chatlar ro‘yxatida chatni bosib turing, ⋮ menyusidan «Yashirish»ni tanlang."
                : "Chatni ochish uchun bosing. Ro‘yxatga qaytarish uchun bosib turing.");
        list.addView(foot);
    }
}
