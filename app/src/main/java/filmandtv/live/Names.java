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
            EVENTS = Pattern.compile("(?i).*(event|ppv|epl|mlb|nba|nfl|nhl|mls|pdc|live|stan|peacock|paramount|tsn|sn\\+|board).*");

    static String event(String name) {
        name = name.replaceAll("\\s+", " ").trim();
        Matcher m = SLOT.matcher(name);
        if (m.matches()) return or(m.group("rest"), m.group("a") != null ? m.group("a") : m.group("b") + " " + m.group("n"));
        m = IDLE.matcher(name);
        if (m.matches()) return m.group("slot").trim();
        m = STATUS.matcher(name);
        if (m.matches()) return or(m.group("rest"), name);
        m = NUMBER.matcher(name);
        if (m.matches()) return or(m.group("rest"), m.group("label") + " " + m.group("n"));
        m = LABEL.matcher(name);
        if (m.matches() && (EVENTS.matcher(m.group("label")).matches() || name.contains("start:"))) return or(m.group("rest"), m.group("label"));
        m = AFTER.matcher(name);
        if (m.matches()) return or(m.group("rest"), m.group("label"));
        return name;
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
