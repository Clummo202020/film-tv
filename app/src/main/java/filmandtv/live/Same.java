package filmandtv.live;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Whether two listings are of the same event, though every broadcaster spells the names its own way. */
final class Same {
    private static final Pattern SIDES = Pattern.compile("\\s+(?:v|vs|versus|@|at)\\.?\\s+", Pattern.CASE_INSENSITIVE);
    private static final Set<String> NOTHING = new HashSet<>(Arrays.asList("fc", "afc", "cf", "sc", "ac", "as", "the", "de", "bk", "fk", "sk", "if", "rugby", "rfc", "club", "and", "live", "4k", "uhd"));

    /** The two sides of a match, as sets of words, or null when it isn't one. */
    static String[][] sides(String title) {
        String match = Words.split(title)[0].replaceAll("\\([^)]*\\)", " ");
        String[] two = SIDES.split(match);
        if (two.length != 2) return null;
        String[][] sides = {words(two[0].replaceAll("^.*: ", "")), words(two[1].replaceAll(" [-–|] .*$", ""))};
        return sides[0].length == 0 || sides[1].length == 0 ? null : sides;
    }

    private static String[] words(String name) {
        String plain = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replaceAll("['’`.]", "").replaceAll("[^a-z0-9]+", " ").trim()
                .replaceAll("\\bunited\\b", "utd").replaceAll("\\bman (?=utd|city)", "manchester ").replaceAll("\\bspurs\\b", "tottenham hotspur").replaceAll("\\bwolves\\b", "wolverhampton wanderers").replaceAll("\\bpsg\\b", "paris saint germain").replaceAll("\\bst\\b", "saint").replaceAll("\\bwomens?\\b|\\bladies\\b", "women").replaceAll("\\bsheff\\b", "sheffield").replaceAll("\\bnottm\\b", "nottingham");
        return Arrays.stream(plain.split(" ")).filter(w -> !w.isEmpty() && !NOTHING.contains(w)).toArray(String[]::new);
    }

    static boolean side(String[] a, String[] b) {
        Set<String> x = new HashSet<>(Arrays.asList(a)), y = new HashSet<>(Arrays.asList(b));
        for (String mark : new String[] {"women", "u23", "u21", "u20", "u19", "u18", "u17", "b", "ii"}) if (x.contains(mark) != y.contains(mark)) return false;
        return x.containsAll(y) || y.containsAll(x);
    }

    static boolean event(String one, String[][] sides, String other) {
        String[][] theirs = sides(other);
        if (sides == null || theirs == null) return sides == null && theirs == null && Words.split(one)[0].equalsIgnoreCase(Words.split(other)[0]);
        return side(sides[0], theirs[0]) && side(sides[1], theirs[1]) || side(sides[0], theirs[1]) && side(sides[1], theirs[0]);
    }
}
