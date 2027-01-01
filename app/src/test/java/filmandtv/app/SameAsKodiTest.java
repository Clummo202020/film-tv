package filmandtv.app;

import static org.junit.Assert.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/** The app must give the answers that the Kodi add-on gives. */
public class SameAsKodiTest {
    private final JSONObject golden;

    public SameAsKodiTest() throws Exception { golden = new JSONObject(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(getClass().getResource("/golden.json").toURI())), StandardCharsets.UTF_8)); }

    private static List<String> keys(JSONObject from) { List<String> all = new ArrayList<>(); for (Iterator<String> i = from.keys(); i.hasNext(); ) all.add(i.next()); return all; }

    private static void same(JSONObject want, JSONObject got) throws Exception {
        for (String key : keys(want)) {
            Object a = want.get(key), b = got.get(key);
            if (a instanceof Number) assertEquals(key, ((Number) a).doubleValue(), ((Number) b).doubleValue(), 1e-9);
            else assertEquals(key + " in " + got, a.toString(), b.toString());
        }
    }

    @Test public void picksTheSameTitle() throws Exception {
        JSONArray all = golden.getJSONArray("picks");
        for (int n = 0; n < all.length(); n++) {
            JSONObject one = all.getJSONObject(n), found = Tmdb.pick(one.getJSONArray("results"), one.getString("kind"), one.getString("title"), one.getInt("year"));
            assertEquals(one.toString(), one.getLong("want"), found == null ? 0 : found.getLong("id"));
        }
    }

    @Test public void readsTheSameDetails() throws Exception {
        JSONArray all = golden.getJSONArray("details");
        for (int n = 0; n < all.length(); n++) {
            JSONObject one = all.getJSONObject(n), got = Tmdb.details(one.getString("kind"), one.getJSONObject("raw"), "GB");
            same(one.getJSONObject("want"), got);
            JSONArray seasons = new JSONArray();
            for (int i = 0; i < got.getJSONArray("seasons").length(); i++) { JSONObject x = got.getJSONArray("seasons").getJSONObject(i); seasons.put(new JSONArray(Arrays.asList(x.get("number"), x.get("name"), x.get("date"), x.get("count")))); }
            assertEquals(one.getJSONArray("seasons").toString(), seasons.toString());
        }
    }

    @Test public void readsTheSameEpisodes() throws Exception {
        JSONArray all = golden.getJSONArray("seasons");
        for (int n = 0; n < all.length(); n++) {
            JSONArray want = all.getJSONObject(n).getJSONArray("want"), got = Tmdb.episodes(all.getJSONObject(n).getJSONObject("raw"));
            assertEquals(want.length(), got.length());
            for (int e = 0; e < want.length(); e++) same(want.getJSONObject(e), got.getJSONObject(e));
        }
    }

    @Test public void placesTheSameRecordings() throws Exception {
        JSONArray all = golden.getJSONArray("places");
        for (int n = 0; n < all.length(); n++) {
            JSONObject one = all.getJSONObject(n), want = one.getJSONObject("want");
            List<JSONObject> files = new ArrayList<>();
            for (int i = 0; i < one.getJSONArray("files").length(); i++) files.add(one.getJSONArray("files").getJSONObject(i));
            files.sort(Comparator.comparing(f -> f.optString("recorded")));
            TreeMap<Integer, JSONArray> parts = new TreeMap<>();
            for (String k : keys(one.getJSONObject("parts"))) parts.put(Integer.parseInt(k), one.getJSONObject("parts").getJSONArray(k));
            TreeMap<String, String> a = new TreeMap<>(), b = new TreeMap<>();
            for (String k : keys(want)) a.put(k, want.getJSONArray(k).getInt(0) + "x" + want.getJSONArray(k).getInt(1));
            for (Map.Entry<JSONObject, int[]> e : Scanner.placeOne(files, one.getJSONArray("seasons"), parts).entrySet()) b.put(e.getKey().getString("name"), e.getValue()[0] + "x" + e.getValue()[1]);
            assertEquals(one.toString(), a, b);
        }
    }
}
