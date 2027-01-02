package filmandtv.live;

import java.util.HashSet;
import java.util.Set;

/** Notes a mark for every coded piece of picture in a transport stream. Streams passed on from one source have the same pieces, however they are packed. */
final class Feed {
    private static final int SHORTEST = 200;  // the small ones can be alike by chance
    final Set<Long> marks = new HashSet<>();
    long bytes;
    private final byte[] packet = new byte[188];
    private int filled, map = -1, video = -1;
    private boolean begun;
    private long hash;
    private int length, zeros;

    void add(byte[] some, int count) {
        bytes += count;
        for (int n = 0; n < count; ) {
            if (filled == 0 && some[n] != 0x47) { n++; continue; }
            int take = Math.min(188 - filled, count - n);
            System.arraycopy(some, n, packet, filled, take);
            n += take;
            if ((filled += take) < 188) return;
            filled = 0;
            if (packet[0] == 0x47) packet();
        }
    }

    private int at(int n) { return n < 188 ? packet[n] & 255 : 0; }

    private void packet() {
        int pid = (at(1) & 31) << 8 | at(2), has = at(3) >> 4 & 3, from = 4;
        boolean start = (at(1) & 64) != 0;
        if ((has & 2) != 0) from += 1 + at(4);
        if ((has & 1) == 0 || from >= 188) return;
        if (pid == 0 && start) {
            from += 1 + at(from);
            int end = Math.min(184, from + 3 + ((at(from + 1) & 15) << 8 | at(from + 2)) - 4);
            for (int n = from + 8; n + 3 < end + 1; n += 4) if ((at(n) << 8 | at(n + 1)) != 0) { map = (at(n + 2) & 31) << 8 | at(n + 3); break; }
        } else if (pid == map && start) {
            from += 1 + at(from);
            int end = Math.min(184, from + 3 + ((at(from + 1) & 15) << 8 | at(from + 2)) - 4);
            for (int n = from + 12 + ((at(from + 10) & 15) << 8 | at(from + 11)); n + 4 < end + 1; n += 5 + ((at(n + 3) & 15) << 8 | at(n + 4))) {
                int kind = at(n);
                if (kind == 0x1b || kind == 0x24 || kind == 2 || kind == 1) { video = (at(n + 1) & 31) << 8 | at(n + 2); break; }
            }
        } else if (pid == video) {
            if (start) { from += 9 + at(from + 8); begun = true; }
            if (begun) for (int n = from; n < 188; n++) piece(packet[n]);
        }
    }

    private void piece(byte one) {
        if (one == 0) { zeros++; return; }
        if (one == 1 && zeros >= 2) {
            if (length >= SHORTEST) marks.add(hash);
            hash = 0xcbf29ce484222325L;
            length = zeros = 0;
            return;
        }
        for (; zeros > 0; zeros--) mix(0);
        mix(one);
    }

    private void mix(int one) { hash = (hash ^ one & 255) * 0x100000001b3L; length++; }

    /** How many pieces both have. */
    static int shared(Feed a, Feed b) { Set<Long> both = new HashSet<>(a.marks); both.retainAll(b.marks); return both.size(); }
}
