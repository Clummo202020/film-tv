package filmandtv.live;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** An Xtream codes login: what it answers, written out as a playlist. */
final class Xtream {
    /** The channels in the order of their groups, and within a group in the order they came. */
    static String playlist(String server, String user, String password, String groups, String channels) throws JSONException {
        Map<String, String> names = new LinkedHashMap<>();
        Map<String, List<JSONObject>> in = new LinkedHashMap<>();
        JSONArray all = new JSONArray(groups);
        for (int n = 0; n < all.length(); n++) {
            String id = all.getJSONObject(n).optString("category_id");
            names.put(id, all.getJSONObject(n).optString("category_name"));
            in.put(id, new ArrayList<>());
        }
        JSONArray each = new JSONArray(channels);
        for (int n = 0; n < each.length(); n++) {
            JSONObject one = each.getJSONObject(n);
            in.computeIfAbsent(one.optString("category_id"), x -> new ArrayList<>()).add(one);
        }
        StringBuilder out = new StringBuilder("#EXTM3U\n");
        for (Map.Entry<String, List<JSONObject>> group : in.entrySet()) for (JSONObject one : group.getValue()) {
            out.append("#EXTINF:-1 tvg-id=\"").append(clean(one, "epg_channel_id")).append("\" tvg-logo=\"").append(clean(one, "stream_icon"))
                    .append("\" group-title=\"").append(names.getOrDefault(group.getKey(), "Other").replace('"', '\'')).append("\",").append(clean(one, "name")).append('\n')
                    .append(server).append("/live/").append(user).append('/').append(password).append('/').append(one.optString("stream_id")).append(".ts\n");
        }
        return out.toString();
    }

    private static String clean(JSONObject one, String what) { return one.isNull(what) ? "" : one.optString(what).replace('"', '\'').replaceAll("\\s+", " ").trim(); }
}
