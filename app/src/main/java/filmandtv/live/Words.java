package filmandtv.live;

import java.util.Calendar;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Tidies the guide's words for the screen, and writes times. */
final class Words {
    private static final Pattern LIVE = Pattern.compile("^\\s*(?:\\x{1F534}\\s*)?LIVE(?::|\\s+-)\\s*|^\\s*\\x{1F534}\\s*");
    private static final Pattern MATCH = Pattern.compile("^(.{2,60}?)(?:: |\\. )(.+ (?:v|vs|@) .+)$");
    private static final Pattern NOTICE = Pattern.compile("(?i)^(next|up next|coming|kick|later|no ).*");

    static boolean live(String title) { return LIVE.matcher(title).find(); }

    static String title(String title) { return LIVE.matcher(title).replaceFirst("").trim(); }

    /** "Friday Night Football: Leeds v Everton" as the match, and then what it is part of. */
    static String[] split(String title) {
        Matcher match = MATCH.matcher(title);
        if (!match.matches() || NOTICE.matcher(title).matches() || match.group(1).matches(".* (v|vs|@) .*")) return new String[] {title, ""};
        return new String[] {match.group(2), match.group(1)};
    }

    static String text(String text) { return text.replaceAll("\\s+\\|\\s+", "\n").replaceAll("\\n{2,}", "\n").trim(); }

    static String time(long time) {
        Calendar when = Calendar.getInstance();
        when.setTimeInMillis(time);
        int hour = when.get(Calendar.HOUR_OF_DAY), minute = when.get(Calendar.MINUTE);
        return (hour % 12 == 0 ? 12 : hour % 12) + (minute == 0 ? "" : ":" + (minute < 10 ? "0" : "") + minute) + (hour < 12 ? "am" : "pm");
    }

    static String day(long time) {
        Calendar when = Calendar.getInstance();
        when.setTimeInMillis(time);
        return new String[] {"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"}[when.get(Calendar.DAY_OF_WEEK) - 1] + " " + when.get(Calendar.DAY_OF_MONTH) + " "
                + new String[] {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"}[when.get(Calendar.MONTH)];
    }

    /** "20270101145000 +0000" in milliseconds, or 0. */
    static long stamp(String s) {
        try {
            long y = number(s, 0, 4), m = number(s, 4, 6), d = number(s, 6, 8);
            y -= m <= 2 ? 1 : 0;
            long era = y / 400, yoe = y - era * 400, doy = (153 * (m + (m > 2 ? -3 : 9)) + 2) / 5 + d - 1, doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
            long seconds = (era * 146097 + doe - 719468) * 86400 + number(s, 8, 10) * 3600 + number(s, 10, 12) * 60 + number(s, 12, 14);
            if (s.length() >= 20) seconds -= (s.charAt(15) == '-' ? -1 : 1) * (number(s, 16, 18) * 3600 + number(s, 18, 20) * 60);
            return seconds * 1000;
        } catch (RuntimeException e) { return 0; }
    }

    private static long number(String s, int from, int to) { return Long.parseLong(s.substring(from, to)); }
}
