package filmandtv.live;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The channels: up to two playlists, the last copy of each kept on the box, and this box's favourites. */
final class Lists {
    static final String FAVOURITES = "Favourites";
    private final SharedPreferences settings;
    private final File folder;
    List<Channel> all = new ArrayList<>();
    Map<String, List<Channel>> groups = new LinkedHashMap<>();

    Lists(Context context) {
        settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
        folder = context.getFilesDir();
    }

    String link(int slot) { return settings.getString("list" + slot, ""); }

    void link(int slot, String link) {
        settings.edit().putString("list" + slot, link).apply();
        if (link.isEmpty()) file(slot).delete();
    }

    boolean none() { return link(0).isEmpty() && link(1).isEmpty(); }

    private File file(int slot) { return new File(folder, "list" + slot + ".m3u"); }

    /** Fetches a playlist, from a link, or from a login (the server, the name and the password, a line each). Nothing is replaced unless what came has channels in it. Slow: not for the main thread. */
    int fetch(int slot, String link) throws IOException {
        File fresh = new File(folder, "fresh" + slot);
        String[] login = link.split("\n");
        if (login.length < 3) get(link, fresh);
        else {
            String server = login[0].replaceAll("/+$", ""), user = Uri.encode(login[1]), password = Uri.encode(login[2]), ask = server + "/player_api.php?username=" + user + "&password=" + password;
            try {
                String groups = text(ask + "&action=get_live_categories", fresh), channels = text(ask + "&action=get_live_streams", fresh);
                try (OutputStream out = new FileOutputStream(fresh)) { out.write(Xtream.playlist(server, user, password, groups, channels).getBytes(StandardCharsets.UTF_8)); }
            } catch (IOException | org.json.JSONException e) {
                Log.w("LiveTV", "login " + (slot + 1) + ": " + e.getClass().getSimpleName() + ", asking for the whole playlist");
                get(server + "/get.php?username=" + user + "&password=" + password + "&type=m3u_plus&output=ts", fresh);
            }
        }
        int found = read(fresh).size();
        if (found == 0) { fresh.delete(); throw new IOException("no channels in it"); }
        if (!fresh.renameTo(file(slot))) throw new IOException("can't be kept");
        Log.i("LiveTV", "playlist " + (slot + 1) + ": " + found + " channels");
        return found;
    }

    private static String text(String link, File by) throws IOException {
        get(link, by);
        return new String(java.nio.file.Files.readAllBytes(by.toPath()), StandardCharsets.UTF_8);
    }

    private static void get(String link, File into) throws IOException {
        HttpURLConnection ask = null;
        String next = link;
        for (int hop = 0; hop < 6; hop++) {  // also from http to https, which Android doesn't follow by itself
            ask = (HttpURLConnection) new URL(next).openConnection();
            ask.setConnectTimeout(20000);
            ask.setReadTimeout(60000);
            ask.setInstanceFollowRedirects(false);
            int code = ask.getResponseCode();
            if (code < 300 || code > 399 || ask.getHeaderField("Location") == null) break;
            next = new URL(new URL(next), ask.getHeaderField("Location")).toString();
            ask.disconnect();
        }
        try {
            if (ask.getResponseCode() != 200) throw new IOException("answer " + ask.getResponseCode());
            try (InputStream in = ask.getInputStream(); OutputStream out = new FileOutputStream(into)) {
                byte[] some = new byte[65536];
                for (int n; (n = in.read(some)) > 0; ) out.write(some, 0, n);
            }
        } finally { ask.disconnect(); }
    }

    private static List<Channel> read(File file) {
        if (!file.exists()) return new ArrayList<>();
        try (InputStreamReader in = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) { return Playlist.read(in); }
        catch (IOException e) { return new ArrayList<>(); }
    }

    /** Both playlists as they were last fetched. Slow. */
    List<Channel> kept() {
        List<Channel> both = new ArrayList<>();
        Set<String> first = new HashSet<>();
        for (int slot = 0; slot < 2; slot++) {
            if (link(slot).isEmpty()) continue;
            for (Channel one : read(file(slot))) {
                if (slot == 0) first.add(one.group);
                else if (first.contains(one.group)) one.group += " (2)";
                one.key = Integer.toHexString(one.url.hashCode()) + "-" + Integer.toHexString(one.name.hashCode());
                Names.tidy(one);
                both.add(one);
            }
        }
        int number = 0;
        for (Channel one : both) one.number = ++number;
        return both;
    }

    private Set<String> known = new HashSet<>(), busy = new HashSet<>();  // the guide's channels, and those with something on or to come

    void events(Set<String> known, Set<String> busy) { this.known = known; this.busy = busy; }

    boolean hiding() { return settings.getBoolean("hiding", true); }

    /** All but the places for events that have none. */
    private List<Channel> shown(String watching) {
        if (!hiding()) return all;
        List<Channel> shown = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Channel one : all) if (one.key.equals(watching) || !Names.idle(one, known.contains(one.id), busy.contains(one.id), now)) shown.add(one);
        return shown;
    }

    void use(List<Channel> channels) { use(channels, last("channel")); }

    private void use(List<Channel> channels, String watching) {
        all = channels;
        Map<String, List<Channel>> made = new LinkedHashMap<>();
        List<Channel> mine = new ArrayList<>();
        for (String key : favourites()) { Channel one = find(key); if (one != null && !mine.contains(one)) mine.add(one); }
        if (!mine.isEmpty()) made.put(FAVOURITES, mine);
        made.putAll(Playlist.groups(shown(watching)));
        groups = made;
    }

    Set<String> ids() {
        Set<String> ids = new HashSet<>();
        for (Channel one : all) ids.add(one.id);
        return ids;
    }

    Channel find(String key) {
        for (Channel one : all) if (one.key.equals(key)) return one;
        if (key.contains("-")) for (Channel one : all) if (one.key.startsWith(key.substring(0, key.indexOf('-') + 1))) return one;  // the same address, with another event on it
        String name = key.substring(key.indexOf('-') + 1);  // the same name, where only its address has changed
        for (Channel one : all) if (!key.isEmpty() && one.key.endsWith("-" + name)) return one;
        return null;
    }

    private List<String> favourites() {
        String kept = settings.getString("favourites", "");
        return kept.isEmpty() ? new ArrayList<>() : new ArrayList<>(Arrays.asList(kept.split(",")));
    }

    boolean favourite(Channel one) { return favourites().contains(one.key); }

    void favourite(Channel one, boolean yes) {
        List<String> keys = favourites();
        keys.remove(one.key);
        if (yes) keys.add(one.key);
        settings.edit().putString("favourites", String.join(",", keys)).apply();
        use(all);
    }

    String last(String what) { return settings.getString("last_" + what, ""); }

    void last(String what, String value) { settings.edit().putString("last_" + what, value).apply(); }
}
