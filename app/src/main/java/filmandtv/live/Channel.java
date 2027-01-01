package filmandtv.live;

/** One line of a playlist. */
final class Channel {
    String name = "", raw = "", id = "", logo = "", group = "", url = "", key = "";
    int number;
    boolean slot, empty;  // a place for events, and one with no event in its name
    long starts;  // when the name says its event starts, or 0
}
