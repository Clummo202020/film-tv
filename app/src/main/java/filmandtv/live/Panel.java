package filmandtv.live;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.text.TextPaint;
import android.view.KeyEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

/** A list down the left of the screen: of channels with what is on, or of the groups. */
final class Panel extends View {
    private final Look look;
    private final Guide guide;
    private final TextPaint heading, big, small, number;
    private final Paint shade = new Paint();
    private String title = "";
    private List<Channel> channels;
    private List<String> groups = new ArrayList<>();
    private int at, top;

    Panel(Context context, Look look, Guide guide) {
        super(context);
        this.look = look;
        this.guide = guide;
        heading = look.words(42, Look.WHITE, 2);
        big = look.words(31, Look.WHITE, 1);
        small = look.words(26, Look.GREY, 0);
        number = look.words(28, 0xFF8A8A94, 0);
        shade.setShader(new LinearGradient(0, 0, 1380, 0, new int[] {0xFF000000, 0xF2000000, 0x00000000}, new float[] {0, .6f, 1}, Shader.TileMode.CLAMP));
    }

    void channels(String title, List<Channel> all, Channel one) {
        this.title = title;
        channels = all;
        at = 0;
        for (int n = 0; one != null && n < all.size(); n++) if (all.get(n).key.equals(one.key)) { at = n; break; }
        show();
    }

    void groups(List<String> all, String one) {
        title = "Channel groups";
        channels = null;
        groups = all;
        at = Math.max(0, all.indexOf(one));
        show();
    }

    private void show() { top = Math.max(0, Math.min(at - 2, size() - fit())); setVisibility(VISIBLE); invalidate(); }

    boolean open() { return getVisibility() == VISIBLE; }

    void close() { setVisibility(GONE); }

    boolean ofGroups() { return channels == null; }

    Channel channel() { return channels == null || channels.isEmpty() ? null : channels.get(at); }

    String group() { return groups.isEmpty() ? "" : groups.get(at); }

    private int size() { return channels == null ? groups.size() : channels.size(); }

    private int step() { return channels == null ? 82 : 128; }

    private int fit() { return channels == null ? 11 : 7; }

    boolean key(int code) {
        int by = code == KeyEvent.KEYCODE_DPAD_UP ? -1 : code == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : code == KeyEvent.KEYCODE_CHANNEL_UP ? -fit() : code == KeyEvent.KEYCODE_CHANNEL_DOWN ? fit() : 0;
        if (by == 0) return false;
        at = Math.max(0, Math.min(size() - 1, at + by));
        if (at < top + 1) top = Math.max(0, at - 1);
        if (at > top + fit() - 2) top = Math.max(0, Math.min(at - fit() + 2, size() - fit()));
        invalidate();
        return true;
    }

    @Override protected void onDraw(Canvas on) {
        on.save();
        on.scale(look.scale, look.scale);
        on.drawRect(0, 0, 1380, 1080, shade);
        Look.write(on, title, 110, 84, 800, heading);
        long now = System.currentTimeMillis();
        for (int n = top; n < Math.min(size(), top + fit() + 1); n++) {
            float y = 132 + (n - top) * step(), tall = step() - 8;
            RectF where = new RectF(84, y, 944, y + tall);
            if (n == at) { look.box(on, where, 16, 0xFF2A2A31); look.edge(on, where, 16, Look.RED, 4); }
            if (channels == null) { Look.write(on, groups.get(n), 110, y + tall / 2, 800, big); continue; }
            Channel one = channels.get(n);
            if (!look.logo(on, one.logo, 104, y + 24, 104, tall - 48, this::invalidate)) Look.write(on, String.valueOf(one.number), 124, y + tall / 2, 84, number);
            Look.write(on, one.name, 232, y + 32, 680, big);
            Programme what = guide.now(one.id);
            if (what == null) continue;
            float x = 232;
            if (what.live) { look.dot(on, x + 6, y + 72, 6, Look.RED); x += 22; }
            Look.write(on, what.title, x, y + 72, 912 - x, small);
            look.bar(on, 232, y + 98, 680, 4, (now - what.start) / (float) (what.stop - what.start));
        }
        on.restore();
    }
}
