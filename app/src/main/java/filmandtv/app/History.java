package filmandtv.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** What has been watched, and how far through the rest is. One row per film or episode, as in the Kodi add-on. */
final class History extends SQLiteOpenHelper {
    private static final double WATCHED_AT = 0.9, ENDED_AT = 0.8;
    private static final int IGNORE_BELOW = 60;

    static final class Row {
        String key, show;
        int season;
        long episode;
        double position, total, updated;  // seconds
        boolean watched;
    }

    History(Context context) { super(context, "watched.db", null, 1); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE watch (key TEXT PRIMARY KEY, show TEXT, season INTEGER, episode INTEGER, position REAL, total REAL, watched INTEGER, updated REAL)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {}

    Map<String, Row> rows() {
        Map<String, Row> found = new HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT key, show, season, episode, position, total, watched, updated FROM watch", null)) {
            while (c.moveToNext()) {
                Row row = new Row();
                row.key = c.getString(0); row.show = c.getString(1); row.season = c.getInt(2); row.episode = c.getLong(3);
                row.position = c.getDouble(4); row.total = c.getDouble(5); row.watched = c.getInt(6) != 0; row.updated = c.getDouble(7);
                found.put(row.key, row);
            }
        }
        return found;
    }

    private void put(SQLiteDatabase db, String key, String show, int season, long episode, double position, double total, boolean watched, double updated) {
        ContentValues v = new ContentValues();
        v.put("key", key); v.put("show", show); v.put("season", season); v.put("episode", episode);
        v.put("position", position); v.put("total", total); v.put("watched", watched ? 1 : 0); v.put("updated", updated);
        db.insertWithOnConflict("watch", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /** Takes over rows from Kodi. Where both have one, the later wins. Returns how many were taken. */
    int bring(JSONArray rows) {
        Map<String, Row> own = rows();
        SQLiteDatabase db = getWritableDatabase();
        int taken = 0;
        db.beginTransaction();
        try {
            for (int n = 0; n < rows.length(); n++) {
                JSONObject r = rows.optJSONObject(n);
                if (r == null || r.optString("key").isEmpty()) continue;
                Row mine = own.get(r.optString("key"));
                if (mine != null && mine.updated >= r.optDouble("updated", 0)) continue;
                put(db, r.optString("key"), r.optString("show"), r.optInt("season"), r.optLong("episode"), r.optDouble("position", 0),
                        r.optDouble("total", 0), r.optInt("watched") != 0, r.optDouble("updated", 0));
                taken++;
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        return taken;
    }

    /** Carries over what was watched when files turn out to be another title. */
    void rename(String kind, String from, String to) {
        if (from.equals(to)) return;
        for (Row row : rows().values()) {
            if (!row.key.equals(kind + ":" + from) && !row.key.startsWith(kind + ":" + from + ":")) continue;
            move(row.key, kind + ":" + to + row.key.substring(kind.length() + 1 + from.length()), row.season, row.episode);
            getWritableDatabase().execSQL("UPDATE watch SET show = ? WHERE show = ?", new Object[] {to, from});
        }
    }

    /** Keeps what was watched of one thing under another name, unless that has its own history. */
    void move(String from, String to, int season, long episode) {
        getWritableDatabase().execSQL("UPDATE OR IGNORE watch SET key = ?, season = ?, episode = ? WHERE key = ?", new Object[] {to, season, episode, from});
    }

    void mark(Item item, boolean watched) {
        SQLiteDatabase db = getWritableDatabase();
        for (int n = 0; n < item.keys.size(); n++) {
            if (watched) put(db, item.keys.get(n), item.show, item.season, item.episodes.isEmpty() ? 0 : item.episodes.get(n), 0, 0, true, System.currentTimeMillis() / 1000.0);
            else db.delete("watch", "key = ?", new String[] {item.keys.get(n)});
        }
    }

    void markAll(List<Item> items, boolean watched) { for (Item item : items) mark(item, watched); }

    void clear(Item item) {
        for (String key : item.keys) {
            getWritableDatabase().delete("watch", "key = ? AND NOT watched", new String[] {key});
            getWritableDatabase().execSQL("UPDATE watch SET position = 0 WHERE key = ?", new Object[] {key});
        }
    }

    /** Saves where playing got to. Returns true if that counts as watched. */
    boolean played(Item item, double position, double total, boolean ended) {
        boolean done = total > 0 ? position / total >= (ended ? ENDED_AT : WATCHED_AT) : ended;
        if (done) mark(item, true);
        else if (position >= IGNORE_BELOW) {
            Row before = rows().get(item.keys.get(0));
            put(getWritableDatabase(), item.keys.get(0), item.show, item.season, item.episodes.isEmpty() ? 0 : item.episodes.get(0),
                    position, total, before != null && before.watched, System.currentTimeMillis() / 1000.0);
        }
        return done;
    }
}
