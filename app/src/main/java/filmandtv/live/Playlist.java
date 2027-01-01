package filmandtv.live;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads a playlist: channels in their own order, in their groups. */
final class Playlist {
    static List<Channel> read(Reader from) throws IOException {
        List<Channel> all = new ArrayList<>();
        BufferedReader lines = new BufferedReader(from);
        Channel next = null;
        for (String line; (line = lines.readLine()) != null; ) {
            line = line.trim();
            if (line.startsWith("#EXTINF")) {
                next = new Channel();
                next.id = value(line, "tvg-id");
                next.logo = value(line, "tvg-logo");
                next.group = value(line, "group-title").trim();
                next.name = name(line);
                if (next.name.isEmpty()) next.name = value(line, "tvg-name");
            } else if (line.startsWith("#EXTGRP:") && next != null) {
                if (next.group.isEmpty()) next.group = line.substring(8).trim();
            } else if (!line.isEmpty() && !line.startsWith("#") && next != null) {
                next.url = line;
                if (next.group.isEmpty()) next.group = "Other";
                all.add(next);
                next = null;
            }
        }
        return all;
    }

    private static String value(String line, String what) {
        int at = line.indexOf(what + "=\"");
        if (at < 0) return "";
        int from = at + what.length() + 2, to = line.indexOf('"', from);
        return to < 0 ? "" : line.substring(from, to);
    }

    /** What follows the first comma that isn't inside quotes. */
    private static String name(String line) {
        boolean quoted = false;
        for (int n = 0; n < line.length(); n++) {
            char c = line.charAt(n);
            if (c == '"') quoted = !quoted;
            else if (c == ',' && !quoted) return line.substring(n + 1).trim();
        }
        int last = line.lastIndexOf("\",");
        return last < 0 ? "" : line.substring(last + 2).trim();
    }

    /** A channel's name without what only says how good the stream is. */
    static String plain(String name) {
        return name.toLowerCase(java.util.Locale.ROOT).replaceAll("[\\[\\](){}|•*]", " ").replaceAll("(?<![\\p{L}\\p{N}+])(uhd|fhd|qhd|hd|sd|4k|8k|hevc|h\\.?26[45]|x26[45]|hdr|raw|vip|backup|back up|alt|alternative|\\d{3,4}[pi]|[256][05] ?fps)(?![\\p{L}\\p{N}])", " ").replaceAll("[\\s:_-]+$", "").replaceAll("\\s+", " ").trim();
    }

    private static boolean ultra(Channel one) { return (one.name + " " + one.group).toLowerCase(java.util.Locale.ROOT).matches(".*(?<![\\p{L}\\p{N}])(4k|uhd|2160p?)(?![\\p{L}\\p{N}]).*"); }

    /** The streams of the same channel: the chosen one, then the others of its group that come after it, then the rest. */
    static List<Channel> copies(List<Channel> all, Channel one) {
        List<Channel> here = new ArrayList<>(), elsewhere = new ArrayList<>(), copies = new ArrayList<>();
        String name = plain(one.name);
        int from = 0;
        for (Channel each : all) {
            if (each.key.equals(one.key)) { from = here.size(); continue; }
            if (name.isEmpty() || !each.id.equals(one.id) || !plain(each.name).equals(name) || one.id.isEmpty() && !each.group.equals(one.group)) continue;
            if (each.url.equals(one.url)) continue;
            (each.group.equals(one.group) ? here : elsewhere).add(each);
        }
        copies.add(one);
        copies.addAll(here.subList(from, here.size()));
        copies.addAll(here.subList(0, from));
        copies.addAll(elsewhere);
        boolean best = ultra(one);  // as good a picture first
        copies.subList(1, copies.size()).sort(java.util.Comparator.comparing(each -> ultra(each) != best));
        return copies;
    }

    static Map<String, List<Channel>> groups(List<Channel> all) {
        Map<String, List<Channel>> groups = new LinkedHashMap<>();
        for (Channel one : all) groups.computeIfAbsent(one.group, g -> new ArrayList<>()).add(one);
        return groups;
    }
}
