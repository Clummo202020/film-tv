package filmandtv.app;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.text.Normalizer;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** A playlist of concerts with the artists' artwork, and new videos from the channels the user subscribes to. The same rules as the Kodi add-on. */
final class YouTube {
    static final String THUMBS = "https://i.ytimg.com/vi/";
    private static final String API = "https://www.googleapis.com/youtube/v3/", ARTISTS = "https://www.theaudiodb.com/api/v1/json/123/search.php?s=", DEEZER = "https://api.deezer.com/search/artist?limit=5&q=";
    private static final int I = Pattern.CASE_INSENSITIVE;
    private static final Pattern SPLIT = Pattern.compile("\\s+[-\u2013\u2014|/@:]+\\s+|:\\s+|\\s+(?=live (?:at|in|from|on)\\b)", I);
    private static final Pattern JUNK = Pattern.compile("[\\[(]?\\b(?:full (?:concert|set|show|gig|performance|live show)|complete (?:concert|show)|official (?:video|audio)|"
            + "pro[ -]?shot|remastered|hd|hq|4k|uhd|1080p|720p)\\b[\\])]?", I);
    private static final Pattern DATE = Pattern.compile("\\b(\\d{1,2})[/.-](\\d{1,2})[/.-]((?:19|20)\\d{2})\\b"), YEAR = Pattern.compile("\\b((?:19|20)\\d{2})\\b");
    private static final String NOT = "[^\\p{L}\\p{N}_]";
    private static final Pattern STAMP = Pattern.compile("^" + NOT + "*((?:\\d{1,2}:)?\\d{1,2}:\\d{2})" + NOT + "+(.*)$"), NUMBERED = Pattern.compile("^" + NOT + "*\\d{1,2}[.)]\\s+(.*)$");
    private static final Pattern LENGTH = Pattern.compile("P(?:(\\d+)D)?T?(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?");
    private static final int SHORT = 180, KEEP_ARTIST = 60 * 86400, RECENT = 30 * 86400;

    /** How it reads from the internet. Raises FileNotFoundException for 404, and Refused for other errors. */
    interface Net {
        String get(String address) throws IOException;
        int size(String address) throws IOException;
    }

    /** Puts an artist's backgrounds in order of how well they suit the screen. */
    interface Rank { List<String> best(List<String> addresses); }

    static final class Refused extends IOException {
        final int code;
        final String body;
        Refused(int code, String body) { super("error " + code); this.code = code; this.body = body; }
    }

    /** Something that the user has to put right. */
    static final class Problem extends IOException { Problem(String what) { super(what); } }

    private final Net net;
    private final Rank rank;
    private final String key;
    private final double now;  // seconds
    private final int pause;

    YouTube(Net net, Rank rank, String key, double now, int pause) { this.net = net; this.rank = rank; this.key = key; this.now = now; this.pause = pause; }

    // ---- words

    static String playlist(String text) {
        Matcher in = Pattern.compile("[?&]list=([\\w-]+)").matcher(text.trim());
        return in.find() ? in.group(1) : text.trim().matches("[\\w-]{10,}") ? text.trim() : "";
    }

    static String simple(String text) {
        text = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFKD).toLowerCase(Locale.ROOT).replace("\u00DF", "ss").replace("&", "and");
        StringBuilder kept = new StringBuilder();
        text.codePoints().filter(c -> Character.isLetterOrDigit(c) || c == ' ').forEach(kept::appendCodePoint);
        return kept.toString().replaceFirst("^the ", "").trim().replaceAll(" +", " ");
    }

    static String neat(String text) {
        text = JUNK.matcher(text).replaceAll(" ").replaceAll("[\\[(]\\s*[\\])]", " ").replaceAll("[\\[(]((?:19|20)\\d{2})[\\])]", "$1").replaceAll("\\s+", " ")
                .replaceAll("^[ \\-|/@:,\u2013\u2014]+|[ \\-|/@:,\u2013\u2014]+$", "");
        if (text.length() <= 4 || !text.equals(text.toLowerCase(Locale.ROOT)) && !text.equals(text.toUpperCase(Locale.ROOT))) return text;
        StringBuilder title = new StringBuilder();
        boolean inside = false;
        for (char c : text.toCharArray()) { title.append(inside ? Character.toLowerCase(c) : Character.toTitleCase(c)); inside = Character.isLetter(c); }
        return title.toString();
    }

    /** {artist, the rest} from a title. The artist is empty if there is nothing to split it at. */
    static String[] split(String title) {
        String[] parts = SPLIT.split(title, 2);
        return parts.length == 2 && !neat(parts[0]).isEmpty() ? new String[] {neat(parts[0]), neat(parts[1])} : new String[] {"", neat(title)};
    }

    private static int seconds(String stamp) { int total = 0; for (String part : stamp.split(":")) total = total * 60 + Integer.parseInt(part); return total; }

    static int duration(String text) {
        Matcher in = LENGTH.matcher(text == null ? "" : text);
        if (!in.matches()) return 0;
        int[] n = new int[4];
        for (int i = 0; i < 4; i++) n[i] = in.group(i + 1) == null ? 0 : Integer.parseInt(in.group(i + 1));
        return ((n[0] * 24 + n[1]) * 60 + n[2]) * 60 + n[3];
    }

    private static String[] lines(String text) { return (text == null ? "" : text).split("\\r\\n|[\\n\\r\u000B\u000C\u0085\u2028\u2029]"); }

    private static JSONObject video(String id, String title, String text, int exact) throws JSONException {
        title = title.trim();
        List<String> intro = new ArrayList<>();
        JSONArray songs = new JSONArray();
        int length = 0;
        for (String line : lines(text)) {
            line = line.trim();
            Matcher stamped = STAMP.matcher(line), numbered = NUMBERED.matcher(line);
            boolean timed = stamped.matches();
            if (timed || numbered.matches()) {
                String song = timed ? stamped.group(2) : numbered.group(1);
                if (timed && Pattern.compile("^(?:the )?end\\b", I).matcher(song).find()) length = seconds(stamped.group(1));
                else if (!song.isEmpty() && !Pattern.compile("^(?:intro|outro|start)\\b", I).matcher(song).find()) songs.put(song.trim());
            } else if (!line.isEmpty() && songs.length() == 0 && !Pattern.compile("https?://|^#|^set ?list|big thanks|subscribe", I).matcher(line).find()) intro.add(line);
        }
        String[] parts = split(title);
        int year = 0;
        String date = "", show = parts[1];
        Matcher day = DATE.matcher(title), years = YEAR.matcher(title);
        while (years.find()) year = Integer.parseInt(years.group(1));
        if (day.find()) {
            int d = Integer.parseInt(day.group(1)), m = Integer.parseInt(day.group(2));
            if (m >= 1 && m <= 12 && d >= 1 && d <= 31) { year = Integer.parseInt(day.group(3)); date = String.format(Locale.ROOT, "%d-%02d-%02d", year, m, d); show = neat(DATE.matcher(show).replaceAll(" ")); }
        }
        return new JSONObject().put("id", id).put("full", title).put("artist", parts[0]).put("show", show).put("year", year).put("date", date)
                .put("plot", String.join(" ", intro)).put("songs", songs).put("length", exact > 0 ? exact : length);
    }

    /** The start of a description, without its links, chapters and tags. */
    static String summary(String text) {
        List<String> kept = new ArrayList<>();
        int size = 0;
        for (String line : lines(text)) {
            line = line.trim();
            if (!line.isEmpty() && !Pattern.compile("https?://|www\\.|^#", I).matcher(line).find() && !STAMP.matcher(line).matches()) { kept.add(line); size += line.codePointCount(0, line.length()); }
            if (size > 700) break;
        }
        return String.join("\n", kept);
    }

    // ---- asking

    private static String escape(String text) { try { return URLEncoder.encode(text, "UTF-8").replace("+", "%20"); } catch (UnsupportedEncodingException e) { throw new IllegalStateException(e); } }

    private JSONObject ask(String what, String... params) throws IOException, JSONException {
        StringBuilder address = new StringBuilder(API + what + "?");
        for (int n = 0; n < params.length; n += 2) if (!params[n + 1].isEmpty()) address.append(params[n]).append('=').append(escape(params[n + 1])).append('&');
        try { return new JSONObject(net.get(address + "key=" + escape(key))); }
        catch (Refused e) {
            String why = "";
            try { why = new JSONObject(e.body).getJSONObject("error").getJSONArray("errors").getJSONObject(0).optString("reason"); } catch (JSONException none) { /* it gave none */ }
            if (why.equals("subscriptionForbidden")) throw new Problem("Your YouTube subscriptions are private");
            if (why.equals("quotaExceeded") || why.equals("dailyLimitExceeded") || why.equals("rateLimitExceeded")) throw new IOException("no more questions today");
            if (e.code == 400 || e.code == 403 && !why.equals("playlistItemsNotAccessible")) throw new Problem("Google did not accept the YouTube key");
            throw e;
        }
    }

    private static List<JSONObject> items(JSONObject reply, String name) {
        List<JSONObject> found = new ArrayList<>();
        JSONArray all = reply.optJSONArray(name);
        for (int n = 0; all != null && n < all.length(); n++) if (all.optJSONObject(n) != null) found.add(all.optJSONObject(n));
        return found;
    }

    private interface Work<A, B> { B on(A a) throws Exception; }

    /** Does something with each of a list, six at a time. */
    private static <A, B> List<B> each(Collection<A> all, Work<A, B> work) throws IOException {
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            List<Future<B>> waiting = new ArrayList<>();
            for (A one : all) waiting.add(pool.submit((Callable<B>) () -> work.on(one)));
            List<B> done = new ArrayList<>();
            for (Future<B> one : waiting) done.add(one.get());
            return done;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException) throw (IOException) e.getCause();
            throw new IOException(e.getCause());
        } catch (InterruptedException e) { throw new IOException(e); }
        finally { pool.shutdownNow(); }
    }

    private static List<List<String>> fifties(List<String> all) {
        List<List<String>> parts = new ArrayList<>();
        for (int n = 0; n < all.size(); n += 50) parts.add(all.subList(n, Math.min(all.size(), n + 50)));
        return parts;
    }

    // ---- concerts

    private List<JSONObject> concerts(String playlist) throws IOException, JSONException {
        List<JSONObject> listed = new ArrayList<>(), found = new ArrayList<>();
        String page = "";
        for (int n = 0; n < 20; n++) {
            JSONObject reply = ask("playlistItems", "part", "snippet", "maxResults", "50", "playlistId", playlist, "pageToken", page);
            for (JSONObject item : items(reply, "items")) listed.add(item.getJSONObject("snippet"));
            page = reply.optString("nextPageToken");
            if (page.isEmpty()) break;
        }
        List<String> ids = new ArrayList<>();
        for (JSONObject one : listed) ids.add(one.getJSONObject("resourceId").getString("videoId"));
        Map<String, Integer> lengths = new HashMap<>();
        for (List<String> some : fifties(ids)) for (JSONObject one : items(ask("videos", "part", "contentDetails", "maxResults", "50", "id", String.join(",", some)), "items"))
            lengths.put(one.getString("id"), duration(one.getJSONObject("contentDetails").optString("duration")));
        Set<String> had = new HashSet<>();
        for (int n = 0; n < ids.size(); n++) {
            String title = listed.get(n).isNull("title") ? "" : listed.get(n).optString("title").trim();
            if (!lengths.containsKey(ids.get(n)) || had.contains(ids.get(n)) || title.toLowerCase(Locale.ROOT).matches("(private|deleted) video")) continue;
            had.add(ids.get(n));
            found.add(video(ids.get(n), title, listed.get(n).isNull("description") ? "" : listed.get(n).optString("description"), lengths.get(ids.get(n))));
        }
        return found;
    }

    private static String text(JSONObject from, String name) { return from.isNull(name) ? "" : from.optString(name); }

    /** An artist's name and artwork, adding to what is known: {simple name: {name, logo, ..., until}}. */
    private JSONObject artist(String name, JSONObject known) throws IOException, JSONException {
        String held = simple(name);
        if (known.optJSONObject(held) != null && known.getJSONObject(held).optDouble("until", 0) >= now) return known.getJSONObject(held);
        JSONObject details = new JSONObject();
        try {
            for (JSONObject one : items(new JSONObject(net.get(ARTISTS + escape(name))), "artists")) {
                if (!simple(text(one, "strArtist")).equals(held)) continue;
                List<String> fanart = new ArrayList<>();
                for (String n : new String[] {"", "2", "3", "4"}) if (!text(one, "strArtistFanart" + n).isEmpty()) fanart.add(text(one, "strArtistFanart" + n));
                details.put("name", one.getString("strArtist")).put("logo", text(one, "strArtistLogo")).put("genre", text(one, "strGenre")).put("thumb", text(one, "strArtistThumb")).put("fanart", new JSONArray(rank.best(fanart)));
                break;
            }
        } catch (FileNotFoundException e) { /* not known there */ }
        known.put(held, details.put("until", now + (details.has("name") ? KEEP_ARTIST : KEEP_ARTIST / 6)));
        try { Thread.sleep(pause); } catch (InterruptedException e) { throw new IOException(e); }  // they ask for no more than 30 a minute
        return details;
    }

    private static String without(String name) { return simple(name).replaceFirst(" band$", ""); }

    private void nameArtists(List<JSONObject> found, JSONObject known, JSONObject chosen) throws IOException, JSONException {
        Set<String> named = new TreeSet<>(Comparator.comparingInt((String s) -> -s.length()).thenComparing(s -> s));
        for (JSONObject video : found) {
            String name = text(chosen, video.getString("id")).isEmpty() ? video.getString("artist") : text(chosen, video.getString("id"));
            if (!name.isEmpty()) { String proper = artist(name, known).optString("name"); video.put("artist", proper.isEmpty() ? name : proper); }
        }
        for (JSONObject video : found) if (!video.getString("artist").isEmpty()) named.add(video.getString("artist"));
        for (JSONObject video : found) {
            if (!video.getString("artist").isEmpty()) continue;
            String start = simple(video.getString("show"));
            for (String name : named) if (video.getString("artist").isEmpty() && start.startsWith(without(name) + " ")) video.put("artist", name);  // one of the others, perhaps without its last word
            if (video.getString("artist").isEmpty()) {
                String[] words = video.getString("show").replaceAll("[^\\p{L}\\p{N}_&' ]", " ").trim().split("\\s+");
                search:
                for (int size = Math.min(4, words.length); size > 0; size--) for (String end : size > 1 ? new String[] {"", " Band"} : new String[] {""}) {
                    String guess = String.join(" ", Arrays.copyOf(words, size)) + end;
                    if (guess.isEmpty()) break search;
                    String proper = artist(guess, known).optString("name");
                    if (!proper.isEmpty()) { video.put("artist", proper); break search; }
                }
            }
            if (video.getString("artist").isEmpty()) continue;
            String[] first = without(video.getString("artist")).split(" "), have = start.split(" "), shown = video.getString("show").trim().split("\\s+"), all = simple(video.getString("artist")).split(" ");
            if (have.length >= first.length && Arrays.equals(Arrays.copyOf(have, first.length), Arrays.copyOf(all, first.length))) {
                String rest = shown.length > first.length ? neat(String.join(" ", Arrays.copyOfRange(shown, first.length, shown.length))) : "";
                if (!rest.isEmpty()) video.put("show", rest);
            }
        }
    }

    private boolean there(String address) { try { return net.size(address) > 5000; } catch (IOException e) { return false; } }  // a missing one can be a small grey picture

    private String pictureOf(String id) {
        for (String size : new String[] {"maxresdefault", "hq720", "sddefault"}) if (there(THUMBS + id + "/" + size + ".jpg")) return THUMBS + id + "/" + size + ".jpg";
        return THUMBS + id + "/hqdefault.jpg";
    }

    /** The playlist as it is now: {"playlist", "videos", "artists", "at"}. Held is the result of the last time, and chosen has the artists the user has put right. */
    JSONObject concerts(String playlist, JSONObject held, JSONObject chosen) throws IOException, JSONException {
        JSONObject known = held.optJSONObject("artists") == null ? new JSONObject() : new JSONObject(held.getJSONObject("artists").toString());
        Map<String, String> pictures = new HashMap<>();
        for (JSONObject video : items(held, "videos")) if (!video.optString("picture").isEmpty()) pictures.put(video.getString("id"), video.getString("picture"));
        List<JSONObject> found = concerts(playlist);
        try { nameArtists(found, known, chosen); } catch (IOException | JSONException e) { /* the artwork can wait */ }
        Map<String, Integer> used = new HashMap<>();
        for (JSONObject video : found) {
            String id = video.getString("id"), name = video.getString("artist");
            video.put("picture", pictures.containsKey(id) ? pictures.get(id) : pictureOf(id));
            JSONObject artist = known.optJSONObject(simple(name));
            JSONArray fanart = artist == null ? null : artist.optJSONArray("fanart");
            if (fanart == null || fanart.length() == 0) continue;
            int n = used.getOrDefault(name, 0);  // another one for another concert by the same artist
            video.put("fanart", fanart.getString(n % fanart.length()));
            used.put(name, n + 1);
        }
        return new JSONObject().put("playlist", playlist).put("videos", new JSONArray(found)).put("artists", known).put("at", now);
    }

    /** {what: address} to choose a concert's background from. Only those that exist. */
    Map<String, String> backgrounds(JSONObject video, JSONObject artist) throws IOException, JSONException {
        Map<String, String[]> wanted = new LinkedHashMap<>();
        String id = video.getString("id"), name = video.optString("artist");
        for (int n = 1; n < 4; n++) wanted.put("Still " + n + " from the concert", new String[] {THUMBS + id + "/maxres" + n + ".jpg", THUMBS + id + "/sd" + n + ".jpg"});
        wanted.put("The video's cover", new String[] {video.optString("picture", THUMBS + id + "/hqdefault.jpg")});
        JSONArray fanart = artist.optJSONArray("fanart");
        for (int n = 0; fanart != null && n < fanart.length(); n++) wanted.put("Artist background " + (n + 1), new String[] {fanart.getString(n)});
        try {
            if (!name.isEmpty()) for (JSONObject one : items(new JSONObject(net.get(DEEZER + escape(name))), "data"))
                if (simple(one.optString("name")).equals(simple(name)) && !one.optString("picture_xl").contains("/artist//")) { wanted.put("Artist photo", new String[] {one.getString("picture_xl")}); break; }
        } catch (IOException | JSONException e) { /* there are others */ }
        List<String> first = each(wanted.values(), all -> { for (String one : all) if (there(one)) return one; return ""; });
        Map<String, String> found = new LinkedHashMap<>();
        int n = 0;
        for (String what : wanted.keySet()) { if (!first.get(n).isEmpty()) found.put(what, first.get(n)); n++; }
        return found;
    }

    // ---- channels

    private static String stamp(double when) { return Instant.ofEpochSecond((long) Math.floor(when)).truncatedTo(ChronoUnit.SECONDS).toString(); }

    private String owner(String typed, String playlist) throws IOException, JSONException {
        typed = typed.trim();
        Matcher known = Pattern.compile("\\b(UC[\\w-]{22})\\b").matcher(typed);
        if (known.find()) return known.group(1);
        if (!typed.isEmpty()) {
            List<JSONObject> found = items(ask("channels", "part", "id", "forHandle", typed.substring(typed.lastIndexOf('@') + 1).replaceAll("^[/ ]+|[/ ]+$", "")), "items");
            if (found.isEmpty()) throw new Problem("YouTube has no channel called " + typed);
            return found.get(0).getString("id");
        }
        List<JSONObject> found = playlist.isEmpty() ? new ArrayList<>() : items(ask("playlists", "part", "snippet", "id", playlist), "items");
        if (found.isEmpty()) throw new Problem("Type your YouTube channel in Settings");
        return found.get(0).getJSONObject("snippet").getString("channelId");
    }

    private static String picture(JSONObject snippet) {
        JSONObject sizes = snippet.optJSONObject("thumbnails");
        for (String size : new String[] {"maxres", "standard", "high", "medium", "default"}) if (sizes != null && sizes.optJSONObject(size) != null) return sizes.optJSONObject(size).optString("url");
        return "";
    }

    private List<JSONObject> subscriptions(String owner) throws IOException, JSONException {
        Map<String, JSONObject> found = new LinkedHashMap<>();
        for (String order : new String[] {"alphabetical", "relevance"}) {  // YouTube can leave some out of one
            String page = "";
            for (int n = 0; n < 40; n++) {
                JSONObject reply = ask("subscriptions", "part", "snippet", "channelId", owner, "maxResults", "50", "order", order, "pageToken", page);
                for (JSONObject item : items(reply, "items")) {
                    JSONObject snippet = item.getJSONObject("snippet");
                    String id = snippet.getJSONObject("resourceId").getString("channelId");
                    if (!found.containsKey(id)) found.put(id, new JSONObject().put("id", id).put("name", snippet.getString("title")).put("picture", picture(snippet)));
                }
                page = reply.optString("nextPageToken");
                if (page.isEmpty()) break;
            }
        }
        List<JSONObject> all = new ArrayList<>(found.values());
        all.sort(Comparator.comparing(c -> c.optString("name").toLowerCase(Locale.ROOT)));
        return all;
    }

    /** Gives each channel its banner, which YouTube asks to be made wide enough for televisions. It is "" without one. */
    private void banners(List<JSONObject> channels, Map<String, JSONObject> before) throws IOException, JSONException {
        List<String> ids = new ArrayList<>();
        for (JSONObject channel : channels) ids.add(channel.getString("id"));
        Map<String, String> found = new HashMap<>();
        for (List<String> some : fifties(ids)) for (JSONObject item : items(ask("channels", "part", "brandingSettings", "maxResults", "50", "id", String.join(",", some)), "items")) {
            JSONObject brand = item.optJSONObject("brandingSettings"), image = brand == null ? null : brand.optJSONObject("image");
            String address = image == null ? "" : text(image, "bannerExternalUrl");
            found.put(item.getString("id"), address.isEmpty() ? "" : address.split("=")[0] + "=w1920");
        }
        each(channels, channel -> {
            String id = channel.getString("id"), address = found.getOrDefault(id, ""), old = before.containsKey(id) ? before.get(id).optString("banner") : "";
            return channel.put("banner", address.isEmpty() || address.equals(old) || there(address) ? address : "");
        });
    }

    /** {video: when} of a channel, newest first. Everything is in the list UU, with Shorts and streams. UULF has neither, and can be late. */
    private Map<String, String> uploads(String list, String channel, int count) throws IOException, JSONException {
        Map<String, String> found = new LinkedHashMap<>();
        try {
            for (JSONObject item : items(ask("playlistItems", "part", "contentDetails", "maxResults", String.valueOf(count), "playlistId", list + channel.substring(2)), "items"))
                if (!text(item.getJSONObject("contentDetails"), "videoPublishedAt").isEmpty()) found.put(item.getJSONObject("contentDetails").getString("videoId"), item.getJSONObject("contentDetails").getString("videoPublishedAt"));
        } catch (FileNotFoundException e) { /* it has none */ }
        return found;
    }

    /** {video: details} for those that can be watched now, without Shorts. Adds to shorts those that it is sure of. */
    private Map<String, JSONObject> details(Collection<String> ids, Set<String> shorts) throws IOException, JSONException {
        Map<String, JSONObject> found = new LinkedHashMap<>();
        Map<String, Set<String>> proper = new HashMap<>();  // of each channel
        List<String> wanted = new ArrayList<>(ids);
        wanted.removeAll(shorts);
        for (List<String> some : fifties(wanted)) for (JSONObject video : items(ask("videos", "part", "snippet,contentDetails", "maxResults", "50", "id", String.join(",", some)), "items")) {
            JSONObject snippet = video.getJSONObject("snippet");
            String id = video.getString("id"), channel = snippet.getString("channelId"), when = snippet.getString("publishedAt");
            int length = duration(video.getJSONObject("contentDetails").optString("duration"));
            if (!snippet.optString("liveBroadcastContent", "none").equals("none") || length == 0) continue;
            if (length <= SHORT) {  // it may be a Short, or only a short video
                try { if (!proper.containsKey(channel)) proper.put(channel, uploads("UULF", channel, 50).keySet()); }
                catch (Refused e) { continue; }
                if (!proper.get(channel).contains(id)) {
                    if (when.compareTo(stamp(now - 86400)) < 0) shorts.add(id);
                    continue;
                }
            }
            found.put(id, new JSONObject().put("id", id).put("channel", channel).put("name", snippet.getString("channelTitle")).put("title", snippet.getString("title"))
                    .put("plot", summary(text(snippet, "description"))).put("length", length).put("when", when).put("picture", picture(snippet)));
        }
        return found;
    }

    /** Channels by a name, a handle such as @name, or a link: [{id, name, picture, about}]. */
    List<JSONObject> find(String typed) throws IOException, JSONException {
        typed = typed.trim();
        Matcher id = Pattern.compile("\\b(UC[\\w-]{22})\\b").matcher(typed), handle = Pattern.compile("@([\\w.-]+)").matcher(typed);
        List<JSONObject> found = new ArrayList<>();
        boolean exact = id.find(), named = !exact && handle.find();
        for (JSONObject one : items(exact ? ask("channels", "part", "snippet", "id", id.group(1)) : named ? ask("channels", "part", "snippet", "forHandle", handle.group(1))
                : ask("search", "part", "snippet", "type", "channel", "maxResults", "10", "q", typed), "items")) {
            JSONObject snippet = one.getJSONObject("snippet");
            found.add(new JSONObject().put("id", exact || named ? one.getString("id") : snippet.getString("channelId")).put("name", snippet.getString("title")).put("picture", picture(snippet)).put("about", text(snippet, "description")));
        }
        return found;
    }

    /** The last 50 videos of one channel, for its page. */
    List<JSONObject> latest(JSONObject channel) throws IOException, JSONException {
        Set<String> listed = uploads("UU", channel.getString("id"), 50).keySet();
        Map<String, JSONObject> found = details(listed, new HashSet<>());
        List<JSONObject> videos = new ArrayList<>();
        for (String id : listed) if (found.containsKey(id)) videos.add(found.get(id));
        return videos;
    }

    static boolean due(JSONObject held, double now) {
        int channels = held.optJSONArray("channels") == null ? 0 : held.optJSONArray("channels").length();
        return now - held.optDouble("at", 0) > Math.max(1800, 20 * channels);  // less than half of the free daily allowance
    }

    /** What there is to watch now: {"channels", "videos", "starts", ...}. Held is the result of the last time. */
    JSONObject channels(String typed, String playlist, JSONObject held, Set<String> seen, Set<String> hidden) throws IOException, JSONException { return channels(typed, playlist, held, seen, hidden, new ArrayList<>()); }

    /** Added are channels that the user has chosen besides those subscribed to. */
    JSONObject channels(String typed, String playlist, JSONObject held, Set<String> seen, Set<String> hidden, List<JSONObject> added) throws IOException, JSONException {
        JSONArray asked = new JSONArray().put(typed).put(playlist);
        String owner = !held.optString("owner").isEmpty() && asked.toString().equals(String.valueOf(held.optJSONArray("asked"))) ? held.getString("owner") : "";
        List<JSONObject> channels = new ArrayList<>();
        try {
            if (owner.isEmpty()) owner = owner(typed, playlist);
            channels = subscriptions(owner);
        } catch (Problem e) { if (added.isEmpty()) throw e; }  // it can do without
        if (!held.optString("owner").equals(owner) && added.isEmpty()) held = new JSONObject();
        Set<String> had = new HashSet<>();
        for (JSONObject channel : channels) had.add(channel.getString("id"));
        for (JSONObject channel : added) if (had.add(channel.getString("id"))) channels.add(new JSONObject(channel.toString()));
        channels.sort(Comparator.comparing(c -> c.optString("name").toLowerCase(Locale.ROOT)));
        Map<String, JSONObject> before = new HashMap<>();
        for (JSONObject channel : items(held, "channels")) before.put(channel.getString("id"), channel);
        List<JSONObject> wanted = new ArrayList<>();
        JSONObject starts = new JSONObject(), old = held.optJSONObject("starts") == null ? new JSONObject() : held.getJSONObject("starts");
        Set<String> ours = new HashSet<>();
        for (JSONObject channel : channels) {
            String id = channel.getString("id");
            if (hidden.contains(id)) continue;
            wanted.add(channel);
            ours.add(id);
            if (old.has(id)) starts.put(id, old.getString(id));  // others begin again
        }
        try { banners(wanted, before); }
        catch (IOException | JSONException e) { for (JSONObject channel : wanted) channel.put("banner", before.containsKey(channel.getString("id")) ? before.get(channel.getString("id")).optString("banner") : ""); }
        List<Map<String, String>> results = each(wanted, channel -> {
            try { return uploads("UU", channel.getString("id"), 15); } catch (Refused e) { return null; }  // one channel that can't be read must not stop the others
        });
        TreeSet<String> keep = new TreeSet<>();
        for (JSONObject video : items(held, "videos")) if (ours.contains(video.getString("channel")) && !seen.contains(video.getString("id"))) keep.add(video.getString("id"));
        Map<String, List<String>> fresh = new HashMap<>();
        Set<String> shorts = new TreeSet<>();
        for (int n = 0; held.optJSONArray("shorts") != null && n < held.optJSONArray("shorts").length(); n++) shorts.add(held.getJSONArray("shorts").getString(n));
        for (int n = 0; n < wanted.size(); n++) {
            String id = wanted.get(n).getString("id"), start = starts.optString(id);
            List<String> latest = new ArrayList<>();
            if (results.get(n) != null) for (Map.Entry<String, String> one : results.get(n).entrySet()) if (one.getValue().compareTo(start.isEmpty() ? stamp(now - RECENT) : start) >= 0) latest.add(one.getKey());
            fresh.put(id, latest);
            for (String video : latest) if (!seen.contains(video)) keep.add(video);
        }
        Map<String, JSONObject> known = details(keep, shorts);
        shorts.retainAll(keep);
        for (int n = 0; n < wanted.size(); n++) {
            String id = wanted.get(n).getString("id");
            if (starts.has(id) || results.get(n) == null) continue;
            List<JSONObject> ready = new ArrayList<>();
            for (String video : fresh.get(id)) if (known.containsKey(video)) ready.add(known.get(video));
            ready.sort(Comparator.comparing(v -> v.optString("when")));
            starts.put(id, ready.isEmpty() ? stamp(now) : ready.get(ready.size() - 1).getString("when"));
            for (int i = 0; i < ready.size() - 1; i++) known.remove(ready.get(i).getString("id"));  // only the latest to begin with
        }
        List<JSONObject> videos = new ArrayList<>(known.values());
        videos.sort(Comparator.comparing((JSONObject v) -> v.optString("when"), Collections.reverseOrder()));
        return new JSONObject().put("asked", asked).put("owner", owner).put("channels", new JSONArray(channels)).put("starts", starts).put("at", now).put("shorts", new JSONArray(shorts)).put("videos", new JSONArray(videos));
    }

    /** The row: newest first, without what has been marked since the last update. */
    static List<JSONObject> toWatch(JSONObject held, Set<String> seen, Set<String> hidden, Set<String> latest) {
        List<JSONObject> shown = new ArrayList<>();
        Set<String> had = new HashSet<>();
        for (JSONObject video : items(held, "videos")) {
            String channel = video.optString("channel");
            if (seen.contains(video.optString("id")) || hidden.contains(channel) || latest.contains(channel) && had.contains(channel)) continue;
            had.add(channel);
            shown.add(video);
        }
        return shown;
    }
}
