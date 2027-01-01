package filmandtv.app;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Works out what a video is from its name and its folders. The same rules as the Kodi add-on, in the same order. */
final class Names {
    static final int DATED = 9999;  // the season of a TV recording that is known only by its date
    static final Set<String> SKIP = new HashSet<>(Arrays.asList("sample", "samples", "extras", "featurettes", "trailers", "bdmv", "video_ts",
            "$recycle.bin", "system volume information", "lost+found", "@eadir"));
    private static final Pattern VIDEO = Pattern.compile(".*\\.(mkv|mp4|m4v|avi|mov|wmv|mpg|mpeg|ts|m2ts|webm|ogv|flv|iso|divx|vob)", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern NOT_IT = Pattern.compile("(?:^|[ ._-])(?:sample|trailer)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern EPISODE = Pattern.compile("(?<![a-z0-9])s(\\d{1,2})[ ._-]*e(\\d{1,3})((?:-?e\\d{1,3}|-\\d{1,3}(?!\\d|p))*)", Pattern.CASE_INSENSITIVE);
    private static final Pattern EPISODE_X = Pattern.compile("(?<![a-z0-9])(\\d{1,2})x(\\d{2,3})(?!\\d)()", Pattern.CASE_INSENSITIVE);
    private static final Pattern RECORDING = Pattern.compile("^(.+?)[ _]+(20\\d{6})[ _-]+(\\d{6})$");  // TiviMate: Title_20261229_224400
    private static final Pattern YEAR = Pattern.compile("(?<!\\d)((?:19|20)\\d{2})(?!\\d|p|x\\d)", Pattern.CASE_INSENSITIVE);
    private static final Pattern TAGS = Pattern.compile("(?<![a-z0-9])(?:\\d{3,4}[pi]|4k|uhd|blu-?ray|b[dr]rip|web-?dl|web-?rip|hdtv|dvdrip|"
            + "remux|x26[45]|h\\.?26[45]|hevc|xvid)(?![a-z0-9])", Pattern.CASE_INSENSITIVE);
    private static final Pattern SEASON_DIR = Pattern.compile("^(?:season|series|s)[ ._-]*\\d+(?![a-z0-9]).*$|^specials$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SEASON_TAIL = Pattern.compile("(?:^|[\\s-]+)(?:(?:the\\s+)?complete\\s+)?(?:(?:season|series)s?\\s*\\d+.*|s\\d{1,2}(?:\\s*-\\s*s?\\d{1,2})?)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern DIGITS = Pattern.compile("\\d+");

    static final class Found {
        String kind, title, recorded = "";
        int year, season;
        final List<Long> episodes = new ArrayList<>();
    }

    private static final class Title { final String title; final int year; Title(String title, int year) { this.title = title; this.year = year; } }

    static boolean isVideo(String name) { return !name.startsWith(".") && VIDEO.matcher(name).matches() && !NOT_IT.matcher(stem(name)).find(); }

    private static String stem(String name) { int dot = name.lastIndexOf('.'); return dot < 0 ? name : name.substring(0, dot); }

    /** A title reduced to comparable letters and digits. */
    static String simple(String text) {
        text = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFKD).toLowerCase(Locale.ROOT).replace("\u00df", "ss").replace("&", "and");
        StringBuilder kept = new StringBuilder();
        text.codePoints().filter(Character::isLetterOrDigit).forEach(kept::appendCodePoint);
        return kept.toString();
    }

    static String key(String kind, String title, int year) { return kind + ":" + simple(title) + ":" + year; }

    private static String strip(String text) { return text.replaceAll("^[ -]+|[ -]+$", ""); }

    private static String tidy(String text) {
        text = text.replaceAll("[\\[({][^\\])}]*$|\\[[^\\]]*\\]|[(){}]", " ");
        return strip(text.replaceAll("[\\s._]+", " "));
    }

    private static Title titleAndYear(String text) {
        int start = -1, year = 0;
        Matcher years = YEAR.matcher(text);
        while (years.find()) if (!tidy(text.substring(0, years.start())).isEmpty()) { start = years.start(); year = Integer.parseInt(years.group(1)); }
        if (start >= 0) return new Title(tidy(text.substring(0, start)), year);
        Matcher tag = TAGS.matcher(text);
        if (tag.find() && !tidy(text.substring(0, tag.start())).isEmpty()) text = text.substring(0, tag.start());
        return new Title(tidy(text), 0);
    }

    private static Title showAndYear(String text) {
        Title found = titleAndYear(text);
        return new Title(strip(SEASON_TAIL.matcher(found.title).replaceFirst("")), found.year);
    }

    static LocalDateTime recordedAt(String digits) {
        try {
            return LocalDateTime.of(Integer.parseInt(digits.substring(0, 4)), Integer.parseInt(digits.substring(4, 6)), Integer.parseInt(digits.substring(6, 8)),
                    Integer.parseInt(digits.substring(8, 10)), Integer.parseInt(digits.substring(10, 12)));
        } catch (DateTimeException e) { return null; }
    }

    static Found identify(String name, List<String> parents) {
        String stem = stem(name);
        Found found = new Found();
        Matcher recording = RECORDING.matcher(stem);
        if (recording.matches()) {
            LocalDateTime when = recordedAt(recording.group(2) + recording.group(3));
            stem = recording.group(1);
            if (when != null && !EPISODE.matcher(stem).find() && !EPISODE_X.matcher(stem).find()) {
                found.kind = "tv";
                found.title = tidy(stem);
                found.recorded = when.format(DateTimeFormatter.ofPattern("yyyyMMddHHmm"));
                found.season = DATED;
                found.episodes.add(Long.parseLong(found.recorded.substring(2)));
                return found;
            }
        }
        Matcher episode = EPISODE.matcher(stem);
        boolean is = episode.find();
        if (!is) { episode = EPISODE_X.matcher(stem); is = episode.find(); }
        if (is) {
            Title title = showAndYear(stem.substring(0, episode.start()));
            if (title.title.isEmpty()) {
                title = new Title("Unknown show", 0);
                for (String folder : parents) {
                    Title from = showAndYear(folder);
                    if (!SEASON_DIR.matcher(folder.trim()).find() && !from.title.isEmpty()) title = from;
                }
            }
            int first = Integer.parseInt(episode.group(2)), last = first;
            Matcher more = DIGITS.matcher(episode.group(3));
            while (more.find()) last = Integer.parseInt(more.group());
            if (last < first || last > first + 20) last = first;
            for (long n = first; n <= last; n++) found.episodes.add(n);
            found.kind = "tv";
            found.title = title.title;
            found.year = title.year;
            found.season = Integer.parseInt(episode.group(1));
            return found;
        }
        Title title = titleAndYear(stem);
        if (title.year == 0 && !parents.isEmpty()) {
            Title folder = titleAndYear(parents.get(parents.size() - 1));
            if (folder.year != 0) title = folder;
        }
        found.kind = "movie";
        found.title = title.title.isEmpty() ? stem : title.title;
        found.year = title.year;
        return found;
    }

    private Names() {}
}
