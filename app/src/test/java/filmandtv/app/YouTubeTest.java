package filmandtv.app;

import static org.junit.Assert.assertEquals;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

/** The app must make the same of YouTube's replies as the Kodi add-on does. */
public class YouTubeTest {
    private static final double NOW = 1767000000;

    private static final class Replies implements YouTube.Net {
        final JSONObject log;
        Replies(JSONObject log) { this.log = log; }

        private JSONObject reply(String address) throws IOException {
            try {
                URI u = new URI(address);
                TreeSet<String> parts = new TreeSet<>();
                for (String part : u.getRawQuery() == null ? new String[0] : u.getRawQuery().split("&")) if (!part.startsWith("key=")) parts.add(java.net.URLDecoder.decode(part, "UTF-8"));
                String name = u.getHost() + u.getPath() + "?" + String.join("&", parts);
                if (!log.has(name)) throw new AssertionError("asked for " + name);
                JSONObject one = log.getJSONObject(name);
                if (one.optInt("error") == 404) throw new FileNotFoundException();
                if (one.has("error")) throw new YouTube.Refused(one.getInt("error"), one.getString("body"));
                return one;
            } catch (java.net.URISyntaxException | JSONException e) { throw new AssertionError(e); }
        }
        @Override public String get(String address) throws IOException { return reply(address).optJSONObject("json").toString(); }
        @Override public int size(String address) throws IOException { return reply(address).optInt("size"); }
    }

    private static void same(String where, Object want, Object got) throws JSONException {
        if (want instanceof JSONObject) {
            List<String> names = new ArrayList<>();
            for (Iterator<String> i = ((JSONObject) want).keys(); i.hasNext(); ) names.add(i.next());
            assertEquals(where + " " + want + " " + got, names.size(), ((JSONObject) got).length());
            for (String name : names) { if (!((JSONObject) got).has(name)) throw new AssertionError(where + " has no " + name); same(where + "." + name, ((JSONObject) want).get(name), ((JSONObject) got).get(name)); }
        } else if (want instanceof JSONArray) {
            assertEquals(where + " " + want + " " + got, ((JSONArray) want).length(), ((JSONArray) got).length());
            for (int n = 0; n < ((JSONArray) want).length(); n++) same(where + "[" + n + "]", ((JSONArray) want).get(n), ((JSONArray) got).get(n));
        } else if (want instanceof Number) assertEquals(where, ((Number) want).doubleValue(), ((Number) got).doubleValue(), 1e-6);
        else assertEquals(where, String.valueOf(want).replace("[CR]", "\n"), String.valueOf(got));
    }

    private static JSONObject again(JSONObject made) throws JSONException { return new JSONObject(made.toString()); }
    private static Set<String> set(JSONArray from) { Set<String> all = new HashSet<>(); for (int n = 0; n < from.length(); n++) all.add(from.optString(n)); return all; }

    @Test public void makesTheSameOfIt() throws Exception {
        JSONArray worlds = new JSONArray(new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(getClass().getResource("/youtube.json").toURI())), StandardCharsets.UTF_8));
        for (int n = 0; n < worlds.length(); n++) {
            JSONObject w = worlds.getJSONObject(n);
            YouTube tube = new YouTube(new Replies(w.getJSONObject("log")), all -> all, "k", NOW, 0);
            String where = "world " + n;
            JSONObject first = again(tube.concerts("CONCERTS", new JSONObject(), w.getJSONObject("chosen")));
            same(where + " concerts", w.getJSONObject("first"), first);
            same(where + " concerts again", w.getJSONObject("again"), again(tube.concerts("CONCERTS", first, w.getJSONObject("chosen"))));
            Set<String> hidden = set(w.getJSONArray("hidden")), seen = set(w.getJSONArray("seen"));
            same(where + " channels", w.getJSONObject("c1"), again(tube.channels(w.getString("typed"), "CONCERTS", new JSONObject(), new HashSet<>(), hidden)));
            JSONObject second = again(tube.channels(w.getString("typed"), "CONCERTS", w.getJSONObject("two"), seen, hidden));
            same(where + " channels later", w.getJSONObject("c2"), second);
            List<String> shown = new ArrayList<>();
            for (JSONObject one : YouTube.toWatch(second, new HashSet<>(), new HashSet<>(), set(w.getJSONArray("only")))) shown.add(one.getString("id"));
            same(where + " row", w.getJSONArray("shown"), new JSONArray(shown));
            if (!w.isNull("late")) same(where + " page", w.getJSONArray("late"), again(new JSONObject().put("x", new JSONArray(tube.latest(new JSONObject().put("id", w.getString("channel")))))).getJSONArray("x"));
        }
    }
}
