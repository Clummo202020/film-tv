package filmandtv.live;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** A recording: to come, being made, or made. Times are in milliseconds. */
final class Recording {
    static final int PLANNED = 0, GOING = 1, MADE = 2, FAILED = 3;

    /** One stretch without a break. */
    static final class Part { String file; long length, bytes; }

    String id = "", title = "", sub = "", text = "", channel = "", key = "", guide = "", logo = "", series = "", note = "";  // series is the title that it is recorded for
    long start, stop, before, after, began, ended, missing, position;
    int state, swaps;
    boolean live, test, seen, over;  // over: there is no supplier left for it
    final List<Part> parts = new ArrayList<>();

    long from() { return start - before; }
    long until() { return stop + after; }
    boolean due(long now) { return state <= GOING && from() <= now && until() > now; }
    long bytes() { long all = 0; synchronized (parts) { for (Part one : parts) all += one.bytes; } return all; }
    long length() { long all = 0; synchronized (parts) { for (Part one : parts) all += one.length; } return all; }

    /** What went wrong with it, in a few words, or "". */
    String trouble() {
        if (state == FAILED) return note.isEmpty() ? "Nothing was recorded" : note;
        String all = swaps == 0 ? "" : swaps == 1 ? "swapped once" : swaps == 2 ? "swapped twice" : "swapped " + swaps + " times";
        if (missing >= 10000) all += (all.isEmpty() ? "" : ", ") + (missing < 90000 ? missing / 1000 + " seconds" : Math.round(missing / 60000f) + " minutes") + " missing";
        if (!note.isEmpty()) all += (all.isEmpty() ? "" : ", ") + note;
        return all.isEmpty() ? "" : Character.toUpperCase(all.charAt(0)) + all.substring(1);
    }

    JSONObject json() throws JSONException {
        JSONArray files = new JSONArray();
        synchronized (parts) { for (Part one : parts) files.put(new JSONObject().put("file", one.file).put("length", one.length).put("bytes", one.bytes)); }
        return new JSONObject().put("id", id).put("title", title).put("sub", sub).put("text", text).put("channel", channel).put("key", key).put("guide", guide).put("logo", logo).put("series", series).put("note", note)
                .put("start", start).put("stop", stop).put("before", before).put("after", after).put("began", began).put("ended", ended).put("missing", missing).put("position", position)
                .put("state", state).put("swaps", swaps).put("live", live).put("test", test).put("seen", seen).put("over", over).put("parts", files);
    }

    static Recording of(JSONObject from) {
        Recording one = new Recording();
        one.id = from.optString("id"); one.title = from.optString("title"); one.sub = from.optString("sub"); one.text = from.optString("text"); one.channel = from.optString("channel"); one.key = from.optString("key");
        one.guide = from.optString("guide"); one.logo = from.optString("logo"); one.series = from.optString("series"); one.note = from.optString("note");
        one.start = from.optLong("start"); one.stop = from.optLong("stop"); one.before = from.optLong("before"); one.after = from.optLong("after"); one.began = from.optLong("began"); one.ended = from.optLong("ended");
        one.missing = from.optLong("missing"); one.position = from.optLong("position"); one.state = from.optInt("state"); one.swaps = from.optInt("swaps");
        one.live = from.optBoolean("live"); one.test = from.optBoolean("test"); one.seen = from.optBoolean("seen"); one.over = from.optBoolean("over");
        JSONArray files = from.optJSONArray("parts");
        for (int n = 0; files != null && n < files.length(); n++) {
            Part part = new Part();
            part.file = files.optJSONObject(n).optString("file");
            part.length = files.optJSONObject(n).optLong("length");
            part.bytes = files.optJSONObject(n).optLong("bytes");
            one.parts.add(part);
        }
        return one;
    }
}
