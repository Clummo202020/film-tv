package filmandtv.live;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import java.io.StringReader;
import java.util.List;
import org.junit.Test;

public class WordsTest {
    @Test public void titles() {
        assertTrue(Words.live("\uD83D\uDD34 LIVE: Football League: Burnley v Sheff Utd"));
        assertTrue(Words.live("LIVE: Stateside: Tampa"));
        assertFalse(Words.live("Liverpool v Leeds"));
        assertFalse(Words.live("Live and Let Die"));
        assertEquals("Setanta: Premier League", Words.title("\uD83D\uDD34 LIVE - Setanta: Premier League"));
        assertArrayEquals(new String[] {"Burnley v Sheff Utd", "Football League"}, Words.split("Football League: Burnley v Sheff Utd"));
        assertArrayEquals(new String[] {"Gloucester v Bristol", "Rugby Union"}, Words.split("Rugby Union. Gloucester v Bristol"));
        assertArrayEquals(new String[] {"Next Match: Arsenal v Leeds", ""}, Words.split("Next Match: Arsenal v Leeds"));
        assertArrayEquals(new String[] {"The Traitors: Uncloaked", ""}, Words.split("The Traitors: Uncloaked"));
        assertEquals("On TNT Sports 1.\nAnfield. Kick-off: 8pm.", Words.text("On TNT Sports 1. | Anfield. Kick-off: 8pm."));
    }

    @Test public void times() {
        assertEquals(1798815000000L, Words.stamp("20270101145000 +0000"));
        assertEquals(1798815000000L, Words.stamp("20270101155000 +0100"));
        assertEquals(1798815000000L, Words.stamp("20270101095000 -0500"));
        assertEquals(1709164800000L, Words.stamp("20240229000000 +0000"));
        assertEquals(0, Words.stamp("soon"));
    }

    @Test public void playlist() throws Exception {
        List<Channel> all = Playlist.read(new StringReader("#EXTM3U\n#EXTINF:-1 tvg-id=\"UK.One\" tvg-logo=\"http://x/a,b.png\" group-title=\"Sky, Sports\",Sky, One\nhttp://x/1\n\n#EXTINF:-1,Plain\n#EXTGRP:News\n#EXTVLCOPT:x=y\nhttp://x/2\n#EXTINF:-1 tvg-id=\"\",No group\r\nhttp://x/3"));
        assertEquals(3, all.size());
        assertEquals("Sky, One", all.get(0).name);
        assertEquals("Sky, Sports", all.get(0).group);
        assertEquals("UK.One", all.get(0).id);
        assertEquals("News", all.get(1).group);
        assertEquals("http://x/2", all.get(1).url);
        assertEquals("Other", all.get(2).group);
        assertEquals("http://x/3", all.get(2).url);
    }

    @Test public void login() throws Exception {
        String made = Xtream.playlist("http://x:80", "me", "p%20w", "[{\"category_id\":\"7\",\"category_name\":\"Sky\"},{\"category_id\":\"3\",\"category_name\":\"TNT\"}]",
                "[{\"name\":\"TNT 1\",\"stream_id\":11,\"stream_icon\":null,\"epg_channel_id\":null,\"category_id\":\"3\"},{\"name\":\"Sky, \\\"One\\\"\",\"stream_id\":12,\"stream_icon\":\"http://x/a.png\",\"epg_channel_id\":\"UK.One\",\"category_id\":\"7\"}]");
        List<Channel> all = Playlist.read(new StringReader(made));
        assertEquals(2, all.size());
        assertEquals("Sky, 'One'", all.get(0).name);
        assertEquals("Sky", all.get(0).group);
        assertEquals("UK.One", all.get(0).id);
        assertEquals("http://x:80/live/me/p%20w/12.ts", all.get(0).url);
        assertEquals("", all.get(1).logo);
        assertEquals("", all.get(1).id);
    }

    @Test public void labels() {
        assertEquals("[1080p, 50fps, DD+ 5.1]", Labels.of(1920, 1080, 49.2f, "", "audio/eac3", 6).toString());
        assertEquals("[2160p, HLG, 50fps, DD 2.0]", Labels.of(3840, 2160, 50, "HLG", "audio/ac3", 2).toString());
        assertEquals("[720p, 25fps, Stereo]", Labels.of(1280, 720, 24.9f, "", "audio/mp4a-latm", 2).toString());
        assertEquals("[576p, Stereo]", Labels.of(720, 576, 0, "", "audio/mpeg-L2", 2).toString());
        assertEquals("[1080p, 5.1]", Labels.of(1440, 1080, 0, "", "audio/mp4a-latm", 6).toString());
    }

    private static Channel made(String name, String id, String group) {
        Channel one = new Channel();
        one.name = name; one.id = id; one.group = group; one.key = one.url = name + id + group + Math.random();
        return one;
    }

    @Test public void copies() {
        List<Channel> all = new java.util.ArrayList<>();
        String[][] each = {{"Sky Sports F1", "f1", "Sky"}, {"Sky Sports F1 HD", "f1", "Sky"}, {"Sky Sports F1 (FHD)", "f1", "Sky"}, {"Sky Sports F1 4K", "f1", "4K UHD"}, {"Setanta | Event 1", "s", "Setanta"}, {"Setanta | Event 2", "s", "Setanta"}, {"No id HD", "", "A"}, {"No id", "", "A"}, {"No id", "", "B"}, {"TNT Sports 1", "t1", "TNT"}, {"TNT Sports 2", "t2", "TNT"}};
        for (String[] one : each) all.add(made(one[0], one[1], one[2]));
        assertEquals(4, Playlist.copies(all, all.get(1)).size());
        assertEquals("Sky Sports F1 HD", Playlist.copies(all, all.get(1)).get(0).name);
        assertEquals("Sky Sports F1 (FHD)", Playlist.copies(all, all.get(1)).get(1).name);
        assertEquals("Sky Sports F1", Playlist.copies(all, all.get(1)).get(2).name);
        assertEquals("Sky Sports F1 4K", Playlist.copies(all, all.get(1)).get(3).name);
        all.add(made("Sky Sports F1 UHD", "f1", "Sky"));
        assertEquals("Sky Sports F1 UHD", Playlist.copies(all, all.get(3)).get(1).name);
        assertEquals("Sky Sports F1", Playlist.copies(all, all.get(3)).get(2).name);
        assertEquals(1, Playlist.copies(all, all.get(4)).size());
        assertEquals(2, Playlist.copies(all, all.get(6)).size());
        assertEquals(1, Playlist.copies(all, all.get(9)).size());
        assertEquals("sky sports+ 12", Playlist.plain("Sky Sports+ 12 | UHD 50fps"));
        assertEquals("bbc one", Playlist.plain("BBC One HD"));
    }

    @Test public void rates() {
        float[] tv = {60, 59.94f, 50, 30, 29.97f, 25, 24, 23.976f};
        assertEquals(2, FrameRate.suited(tv, 50));
        assertEquals(2, FrameRate.suited(tv, 25));
        assertEquals(1, FrameRate.suited(tv, 60000 / 1001f));
        assertEquals(-1, FrameRate.suited(new float[] {60}, 50));
        assertEquals(50, FrameRate.usual(50.01), 0);
        long[] shown = new long[100];
        for (int n = 1; n < 100; n++) shown[n] = shown[n - 1] + (n % 7 == 0 ? 40011 : 20000) - n % 2;
        assertEquals(50, FrameRate.of(shown), 0);
        assertEquals(0, FrameRate.usual(41), 0);
        assertEquals("Spanish", Labels.language("es", false));
        assertEquals("", Labels.language("und", false));
        assertEquals("Audio description", Labels.language("en", true));
    }

    @Test public void events() {
        String[][] each = {{"US (Paramount 001) | Sheffield United vs. Middlesbrough (2026-12-26 08:20:00)", "Sheffield United vs. Middlesbrough"}, {"CA (TSN+ 055) | (2098-12-31 08:00:11)", "TSN+ 055"}, {"AU (STAN 40) | No event streaming", "STAN 40"},
                {"(Apple) (MLS) 001 | Vancouver vs. New England (2026-12-18 19:25:00)", "Vancouver vs. New England"}, {"Next | Hull vs. Liverpool | all | 26-12-2026 | 18:15 (GMT) | 8K EXCLUSIVE | CA: SOCCER PPV 13", "Hull vs. Liverpool"}, {"- NO EVENT STREAMING - | 8K EXCLUSIVE | US: APPLE TV F1 PPV 16", "APPLE TV F1 PPV 16"},
                {"UEFA | 13 - Sheriff Tiraspol vs Servette 20.00", "Sheriff Tiraspol vs Servette"}, {"UEFA | 07 - Jablonec vs Iberia 1999 8:00 PM", "Jablonec vs Iberia 1999"}, {"NFL | 06 - 12/26 8pm Commanders at Vikings", "Commanders at Vikings"}, {"NFL | 14 - 4:25pm 49ers at Chiefs", "49ers at Chiefs"},
                {"PPV EVENT 06: Haney vs. Paro (12.19 8:00 PM ET)", "Haney vs. Paro"}, {"EPL 02: 15:00 Manchester City vs Hull City", "Manchester City vs Hull City"}, {"Orlando Magic vs Toronto Raptors @ Dec 26 7:00 PM :NBA 05", "Orlando Magic vs Toronto Raptors"}, {":NBA 12", "NBA 12"},
                {"Sky Sports Main Event", "Sky Sports Main Event"}, {"Channel 4 | HD", "Channel 4 | HD"}, {"Setanta | Event 4", "Setanta | Event 4"}, {"BBC One: London", "BBC One: London"}};
        for (String[] one : each) assertEquals(one[1], Names.event(one[0]));
    }

    private static boolean same(String a, String b) { return Same.event(a, Same.sides(a), b); }

    @Test public void sameEvent() {
        assertTrue(same("Friday Night Football: Leeds United v Everton", "Leeds Utd v Everton"));
        assertTrue(same("Premier League: Leeds vs Everton", "Football. Everton v Leeds United FC"));
        assertTrue(same("Man Utd v Spurs", "Premier League: Manchester United vs Tottenham Hotspur"));
        assertTrue(same("World Darts Championship", "World Darts Championship"));
        assertTrue(same("Rugby Union. Gloucester v Bristol", "Gloucester Rugby vs Bristol (Gallagher PREM)"));
        assertFalse(same("Manchester City v Everton", "Manchester United v Everton"));
        assertFalse(same("Arsenal v Chelsea", "Arsenal Women v Chelsea Women"));
        assertFalse(same("Leeds United v Everton", "World Darts Championship"));
        assertFalse(same("Stateside: Tampa", "World Darts Championship"));
    }

    private static boolean idle(String name, boolean known, boolean something) {
        Channel one = new Channel();
        one.name = name;
        Names.tidy(one);
        return Names.idle(one, known, something, 1798833600000L);  // 8pm on 1 January 2027
    }

    @Test public void idle() {
        assertTrue(idle("AU (STAN 40) | No event streaming", false, false));
        assertTrue(idle("CA (TSN+ 055) | (2098-12-31 08:00:11)", false, false));
        assertTrue(idle("UEFA | 08 -", true, false));
        assertTrue(idle("PPV EVENT 33", false, false));
        assertTrue(idle("End | Spurs vs. Bournemouth | all | 26-12-2026 | 15:45 (GMT) | 8K EXCLUSIVE | CA: SOCCER PPV 11", false, false));
        assertTrue(idle("US (Paramount 001) | Sheffield United vs. Middlesbrough (2026-12-26 08:20:00)", false, false));
        assertFalse(idle("US (Paramount 051) | Cagliari vs. Sassuolo (2027-01-11 13:20:00)", true, false));
        assertFalse(idle("AU (STAN 01) | Leeds United v Everton (2027-01-02 06:50:00)", true, false));  // that is 7.50pm here
        assertTrue(idle("AU (STAN 01) | Leeds United v Everton (2027-01-02 03:50:00)", true, false));
        assertFalse(idle("UEFA | 13 - Sheriff Tiraspol vs Servette 20.00", true, true));
        assertTrue(idle("UEFA | 13 - Sheriff Tiraspol vs Servette 20.00", true, false));
        assertFalse(idle("UEFA | 13 - Sheriff Tiraspol vs Servette 20.00", false, false));
        assertFalse(idle("Sky Sports Main Event", false, false));
        assertFalse(idle("TNT Sports 1", true, false));
    }

    @Test public void countryOnly() {
        Channel one = new Channel();
        one.name = "AU | Leeds United v Everton Premier League Matchweek 19 2026/2027";
        one.id = "MSTAN49.au";
        Names.tidy(one);
        assertEquals("Leeds United v Everton Premier League Matchweek 19 2026/2027", one.name);
        assertFalse(Names.idle(one, true, true, 1798833600000L));
        assertTrue(Names.idle(one, true, false, 1798833600000L));
        Channel other = new Channel();
        other.name = "AU |";
        other.id = "MSTAN04.au";
        Names.tidy(other);
        assertEquals("STAN 04", other.name);
        assertTrue(Names.idle(other, false, false, 1798833600000L));
        for (String each : new String[] {"AU | Oasis at Wembley", "US | LIVE | Oasis at Wembley", "LIVE EVENT 03 | Oasis at Wembley", "US (Live Event 3) | Oasis at Wembley", "Live Event 12: Oasis at Wembley", "Oasis at Wembley"}) {
            Channel live = new Channel();
            live.name = each;
            live.group = "Live Events";
            Names.tidy(live);
            assertEquals("Oasis at Wembley", live.name);
        }
        Channel fight = new Channel();
        fight.name = "AU | UFC 300: Main Card";
        fight.group = "Live Events";
        Names.tidy(fight);
        assertEquals("UFC 300: Main Card", fight.name);
        Channel sky = new Channel();
        sky.name = "UK | Sky Sports F1";
        sky.id = "UK.SkySportsF1";
        Names.tidy(sky);
        assertEquals("UK | Sky Sports F1", sky.name);
        assertFalse(Names.idle(sky, true, false, 1798833600000L));
    }

    private static Channel from(int list, String name) { Channel one = new Channel(); one.list = list; one.name = name; one.url = "http://x/" + list + name.hashCode(); return one; }

    @Test public void comparing() {
        List<Channel> all = new java.util.ArrayList<>(java.util.Arrays.asList(from(0, "Dave"), from(0, "BBC One HD"), from(0, "BBC One"), from(1, "BBC One"), from(1, "Dave"), from(2, "BBC One FHD"), from(2, "Dave"), from(2, "Gold")));
        assertEquals("[bbc one, dave]", Compare.choose(all, 3).keySet().toString());
        assertEquals(3, Compare.choose(all, 1).get("bbc one").size());
        assertEquals("{}", Compare.choose(all.subList(0, 3), 3).toString());
    }

    private static Series.Showing on(String guide, String from, int minutes, String title, String text, int rank) {
        Series.Showing one = new Series.Showing();
        one.guide = guide; one.start = Words.stamp(from + "00 +0000"); one.stop = one.start + minutes * 60000L; one.title = title; one.text = text; one.rank = rank;
        return one;
    }

    private static String chosen(List<Series.Showing> all) { StringBuilder out = new StringBuilder(); for (Series.Showing one : all) out.append(one.guide).append(' ').append(Words.day(one.start)).append(", "); return out.toString(); }

    @Test public void series() {
        String first = "Highlights from eight Premier League matches.", second = "Highlights from two games as the opening fixtures continue.";
        List<Series.Showing> all = new java.util.ArrayList<>(java.util.Arrays.asList(on("Two", "202701040810", 60, "Match of the Day", second, 2), on("One", "202701022225", 85, "Match of the Day", first, 1), on("OneEast", "202701022225", 85, "Match of the Day", "Said another way altogether, at some length.", 9),
                on("One", "202701030725", 85, "Match of the Day", first, 1), on("One", "202701032230", 60, "Match of the Day 2", second, 1), on("One", "202701031200", 60, "Match of the Day Live", "", 1), on("Two", "202701062240", 80, "Match of the Day", "Nine midweek games from the Premier League.", 2)));
        Series every = new Series();
        every.title = "Match of the Day";
        long now = Words.stamp("20270102120000 +0000");
        List<Recording> had = new java.util.ArrayList<>();
        assertEquals("One Sat 2 Jan, One Sun 3 Jan, Two Wed 6 Jan, ", chosen(every.choose(all, had, now)));
        long after = Words.stamp("20270103000000 +0000");  // the first one failed: its repeat
        assertEquals("One Sun 3 Jan, One Sun 3 Jan, Two Wed 6 Jan, ", chosen(every.choose(all, had, after)));
        Recording made = new Recording();
        made.title = "Match of the Day"; made.text = first; made.start = Words.stamp("20270102222500 +0000");
        had.add(made);
        assertEquals("One Sun 3 Jan, Two Wed 6 Jan, ", chosen(every.choose(all, had, after)));
        every.guide = "Two";
        assertEquals("Two Mon 4 Jan, Two Wed 6 Jan, ", chosen(every.choose(all, had, now)));
        String news = "The latest national and international news stories.";  // the same words every day
        every.guide = ""; every.title = "News";
        assertEquals("One Sat 2 Jan, One Sun 3 Jan, ", chosen(every.choose(java.util.Arrays.asList(on("One", "202701021800", 30, "News", news, 1), on("One", "202701031805", 30, "News", news, 1)), new java.util.ArrayList<>(), now)));
    }

    @Test public void troubles() throws Exception {
        Recording one = new Recording();
        one.state = Recording.MADE;
        assertEquals("", one.trouble());
        one.swaps = 2; one.missing = 20500;
        assertEquals("Swapped twice, 20 seconds missing", Recording.of(one.json()).trouble());
        one.state = Recording.FAILED;
        assertEquals("Nothing was recorded", one.trouble());
    }

    private static Recording plan(String title, int from, int until) {
        Recording one = new Recording();
        one.id = one.title = title; one.start = from * 60000L; one.stop = until * 60000L; one.before = 120000; one.after = 600000;
        return one;
    }

    @Test public void clashes() {
        assertEquals("x.com:80/me", Clash.supplier("http://x.com:80/live/me/pass/12.ts"));
        assertEquals("x.com:80/me", Clash.supplier("http://x.com:80/me/pass/12"));
        assertEquals("y.com", Clash.supplier("https://y.com/some/list.m3u8"));
        Recording a = plan("a", 100, 160), b = plan("b", 160, 200), c = plan("c", 130, 190), d = plan("d", 150, 170);
        assertEquals(0, Clash.settle(java.util.Arrays.asList(a, b), 2, 0).size());
        assertEquals(600000, a.after);
        assertEquals(0, Clash.settle(java.util.Arrays.asList(a, b), 1, 0).size());  // one after the other: only the extra minutes go
        assertTrue(a.until() <= b.from() && a.until() >= a.stop && b.from() <= b.start);
        List<Recording> over = Clash.settle(java.util.Arrays.asList(a, b, c), 1, 0);
        assertEquals(1, over.size());
        assertEquals("c", over.get(0).title);
        assertEquals(0, Clash.settle(java.util.Arrays.asList(a, b, c), 2, 0).size());
        assertEquals("d", Clash.settle(java.util.Arrays.asList(a, b, c, d), 2, 0).get(0).title);
        assertEquals(0, Clash.settle(java.util.Arrays.asList(a, b, c, d), 3, 0).size());
        d.state = Recording.GOING;
        assertEquals("c", Clash.settle(java.util.Arrays.asList(a, b, c, d), 2, 0).get(0).title);
    }
}
