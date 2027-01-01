package filmandtv.app;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.List;

/** The last row: a slim strip of plain tiles under the last banner, each with an icon and a name. */
final class Dock extends FrameLayout {
    private static final int WIDE = 430, TALL = 116, STEP = 463, LEFT = 50, TOP = 66;
    private final Activity activity;
    private final float scale;
    private final TextView name;
    private final FrameLayout tiles;
    private Library.Row row;

    Dock(Activity activity) {
        super(activity);
        this.activity = activity;
        scale = activity.getResources().getDisplayMetrics().widthPixels / 1920f;
        name = text(34, R.font.inter_bold);
        LayoutParams spot = new LayoutParams(-2, px(42));
        spot.leftMargin = px(LEFT);
        spot.topMargin = px(12);
        addView(name, spot);
        tiles = new FrameLayout(activity);
        addView(tiles, new LayoutParams(-1, -1));
    }

    private int px(float size) { return Math.round(size * scale); }

    private TextView text(int size, int font) {
        TextView view = new TextView(activity);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * scale);
        view.setTypeface(activity.getResources().getFont(font), Typeface.NORMAL);
        view.setIncludeFontPadding(false);
        return view;
    }

    /** At is the tile in use, or -1 while the row above is. */
    void show(Library.Row now, int at) {
        name.setText(now.name);
        name.setTextColor(at < 0 ? Look.GREY : Look.WHITE);
        if (row != now) {
            row = now;
            tiles.removeAllViews();
            List<Item> items = now.items;
            for (int n = 0; n < items.size(); n++) {
                LayoutParams spot = new LayoutParams(px(WIDE), px(TALL));
                spot.leftMargin = px(LEFT + n * STEP);
                spot.topMargin = px(TOP);
                tiles.addView(new Tile(items.get(n)), spot);
            }
        }
        for (int n = 0; n < tiles.getChildCount(); n++) ((Tile) tiles.getChildAt(n)).choose(n == at);
    }

    private final class Tile extends FrameLayout {
        private final GradientDrawable back = new GradientDrawable();
        private final TextView words = text(28, R.font.inter_semibold);
        private final Icon icon;

        Tile(Item item) {
            super(activity);
            back.setCornerRadius(px(12));
            setBackground(back);
            icon = new Icon(item.action);
            LayoutParams spot = new LayoutParams(px(48), px(48), Gravity.CENTER_VERTICAL);
            spot.leftMargin = px(34);
            addView(icon, spot);
            words.setText(item.title);
            words.setSingleLine();
            LayoutParams place = new LayoutParams(-2, -2, Gravity.CENTER_VERTICAL);
            place.leftMargin = px(106);
            addView(words, place);
        }

        void choose(boolean now) {
            back.setColor(now ? 0xFF2A2A31 : 0xFF17171B);
            back.setStroke(now ? px(5) : 0, Look.RED);
            int colour = now ? Look.WHITE : Look.GREY;
            words.setTextColor(colour);
            icon.paint.setColor(colour);
            icon.invalidate();
        }
    }

    /** Drawn in lines, in a space of 48 by 48. */
    private final class Icon extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final String action;

        Icon(String action) {
            super(activity);
            this.action = action;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3.2f);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override protected void onDraw(Canvas canvas) {
            canvas.scale(getWidth() / 48f, getHeight() / 48f);
            switch (action) {
                case "tv":
                    canvas.drawRoundRect(new RectF(4, 8, 44, 34), 4, 4, paint);
                    canvas.drawLine(16, 41, 32, 41, paint);
                    break;
                case "movie":  // a strip of film
                    canvas.drawRoundRect(new RectF(5, 7, 43, 41), 4, 4, paint);
                    canvas.drawLine(14, 7, 14, 41, paint);
                    canvas.drawLine(34, 7, 34, 41, paint);
                    canvas.drawLine(14, 24, 34, 24, paint);
                    for (float y : new float[] {15.5f, 24, 32.5f}) { canvas.drawLine(5, y, 14, y, paint); canvas.drawLine(34, y, 43, y, paint); }
                    break;
                case "search":
                    canvas.drawCircle(21, 21, 14, paint);
                    canvas.drawLine(31.5f, 31.5f, 42, 42, paint);
                    break;
                default:  // three sliders
                    float[][] sliders = {{12, 31}, {24, 16}, {36, 27}};
                    for (float[] one : sliders) {
                        canvas.drawLine(5, one[0], one[1] - 4.5f, one[0], paint);
                        canvas.drawLine(one[1] + 4.5f, one[0], 43, one[0], paint);
                        canvas.drawCircle(one[1], one[0], 4.5f, paint);
                    }
            }
        }
    }
}
