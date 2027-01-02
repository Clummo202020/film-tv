package filmandtv.live;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** Every episode of something: which of its showings to record. */
final class Series {
    /** An entry of the guide, with the channel it is on. */
    static final class Showing { String guide = "", title = "", sub = "", text = ""; long start, stop; boolean live; int rank; }  // the lowest rank is the channel to choose

    String title = "", guide = "", key = "", channel = "";  // the guide's name of the channel, or "" for any
    boolean any() { return guide.isEmpty(); }

    /** The title without what changes: the Sunday one is sometimes called "Match of the Day 2". */
    static String plain(String title) {
        String plain = title.toLowerCase(Locale.ROOT).replaceAll("^new[:!] *", "").replaceAll("['’`]", "").replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        return plain.matches("motd ?2?|match of the day 2") ? "match of the day" : plain;
    }

    private static int minute(long time) { Calendar when = Calendar.getInstance(); when.setTimeInMillis(time); return when.get(Calendar.HOUR_OF_DAY) * 60 + when.get(Calendar.MINUTE); }

    /** Whether two showings are the same episode. Something daily can have the same words every day, at the same time. */
    static boolean same(String words, long start, String others, long theirs) {
        if (Math.abs(start - theirs) < 3600_000L / 3) return true;
        if (words.trim().length() < 20 || !words.equals(others)) return false;
        int apart = Math.abs(minute(start) - minute(theirs));
        return Math.abs(start - theirs) < 20 * 3600_000L || Math.min(apart, 1440 - apart) > 15;
    }

    static String words(String sub, String text) { return (sub + " " + text).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim(); }

    /** The showings to record, out of all of them in any order: each episode once, the first time it is on. Had are those that have been recorded well, or are not wanted. */
    List<Showing> choose(List<Showing> all, List<Recording> had, long now) {
        List<Showing> mine = new ArrayList<>(), chosen = new ArrayList<>();
        for (Showing one : all) if (one.stop > now + 60000 && plain(one.title).equals(plain(title)) && (any() || one.guide.equals(guide))) mine.add(one);
        mine.sort((a, b) -> a.start != b.start ? Long.compare(a.start, b.start) : Integer.compare(a.rank, b.rank));
        next:
        for (Showing one : mine) {
            String words = words(one.sub, one.text);
            for (Recording old : had) if (plain(old.title).equals(plain(title)) && same(words, one.start, words(old.sub, old.text), old.start)) continue next;
            for (Showing other : chosen) if (same(words, one.start, words(other.sub, other.text), other.start) || one.start < other.stop && other.start < one.stop) continue next;
            chosen.add(one);
        }
        return chosen;
    }
}
