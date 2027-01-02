package filmandtv.live;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import android.util.Xml;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;
import org.xmlpull.v1.XmlPullParser;

/** The TV guide: fetched from GitHub when it has changed, and kept on the box for the channels in the playlists. */
final class Guide extends SQLiteOpenHelper {
    static final String BASE = "https://raw.githubusercontent.com/Clummo202020/epg/main/";
    private static final String[] FILES = {"events_epg.xml", "football_epg.xml", "scottish_epg.xml", "SPORT_epg.xml.gz", "GENERAL_epg.xml.gz", "USA_epg.xml.gz", "CANADA_epg.xml.gz", "TEAMS_epg.xml.gz"};
    private static final long HOUR = 3600_000L;
    private final SharedPreferences settings;
    private final ExecutorService reading = Executors.newSingleThreadExecutor(), fetching = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, List<Programme>> kept = new LruCache<>(120);
    private final Set<String> asked = Collections.synchronizedSet(new HashSet<>());
    Runnable changed = () -> { }, fresh = () -> { };
    private final Context context;
    private static Guide only;
    private int version;  // goes up when new listings come in

    /** There is one, for the screen and for the recorder. */
    static synchronized Guide get(Context context) { if (only == null) only = new Guide(context.getApplicationContext()); return only; }

    private Guide(Context context) {
        super(context, "guide.db", null, 1);
        this.context = context;
        settings = context.getSharedPreferences("guide", Context.MODE_PRIVATE);
        setWriteAheadLoggingEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("create table p (file integer, id text, start integer, stop integer, live integer, title text, sub text, words text)");
        db.execSQL("create index by_id on p (id, start)");
        db.execSQL("create index by_file on p (file)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) { }

    /** A channel's listings, or null while they are being read: the screen is drawn again once they are here. */
    List<Programme> of(String id) {
        if (id.isEmpty()) return Collections.emptyList();
        List<Programme> here = kept.get(id);
        if (here == null && asked.add(id)) {
            int asOf = version;
            reading.execute(() -> {
                List<Programme> found = read(id);
                main.post(() -> {
                    asked.remove(id);
                    if (asOf == version) kept.put(id, found);
                    changed.run();
                });
            });
        }
        return here;
    }

    /** True until the whole guide has come for the first time. */
    boolean coming() { return settings.getStringSet("ids", null) == null; }

    Programme now(String id) {
        List<Programme> all = of(id);
        long now = System.currentTimeMillis();
        if (all != null) for (Programme one : all) if (one.on(now)) return one;
        return null;
    }

    Programme after(String id, long time) {
        List<Programme> all = of(id);
        if (all != null) for (Programme one : all) if (one.start >= time) return one;
        return null;
    }

    interface Busy { void are(Set<String> known, Set<String> busy); }

    /** Which channels the guide knows, and which of them have something on or to come. Answers on the main thread. */
    void busy(Busy answer) {
        reading.execute(() -> {
            Set<String> known = new HashSet<>(), busy = new HashSet<>();
            try (Cursor rows = getReadableDatabase().rawQuery("select distinct id, title like 'No streams available%' or title like 'This event has%' or title = 'Premier League Live' or title like 'No new event%' from p where file = 0 and stop > ?", new String[] {String.valueOf(System.currentTimeMillis())})) {
                while (rows.moveToNext()) { known.add(rows.getString(0)); if (rows.getInt(1) == 0) busy.add(rows.getString(0)); }
            } catch (RuntimeException e) { Log.w("LiveTV", "events", e); }
            main.post(() -> answer.are(known, busy));
        });
    }

    /** Which guide ids have this live event on now. Answers on the main thread. */
    void same(String title, java.util.function.Consumer<Set<String>> answer) {
        reading.execute(() -> {
            Set<String> ids = new HashSet<>();
            String[][] sides = Same.sides(title);
            String now = String.valueOf(System.currentTimeMillis());
            try (Cursor rows = getReadableDatabase().rawQuery("select id, title from p where start <= ? and stop > ? and live = 1", new String[] {now, now})) {
                while (rows.moveToNext()) if (Same.event(title, sides, rows.getString(1))) ids.add(rows.getString(0));
            } catch (RuntimeException e) { Log.w("LiveTV", "also on", e); }
            main.post(() -> answer.accept(ids));
        });
    }

    /** Everything with about this title that is on or to come. Slow. */
    List<Series.Showing> showings(String title) {
        List<Series.Showing> found = new ArrayList<>();
        String plain = Series.plain(title), first = title.replaceAll("^(?i)new[:!] *", "").split(" ")[0];
        Set<String> seen = new HashSet<>();
        try (Cursor rows = getReadableDatabase().rawQuery("select id, start, stop, live, title, sub, words from p where stop > ? and title like ? order by file, start", new String[] {String.valueOf(System.currentTimeMillis()), "%" + first.replace("%", "") + "%"})) {
            while (rows.moveToNext()) {
                if (!Series.plain(rows.getString(4)).equals(plain) || !seen.add(rows.getString(0) + rows.getLong(1))) continue;
                Series.Showing one = new Series.Showing();
                one.guide = rows.getString(0); one.start = rows.getLong(1); one.stop = rows.getLong(2); one.live = rows.getInt(3) == 1;
                one.title = rows.getString(4); one.sub = rows.getString(5); one.text = rows.getString(6);
                found.add(one);
            }
        } catch (RuntimeException e) { Log.w("LiveTV", "showings", e); }
        return found;
    }

    /** Which guide ids have on now what is being recorded. Slow. */
    Set<String> alike(Recording what) {
        Set<String> ids = new HashSet<>();
        String[][] sides = Same.sides(what.title);
        String now = String.valueOf(System.currentTimeMillis());
        try (Cursor rows = getReadableDatabase().rawQuery("select id, title, start, live from p where start <= ? and stop > ?", new String[] {now, now})) {
            while (rows.moveToNext()) {
                boolean same = what.live ? rows.getInt(3) == 1 && Same.event(what.title, sides, rows.getString(1)) : Series.plain(rows.getString(1)).equals(Series.plain(what.title)) && Math.abs(rows.getLong(2) - what.start) < 600_000;
                if (same) ids.add(rows.getString(0));
            }
        } catch (RuntimeException e) { Log.w("LiveTV", "alike", e); }
        return ids;
    }

    private List<Programme> read(String id) {
        List<Programme> all = new ArrayList<>();
        try (Cursor rows = getReadableDatabase().rawQuery("select file, start, stop, live, title, sub, words from p where id = ? and stop > ? order by start, file", new String[] {id, String.valueOf(System.currentTimeMillis() - 2 * HOUR)})) {
            int first = Integer.MAX_VALUE;
            while (rows.moveToNext()) first = Math.min(first, rows.getInt(0));
            rows.moveToPosition(-1);
            while (rows.moveToNext()) {
                if (rows.getInt(0) != first) continue;  // the same channel in two guides
                Programme one = new Programme();
                one.start = rows.getLong(1);
                one.stop = rows.getLong(2);
                one.live = rows.getInt(3) == 1;
                one.title = rows.getString(4);
                one.sub = rows.getString(5);
                one.text = rows.getString(6);
                if (!all.isEmpty() && all.get(all.size() - 1).stop > one.start) all.get(all.size() - 1).stop = one.start;
                if (one.stop > one.start) all.add(one);
            }
        } catch (RuntimeException e) { Log.w("LiveTV", "guide of a channel", e); }
        return all;
    }

    /** Fetches what has changed. Each file replaces its own listings only once it has all been read. */
    void refresh(Set<String> ids, boolean again) {
        Set<String> wanted = new HashSet<>(ids);
        wanted.remove("");
        fetching.execute(() -> {
            Set<String> had = settings.getStringSet("ids", Collections.emptySet());
            boolean more = again || !had.containsAll(wanted);
            Set<String> asking = new HashSet<>(wanted);
            boolean whole = true;
            for (int n = 0; n < FILES.length; n++) {
                try { if (fetch(n, asking, more)) main.post(this::renewed); }
                catch (Exception e) { whole = false; Log.w("LiveTV", "guide " + FILES[n] + ": " + e); }
            }
            if (more && whole) { settings.edit().putStringSet("ids", asking).apply(); main.post(() -> changed.run()); }
            Planner.look(context);
        });
    }

    private void renewed() { version++; kept.evictAll(); changed.run(); fresh.run(); }

    private boolean fetch(int file, Set<String> wanted, boolean again) throws Exception {
        long began = System.currentTimeMillis();
        String base = settings.getString("base", BASE), mark = settings.getString("mark" + file, "");
        HttpURLConnection ask = (HttpURLConnection) new URL(base + FILES[file]).openConnection();
        ask.setConnectTimeout(15000);
        ask.setReadTimeout(30000);
        if (!again && !mark.isEmpty()) ask.setRequestProperty("If-None-Match", mark);
        try {
            int code = ask.getResponseCode();
            if (code == 304) return false;
            if (code != 200) throw new IOException("answer " + code);
            String newMark = ask.getHeaderField("ETag");
            InputStream in = new BufferedInputStream(ask.getInputStream(), 65536);
            if (FILES[file].endsWith(".gz")) in = new BufferedInputStream(new GZIPInputStream(in, 65536), 65536);
            int rows = store(file, in, wanted);
            settings.edit().putString("mark" + file, newMark == null ? "" : newMark).apply();
            Log.i("LiveTV", "guide " + FILES[file] + ": " + rows + " listings in " + (System.currentTimeMillis() - began) + " ms");
            return true;
        } finally { ask.disconnect(); }
    }

    private int store(int file, InputStream in, Set<String> wanted) throws Exception {
        XmlPullParser xml = Xml.newPullParser();
        xml.setInput(in, "UTF-8");
        long from = System.currentTimeMillis() - 2 * HOUR;
        SQLiteDatabase db = getWritableDatabase();
        int rows = 0;
        db.beginTransactionNonExclusive();
        try (SQLiteStatement put = db.compileStatement("insert into p values (?, ?, ?, ?, ?, ?, ?, ?)")) {
            db.delete("p", "file = ?", new String[] {String.valueOf(file)});
            String id = null, title = "", sub = "", words = "";
            long start = 0, stop = 0;
            boolean finished = false;
            for (int what; (what = xml.next()) != XmlPullParser.END_DOCUMENT; ) {
                if (what == XmlPullParser.START_TAG) {
                    String tag = xml.getName();
                    if (tag.equals("programme")) {
                        id = xml.getAttributeValue(null, "channel");
                        if (id != null && wanted.contains(id)) {
                            start = Words.stamp(String.valueOf(xml.getAttributeValue(null, "start")));
                            stop = Words.stamp(String.valueOf(xml.getAttributeValue(null, "stop")));
                        }
                        if (id == null || !wanted.contains(id) || stop <= from || stop <= start) id = null;
                        title = sub = words = "";
                    } else if (id != null) {
                        if (tag.equals("title")) title = xml.nextText();
                        else if (tag.equals("sub-title")) sub = xml.nextText();
                        else if (tag.equals("desc")) words = xml.nextText();
                    }
                } else if (what == XmlPullParser.END_TAG) {
                    if (xml.getName().equals("tv")) finished = true;
                    if (id == null || !xml.getName().equals("programme")) continue;
                    put.bindLong(1, file);
                    put.bindString(2, id);
                    put.bindLong(3, start);
                    put.bindLong(4, stop);
                    put.bindLong(5, Words.live(title) ? 1 : 0);
                    put.bindString(6, Words.title(title));
                    put.bindString(7, sub.trim());
                    put.bindString(8, Words.text(words));
                    put.executeInsert();
                    rows++;
                    id = null;
                }
            }
            if (!finished) throw new IOException("cut short");
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        return rows;
    }
}
