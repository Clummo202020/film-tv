package filmandtv.live;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.text.TextPaint;
import android.view.View;
import android.graphics.RectF;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** What is on, along the bottom of the picture, for a few seconds. */
final class Bar extends View {
    private final Look look;
    private final Guide guide;
    private final TextPaint name, title, details, clock, next, small;
    private final Paint shade = new Paint();
    private final Runnable again = new Runnable() { @Override public void run() { if (getVisibility() == VISIBLE) { labels = playing.get(); invalidate(); postDelayed(this, 1000); } } };
    private final Supplier<List<String>> playing;
    private List<String> labels = new ArrayList<>();
    private Channel channel;
    boolean chosen;  // the Record button
    private final Store store;

    Bar(Context context, Look look, Guide guide, Supplier<List<String>> playing) {
        super(context);
        this.playing = playing;
        this.look = look;
        this.guide = guide;
        store = Store.get(context);
        name = look.words(30, Look.WHITE, 1);
        title = look.words(56, Look.WHITE, 2);
        details = look.words(26, Look.GREY, 0);
        small = look.words(21, Look.WHITE, 1);
        next = look.words(26, Look.WHITE, 1);
        clock = look.words(34, Look.WHITE, 1);
        shade.setShader(new LinearGradient(0, 500, 0, 1080, new int[] {0x00000000, 0xD9000000, 0xFF000000}, new float[] {0, .6f, 1}, Shader.TileMode.CLAMP));
    }

    void show(Channel one) { channel = one; chosen = false; animate().cancel(); setAlpha(1); setVisibility(VISIBLE); removeCallbacks(again); again.run(); }

    boolean open() { return getVisibility() == VISIBLE; }

    void hide() { animate().alpha(0).setDuration(250).withEndAction(() -> setVisibility(GONE)); }

    @Override protected void onDraw(Canvas on) {
        if (channel == null) return;
        on.save();
        on.scale(look.scale, look.scale);
        on.drawRect(0, 500, 1920, 1080, shade);
        long now = System.currentTimeMillis();
        Programme what = guide.now(channel.id), after = guide.after(channel.id, what == null ? now : what.stop);
        float x = 96;
        if (look.logo(on, channel.logo, 96, 772, 110, 66, this::invalidate)) x = 230;
        x = Look.write(on, channel.name, x, 805, 800, name);
        if (what != null && what.live) x = look.live(on, x + 20, 805);
        x += 24;
        for (String one : labels) {
            float wide = small.measureText(one) + 24;
            RectF where = new RectF(x, 787, x + wide, 823);
            look.edge(on, where, 7, 0x90FFFFFF, 2);
            on.drawText(one, x + 12, 812, small);
            x += wide + 12;
        }
        boolean going = store.going(channel.key) != null;
        String record = going ? "Stop recording" : "Record";
        float across = small.measureText(record) + 52;
        RectF button = new RectF(1824 - across, 700, 1824, 748);
        look.box(on, button, 10, chosen ? 0xFF33333C : 0xB0212127);
        if (chosen) look.edge(on, button, 10, Look.RED, 4);
        if (going) look.box(on, new RectF(button.left + 15, 717, button.left + 29, 731), 2, Look.RED); else look.dot(on, button.left + 22, 724, 7, Look.RED);
        on.drawText(record, button.left + 38, 731.5f, small);
        String time = Words.time(now);
        on.drawText(time, 1824 - clock.measureText(time), 817, clock);
        String[] words = what == null ? new String[] {channel.name, ""} : Words.split(what.title);
        if (what != null) {
            Look.write(on, words[0], 96, 878, 1728, title);
            look.bar(on, 96, 930, 1728, 6, (now - what.start) / (float) (what.stop - what.start));
            String about = words[1].isEmpty() ? what.sub : words[1];
            Look.write(on, (about.isEmpty() ? "" : about + "  •  ") + Words.time(what.start) + " – " + Words.time(what.stop), 96, 974, 900, details);
        }
        if (after != null) {
            String when = "  " + Words.time(after.start);
            String cut = android.text.TextUtils.ellipsize(after.title, next, 560, android.text.TextUtils.TruncateAt.END).toString();
            float right = 1824 - details.measureText(when);
            on.drawText(when, right, 983, details);
            right -= next.measureText(cut);
            on.drawText(cut, right, 983, next);
            on.drawText("Next  ", right - details.measureText("Next  "), 983, details);
        }
        on.restore();
    }
}
