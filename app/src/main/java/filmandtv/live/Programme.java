package filmandtv.live;

/** One entry of the guide. Times are in milliseconds. */
final class Programme {
    long start, stop;
    String title = "", sub = "", text = "";
    boolean live;

    boolean on(long time) { return start <= time && stop > time; }
}
