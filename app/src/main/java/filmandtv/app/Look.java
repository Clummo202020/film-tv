package filmandtv.app;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import java.io.File;

/** The spotlight: one full screen picture with a title's details over it. Sizes are those of a 1920 x 1080 screen. */
final class Look {
    static final int RED = 0xFFF0364E, WHITE = 0xFFE8E8EC, GREY = 0xFFB8B8C2;
    final Activity activity;
    final FrameLayout page;
    private final float scale;
    private final ImageView[] back = new ImageView[2];
    private final ImageView logo;
    private final TextView title, heading, details, plot;
    private int front;
    private Item shown;
    private final Runnable load = this::picture;

    Look(Activity activity) {
        this.activity = activity;
        scale = activity.getResources().getDisplayMetrics().widthPixels / 1920f;
        page = new FrameLayout(activity);
        page.setBackgroundColor(Color.BLACK);
        for (int n = 0; n < 2; n++) {
            back[n] = new ImageView(activity);
            back[n].setScaleType(ImageView.ScaleType.CENTER_CROP);
            back[n].setAlpha(0f);
            page.addView(back[n], new FrameLayout.LayoutParams(-1, -1));
        }
        shade(GradientDrawable.Orientation.LEFT_RIGHT, 0xF0000000, 0xB0000000, 0x30000000, 0x00000000);
        shade(GradientDrawable.Orientation.BOTTOM_TOP, 0xFF000000, 0x60000000, 0x00000000, 0x00000000);
        logo = new ImageView(activity);
        logo.setScaleType(ImageView.ScaleType.FIT_END);
        place(logo, 50, 300, 640, 220);
        logo.setScaleType(ImageView.ScaleType.MATRIX);
        title = text(60, WHITE, R.font.inter_bold);
        title.setGravity(Gravity.BOTTOM);
        title.setMaxLines(2);
        place(title, 50, 340, 1000, 180);
        heading = text(31, WHITE, R.font.inter_semibold);
        heading.setSingleLine();
        heading.setEllipsize(android.text.TextUtils.TruncateAt.END);
        place(heading, 50, 543, 1050, 48);
        details = text(26, GREY, R.font.inter);
        details.setSingleLine();
        details.setEllipsize(android.text.TextUtils.TruncateAt.END);
        place(details, 50, 592, 1050, 42);
        plot = text(27, WHITE, R.font.inter);
        plot.setMaxLines(5);
        plot.setEllipsize(android.text.TextUtils.TruncateAt.END);
        plot.setLineSpacing(0, 1.08f);
        place(plot, 50, 648, 900, 190);
    }

    int px(float size) { return Math.round(size * scale); }

    private void shade(GradientDrawable.Orientation way, int... colours) {
        View view = new View(activity);
        view.setBackground(new GradientDrawable(way, colours));
        page.addView(view, new FrameLayout.LayoutParams(-1, -1));
    }

    TextView text(int size, int colour, int font) {
        TextView view = new TextView(activity);
        view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size * scale);
        view.setTextColor(colour);
        view.setTypeface(activity.getResources().getFont(font), Typeface.NORMAL);
        view.setIncludeFontPadding(false);
        view.setShadowLayer(px(6), 0, px(2), 0xA0000000);
        return view;
    }

    void place(View view, int x, int y, int width, int height) {
        FrameLayout.LayoutParams spot = new FrameLayout.LayoutParams(width < 0 ? width : px(width), height < 0 ? height : px(height));
        spot.leftMargin = px(x);
        spot.topMargin = px(y);
        page.addView(view, spot);
    }

    void show(Item item) {
        shown = item;
        title.setText(item.title);
        heading.setText(item.heading);
        details.setText(item.details);
        plot.setText(item.plot);
        title.setVisibility(item.logo.isEmpty() ? View.VISIBLE : View.INVISIBLE);
        logo.setImageDrawable(null);
        if (!item.logo.isEmpty()) {
            Glide.with(activity).load(item.logo).into(new CustomTarget<Drawable>(px(640), px(220)) {
                @Override public void onResourceReady(Drawable picture, Transition<? super Drawable> how) { if (shown == item) logo(picture); }
                @Override public void onLoadFailed(Drawable none) { if (shown == item) title.setVisibility(View.VISIBLE); }
                @Override public void onLoadCleared(Drawable none) { }
            });
        }
        page.removeCallbacks(load);
        page.postDelayed(load, 150);  // not for each one passed on the way
    }

    void lines(int most) { plot.setMaxLines(most); plot.getLayoutParams().height = px(most * 38); }

    /** A box to type in, with some room around it, for a question. */
    static View field(Activity activity, android.widget.EditText typed) {
        FrameLayout box = new FrameLayout(activity);
        int side = Math.round(44 * activity.getResources().getDisplayMetrics().widthPixels / 1920f);
        box.setPadding(side, side / 3, side, 0);
        box.addView(typed);
        return box;
    }

    /** Puts the words above whatever has been added since. */
    void front() { for (View view : new View[] {logo, title, heading, details, plot}) view.bringToFront(); }

    /** At the bottom left of its space, as large as fits. */
    private void logo(Drawable picture) {
        float w = picture.getIntrinsicWidth(), h = picture.getIntrinsicHeight(), size = Math.min(px(640) / w, px(200) / h);
        android.graphics.Matrix matrix = new android.graphics.Matrix();
        matrix.setScale(size, size);
        matrix.postTranslate(0, px(220) - h * size);
        logo.setImageMatrix(matrix);
        logo.setImageDrawable(picture);
        logo.setAlpha(0f);
        logo.animate().alpha(1).setDuration(250);
    }

    static RequestBuilder<Bitmap> ask(Activity activity, String address) {
        if (address.startsWith("frame:")) {  // a picture from ten minutes into a recording
            return Glide.with(activity).asBitmap().load(Uri.fromFile(new File(address.substring(6)))).frame(600_000_000L).diskCacheStrategy(DiskCacheStrategy.ALL);
        }
        return Glide.with(activity).asBitmap().load(address);
    }

    private void picture() {
        Item item = shown;
        if (activity.isDestroyed() || item == null || item.fanart.isEmpty()) return;
        ask(activity, item.fanart).into(new CustomTarget<Bitmap>(px(1920), px(1080)) {
            @Override public void onResourceReady(Bitmap picture, Transition<? super Bitmap> how) {
                if (shown != item) return;
                int next = 1 - front;
                back[next].animate().cancel();
                back[front].animate().cancel();
                back[next].setImageBitmap(picture);
                back[next].animate().alpha(1).setDuration(450);
                back[front].animate().alpha(0).setDuration(450);
                front = next;
            }
            @Override public void onLoadFailed(Drawable none) {
                if (shown != item) return;
                if (item.spare.isEmpty() || item.spare.equals(item.fanart)) { back[front].animate().alpha(0).setDuration(450); return; }
                item.fanart = item.spare;
                page.post(load);
            }
            @Override public void onLoadCleared(Drawable none) { }
        });
    }
}
