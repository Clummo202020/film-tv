package filmandtv.app;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Where the recap and intro of an episode are, and whether a film has a scene after its credits. The same rules as the Kodi add-on. */
final class Skips {
    static final String[] KINDS = {"intro", "recap"};
    private static final Map<String, Pattern> NAMES = new HashMap<>();
    private static final Pattern CREDITS = Pattern.compile("(?:end |closing |main )?(?:credits?|end titles?)(?: roll)?", Pattern.CASE_INSENSITIVE);
    static {
        NAMES.put("recap", Pattern.compile("recap|previously(?: on.*)?", Pattern.CASE_INSENSITIVE));
        NAMES.put("intro", Pattern.compile("intro|introduction|opening|opening credits|opening titles|title sequence|main titles?|titles|op", Pattern.CASE_INSENSITIVE));
    }

    /** One of a file's chapters: where it starts, in seconds. */
    static final class Mark {
        final double start;
        final String name;
        Mark(double start, String name) { this.start = start; this.name = name; }
    }

    /** {start, end} in seconds, or null if it can't be right for this file. */
    private static JSONArray sensible(String kind, double start, double end, double total) throws JSONException {
        start = Math.max(0, start);
        double length = end - start;
        if (length < 5 || length > (kind.equals("intro") ? 300 : 480) || total > 0 && end > total / 2) return null;
        return new JSONArray().put(Math.rint(start * 10) / 10).put(Math.rint(end * 10) / 10);
    }

    /** {"intro": [start, end], "recap": ...}, leaving out what is not known. */
    static JSONObject fromChapters(List<Mark> marks, double total) throws JSONException {
        JSONObject found = new JSONObject();
        List<String> met = new ArrayList<>();
        for (int n = 0; n + 1 < marks.size(); n++) for (String kind : KINDS) {
            if (met.contains(kind) || !NAMES.get(kind).matcher(marks.get(n).name.trim()).matches()) continue;
            met.add(kind);
            JSONArray place = sensible(kind, marks.get(n).start, marks.get(n + 1).start, total);
            if (place != null) found.put(kind, place);
        }
        return found;
    }

    /** The entries for one kind of part. The services differ in giving one or several. */
    private static List<JSONObject> parts(JSONObject reply, String name) {
        List<JSONObject> found = new ArrayList<>();
        JSONArray several = reply.optJSONArray(name);
        for (int n = 0; several != null && n < several.length(); n++) if (several.optJSONObject(n) != null) found.add(several.optJSONObject(n));
        if (reply.optJSONObject(name) != null) found.add(reply.optJSONObject(name));
        return found;
    }

    /** Adds what a service's reply about an episode says and is not known yet. */
    static void add(JSONObject found, JSONObject reply, double total) throws JSONException {
        for (String kind : KINDS) for (JSONObject part : parts(reply, kind)) {
            double end = part.optDouble("end_ms", 0);
            if (found.has(kind) || !(end > 0)) continue;
            JSONArray place = sensible(kind, number(part, "start_ms") / 1000, end / 1000, total);
            if (place != null) found.put(kind, place);
        }
    }

    private static double number(JSONObject part, String name) { double d = part.optDouble(name, 0); return Double.isNaN(d) ? 0 : d; }

    /** {"credits": seconds or 0, "after": seconds or 0, "during": yes or no, "scene": yes or no} from all the replies about a film. */
    static JSONObject filmEnd(List<JSONObject> replies, List<Mark> marks, double total) throws JSONException {
        double credits = 0, after = 0;
        boolean during = false, scene = false;
        for (Mark mark : marks) if (credits == 0 && mark.start > total / 2 && CREDITS.matcher(mark.name.trim()).matches()) credits = mark.start;
        for (JSONObject reply : replies) {
            for (JSONObject word : parts(reply, "keywords")) {
                during |= word.optString("name").equals("duringcreditsstinger");
                scene |= word.optString("name").equals("aftercreditsstinger");
            }
            List<JSONObject> ends = parts(reply, "credits");
            ends.addAll(parts(reply, "outro"));
            for (JSONObject part : ends) {
                double start = number(part, "start_ms") / 1000;
                if (credits == 0 && total / 2 < start && start < total - 20) credits = Math.rint(start);
            }
            for (JSONObject part : parts(reply, "post_credits")) {
                double start = number(part, "start_ms") / 1000;
                if (total / 2 < start && start < total - 3) after = Math.rint(start);
            }
        }
        scene |= after > 0;
        if (after <= credits) after = 0;  // they don't fit together, so are not both for this version
        return new JSONObject().put("credits", credits).put("after", after).put("during", during).put("scene", scene);
    }

    /** What to say about a film's credits, or "" if there is nothing to stay for. */
    static String note(JSONObject end) {
        boolean during = end.optBoolean("during"), scene = end.optBoolean("scene");
        if (!during && !scene) return "";
        String text = during && scene ? "Scenes during and after the credits" : "Scene " + (during ? "during" : "after") + " the credits";
        long after = (long) end.optDouble("after", 0);
        return after > 0 ? text + String.format(Locale.UK, ", at %d:%02d:%02d", after / 3600, after / 60 % 60, after % 60) : text;
    }

    /** When to say it, in seconds. Credits are most often the last seven percent or so. */
    static double noteAt(JSONObject end, double total) { double credits = end.optDouble("credits", 0); return credits > 0 ? credits : total * 0.93; }

    private Skips() {}
}
