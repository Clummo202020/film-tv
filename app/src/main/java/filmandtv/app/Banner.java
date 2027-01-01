package filmandtv.app;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * One row, as the picture of the title it is on, which fades out to the left under the details, with a strip of small
 * pictures along the bottom. It has the whole screen, or a little less when the strip of tiles is to go under it.
 * Sizes are those of a 1920 x 1080 screen.
 */
final class Banner extends FrameLayout {
    static final int HIGH = 1080, SHORT = 870;
    private static final int LEFT = 50;
    private int tall = 1080, wide = 1920, across = 440, low = 248, step = 470;  // the picture, the small pictures, and from one to the next
    private boolean small;
    private final Activity activity;
    private final float scale;
    private final Art art;
    private final FrameLayout words, strip;
    private final TextView title, heading, details, plot, name;
    private final ImageView logo;
    private final Map<Integer, Tile> tiles = new HashMap<>();
    private final Runnable load = this::picture;
    private Library.Row row;
    private Item shown;
    private String asked = "";  // the address of the picture behind it, or of the one on its way
    private int first;
    private boolean asleep;

    Banner(Activity activity) {
        super(activity);
        this.activity = activity;
        scale = activity.getResources().getDisplayMetrics().widthPixels / 1920f;
        setClipChildren(false);
        art = new Art();
        addView(art, new LayoutParams(-1, -1));
        words = new FrameLayout(activity);
        addView(words, new LayoutParams(-1, -1));
        logo = new ImageView(activity);
        logo.setScaleType(ImageView.ScaleType.MATRIX);
        title = text(56, Look.WHITE, R.font.inter_bold);
        title.setGravity(Gravity.BOTTOM);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        heading = text(30, Look.WHITE, R.font.inter_semibold);
        heading.setSingleLine();
        heading.setEllipsize(TextUtils.TruncateAt.END);
        details = text(25, Look.GREY, R.font.inter);
        details.setSingleLine();
        details.setEllipsize(TextUtils.TruncateAt.END);
        plot = text(26, Look.WHITE, R.font.inter);
        plot.setEllipsize(TextUtils.TruncateAt.END);
        plot.setLineSpacing(0, 1.08f);
        name = text(40, Look.WHITE, R.font.inter_bold);
        strip = new FrameLayout(activity);
        strip.setClipChildren(false);
        arrange(false);
    }

    /** Puts everything in its place, for the whole screen or for when the tiles go under it. */
    private void arrange(boolean small) {
        this.small = small;
        tall = small ? 840 : 1080;
        wide = small ? 1494 : 1920;
        across = small ? 384 : 440;
        low = small ? 216 : 248;
        step = small ? 412 : 470;
        int top = small ? 46 : 196;
        words.removeAllViews();
        removeView(name);
        removeView(strip);
        place(words, logo, LEFT, top, 640, 180);
        place(words, title, LEFT, top, 1000, 180);
        place(words, heading, LEFT, top + 200, 1000, 44);
        place(words, details, LEFT, top + 247, 1060, 38);
        place(words, plot, LEFT, top + 297, 880, 156);
        plot.setMaxLines(4);
        place(this, name, LEFT, small ? 538 : 700, 1200, 54);
        place(this, strip, LEFT, small ? 606 : 776, 1870, low + 14);
        art.shape();
    }

    private int px(float size) { return Math.round(size * scale); }

    private TextView text(int size, int colour, int font) {
        TextView view = new TextView(activity);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * scale);
        view.setTextColor(colour);
        view.setTypeface(activity.getResources().getFont(font), Typeface.NORMAL);
        view.setIncludeFontPadding(false);
        view.setShadowLayer(px(6), 0, px(2), 0xA0000000);
        return view;
    }

    private void place(FrameLayout parent, View view, int x, int y, int width, int height) {
        LayoutParams spot = new LayoutParams(px(width), px(height));
        spot.leftMargin = px(x);
        spot.topMargin = px(y);
        parent.addView(view, spot);
    }

    /** Dimmed while the strip below it is in use. */
    void sleep(boolean now) { asleep = now; animate().alpha(now ? 0.45f : 1).setDuration(250); }

    /** Shows a row, at one of its titles. Small is for when the tiles are to go under it. */
    void show(Library.Row row, int at, boolean small, boolean moving) {
        boolean fresh = this.row != row || small != this.small, other = this.row == null || small != this.small || !this.row.name.equals(row.name);  // the same row is read again after a scan
        if (small != this.small) { clear(); arrange(small); }
        this.row = row;
        name.setText(row.name);
        if (other) first = Math.max(0, at - 1);
        if (fresh) clear();
        tiles(at, moving && !fresh);
        Item item = row.items.get(at);
        if (item == shown && !fresh) return;
        shown = item;
        title.setText(item.title);
        heading.setText(item.heading);
        details.setText(item.details);
        plot.setText(item.plot);
        logo(item);
        removeCallbacks(load);
        if (other) { art.empty(); picture(); } else if (!item.fanart.equals(asked) || !art.ready()) postDelayed(load, 150);  // not for each one passed on the way
    }

    // ---- the strip

    private void clear() {
        for (Tile tile : tiles.values()) tile.end();
        tiles.clear();
        strip.removeAllViews();
    }

    /** The frame moves along the strip, and the strip only when it gets near an end. */
    private void tiles(int at, boolean moving) {
        int size = row.items.size(), was = first;
        if (at > first + 3) first = at - 3;
        if (at < first + 1) first = Math.max(0, at - 1);
        first = Math.max(0, Math.min(first, size - 4));
        for (Iterator<Map.Entry<Integer, Tile>> all = tiles.entrySet().iterator(); all.hasNext(); ) {
            Map.Entry<Integer, Tile> tile = all.next();
            if (tile.getKey() >= first - 2 && tile.getKey() <= first + 7) continue;
            tile.getValue().end();
            strip.removeView(tile.getValue());
            all.remove();
        }
        for (int n = Math.max(0, first - 2); n <= first + 7 && n < size; n++) {
            Tile tile = tiles.get(n);
            if (tile == null) {
                tile = new Tile(row.items.get(n));
                LayoutParams spot = new LayoutParams(px(across), px(low));
                spot.leftMargin = px(n * step);
                strip.addView(tile, spot);
                tiles.put(n, tile);
            }
            tile.choose(n == at && !asleep);
        }
        float to = -px(first * step);
        if (moving && Math.abs(first - was) <= 2) strip.animate().translationX(to).setDuration(180);
        else { strip.animate().cancel(); strip.setTranslationX(to); }
    }

    private final class Tile extends FrameLayout {
        private final ImageView picture = new ImageView(activity), mark = new ImageView(activity);
        private final TextView words;
        private final Item item;

        Tile(Item item) {
            super(activity);
            this.item = item;
            int curve = px(12);
            setBackgroundColor(0xFF1B1B20);
            setClipToOutline(true);
            setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View view, Outline outline) { outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), curve); }
            });
            picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
            addView(picture, new LayoutParams(-1, -1));
            View shade = new View(activity);
            shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[] {0xD0000000, 0x50000000, 0x00000000}));
            addView(shade, new LayoutParams(-1, -1));
            mark.setScaleType(ImageView.ScaleType.FIT_START);
            words = text(25, Look.WHITE, R.font.inter_semibold);
            words.setText(item.caption.isEmpty() ? item.title : item.caption);
            words.setGravity(Gravity.BOTTOM);
            words.setMaxLines(2);
            words.setEllipsize(TextUtils.TruncateAt.END);
            place(this, words, 18, low - 102, across - 36, 86);
            place(this, mark, 18, low - 96, 224, 80);
            if (item.percent > 0) {
                View all = new View(activity), done = new View(activity);
                all.setBackgroundColor(0x60FFFFFF);
                done.setBackgroundColor(Look.RED);
                place(this, all, 0, low - 6, across, 6);
                place(this, done, 0, low - 6, Math.max(4, across * item.percent / 100), 6);
            }
            Look.ask(activity, !item.tile.isEmpty() ? item.tile : !item.card.isEmpty() ? item.card : item.fanart.replace("/w1280/", "/w780/")).override(px(across), px(low)).into(picture);
            if (!item.logo.isEmpty() && item.tile.isEmpty()) {
                words.setVisibility(INVISIBLE);
                Glide.with(activity).load(item.logo).into(new com.bumptech.glide.request.target.DrawableImageViewTarget(mark) {
                    @Override public void onResourceReady(Drawable logo, Transition<? super Drawable> how) {
                        super.onResourceReady(logo, how);
                        mark.setScaleType(ImageView.ScaleType.MATRIX);
                        mark.setImageMatrix(fit(logo, 224, 80, 72));
                    }
                    @Override public void onLoadFailed(Drawable none) { super.onLoadFailed(none); words.setVisibility(VISIBLE); }
                });
            }
        }

        void choose(boolean now) {
            GradientDrawable frame = null;
            if (now) { frame = new GradientDrawable(); frame.setCornerRadius(px(12)); frame.setStroke(px(5), Look.RED); }
            setForeground(frame);
            setAlpha(now ? 1f : 0.72f);
        }

        void end() { if (!activity.isDestroyed()) { Glide.with(activity).clear(picture); Glide.with(activity).clear(mark); } }
    }

    // ---- the logo and the picture

    /** At the bottom left of a space, as large as fits. */
    private Matrix fit(Drawable picture, int width, int height, int most) {
        float w = Math.max(1, picture.getIntrinsicWidth()), h = Math.max(1, picture.getIntrinsicHeight()), size = Math.min(px(width) / w, px(most) / h);
        Matrix matrix = new Matrix();
        matrix.setScale(size, size);
        matrix.postTranslate(0, px(height) - h * size);
        return matrix;
    }

    private void logo(Item item) {
        int plain = item.logo.isEmpty() ? VISIBLE : INVISIBLE;
        title.setVisibility(plain);
        logo.setImageDrawable(null);
        if (item.logo.isEmpty()) return;
        Glide.with(activity).load(item.logo).into(new CustomTarget<Drawable>(px(640), px(180)) {
            @Override public void onResourceReady(Drawable picture, Transition<? super Drawable> how) {
                if (shown != item) return;
                logo.setImageMatrix(fit(picture, 640, 180, 180));
                logo.setImageDrawable(picture);
            }
            @Override public void onLoadFailed(Drawable none) { if (shown == item) title.setVisibility(VISIBLE); }
            @Override public void onLoadCleared(Drawable none) { if (shown == item) logo.setImageDrawable(null); }
        });
    }

    private void picture() {
        Item item = shown;
        if (activity.isDestroyed() || item == null) return;
        asked = item.fanart;
        if (item.fanart.isEmpty()) { art.set(null); return; }
        Look.ask(activity, item.fanart).into(new CustomTarget<Bitmap>(px(wide), px(tall)) {  // never cleared, as it may still be fading away
            @Override public void onResourceReady(Bitmap picture, Transition<? super Bitmap> how) { if (shown == item) art.set(picture); }
            @Override public void onLoadFailed(Drawable none) {
                if (shown != item) return;
                if (item.spare.isEmpty() || item.spare.equals(item.fanart)) { art.set(null); return; }
                item.fanart = item.spare;
                post(load);
            }
            @Override public void onLoadCleared(Drawable none) { art.empty(); }
        });
    }

    /** The picture at the right, and its reflection, mostly in the dark, to its left. */
    private final class Art extends View {
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG), side = new Paint(), foot = new Paint();
        private final Matrix matrix = new Matrix();
        private Bitmap now, old;
        private float mix = 1;
        private ValueAnimator change;

        Art() { super(activity); }

        /** The shades for the size that it is. */
        void shape() {
            side.setShader(new LinearGradient(0, 0, px(1500), 0, small ? new int[] {0xFF000000, 0xF2000000, 0xB0000000, 0x30000000, 0x00000000} : new int[] {0xF4000000, 0xD8000000, 0x80000000, 0x20000000, 0x00000000}, new float[] {0, 0.3f, 0.55f, 0.82f, 1}, Shader.TileMode.CLAMP));
            foot.setShader(new LinearGradient(0, px(small ? 400 : 560), 0, px(tall), small ? new int[] {0x00000000, 0xC0000000, 0xFF000000} : new int[] {0x00000000, 0xA0000000, 0xF0000000}, new float[] {0, 0.6f, 1}, Shader.TileMode.CLAMP));
            invalidate();
        }

        boolean ready() { return now != null; }

        void empty() { if (change != null) change.cancel(); now = old = null; mix = 1; invalidate(); }

        void set(Bitmap next) {
            if (change != null) change.cancel();
            old = now;
            now = next;
            mix = 0;
            change = ValueAnimator.ofFloat(0, 1).setDuration(400);
            change.addUpdateListener(a -> { mix = (float) a.getAnimatedValue(); if (mix == 1) old = null; invalidate(); });
            change.start();
        }

        private void draw(Canvas canvas, Bitmap picture, float alpha) {
            if (picture == null || alpha <= 0) return;
            float wide = px(Banner.this.wide), tall = px(Banner.this.tall), start = px(1920) - wide, size = Math.max(wide / picture.getWidth(), tall / picture.getHeight());
            float x = (wide - picture.getWidth() * size) / 2, y = (tall - picture.getHeight() * size) / 3;
            paint.setAlpha(Math.round(alpha * 255));
            canvas.save();
            canvas.clipRect(start, 0, px(1920), tall);
            matrix.setScale(size, size);
            matrix.postTranslate(start + x, y);
            canvas.drawBitmap(picture, matrix, paint);
            canvas.restore();
            canvas.save();
            canvas.clipRect(0, 0, start, tall);
            matrix.postScale(-1, 1, start, 0);
            canvas.drawBitmap(picture, matrix, paint);
            canvas.restore();
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.drawColor(Color.BLACK);
            draw(canvas, old, 1);
            if (now == null && old != null) canvas.drawColor(Color.argb(Math.round(mix * 255), 0, 0, 0));
            draw(canvas, now, mix);
            canvas.drawRect(0, 0, getWidth(), getHeight(), side);
            canvas.drawRect(0, 0, getWidth(), getHeight(), foot);
        }
    }
}
