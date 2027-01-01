package filmandtv.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Finds and downloads English subtitles from OpenSubtitles.com, with the same rules as the Kodi add-on. Slow: not for the main thread. */
final class OpenSub {
    private static final int I = Pattern.CASE_INSENSITIVE, CHUNK = 65536;
    private static final String AGENT = "FilmAndTV v0.12";
    private static final String[][] SOURCES = {{"bluray", "blu-?ray|b[dr]-?rip|remux|uhd"}, {"web", "web|amzn|nf|dsnp|hmax|atvp|hulu"}, {"tv", "[hp]dtv|dsr"}, {"dvd", "dvd"}};
    private static final Pattern CUTS = Pattern.compile("(?<![a-z])(extended|director'?s|unrated|uncut|theatrical|final[ ._-]cut|imax|special[ ._-]edition)(?![a-z])", I);
    private static final Pattern SIZES = Pattern.compile("(?<!\\d)(2160|1080|720|576|480)[pi]|(?<![a-z0-9])(4k|uhd)(?![a-z0-9])", I);
    private static final Pattern FILE_TYPE = Pattern.compile("\\.(?:mkv|mp4|m4v|avi|mov|wmv|mpe?g|m?2?ts|srt|sub)$", I), GROUP = Pattern.compile("-([a-z0-9]{2,20})(?:[ .]?\\[[^\\]]*\\])?$", I);

    /** An error whose text is for the user. */
    static final class Problem extends IOException { Problem(String what) { super(what); } }
    private static final class NotIn extends IOException { }

    static final class Found {
        long file, downloads;
        String release;
        boolean exact, same, cut, group, size, deaf;

        /** Why it may fit, for a list. */
        String about() {
            String fit = exact ? "made for this file" : !cut ? "a different cut" : group ? "same release group" : same ? "same kind of release" : "";
            return (fit.isEmpty() ? "" : fit + ", ") + (deaf ? "for the hard of hearing, " : "") + Library.count((int) downloads, "download");
        }
    }

    // ---- names

    static String source(String text) {
        for (String[] one : SOURCES) if (Pattern.compile("(?<![a-z])(?:" + one[1] + ")").matcher(text.toLowerCase(Locale.ROOT)).find()) return one[0];
        return "";
    }

    static String group(String text) {
        Matcher in = GROUP.matcher(FILE_TYPE.matcher(text.trim()).replaceAll(""));
        String name = in.find() ? in.group(1).toLowerCase(Locale.ROOT) : "";
        return name.matches("dl|rip|ray|hd|ma|es|x|cut|edition|\\d+") ? "" : name;
    }

    static Set<String> cut(String text) {
        Set<String> found = new HashSet<>();
        Matcher in = CUTS.matcher(text);
        while (in.find()) found.add(in.group(1).toLowerCase(Locale.ROOT).replaceAll("[^a-z]", ""));
        found.remove("theatrical");
        found.remove("imax");
        return found;
    }

    private static String resolution(String text) { Matcher in = SIZES.matcher(text); return !in.find() ? "" : in.group(1) == null ? "2160" : in.group(1); }

    /** The search for a film or an episode. Null if it can't be looked up. */
    static TreeMap<String, String> query(Item item, boolean forced, String code) {
        if (!item.id.matches("\\d+") || !item.show.isEmpty() && item.season > 999) return null;
        TreeMap<String, String> wanted = new TreeMap<>();
        wanted.put("languages", "en");
        wanted.put("foreign_parts_only", forced ? "only" : "exclude");
        wanted.put("ai_translated", "exclude");
        wanted.put("machine_translated", "exclude");
        if (!code.isEmpty()) wanted.put("moviehash", code);
        if (item.show.isEmpty()) { wanted.put("tmdb_id", item.id); return wanted; }
        wanted.put("parent_tmdb_id", item.id);
        wanted.put("season_number", String.valueOf(item.season));
        wanted.put("episode_number", String.valueOf(item.episodes.get(0)));
        return wanted;
    }

    /** The results, best first. */
    static List<Found> ranked(JSONObject reply, String name) {
        List<Found> results = new ArrayList<>();
        String here = source(name), makers = group(name), size = resolution(name);
        JSONArray all = reply.optJSONArray("data");
        for (int n = 0; all != null && n < all.length(); n++) {
            JSONObject info = all.optJSONObject(n) == null ? null : all.optJSONObject(n).optJSONObject("attributes");
            JSONArray files = info == null ? null : info.optJSONArray("files");
            if (files == null || files.length() != 1 || files.optJSONObject(0).optLong("file_id") == 0) continue;  // some are split over several discs
            Found one = new Found();
            one.file = files.optJSONObject(0).optLong("file_id");
            one.release = text(info, "release").isEmpty() ? text(files.optJSONObject(0), "file_name") : text(info, "release");
            if (one.release.isEmpty()) one.release = "Unnamed";
            String from = source(one.release);
            one.exact = info.optBoolean("moviehash_match");
            one.same = !here.isEmpty() && from.equals(here);
            one.cut = cut(one.release).equals(cut(name));
            one.group = !makers.isEmpty() && group(one.release).equals(makers) && (from.isEmpty() || from.equals(here));
            one.size = !size.isEmpty() && resolution(one.release).equals(size);
            one.deaf = info.optBoolean("hearing_impaired");
            one.downloads = info.optLong("download_count");
            results.add(one);
        }
        results.sort(Comparator.comparing((Found r) -> !r.exact).thenComparing(r -> !r.cut).thenComparing(r -> !r.group).thenComparing(r -> !r.same).thenComparing(r -> r.deaf).thenComparing(r -> !r.size).thenComparing(r -> -r.downloads));
        return results;
    }

    private static String text(JSONObject from, String name) { return from.isNull(name) ? "" : from.optString(name); }

    /** OpenSubtitles' fingerprint of a video, from its size and its two ends. */
    static String code(File video) {
        long size = video.length(), total = size;
        if (size < CHUNK * 2) return "";
        byte[] data = new byte[CHUNK];
        try (RandomAccessFile in = new RandomAccessFile(video, "r")) {
            for (long start : new long[] {0, size - CHUNK}) {
                in.seek(start);
                in.readFully(data);
                ByteBuffer all = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
                while (all.hasRemaining()) total += all.getLong();
            }
        } catch (IOException e) { return ""; }
        return String.format("%016x", total);
    }

    // ---- the service

    private final Context context;
    private final SharedPreferences settings;
    private final String base;

    OpenSub(Context context) {
        this.context = context;
        settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
        base = settings.getString("os_base", "");
    }

    private String get(String name) { return settings.getString(name, "").trim(); }

    /** Whether the user's details are all filled in. */
    boolean ready() { return !get("os_key").isEmpty() && !get("os_user").isEmpty() && !settings.getString("os_password", "").isEmpty(); }

    private JSONObject call(String address, JSONObject body, String token) throws IOException {
        int code;
        try {
            HttpURLConnection link = (HttpURLConnection) new URL(address).openConnection();
            link.setConnectTimeout(10000);
            link.setReadTimeout(10000);
            String[] headers = {"Api-Key", get("os_key"), "User-Agent", AGENT, "Accept", "application/json", "Content-Type", "application/json"};
            for (int n = 0; n < headers.length; n += 2) link.setRequestProperty(headers[n], headers[n + 1]);
            if (!token.isEmpty()) link.setRequestProperty("Authorization", "Bearer " + token);
            try {
                if (body != null) {
                    link.setDoOutput(true);
                    try (OutputStream out = link.getOutputStream()) { out.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
                }
                code = link.getResponseCode();
                if (code == 200) return new JSONObject(new String(bytes(link.getInputStream()), StandardCharsets.UTF_8));
            } finally { link.disconnect(); }
        } catch (IOException | JSONException e) { throw new Problem("OpenSubtitles could not be reached."); }
        if ((code == 400 || code == 401) && address.endsWith("/login")) throw new Problem("OpenSubtitles did not accept your username or password. Use your username, not your email.");
        if (code == 401) throw new NotIn();
        throw new Problem(code == 403 ? "OpenSubtitles did not accept your API key. Check it in Settings." : code == 406 ? "You have used today's free downloads from OpenSubtitles."
                : code == 429 ? "OpenSubtitles is busy. Try again in a minute." : "OpenSubtitles returned error " + code + ".");
    }

    private static byte[] bytes(InputStream from) throws IOException {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        byte[] part = new byte[16384];
        try (InputStream in = from) { for (int n; (n = in.read(part)) > 0 && all.size() < 5_000_000; ) all.write(part, 0, n); }
        return all.toByteArray();
    }

    List<Found> search(Item item, boolean forced) throws IOException {
        File video = new File(item.path);
        TreeMap<String, String> wanted = query(item, forced, code(video));
        if (wanted == null) return new ArrayList<>();
        StringBuilder address = new StringBuilder((base.isEmpty() ? "https://api.opensubtitles.com" : base) + "/api/v1/subtitles?");
        for (Map.Entry<String, String> one : wanted.entrySet()) address.append(one.getKey()).append('=').append(URLEncoder.encode(one.getValue(), "UTF-8")).append('&');
        try { return ranked(call(address.substring(0, address.length() - 1), null, ""), video.getName()); }
        catch (NotIn e) { throw new Problem("OpenSubtitles did not accept your API key. Check it in Settings."); }
    }

    /** Logs in. Kept for half a day, as logging in too often is refused. */
    void login() throws IOException {
        JSONObject reply;
        try { reply = call((base.isEmpty() ? "https://api.opensubtitles.com" : base) + "/api/v1/login", new JSONObject().put("username", get("os_user")).put("password", settings.getString("os_password", "")), ""); }
        catch (JSONException e) { throw new Problem("OpenSubtitles could not be reached."); }
        String host = text(reply, "base_url").toLowerCase(Locale.ROOT).replace("https://", "").split("/")[0].replaceAll("[^a-z0-9.-]", "");
        if (!host.endsWith(".opensubtitles.com")) host = "api.opensubtitles.com";
        settings.edit().putString("os_token", text(reply, "token")).putString("os_host", host).putString("os_as", get("os_user")).putLong("os_until", System.currentTimeMillis() + 43_200_000).apply();
    }

    byte[] download(long file) throws IOException {
        JSONObject reply = null;
        for (int n = 0; n < 2 && reply == null; n++) {
            if (settings.getLong("os_until", 0) < System.currentTimeMillis() || !get("os_as").equals(get("os_user"))) login();
            try { reply = call((base.isEmpty() ? "https://" + get("os_host") : base) + "/api/v1/download", new JSONObject().put("file_id", file).put("sub_format", "srt"), get("os_token")); }
            catch (NotIn e) { settings.edit().remove("os_until").apply(); }  // the login has run out
            catch (JSONException e) { throw new Problem("OpenSubtitles could not be reached."); }
        }
        if (reply == null) throw new Problem("OpenSubtitles did not accept your login. Check it in Settings.");
        String link = text(reply, "link");
        if (!link.startsWith("https://") && (base.isEmpty() || !link.startsWith(base))) throw new Problem("OpenSubtitles did not give a download.");
        byte[] data;
        try {
            HttpURLConnection from = (HttpURLConnection) new URL(link).openConnection();
            from.setConnectTimeout(10000);
            from.setReadTimeout(10000);
            from.setRequestProperty("User-Agent", AGENT);
            try { data = bytes(from.getInputStream()); } finally { from.disconnect(); }
        } catch (IOException e) { throw new Problem("The subtitles could not be downloaded."); }
        if (!Srt.text(data).contains("-->")) throw new Problem("The download was not a subtitle file.");
        return Srt.text(data).getBytes(StandardCharsets.UTF_8);
    }

    // ---- where they are kept

    /** Next to the video, or in the app's own folder if that can't be written to. */
    private static File[] places(Context context, File video, boolean forced) {
        String name = video.getName(), ending = (name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : name) + (forced ? ".en.forced.srt" : ".en.srt");
        return new File[] {new File(video.getParentFile(), ending), new File(new File(context.getFilesDir(), "subtitles/" + Integer.toHexString(name.hashCode())), ending)};
    }

    File save(File video, boolean forced, byte[] data) throws IOException {
        for (File place : places(context, video, forced)) {
            place.getParentFile().mkdirs();
            try (FileOutputStream out = new FileOutputStream(place)) { out.write(data); return place; }
            catch (IOException e) { /* try the other */ }
        }
        throw new Problem("The subtitles could not be saved.");
    }

    /** The subtitle files that go with a video. */
    static List<File> beside(Context context, File video) {
        List<File> found = new ArrayList<>();
        String[] names = video.getParentFile() == null ? null : video.getParentFile().list();
        if (names != null) for (String name : Removal.subtitlesOf(video.getName(), java.util.Arrays.asList(names))) if (name.toLowerCase(Locale.ROOT).endsWith(".srt")) found.add(new File(video.getParentFile(), name));
        for (boolean forced : new boolean[] {true, false}) { File own = places(context, video, forced)[1]; if (own.exists()) found.add(own); }
        found.sort(Comparator.comparing(File::getName));
        return found;
    }

    /** Whether it was looked for lately and there was nothing that fits. */
    boolean looked(File video) { return System.currentTimeMillis() - all().optLong(video.getName()) < 14 * 86400_000L; }

    void looking(File video) {
        JSONObject all = all(), kept = new JSONObject();
        try {
            for (java.util.Iterator<String> i = all.keys(); i.hasNext(); ) { String name = i.next(); if (System.currentTimeMillis() - all.optLong(name) < 14 * 86400_000L) kept.put(name, all.optLong(name)); }
            settings.edit().putString("os_looked", kept.put(video.getName(), System.currentTimeMillis()).toString()).apply();
        } catch (JSONException e) { /* it will look again */ }
    }

    private JSONObject all() { try { return new JSONObject(settings.getString("os_looked", "{}")); } catch (JSONException e) { return new JSONObject(); } }
}
