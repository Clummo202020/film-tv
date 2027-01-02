package filmandtv.live;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Each supplier sends one stream at a time: which streams share one, and which recordings are too many. */
final class Clash {
    private static final Pattern LOGIN = Pattern.compile("^https?://([^/]+)/(?:live/)?([^/?]+)/[^/?]+/\\d+(?:\\.\\w+)?(?:\\?.*)?$");

    /** The server, and the name of the login where the address has one. Only for comparing: it isn't to be shown or noted anywhere. */
    static String supplier(String url) {
        Matcher login = LOGIN.matcher(url);
        if (login.matches()) return login.group(1) + "/" + login.group(2);
        String[] parts = url.split("/");
        return parts.length > 2 ? parts[2] : url;
    }

    static Set<String> suppliers(List<Channel> all) { Set<String> found = new HashSet<>(); for (Channel one : all) found.add(supplier(one.url)); return found; }

    /** Gives back the recordings that there is no supplier left for. Where only the extra minutes at the ends are in the way, those are cut instead. */
    static List<Recording> settle(List<Recording> all, int suppliers, long now) {
        List<Recording> here = new ArrayList<>(), over = new ArrayList<>();
        for (Recording one : all) if (one.state <= Recording.GOING && one.until() > now) here.add(one);
        here.sort((a, b) -> a.state != b.state ? Integer.compare(b.state, a.state) : Long.compare(a.start, b.start));  // what is going on already comes first
        List<Recording> fits = new ArrayList<>();
        for (Recording one : here) {
            List<Recording> cut = new ArrayList<>();
            if (most(fits, one.from(), one.until()) < suppliers) { fits.add(one); continue; }
            if (most(fits, one.start, one.stop, true) >= suppliers) { over.add(one); continue; }
            for (Recording other : fits) {
                if (other.until() <= one.from() || other.from() >= one.until()) continue;
                if (other.stop <= one.start) cut.add(other);  // ends before this begins
                else if (other.start >= one.stop) one.after = Math.min(one.after, Math.max(0, other.from() - one.stop));
            }
            for (Recording other : cut) {
                if (most(fits, one.from(), one.until()) < suppliers) break;
                one.before = Math.min(one.before, Math.max(0, one.start - other.stop));
                other.after = Math.max(0, one.from() - other.stop);
            }
            if (most(fits, one.from(), one.until()) >= suppliers) { one.before = 0; one.after = 0; }
            if (most(fits, one.from(), one.until()) >= suppliers) over.add(one); else fits.add(one);
        }
        return over;
    }

    private static int most(List<Recording> all, long from, long until) { return most(all, from, until, false); }

    /** The most at the same moment in this time. Bare is without the extra minutes. */
    private static int most(List<Recording> all, long from, long until, boolean bare) {
        int most = 0;
        for (Recording each : all) {
            long begin = Math.max(from, bare ? each.start : each.from());
            if (begin >= until || (bare ? each.stop : each.until()) <= begin) continue;
            int n = 0;
            for (Recording other : all) if ((bare ? other.start : other.from()) <= begin && (bare ? other.stop : other.until()) > begin) n++;
            most = Math.max(most, n);
        }
        return most;
    }

    private Clash() {}
}
