package filmandtv.live;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.KeyEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

/** The full guide: what is chosen at the top, the groups, and then the channels against the time. */
final class GuideView extends View {
    static final int LEFT = 1244, TOP = 48, WIDE = 604, HIGH = 340;  // where the picture goes
    private static final int GRID = 472, ROWS = 542, STEP = 82, TALL = 74;
    private static final float MINUTE = 9.2f;
    private static final long HALF = 1800_000L, SPAN = (long) ((1920 - GRID) / MINUTE * 60000);
    private final Look look;
    private final Guide guide;
    private final TextPaint name, title, details, text, hour, clock, cell, cellNow, cellOld, tab, tabOn, number;
    private List<String> groups = new ArrayList<>();
    private List<Channel> rows = new ArrayList<>();
    private Lists lists;
    private int group, row, top;
    private long anchor, from;  // the time the cursor is at, and the time at the left edge
    private boolean onTabs;
    private String playing = "";
    private float slide;
    private ValueAnimator moving;
    private Programme shown;
    private StaticLayout body;

    GuideView(Context context, Look look, Guide guide) {
        super(context);
        this.look = look;
        this.guide = guide;
        name = look.words(27, Look.GREY, 1);
        title = look.words(50, Look.WHITE, 2);
        details = look.words(26, Look.GREY, 0);
        text = look.words(25, Look.WHITE, 0);
        hour = look.words(21, Look.GREY, 0);
        clock = look.words(25, Look.WHITE, 1);
        cell = look.words(23, 0xFFCFCFD6, 0);
        cellNow = look.words(23, 0xFFFFFFFF, 0);
        cellOld = look.words(23, 0xFF66666E, 0);
        tab = look.words(24, Look.GREY, 0);
        tabOn = look.words(24, 0xFFFFFFFF, 1);
        number = look.words(20, Look.DIM, 0);
        now();
    }

    private static long half(long time) { return time - Math.floorMod(time, HALF); }

    private void now() { anchor = System.currentTimeMillis(); from = half(anchor); }

    boolean atNow() { return from == half(System.currentTimeMillis()) && (chosen() == null || chosen().start <= System.currentTimeMillis()); }

    /** New channels: stays in the same group and on the same channel where they are still there. */
    void fill(Lists lists, String wanted, Channel one) {
        this.lists = lists;
        groups = new ArrayList<>(lists.groups.keySet());
        group = Math.max(0, groups.indexOf(wanted));
        open(one);
    }

    private void open(Channel one) {
        rows = groups.isEmpty() ? new ArrayList<>() : lists.groups.get(groups.get(group));
        row = 0;
        for (int n = 0; one != null && n < rows.size(); n++) if (rows.get(n).key.equals(one.key)) { row = n; break; }
        top = Math.max(0, Math.min(row - 2, rows.size() - 6));
        slide = 0;
        invalidate();
    }

    void group(String wanted) { group = Math.max(0, groups.indexOf(wanted)); onTabs = false; now(); open(null); }

    /** The guide as it is when it is opened: now, and on the channel that is playing. */
    void home(Channel one) {
        onTabs = false;
        now();
        open(one);
    }

    String group() { return groups.isEmpty() ? "" : groups.get(group); }

    List<String> groups() { return groups; }

    List<Channel> rows() { return rows; }

    Channel channel() { return rows.isEmpty() ? null : rows.get(Math.min(row, rows.size() - 1)); }

    boolean onTabs() { return onTabs; }

    void playing(String key) { playing = key; invalidate(); }

    void tick() {
        if (from < half(System.currentTimeMillis())) now();
        invalidate();
    }

    Programme chosen() {
        if (rows.isEmpty()) return null;
        List<Programme> all = guide.of(channel().id);
        if (all != null) for (Programme one : all) if (one.on(anchor)) return one;
        return null;
    }

    /** False when there is nowhere further to go that way. */
    boolean key(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
                if (onTabs) return true;
                if (row == 0) { onTabs = true; invalidate(); return true; }
                move(-1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (onTabs) { onTabs = false; invalidate(); return true; }
                move(1);
                return true;
            case KeyEvent.KEYCODE_CHANNEL_UP: case KeyEvent.KEYCODE_PAGE_UP: move(-6); return true;
            case KeyEvent.KEYCODE_CHANNEL_DOWN: case KeyEvent.KEYCODE_PAGE_DOWN: move(6); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (onTabs) { if (group == 0) return false; group--; now(); open(null); return true; }
                return earlier();
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (onTabs) { if (group < groups.size() - 1) { group++; now(); open(null); } return true; }
                later();
                return true;
            default: return false;
        }
    }

    private void move(int by) {
        int next = Math.max(0, Math.min(rows.size() - 1, row + by));
        if (next == row || rows.isEmpty()) return;
        row = next;
        int old = top;
        if (row > top + 4) top = row - 4;
        if (row < top + 1) top = Math.max(0, row - 1);
        if (top != old) {
            if (moving != null) moving.cancel();
            moving = ValueAnimator.ofFloat(Math.max(-3, Math.min(3, top - old)) * STEP + slide, 0);
            moving.setDuration(140);
            moving.addUpdateListener(a -> { slide = (float) a.getAnimatedValue(); invalidate(); });
            moving.start();
        }
        invalidate();
    }

    private void later() {
        Programme one = chosen(), next = channel() == null ? null : guide.after(channel().id, one == null ? anchor + 1 : one.stop);
        if (next == null) { if (one == null) return; if (from + SPAN < one.stop) { from += HALF; invalidate(); } return; }
        anchor = next.start;
        if (anchor > from + SPAN - HALF) from = half(anchor) - HALF;
        invalidate();
    }

    private boolean earlier() {
        long now = System.currentTimeMillis();
        Programme one = chosen();
        long edge = one == null ? anchor : one.start;
        if (edge <= now) {
            if (from <= half(now)) return false;
            now();
            invalidate();
            return true;
        }
        Programme before = null;
        List<Programme> all = guide.of(channel().id);
        if (all != null) for (Programme each : all) if (each.stop <= edge && each.stop > now) before = each;
        anchor = before == null ? now : Math.max(now, before.start);
        if (anchor < from + HALF / 2) from = Math.max(half(now), half(anchor));
        invalidate();
        return true;
    }

    @Override protected void onDraw(Canvas on) {
        on.drawColor(0xFF000000);
        on.save();
        on.scale(look.scale, look.scale);
        if (!rows.isEmpty()) { chosen(on); tabs(on); grid(on); }
        on.restore();
    }

    private void chosen(Canvas on) {
        Channel one = channel();
        Programme what = chosen();
        float x = Look.write(on, one.name, 72, 64, 800, name);
        long now = System.currentTimeMillis();
        if (what == null) {
            Look.write(on, guide.of(one.id) == null ? "" : one.name, 72, 126, 1100, title);
            if (guide.of(one.id) != null) Look.write(on, guide.coming() ? "Getting the TV guide…" : "No programme information", 72, 183, 1100, details);
            shown = null;
            return;
        }
        if (what.live && what.on(now)) look.live(on, x + 20, 64);
        String[] words = Words.split(what.title);
        Look.write(on, words[0], 72, 126, 1100, title);
        String about = words[1].isEmpty() ? what.sub : words[1];
        String when = (what.start > now + 12 * 3600_000L || !Words.day(what.start).equals(Words.day(now)) ? Words.day(what.start) + ", " : "") + Words.time(what.start) + " – " + Words.time(what.stop);
        long left = (what.stop - now + 59999) / 60000;
        Look.write(on, (about.isEmpty() ? "" : about + "  •  ") + when + (what.on(now) ? "  •  " + left + (left == 1 ? " min left" : " mins left") : ""), 72, 183, 1100, details);
        if (shown != what) { shown = what; body = Look.lines(what.text, text, 1100, 5); }
        on.save();
        on.translate(72, 216);
        body.draw(on);
        on.restore();
    }

    private void tabs(Canvas on) {
        float[] at = new float[groups.size() + 1];
        for (int n = 0; n < groups.size(); n++) at[n + 1] = at[n] + tabOn.measureText(groups.get(n)) + 48 + 14;
        float shift = Math.max(0, Math.min(at[group] - 300, at[groups.size()] - 1776));
        on.save();
        on.clipRect(60, 410, 1920, 484);
        for (int n = 0; n < groups.size(); n++) {
            float x = 72 + at[n] - shift, wide = at[n + 1] - at[n] - 14;
            if (x + wide < 60 || x > 1920) continue;
            RectF where = new RectF(x, 420, x + wide, 474);
            if (n == group) look.box(on, where, 12, 0xFF26262C);
            if (n == group && onTabs) look.edge(on, where, 12, Look.RED, 4);
            TextPaint with = n == group ? tabOn : tab;
            on.drawText(groups.get(n), x + (wide - with.measureText(groups.get(n))) / 2, 456, with);
        }
        on.restore();
    }

    private float x(long time) { return GRID + (time - from) / 60000f * MINUTE; }

    private void grid(Canvas on) {
        long now = System.currentTimeMillis();
        Look.write(on, Words.day(now) + "  " + Words.time(now), 72, 513, 380, clock);
        for (long time = from; time < from + SPAN; time += HALF) {
            String words = Words.time(time);
            if (time == from && !Words.day(time).equals(Words.day(now)) || Words.time(time).equals("12am")) words = Words.day(time) + ", " + words;
            on.drawText(words, x(time) + 4, 520, hour);
        }
        on.save();
        on.clipRect(0, ROWS - 2, 1920, 1080);
        for (int n = Math.max(0, top - 3); n < Math.min(rows.size(), top + 10); n++) {
            float y = ROWS + (n - top) * STEP + slide;
            if (y > 1080 || y < ROWS - STEP) continue;
            one(on, rows.get(n), n, y, now);
        }
        on.restore();
    }

    private void one(Canvas on, Channel one, int n, float y, long now) {
        float middle = y + TALL / 2f;
        if (one.key.equals(playing)) look.play(on, 74, middle, 26); else Look.write(on, String.valueOf(one.number), 72, middle, 60, number);
        boolean logo = look.logo(on, one.logo, 128, y + 10, 92, TALL - 20, this::invalidate);
        TextPaint with = look.words(22, Look.WHITE, 1);
        float wide = logo ? 222 : 322, start = logo ? 236 : 132;
        StaticLayout words = Look.lines(one.name, with, (int) wide, 2);
        on.save();
        on.translate(start, middle - words.getHeight() / 2f);
        words.draw(on);
        on.restore();
        List<Programme> all = guide.of(one.id);
        boolean mine = n == row && !onTabs;
        on.save();
        on.clipRect(GRID, y, 1920, y + TALL);
        List<Object[]> write = new ArrayList<>();
        boolean any = false;
        if (all != null) for (Programme each : all) {
            if (each.stop <= from) continue;
            if (each.start >= from + SPAN) break;
            float a = Math.max(GRID, x(each.start)), b = Math.min(1940, x(each.stop) - 7);
            if (b - a < 3) continue;
            any = true;
            boolean over = each.stop <= now, current = each.on(now), picked = mine && each.on(anchor);
            RectF where = new RectF(a, y, b, y + TALL);
            look.box(on, where, 10, picked ? 0xFF33333C : current ? 0xFF212127 : over ? 0xFF0C0C0E : 0xFF151519);
            if (picked) look.edge(on, where, 10, Look.RED, 4);
            write.add(new Object[] {each, a, b, over ? cellOld : current || picked ? cellNow : cell});
        }
        if (all != null && (!any || mine && chosen() == null)) {
            RectF where = new RectF(any ? Math.max(GRID, x(anchor)) : GRID, y, any ? Math.max(GRID, x(anchor)) + 268 : 1940, y + TALL);
            look.box(on, where, 10, mine ? 0xFF33333C : 0xFF0F0F12);
            if (mine) look.edge(on, where, 10, Look.RED, 4);
            Look.write(on, any || guide.coming() ? "" : "No programme information", GRID + 20, middle, 600, cellOld);
        }
        if (now > from) look.box(on, new RectF(x(now), y - 10, x(now) + 3, y + TALL + 10), 0, 0x99F0364E);
        for (Object[] each : write) {
            Programme what = (Programme) each[0];
            float a = (float) each[1] + 20, b = Math.min(1905, (float) each[2] - 14);
            if (b - a < 70) continue;
            if (what.live) { look.dot(on, a + 5, middle, 5.5f, what.stop <= now ? 0x80F0364E : Look.RED); a += 22; }
            Look.write(on, what.title, a, middle, b - a, (TextPaint) each[3]);
        }
        on.restore();
    }
}
