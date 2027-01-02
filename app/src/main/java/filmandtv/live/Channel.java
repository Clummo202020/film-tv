package filmandtv.live;

/** One line of a playlist. */
final class Channel {
    String name = "", id = "", logo = "", group = "", url = "", key = "";
    int number, list;  // its place among them all, and which playlist it is from
    boolean slot, empty;  // a place for events, and one with no event in its name
    long starts;  // when the name says its event starts, or 0
}
