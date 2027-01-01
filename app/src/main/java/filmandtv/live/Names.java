package filmandtv.live;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Takes what the provider puts round the name of an event away, and leaves the event. Other channels keep their names. */
final class Names {
    private static final Pattern
            // US (Paramount 001) | A vs. B (2026-12-26 08:20:00), (Apple) (MLS) 001 | A vs. B (2026-12-18 19:25:00)
            SLOT = Pattern.compile("^(?:[A-Z]{2,4}\\s*\\((?<a>[^)]*\\d[^)]*)\\)|\\(Apple\\)\\s*\\((?<b>[^)]+)\\)\\s*(?<n>\\d+))\\s*(?:[|:-]\\s*(?<rest>.*))?$"),
            // Next | A vs. B | all | 26-12-2026 | 13:20 (GMT) | 8K EXCLUSIVE | CA: SOCCER PPV 19
            STATUS = Pattern.compile("(?i)^(?:live|next|end|ended|soon|now)\\s*\\|\\s*(?<rest>[^|]*[^|\\s])\\s*\\|.*$"),
            IDLE = Pattern.compile("(?i)^\\W*no event.*\\|\\s*(?:[A-Z]{2,5}:\\s*)?(?<slot>[^|]+)$"),
            // UEFA | 01 - A vs B 8:00 PM, NFL | 13 - SNF 8:20pm A at B
            NUMBER = Pattern.compile("^(?<label>[A-Za-z][A-Za-z0-9+ ]*?)\\s*\\|\\s*(?<n>\\d{1,3})\\s*(?:[-:|]\\s*(?<rest>.*))?$"),
            // PPV EVENT 06: A vs. B (12.19 8:00 PM ET), EPL 02: 15:00 A vs B, PDC Event 1 : ... start:2026-12-23 12:30:00 stop:...
            LABEL = Pattern.compile("^(?<label>[A-Za-z][A-Za-z+. ]{1,24}?\\s*\\d{1,3})\\s*(?:[:|]|\\s-\\s)\\s*(?<rest>.*)$"),
            // A vs B @ Dec 26 1:00 PM :NBA 01, :Viaplay IS 41
            AFTER = Pattern.compile("^(?<rest>.*?)\\s*(?:@\\s*[A-Z][a-z]{2}\\s+\\d{1,2}\\s+[\\d:]+\\s*(?:[AP]M)?\\s*)?:\\s*(?<label>[A-Za-z][A-Za-z+ ]*\\d{1,3})$"),
            // the guide ids of places for events, where the name may be only AU | A v B
            PLACE = Pattern.compile("(?i)^M?(?:Peacock|STAN|Paramount|TSN|SN|PPVEVENT|EPL|UEFA|NFL|NBA|NHL(?:LIVE)?|MLB|AppleMLS|ESPNPPV|CASOCCERPPV|MAXPPV|ARPPV|ViaplayIS|APPLETVF1PPV|PDC[a-z]+)\\d+\\..*"),
            COUNTRY = Pattern.compile("^(?:(?:[A-Z]{2,4}(?:\\s*\\([^)]*\\))?|(?i:(?:live|next|event|stan(?: sport)?|peacock|paramount\\+?|live events?)\\s*\\d*))\\s*\\||(?i:(?:live|next|event|stan(?: sport)?|peacock|paramount\\+?|live events?)\\s*\\d+)\\s*:)\\s*(?<rest>.*)$"),
            GROUP = Pattern.compile("(?i).*(?:\\bstan\\b|peacock|paramount|live events?|\\bppv\\b).*"),
            BARE = Pattern.compile("(?i)^(?:ppv event|live event|pdc board|pdc event|mlb|nba|nfl|nhl|epl)\\s*\\d{1,3}$"),
            DATED = Pattern.compile("\\((\\d{4}-\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d)\\)\\s*$"),
            EVENTS = Pattern.compile("(?i).*(event|ppv|epl|mlb|nba|nfl|nhl|mls|pdc|live|stan|peacock|paramount|tsn|sn\\+|board).*");

    static String event(String name) { Channel one = new Channel(); one.name = name; tidy(one); return one.name; }

    /** Gives a channel its short name, and notes whether it is a place for events, and when its event starts. */
    static void tidy(Channel one) {
        String name = one.name.replaceAll("\\s+", " ").trim();
        one.name = name;
        Matcher m;
        if ((m = SLOT.matcher(name)).matches()) slot(one, m.group("rest"), m.group("a") != null ? m.group("a") : m.group("b") + " " + m.group("n"));
        else if ((PLACE.matcher(one.id).matches() || GROUP.matcher(one.group).matches()) && (m = COUNTRY.matcher(name)).matches()) slot(one, m.group("rest"), (PLACE.matcher(one.id).matches() ? one.id : one.group).replaceFirst("\\..*$", "").replaceFirst("^M(?=[A-Z])", "").replaceFirst("(?<=\\D)(?=\\d+$)", " "));
        else if ((m = IDLE.matcher(name)).matches()) slot(one, "", m.group("slot").trim());
        else if ((m = STATUS.matcher(name)).matches()) { slot(one, m.group("rest"), name); if (name.matches("(?i)^end(ed)?\\s*\\|.*")) one.empty = true; }
        else if ((m = NUMBER.matcher(name)).matches()) slot(one, m.group("rest"), m.group("label") + " " + m.group("n"));
        else if ((m = LABEL.matcher(name)).matches() && (EVENTS.matcher(m.group("label")).matches() || name.contains("start:"))) slot(one, m.group("rest"), m.group("label"));
        else if ((m = AFTER.matcher(name)).matches()) slot(one, m.group("rest"), m.group("label"));
        else if (BARE.matcher(name).matches()) { one.slot = one.empty = true; }
        one.starts = starts(name);
    }

    private static void slot(Channel one, String rest, String slot) {
        one.slot = true;
        for (Matcher more; rest != null && (more = COUNTRY.matcher(rest.trim())).matches(); ) rest = more.group("rest");  // more than one thing in front
        one.name = or(rest, slot);
        one.empty = one.name.equals(slot.trim());
    }

    /** "US (Peacock 003) | ... (2026-10-20 14:50:05)": American names are in New York's time, and Australian ones in Sydney's. */
    private static long starts(String name) {
        Matcher m = DATED.matcher(name);
        if (!m.find()) return 0;
        try {
            java.text.SimpleDateFormat as = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.ROOT);
            as.setTimeZone(java.util.TimeZone.getTimeZone(name.startsWith("AU") ? "Australia/Sydney" : "America/New_York"));
            return as.parse(m.group(1)).getTime();
        } catch (java.text.ParseException e) { return 0; }
    }

    /** Whether there is nothing to see on it: the guide says whether it has anything on or to come, where it knows the channel. */
    static boolean idle(Channel one, boolean known, boolean something, long now) {
        if (!one.slot) return false;
        if (one.empty) return true;
        long hour = 3600_000L;
        if (one.starts > now + 1000 * 24 * hour) return true;
        if (one.starts > 0) return now > one.starts + 4 * hour && !(known && something) || known && !something && now > one.starts + 2 * hour;
        return known && !something;
    }

    /** The event without its dates and times, or this when there is no event. */
    private static String or(String event, String slot) {
        String left = event == null ? "" : event
                .replaceAll("\\s*[-–]?\\s*start:.*$", "")
                .replaceAll("\\s*\\((?:\\d{4}-\\d\\d-\\d\\d|\\d{1,2}[./]\\d{1,2})[^)]*\\)\\s*$", "")
                .replaceAll("\\s*@ [A-Z][a-z]{2} \\d{1,2} [\\d:]+ ?(?:[AP]M)?.*$", "")
                .replaceAll("(?i)\\s+\\d{1,2}[:.]\\d\\d(?:\\s*[ap]m)?\\s*$", "")
                .replaceAll("(?i)^(?:\\d{1,2}/\\d{1,2}\\s+)?(?:[A-Z]{3}\\s+)?\\d{1,2}(?:[:.]\\d\\d\\s*(?:[ap]m)?|\\s*[ap]m)\\s+(?=\\S)", "")
                .trim();
        return left.isEmpty() || left.matches("(?i)\\W*no event.*") ? slot.trim() : left;
    }
}
