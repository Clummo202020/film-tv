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
 * One row as a wide banner: the picture of the title it is on, which fades out to the left under the details, and a
 * strip of small pictures along the bottom. While the row above is in use, only a logo and stars are over the picture.
 * Sizes are those of a 1920 x 1080 screen.
 */
final class Banner extends FrameLayout {
    static final int HIGH = 870;  // from the top of one to the top of the next
    private static final int TALL = 840, WIDE = 1494, LEFT = 50, STRIP = 606;
    static final int TILE = 384, LOW = 216, STEP = 412;  // the small pictures, and from one to the next
    private final Activity activity;
    private final float scale;
    private final Art art;
    private final FrameLayout words, resting, strip;
    private final TextView title, heading, details, plot, name, restingTitle;
    private final ImageView logo, restingLogo;
    private final Stars stars;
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
        addView(art, new LayoutParams(px(1920), px(TALL)));

        words = new FrameLayout(activity);
        addView(words, new LayoutParams(px(1920), px(TALL)));
        logo = new ImageView(activity);
        logo.setScaleType(ImageView.ScaleType.MATRIX);
        place(words, logo, LEFT, 56, 620, 170);
        title = text(54, Look.WHITE, R.font.inter_bold);
        title.setGravity(Gravity.BOTTOM);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        place(words, title, LEFT, 56, 900, 170);
        heading = text(30, Look.WHITE, R.font.inter_semibold);
        heading.setSingleLine();
        heading.setEllipsize(TextUtils.TruncateAt.END);
        place(words, heading, LEFT, 246, 1000, 44);
        details = text(25, Look.GREY, R.font.inter);
        details.setSingleLine();
        details.setEllipsize(TextUtils.TruncateAt.END);
        place(words, details, LEFT, 293, 1060, 38);
        plot = text(26, Look.WHITE, R.font.inter);
        plot.setMaxLines(5);
        plot.setEllipsize(TextUtils.TruncateAt.END);
        plot.setLineSpacing(0, 1.08f);
        place(words, plot, LEFT, 344, 860, 188);

        resting = new FrameLayout(activity);
        addView(resting, new LayoutParams(px(1920), px(TALL)));
        restingLogo = new ImageView(activity);
        restingLogo.setScaleType(ImageView.ScaleType.MATRIX);
        place(resting, restingLogo, LEFT, 24, 560, 108);
        restingTitle = text(48, Look.WHITE, R.font.inter_bold);
        restingTitle.setGravity(Gravity.BOTTOM);
        restingTitle.setMaxLines(1);
        restingTitle.setEllipsize(TextUtils.TruncateAt.END);
        place(resting, restingTitle, LEFT, 24, 1000, 108);
        stars = new Stars();
        place(resting, stars, LEFT, 148, 260, 44);

        name = text(30, Look.RED, R.font.inter_bold);
        place(this, name, LEFT, 548, 1200, 42);
        strip = new FrameLayout(activity);
        strip.setClipChildren(false);
        place(this, strip, LEFT, STRIP, 1870, 230);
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

    /** Shows a row, at one of its titles. */
    void show(Library.Row row, int at, boolean live, boolean moving) {
        boolean fresh = this.row != row, other = this.row == null || !this.row.name.equals(row.name);  // the same row is read again after a scan
        this.row = row;
        name.setText(row.name);
        live(live, moving && !other);
        if (other) first = Math.max(0, at - 1);
        if (fresh) clear();
        tiles(at, moving && !fresh);
        Item item = row.items.get(at);
        if (item == shown && !fresh) return;
        shown = item;
        title.setText(item.title);
        restingTitle.setText(item.title);
        heading.setText(item.heading);
        details.setText(item.details);
        plot.setText(item.plot);
        stars.set(item.rating);
        logo(item);
        removeCallbacks(load);
        if (other) { art.empty(); picture(); } else if (!item.fanart.equals(asked) || !art.ready()) postDelayed(load, 150);  // not for each one passed on the way
    }

    private void live(boolean now, boolean moving) {
        float on = now ? 1 : 0;
        for (View view : new View[] {words, name, strip, resting}) {
            float to = view == resting ? 1 - on : on;
            if (moving) view.animate().alpha(to).setDuration(300); else { view.animate().setListener(null); alpha(view, to); }
        }
    }

    private static void alpha(View view, float to) { view.animate().alpha(to).setDuration(0); view.setAlpha(to); }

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
                LayoutParams spot = new LayoutParams(px(TILE), px(LOW));
                spot.leftMargin = px(n * STEP);
                strip.addView(tile, spot);
                tiles.put(n, tile);
            }
            tile.choose(n == at && !asleep);
        }
        float to = -px(first * STEP);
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
            place(this, words, 18, 114, TILE - 36, 86);
            place(this, mark, 18, 120, 224, 80);
            if (item.percent > 0) {
                View all = new View(activity), done = new View(activity);
                all.setBackgroundColor(0x60FFFFFF);
                done.setBackgroundColor(Look.RED);
                place(this, all, 0, LOW - 6, TILE, 6);
                place(this, done, 0, LOW - 6, Math.max(4, TILE * item.percent / 100), 6);
            }
            Look.ask(activity, item.tile.isEmpty() ? item.fanart.replace("/w1280/", "/w780/") : item.tile).override(px(TILE), px(LOW)).into(picture);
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
        restingTitle.setVisibility(plain);
        logo.setImageDrawable(null);
        restingLogo.setImageDrawable(null);
        if (item.logo.isEmpty()) return;
        Glide.with(activity).load(item.logo).into(new CustomTarget<Drawable>(px(620), px(170)) {
            @Override public void onResourceReady(Drawable picture, Transition<? super Drawable> how) {
                if (shown != item) return;
                logo.setImageMatrix(fit(picture, 620, 170, 170));
                restingLogo.setImageMatrix(fit(picture, 560, 108, 108));
                logo.setImageDrawable(picture);
                restingLogo.setImageDrawable(picture);
            }
            @Override public void onLoadFailed(Drawable none) { if (shown == item) { title.setVisibility(VISIBLE); restingTitle.setVisibility(VISIBLE); } }
            @Override public void onLoadCleared(Drawable none) { if (shown == item) { logo.setImageDrawable(null); restingLogo.setImageDrawable(null); } }
        });
    }

    private void picture() {
        Item item = shown;
        if (activity.isDestroyed() || item == null) return;
        asked = item.fanart;
        if (item.fanart.isEmpty()) { art.set(null); return; }
        Look.ask(activity, item.fanart).into(new CustomTarget<Bitmap>(px(WIDE), px(TALL)) {  // never cleared, as it may still be fading away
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

        Art() {
            super(activity);
            side.setShader(new LinearGradient(0, 0, px(1500), 0, new int[] {0xFF000000, 0xF2000000, 0xB0000000, 0x30000000, 0x00000000}, new float[] {0, 0.3f, 0.55f, 0.82f, 1}, Shader.TileMode.CLAMP));
            foot.setShader(new LinearGradient(0, px(400), 0, px(TALL), new int[] {0x00000000, 0xC0000000, 0xFF000000}, new float[] {0, 0.6f, 1}, Shader.TileMode.CLAMP));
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
            float wide = px(WIDE), tall = px(TALL), start = px(1920) - wide, size = Math.max(wide / picture.getWidth(), tall / picture.getHeight());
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

    /** Five stars, in halves, from a rating out of ten. */
    private final class Stars extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path star = new android.graphics.Path();
        private double rating;

        Stars() {
            super(activity);
            for (int n = 0; n < 10; n++) {
                double turn = Math.PI * n / 5 - Math.PI / 2, far = px(20) * (n % 2 == 0 ? 1 : 0.45);
                float x = px(21) + (float) (Math.cos(turn) * far), y = px(22) + (float) (Math.sin(turn) * far);
                if (n == 0) star.moveTo(x, y); else star.lineTo(x, y);
            }
            star.close();
        }

        void set(double rating) { this.rating = rating; setVisibility(rating > 0 ? VISIBLE : INVISIBLE); invalidate(); }

        @Override protected void onDraw(Canvas canvas) {
            long halves = Math.round(rating);
            for (int n = 0; n < 5; n++) {
                canvas.save();
                canvas.translate(px(50) * n, 0);
                paint.setColor(0x4DFFFFFF);
                canvas.drawPath(star, paint);
                long part = halves - 2 * n;
                if (part > 0) {
                    if (part == 1) canvas.clipRect(0, 0, px(21), getHeight());
                    paint.setColor(0xFFF5C542);
                    canvas.drawPath(star, paint);
                }
                canvas.restore();
            }
        }
    }
}
