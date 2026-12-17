package uz.addon.vault;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/** The gallery's grid: square tiles, long press to select, a tap opens or (when picking) selects. */
public class VaultGrid extends FrameLayout {

    public interface Listener {
        void onOpen(File f);

        void onSelection(int count);
    }

    private final boolean pickMode;
    private final Listener listener;
    private final RecyclerListView list;
    private final GridLayoutManager layout;
    private final TextView empty;
    private final ArrayList<File> files = new ArrayList<>();
    private final LinkedHashSet<File> selected = new LinkedHashSet<>();

    public VaultGrid(Context context, boolean pickMode, Listener listener) {
        super(context);
        this.pickMode = pickMode;
        this.listener = listener;

        list = new RecyclerListView(context);
        layout = new GridLayoutManager(context, 3);
        list.setLayoutManager(layout);
        list.setPadding(AndroidUtilities.dp(2), AndroidUtilities.dp(2), AndroidUtilities.dp(2), AndroidUtilities.dp(2));
        list.setClipToPadding(false);
        list.setVerticalScrollBarEnabled(false);
        list.setItemAnimator(null);
        list.setAdapter(new Adapter());
        list.setOnItemClickListener((view, position) -> {
            if (position < 0 || position >= files.size()) return;
            File f = files.get(position);
            if (pickMode || !selected.isEmpty()) toggle(f, view);
            else if (this.listener != null) this.listener.onOpen(f);
        });
        list.setOnItemLongClickListener((view, position) -> {
            if (position < 0 || position >= files.size()) return false;
            toggle(files.get(position), view);
            return true;
        });
        addView(list, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        empty = new TextView(context);
        empty.setGravity(Gravity.CENTER);
        empty.setTextSize(15);
        empty.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        empty.setPadding(AndroidUtilities.dp(32), 0, AndroidUtilities.dp(32), 0);
        empty.setText("Hozircha bo‘sh.\nSaqlagan rasm, video va fayllaringiz shu yerda turadi.");
        addView(empty, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        reload();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int cols = Math.max(3, Math.round(w / (float) AndroidUtilities.dp(130)));
        if (layout.getSpanCount() != cols) layout.setSpanCount(cols);
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    @SuppressLint("NotifyDataSetChanged")
    public void reload() {
        files.clear();
        files.addAll(Vault.list(getContext()));
        selected.retainAll(files);
        empty.setVisibility(files.isEmpty() ? VISIBLE : GONE);
        if (list.getAdapter() != null) list.getAdapter().notifyDataSetChanged();
        if (listener != null) listener.onSelection(selected.size());
    }

    public List<File> getFiles() {
        return files;
    }

    public ArrayList<File> getSelected() {
        return new ArrayList<>(selected);
    }

    @SuppressLint("NotifyDataSetChanged")
    public void clearSelection() {
        selected.clear();
        if (list.getAdapter() != null) list.getAdapter().notifyDataSetChanged();
        if (listener != null) listener.onSelection(0);
    }

    @SuppressLint("NotifyDataSetChanged")
    public void selectAll() {
        selected.addAll(files);
        if (list.getAdapter() != null) list.getAdapter().notifyDataSetChanged();
        if (listener != null) listener.onSelection(selected.size());
    }

    private void toggle(File f, View view) {
        if (!selected.remove(f)) selected.add(f);
        boolean selecting = !selected.isEmpty();
        if (view instanceof Tile) ((Tile) view).setChecked(selected.contains(f), true);
        // the circles show on every tile while selecting
        for (int i = 0; i < list.getChildCount(); i++) {
            View c = list.getChildAt(i);
            if (c instanceof Tile) ((Tile) c).setSelecting(pickMode || selecting);
        }
        if (listener != null) listener.onSelection(selected.size());
    }

    private class Adapter extends RecyclerListView.SelectionAdapter {
        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return true;
        }

        @Override
        public int getItemCount() {
            return files.size();
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            return new RecyclerListView.Holder(new Tile(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            Tile t = (Tile) holder.itemView;
            File f = files.get(position);
            t.bind(f);
            t.setSelecting(pickMode || !selected.isEmpty());
            t.setChecked(selected.contains(f), false);
        }
    }

    /** One square: the picture (or a file's name), a play mark on videos, and the check circle. */
    private static class Tile extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Path check = new Path();
        private final Path play = new Path();
        private final Path clip = new Path();
        private final Rect src = new Rect();
        private final RectF dst = new RectF();
        private File file;
        private boolean checked, selecting;
        private float checkProgress;
        private ValueAnimator anim;

        Tile(Context c) {
            super(c);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(AndroidUtilities.dp(1.5f));
            stroke.setColor(0xffffffff);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            text.setTextSize(AndroidUtilities.dp(12));
            text.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        }

        void bind(File f) {
            file = f;
            invalidate();
        }

        void setSelecting(boolean s) {
            if (selecting != s) {
                selecting = s;
                invalidate();
            }
        }

        void setChecked(boolean c, boolean animated) {
            if (checked == c && (animated || checkProgress == (c ? 1f : 0f))) return;
            checked = c;
            if (anim != null) anim.cancel();
            if (!animated) {
                checkProgress = c ? 1f : 0f;
                invalidate();
                return;
            }
            anim = ValueAnimator.ofFloat(checkProgress, c ? 1f : 0f);
            anim.setDuration(220);
            anim.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            anim.addUpdateListener(a -> {
                checkProgress = (float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int w = MeasureSpec.getSize(widthMeasureSpec);
            setMeasuredDimension(w, w);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (file == null) return;
            int w = getWidth(), h = getHeight(), gap = AndroidUtilities.dp(2);
            float scale = 1f - 0.1f * checkProgress;
            canvas.save();
            canvas.scale(scale, scale, w / 2f, h / 2f);
            dst.set(gap, gap, w - gap, h - gap);
            float r = AndroidUtilities.dp(6);
            fill.setColor(Theme.getColor(Theme.key_windowBackgroundGray));
            canvas.drawRoundRect(dst, r, r, fill);

            boolean media = Vault.isImage(file) || Vault.isVideo(file);
            Bitmap b = media ? Thumbs.get(file) : null;
            if (b != null && !b.isRecycled()) {
                int bw = b.getWidth(), bh = b.getHeight();
                float s = Math.max(dst.width() / bw, dst.height() / bh);
                int cw = (int) (dst.width() / s), ch = (int) (dst.height() / s);
                src.set((bw - cw) / 2, (bh - ch) / 2, (bw + cw) / 2, (bh + ch) / 2);
                canvas.save();
                clip.reset();
                clip.addRoundRect(dst, r, r, Path.Direction.CW);
                canvas.clipPath(clip);
                canvas.drawBitmap(b, src, dst, paint);
                canvas.restore();
            } else if (media) {
                Thumbs.load(file, Math.max(w, AndroidUtilities.dp(100)), this::invalidate);
            } else {
                drawFile(canvas);
            }

            if (Vault.isVideo(file)) {
                float cx = dst.left + AndroidUtilities.dp(16), cy = dst.bottom - AndroidUtilities.dp(16);
                fill.setColor(0x80000000);
                canvas.drawCircle(cx, cy, AndroidUtilities.dp(11), fill);
                play.reset();
                play.moveTo(cx - AndroidUtilities.dp(3), cy - AndroidUtilities.dp(5));
                play.lineTo(cx + AndroidUtilities.dp(5), cy);
                play.lineTo(cx - AndroidUtilities.dp(3), cy + AndroidUtilities.dp(5));
                play.close();
                fill.setColor(0xffffffff);
                canvas.drawPath(play, fill);
            }
            canvas.restore();

            if (selecting || checkProgress > 0) {
                float cx = w - AndroidUtilities.dp(16), cy = AndroidUtilities.dp(16), rad = AndroidUtilities.dp(10);
                fill.setColor(0x33000000);
                canvas.drawCircle(cx, cy, rad, fill);
                stroke.setStrokeWidth(AndroidUtilities.dp(1.5f));
                canvas.drawCircle(cx, cy, rad, stroke);
                if (checkProgress > 0) {
                    fill.setColor(Theme.getColor(Theme.key_featuredStickers_addButton));
                    canvas.drawCircle(cx, cy, rad * checkProgress, fill);
                    check.reset();
                    check.moveTo(cx - AndroidUtilities.dp(4.5f), cy);
                    check.lineTo(cx - AndroidUtilities.dp(1.5f), cy + AndroidUtilities.dp(3));
                    check.lineTo(cx + AndroidUtilities.dp(4.5f), cy - AndroidUtilities.dp(3.5f));
                    stroke.setStrokeWidth(AndroidUtilities.dp(2));
                    stroke.setAlpha((int) (255 * checkProgress));
                    canvas.drawPath(check, stroke);
                    stroke.setAlpha(255);
                }
            }
        }

        private void drawFile(Canvas canvas) {
            String name = file.getName();
            int dot = name.lastIndexOf('.');
            String ext = dot >= 0 && dot < name.length() - 1 ? name.substring(dot + 1).toUpperCase() : "FAYL";
            if (ext.length() > 4) ext = ext.substring(0, 4);
            float cx = dst.centerX(), top = dst.top + dst.height() * 0.22f, iw = AndroidUtilities.dp(34), ih = AndroidUtilities.dp(40);
            RectF icon = new RectF(cx - iw / 2, top, cx + iw / 2, top + ih);
            fill.setColor(Theme.getColor(Theme.key_featuredStickers_addButton));
            canvas.drawRoundRect(icon, AndroidUtilities.dp(6), AndroidUtilities.dp(6), fill);
            text.setColor(0xffffffff);
            text.setTypeface(AndroidUtilities.bold());
            text.setTextSize(AndroidUtilities.dp(10));
            float tw = text.measureText(ext);
            canvas.drawText(ext, cx - tw / 2, icon.centerY() + AndroidUtilities.dp(4), text);
            text.setTypeface(null);
            text.setTextSize(AndroidUtilities.dp(11));
            text.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            CharSequence shown = TextUtils.ellipsize(name, text, dst.width() - AndroidUtilities.dp(12), TextUtils.TruncateAt.MIDDLE);
            float nw = text.measureText(shown, 0, shown.length());
            canvas.drawText(shown, 0, shown.length(), cx - nw / 2, icon.bottom + AndroidUtilities.dp(18), text);
        }
    }
}
