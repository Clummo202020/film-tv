package filmandtv.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** New seasons of shows whose last season has been watched to the end: a list of them, and a notice when one is out. */
final class NewSeasons {
    private static final long DAY = 86400_000L;
    private static final int RECENT = 14;  // days: older ones are listed, without a notice
    private static final AtomicBoolean busy = new AtomicBoolean();

    static final class New {
        String id, title, date;  // the date is "" until there is one
        int season;

        String key() { return id + ":" + season; }

        /** It can usually be had here the day after it is first shown. */
        boolean isOut(LocalDate today) { return !date.isEmpty() && LocalDate.parse(date).isBefore(today); }

        String when(LocalDate today) {
            if (date.isEmpty()) return "Season " + season + ", no date yet";
            return "Season " + season + (isOut(today) ? ", out since " : LocalDate.parse(date).equals(today) ? ", starts today, " : ", coming on ") + Library.day(date);
        }
    }

    /** The next season of a show, or null if there is nothing to say. Kept has {title, seasons: [[number, date, episodes]]}, and had is the newest season in the files. */
    static New next(String id, JSONObject kept, Collection<History.Row> watched, int had) {
        int season = 0;
        long episode = 0;
        for (History.Row row : watched) {
            if (!row.watched || row.season < 1 || row.season >= 9999) continue;
            if (row.season > season) { season = row.season; episode = 0; }
            if (row.season == season) episode = Math.max(episode, row.episode);
        }
        JSONArray seasons = kept.optJSONArray("seasons");
        if (season == 0 || seasons == null) return null;
        New found = null;
        for (int n = 0; n < seasons.length(); n++) {
            JSONArray one = seasons.optJSONArray(n);
            int number = one.optInt(0);
            if (number == season && episode < one.optInt(2)) return null;  // it has not been finished
            if (number <= season || found != null && number >= found.season) continue;
            found = new New();
            found.id = id;
            found.title = kept.optString("title");
            found.season = number;
            found.date = one.optString(1).matches("\\d{4}-\\d\\d-\\d\\d") ? one.optString(1) : "";
        }
        return found == null || had >= found.season ? null : found;
    }

    private static File file(Context context) { return new File(context.getFilesDir(), "seasons.json"); }

    private static JSONObject held(Context context) {
        try { if (file(context).exists()) return new JSONObject(new String(Library.read(file(context)), StandardCharsets.UTF_8)); }
        catch (IOException | JSONException e) { Log.i("FilmTV", "seasons: " + e); }
        return new JSONObject();
    }

    private static Map<String, List<History.Row>> watched() {
        Map<String, List<History.Row>> shows = new HashMap<>();
        for (History.Row row : Library.get().history.rows().values()) if (row.show.matches("\\d+")) shows.computeIfAbsent(row.show, k -> new ArrayList<>()).add(row);
        return shows;
    }

    private static SharedPreferences settings(Context context) { return context.getSharedPreferences("settings", Context.MODE_PRIVATE); }
    private static Set<String> set(Context context, String name) { return new HashSet<>(settings(context).getStringSet(name, new HashSet<>())); }

    private static void add(Context context, String name, String one) {
        Set<String> all = set(context, name);
        all.add(one);
        settings(context).edit().putStringSet(name, all).apply();
    }

    /** What is known now: those that are coming, soonest first, then those that are out, newest first. */
    private static List<New> all(Context context) {
        JSONObject held = held(context);
        Set<String> quiet = set(context, "seasons_quiet");
        Map<String, Integer> newest = Library.get().newest();
        List<New> found = new ArrayList<>();
        for (Map.Entry<String, List<History.Row>> show : watched().entrySet()) {
            JSONObject kept = held.optJSONObject(show.getKey());
            New one = kept == null || quiet.contains(show.getKey()) ? null : next(show.getKey(), kept, show.getValue(), newest.getOrDefault(show.getKey(), 0));
            if (one != null) found.add(one);
        }
        LocalDate today = LocalDate.now();
        List<New> out = new ArrayList<>(found);
        out.removeIf(one -> !one.isOut(today));
        found.removeAll(out);
        found.sort(Comparator.comparing((New one) -> one.date.isEmpty() ? "9999" : one.date).thenComparing(one -> one.title));
        out.sort(Comparator.comparing((New one) -> one.date).reversed());
        found.addAll(out);
        return found;
    }

    /** Asks TMDB about the shows that it is time to ask about: every day for one that goes on, and now and then for one that has ended. */
    private static void update(Context context) throws JSONException {
        JSONObject held = held(context);
        Tmdb tmdb = Scanner.tmdb(context);
        int asked = 0;
        long now = System.currentTimeMillis();
        for (String id : watched().keySet()) {
            JSONObject before = held.optJSONObject(id);
            boolean over = before != null && before.optString("status").matches("Ended|Canceled");
            if (before != null && now - before.optLong("asked") < (over ? 30 : 1) * DAY - DAY / 24) continue;
            try {
                JSONObject raw = tmdb.ask("/tv/" + id);
                JSONArray seasons = new JSONArray(), all = raw.optJSONArray("seasons");
                for (int n = 0; all != null && n < all.length(); n++) {
                    JSONObject one = all.getJSONObject(n);
                    seasons.put(new JSONArray().put(one.optInt("season_number")).put(one.isNull("air_date") ? "" : one.optString("air_date")).put(one.optInt("episode_count")));
                }
                held.put(id, new JSONObject().put("title", raw.optString("name")).put("status", raw.optString("status")).put("asked", now).put("seasons", seasons));
            } catch (java.io.FileNotFoundException e) { held.put(id, new JSONObject().put("status", "Ended").put("asked", now));  // it is not there any more
            } catch (IOException e) { Log.i("FilmTV", "seasons: " + e); break; }
            asked++;
        }
        try { if (asked > 0) Library.write(file(context), held); } catch (IOException e) { Log.i("FilmTV", "seasons: " + e); }
        Log.i("FilmTV", "seasons: asked about " + asked + " shows, " + all(context).size() + " to come or to see");
    }

    /** Once a day: looks for new seasons, and says which have just come out. */
    static void daily(Activity on) {
        Context context = on.getApplicationContext();
        if (!Library.get().setting("new_seasons") || settings(context).getString("tmdb_key", "").isEmpty() || !busy.compareAndSet(false, true)) return;
        new Thread(() -> {
            try {
                if (System.currentTimeMillis() - settings(context).getLong("seasons_asked", 0) > DAY / 2) {
                    update(context);
                    settings(context).edit().putLong("seasons_asked", System.currentTimeMillis()).apply();
                }
                Set<String> told = set(context, "seasons_told");
                LocalDate today = LocalDate.now();
                List<New> fresh = new ArrayList<>(all(context));
                fresh.removeIf(one -> !one.isOut(today) || LocalDate.parse(one.date).isBefore(today.minusDays(RECENT)) || told.contains(one.key()));
                if (!fresh.isEmpty()) on.runOnUiThread(() -> tell(on, fresh));
            } catch (JSONException e) { Log.e("FilmTV", "seasons", e); }
            finally { busy.set(false); }
        }).start();
    }

    private static void tell(Activity on, List<New> fresh) {
        if (on.isDestroyed() || on.isFinishing() || !on.hasWindowFocus()) return;  // something else is on, so it can wait for the next time
        StringBuilder text = new StringBuilder();
        for (New one : fresh) text.append(text.length() == 0 ? "" : "\n\n").append(one.title).append("\nSeason ").append(one.season).append(" has started. Episode 1 was first shown on ").append(Library.day(one.date)).append(", so it should be available.");
        new AlertDialog.Builder(on).setTitle(fresh.size() == 1 ? "New season" : "New seasons").setMessage(text)
                .setPositiveButton("OK", (d, n) -> { for (New one : fresh) add(on, "seasons_told", one.key()); }).setCancelable(false).show();  // until then it comes back each time
    }

    /** The list, for Settings. */
    static void show(Activity on) {
        Context context = on.getApplicationContext();
        new Thread(() -> {
            List<New> all = all(context);
            on.runOnUiThread(() -> {
                if (on.isDestroyed()) return;
                if (all.isEmpty()) { Toast.makeText(on, "There is nothing new for the shows you've finished.", Toast.LENGTH_LONG).show(); return; }
                LocalDate today = LocalDate.now();
                CharSequence[] names = new CharSequence[all.size()];
                for (int n = 0; n < names.length; n++) {
                    String title = all.get(n).title;
                    android.text.SpannableString one = new android.text.SpannableString(title + "\n" + all.get(n).when(today));
                    one.setSpan(new android.text.style.ForegroundColorSpan(Look.GREY), title.length(), one.length(), 0);
                    one.setSpan(new android.text.style.RelativeSizeSpan(0.82f), title.length(), one.length(), 0);
                    names[n] = one;
                }
                new AlertDialog.Builder(on).setTitle("New seasons").setItems(names, (d, n) -> new AlertDialog.Builder(on).setTitle(all.get(n).title)
                        .setItems(new String[] {"Stop telling me about this show", "Back to the list"}, (x, i) -> { if (i == 0) add(context, "seasons_quiet", all.get(n).id); show(on); }).show()).show();
            });
        }).start();
    }

    private NewSeasons() {}
}
