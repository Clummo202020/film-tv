package filmandtv.live;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.LruCache;
import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import java.util.HashSet;
import java.util.Set;

/** The colours and letters, and ways to draw with them. Sizes are those of a 1920 x 1080 screen. */
final class Look {
    static final int RED = 0xFFF0364E, WHITE = 0xFFE8E8EC, GREY = 0xFFB8B8C2, DIM = 0xFF77777F;
    final float scale;
    private final Context context;
    private final Typeface plain, half, bold;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG), picture = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final LruCache<String, Bitmap> logos = new LruCache<>(150);
    private final Set<String> asked = new HashSet<>();

    Look(Context context) {
        this.context = context;
        scale = context.getResources().getDisplayMetrics().widthPixels / 1920f;
        plain = context.getResources().getFont(R.font.inter);
        half = context.getResources().getFont(R.font.inter_semibold);
        bold = context.getResources().getFont(R.font.inter_bold);
        line.setStyle(Paint.Style.STROKE);
    }

    /** Weight: 0 plain, 1 half bold, 2 bold. */
    TextPaint words(float size, int colour, int weight) {
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        paint.setTextSize(size);
        paint.setColor(colour);
        paint.setTypeface(weight == 0 ? plain : weight == 1 ? half : bold);
        return paint;
    }

    /** One line, cut with dots to fit, its middle at y. Gives back where it ended. */
    static float write(Canvas on, String words, float x, float y, float width, TextPaint with) {
        if (width < 20) return x;
        String cut = TextUtils.ellipsize(words, with, width, TextUtils.TruncateAt.END).toString();
        on.drawText(cut, x, y + with.getTextSize() * 0.36f, with);
        return x + with.measureText(cut);
    }

    static StaticLayout lines(String words, TextPaint with, int width, int most) {
        return StaticLayout.Builder.obtain(words, 0, words.length(), with, width).setMaxLines(most).setEllipsize(TextUtils.TruncateAt.END).setLineSpacing(0, 1.12f).setIncludePad(false).setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
    }

    void box(Canvas on, RectF where, float curve, int colour) { fill.setColor(colour); on.drawRoundRect(where, curve, curve, fill); }

    void edge(Canvas on, RectF where, float curve, int colour, float width) {
        line.setColor(colour);
        line.setStrokeWidth(width);
        on.drawRoundRect(where.left + width / 2, where.top + width / 2, where.right - width / 2, where.bottom - width / 2, curve, curve, line);
    }

    void dot(Canvas on, float x, float y, float size, int colour) { fill.setColor(colour); on.drawCircle(x, y, size, fill); }

    /** A red play sign, with its left at x and its middle at y. */
    void play(Canvas on, float x, float y, float size) {
        android.graphics.Path path = new android.graphics.Path();
        path.moveTo(x, y - size / 2);
        path.lineTo(x + size * 0.88f, y);
        path.lineTo(x, y + size / 2);
        path.close();
        fill.setColor(RED);
        on.drawPath(path, fill);
    }

    /** The label of something that is being recorded, or is going to be. Its middle at y, and its right at x. Gives back its left. */
    float rec(Canvas on, float x, float y, boolean now) {
        TextPaint with = words(18, now ? 0xFFFFFFFF : RED, 2);
        float width = with.measureText("REC") + 20;
        RectF where = new RectF(x - width, y - 15, x, y + 15);
        if (now) box(on, where, 6, RED); else edge(on, where, 6, RED, 2);
        on.drawText("REC", x - width + 10, y + 6.5f, with);
        return x - width;
    }

    void bar(Canvas on, float x, float y, float width, float height, float done) {
        box(on, new RectF(x, y, x + width, y + height), height / 2, 0x33FFFFFF);
        if (done > 0) box(on, new RectF(x, y, x + width * Math.min(1, done), y + height), height / 2, RED);
    }

    /** The red LIVE label, its middle at y. Gives back where it ended. */
    float live(Canvas on, float x, float y) {
        TextPaint with = words(19, 0xFFFFFFFF, 2);
        float width = with.measureText("LIVE") + 22;
        box(on, new RectF(x, y - 16, x + width, y + 16), 6, RED);
        on.drawText("LIVE", x + 11, y + 7, with);
        return x + width;
    }

    /** A channel's logo inside this space, if it has come. */
    boolean logo(Canvas on, String address, float x, float y, float width, float height, Runnable here) {
        if (address.isEmpty()) return false;
        Bitmap one = logos.get(address);
        if (one == null) {
            if (asked.add(address)) Glide.with(context).asBitmap().load(address).into(new CustomTarget<Bitmap>(Math.round(160 * scale), Math.round(100 * scale)) {
                @Override public void onResourceReady(Bitmap picture, Transition<? super Bitmap> how) { logos.put(address, picture); here.run(); }
                @Override public void onLoadCleared(Drawable none) { logos.remove(address); asked.remove(address); }
            });
            return false;
        }
        float size = Math.min(width / one.getWidth(), height / one.getHeight()), w = one.getWidth() * size, h = one.getHeight() * size;
        on.drawBitmap(one, null, new RectF(x + (width - w) / 2, y + (height - h) / 2, x + (width + w) / 2, y + (height + h) / 2), picture);
        return true;
    }
}
