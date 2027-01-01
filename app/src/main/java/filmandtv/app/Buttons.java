package filmandtv.app;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Pause, Play, Stop and the audio offset, for the menu over a film. */
final class Buttons extends LinearLayout {
    static final int PAUSE = 0, PLAY = 1, STOP = 2, OFFSET = 3;
    private static final String[] NAMES = {"Pause", "Play", "Stop", "Audio offset"};
    private final GradientDrawable[] backs = new GradientDrawable[4];
    private final TextView[] words = new TextView[4];
    private final Icon[] icons = new Icon[4];
    private final float scale;
    private int at;

    Buttons(Activity activity) {
        super(activity);
        scale = activity.getResources().getDisplayMetrics().widthPixels / 1920f;
        for (int n = 0; n < 4; n++) {
            LinearLayout one = new LinearLayout(activity);
            one.setGravity(Gravity.CENTER);
            backs[n] = new GradientDrawable();
            backs[n].setCornerRadius(px(12));
            one.setBackground(backs[n]);
            icons[n] = new Icon(activity, n);
            one.addView(icons[n], new LayoutParams(px(30), px(30)));
            words[n] = new TextView(activity);
            words[n].setText(NAMES[n]);
            words[n].setTextSize(TypedValue.COMPLEX_UNIT_PX, 27 * scale);
            words[n].setTypeface(activity.getResources().getFont(R.font.inter_semibold));
            words[n].setIncludeFontPadding(false);
            words[n].setPadding(px(16), 0, 0, 0);
            one.addView(words[n]);
            LayoutParams spot = new LayoutParams(px(n == OFFSET ? 290 : 190), px(72));
            spot.rightMargin = px(18);
            addView(one, spot);
        }
        choose(PAUSE);
    }

    private int px(float size) { return Math.round(size * scale); }

    void name(int which, String name) { words[which].setText(name); }
    int chosen() { return at; }
    void move(int by) { choose(Math.max(0, Math.min(3, at + by))); }

    void choose(int which) {
        at = which;
        for (int n = 0; n < 4; n++) {
            boolean now = n == at;
            backs[n].setColor(now ? Look.RED : 0x38FFFFFF);
            int colour = now ? 0xFFFFFFFF : Look.WHITE;
            words[n].setTextColor(colour);
            icons[n].paint.setColor(colour);
            icons[n].invalidate();
        }
    }

    /** In a space of 30 by 30. */
    private static final class Icon extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int which;

        Icon(Activity activity, int which) { super(activity); this.which = which; }

        @Override protected void onDraw(Canvas canvas) {
            canvas.scale(getWidth() / 30f, getHeight() / 30f);
            if (which == PAUSE) {
                canvas.drawRoundRect(new RectF(6, 4, 12, 26), 1.5f, 1.5f, paint);
                canvas.drawRoundRect(new RectF(18, 4, 24, 26), 1.5f, 1.5f, paint);
            } else if (which == PLAY) {
                Path path = new Path();
                path.moveTo(7, 3); path.lineTo(26, 15); path.lineTo(7, 27); path.close();
                canvas.drawPath(path, paint);
            } else if (which == OFFSET) {  // a sound wave
                float[] tall = {5, 11, 7, 12, 4};
                for (int n = 0; n < 5; n++) canvas.drawRoundRect(new RectF(2 + n * 6, 15 - tall[n], 4.5f + n * 6, 15 + tall[n]), 1.2f, 1.2f, paint);
            } else canvas.drawRoundRect(new RectF(5, 5, 25, 25), 2, 2, paint);
        }
    }
}
