package uz.addon.vault;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FlagSecureReason;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.DialogsActivity;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The app's own gallery: look through, send to a chat, select and delete, or clear everything. */
public class VaultActivity extends BaseFragment {

    private static final int ID_SEND = 1, ID_DELETE = 2, ID_MORE = 3, ID_SELECT_ALL = 4, ID_CLEAR = 5;

    private VaultGrid grid;
    private ActionBarMenuItem sendItem, deleteItem, moreItem;
    private FlagSecureReason secure;
    private int selectedCount;

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    if (selectedCount > 0) grid.clearSelection();
                    else finishFragment();
                } else if (id == ID_SEND) {
                    pickChat(grid.getSelected());
                } else if (id == ID_DELETE) {
                    askDelete(grid.getSelected());
                } else if (id == ID_SELECT_ALL) {
                    grid.selectAll();
                } else if (id == ID_CLEAR) {
                    askDelete(new ArrayList<>(grid.getFiles()));
                }
            }
        });
        ActionBarMenu menu = actionBar.createMenu();
        sendItem = menu.addItem(ID_SEND, R.drawable.msg_send);
        deleteItem = menu.addItem(ID_DELETE, R.drawable.msg_delete);
        moreItem = menu.addItem(ID_MORE, R.drawable.ic_ab_other);
        moreItem.addSubItem(ID_SELECT_ALL, R.drawable.msg_select, "Hammasini tanlash");
        moreItem.addSubItem(ID_CLEAR, R.drawable.msg_delete, "Hammasini o‘chirish");

        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        grid = new VaultGrid(context, false, new VaultGrid.Listener() {
            @Override
            public void onOpen(File f) {
                if (getParentActivity() == null) return;
                showDialog(new VaultViewer(getParentActivity(), f, new VaultViewer.Actions() {
                    @Override
                    public void send(File file) {
                        pickChat(Collections.singletonList(file));
                    }

                    @Override
                    public void delete(File file) {
                        askDelete(Collections.singletonList(file));
                    }
                }));
            }

            @Override
            public void onSelection(int count) {
                selectedCount = count;
                updateBar();
            }
        });
        root.addView(grid, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        fragmentView = root;
        updateBar();
        if (getParentActivity() != null) secure = new FlagSecureReason(getParentActivity().getWindow(), () -> true);
        return root;
    }

    private void updateBar() {
        if (actionBar == null) return;
        boolean selecting = selectedCount > 0;
        actionBar.setTitle(selecting ? selectedCount + " ta tanlandi" : "Ilova galereyasi");
        if (!selecting && grid != null) {
            long size = 0;
            for (File f : grid.getFiles()) size += f.length();
            actionBar.setSubtitle(grid.getFiles().isEmpty() ? null : grid.getFiles().size() + " ta · " + AndroidUtilities.formatFileSize(size));
        } else {
            actionBar.setSubtitle(null);
        }
        if (sendItem != null) sendItem.setVisibility(selecting ? View.VISIBLE : View.GONE);
        if (deleteItem != null) deleteItem.setVisibility(selecting ? View.VISIBLE : View.GONE);
        if (moreItem != null) moreItem.setVisibility(!selecting && grid != null && !grid.getFiles().isEmpty() ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (grid != null) grid.reload();
        if (secure != null) secure.attach();
    }

    @Override
    public void onPause() {
        super.onPause();
        if (secure != null) secure.detach();
    }

    @Override
    public void onFragmentDestroy() {
        if (secure != null) secure.detach();
        super.onFragmentDestroy();
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (selectedCount > 0) {
            if (invoked) grid.clearSelection();
            return false;
        }
        return super.onBackPressed(invoked);
    }

    private void pickChat(List<File> files) {
        if (files.isEmpty()) return;
        Bundle args = new Bundle();
        args.putBoolean("onlySelect", true);
        args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_FORWARD);
        args.putBoolean("canSelectTopics", true);
        DialogsActivity fragment = new DialogsActivity(args);
        fragment.setDelegate((f, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
            for (MessagesStorage.TopicKey key : dids) Vault.send(currentAccount, key.dialogId, files);
            f.finishFragment();
            if (grid != null) grid.clearSelection();
            BulletinFactory.of(this).createSimpleBulletin(R.drawable.msg_send, files.size() == 1 ? "Yuborildi" : files.size() + " ta fayl yuborildi").show();
            return true;
        });
        presentFragment(fragment);
    }

    private void askDelete(List<File> files) {
        if (files.isEmpty() || getParentActivity() == null) return;
        AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity());
        b.setTitle(files.size() == 1 ? "Faylni o‘chirish" : files.size() + " ta faylni o‘chirish");
        b.setMessage("Ular telefondan butunlay o‘chadi, qaytarib bo‘lmaydi.");
        b.setPositiveButton("O‘chirish", (d, w) -> {
            ArrayList<File> copy = new ArrayList<>(files);
            Utilities.globalQueue.postRunnable(() -> {
                for (File f : copy) {
                    Thumbs.forget(f);
                    f.delete();
                }
                AndroidUtilities.runOnUIThread(() -> {
                    if (grid == null) return;
                    grid.clearSelection();
                    grid.reload();
                    BulletinFactory.of(this).createSimpleBulletin(R.drawable.msg_delete, "O‘chirildi").show();
                });
            });
        });
        b.setNegativeButton("Bekor", null);
        AlertDialog dlg = b.create();
        showDialog(dlg);
        View pos = dlg.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
        if (pos instanceof android.widget.TextView) ((android.widget.TextView) pos).setTextColor(Theme.getColor(Theme.key_text_RedBold));
    }
}
