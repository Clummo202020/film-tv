package filmandtv.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** A show's episodes, one season at a time. Left and Right change the season. */
public class ShowActivity extends Activity {
    private Look look;
    private ListView list;
    private TextView heading;
    private ArrayAdapter<Item> adapter;
    private List<Item> all = new ArrayList<>();
    private List<Integer> seasons = new ArrayList<>();
    private int season = -1;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (Library.get() == null) { finish(); return; }
        look = new Look(this);
        View dark = new View(this);
        dark.setBackground(new GradientDrawable(GradientDrawable.Orientation.RIGHT_LEFT, new int[] {0xE6000000, 0xD0000000, 0x00000000}));
        look.place(dark, 820, 0, 1100, 1080);
        heading = look.text(30, Look.WHITE, R.font.inter_bold);
        look.place(heading, 1130, 120, 740, 44);
        adapter = new ArrayAdapter<Item>(this, 0) {
            @Override public View getView(int n, View old, ViewGroup parent) {
                TextView view = old != null ? (TextView) old : look.text(26, Look.WHITE, R.font.inter);
                Item item = getItem(n);
                String title = item.heading.replaceFirst("^S\\d+ E", "").replaceFirst("  \u2022  ", ".  ");
                view.setText(title + (item.watched ? "   \u2713" : item.percent > 0 ? "   " + item.percent + "%" : ""));
                view.setTextColor(item.watched ? 0xFF85858F : Look.WHITE);
                view.setSingleLine();
                view.setEllipsize(android.text.TextUtils.TruncateAt.END);
                view.setPadding(look.px(24), look.px(19), look.px(24), look.px(19));
                return view;
            }
        };
        list = new ListView(this);
        list.setAdapter(adapter);
        list.setDivider(null);
        list.setVerticalScrollBarEnabled(false);
        GradientDrawable focus = new GradientDrawable();
        focus.setColor(0x38FFFFFF);
        focus.setCornerRadius(look.px(12));
        list.setSelector(focus);
        list.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> a, View view, int n, long id) { look.show(adapter.getItem(n)); }
            @Override public void onNothingSelected(AdapterView<?> a) { }
        });
        list.setOnItemClickListener((a, view, n, id) -> PlayActivity.open(this, adapter.getItem(n)));
        list.setOnItemLongClickListener((a, view, n, id) -> { menu(adapter.getItem(n)); return true; });
        look.place(list, 1106, 190, 770, 850);
        setContentView(look.page);
        list.requestFocus();
    }

    @Override protected void onResume() { super.onResume(); if (Library.get() != null) load(true); }

    private void load(boolean find) {
        all = Library.get().episodes(getIntent().getStringExtra("id"), getIntent().getStringExtra("root"));
        if (all.isEmpty()) { finish(); return; }
        TreeSet<Integer> found = new TreeSet<>();
        for (Item item : all) found.add(item.season);
        seasons = new ArrayList<>(found);
        Item next = null;
        if (find) for (Item item : all) if (next == null && !item.watched && item.season > 0) next = item;
        if (next == null && !seasons.contains(season)) next = all.get(0);
        int keep = list.getSelectedItemPosition();
        if (next != null) season = next.season;
        show(next, keep);
    }

    private void show(Item select, int keep) {
        adapter.clear();
        int at = Math.max(0, keep);
        for (Item item : all) if (item.season == season) { if (item == select) at = adapter.getCount(); adapter.add(item); }
        String name = season == 0 ? "Specials" : season == Library.DATED ? "Recordings" : "Season " + season;
        heading.setText((seasons.size() > 1 ? "\u2039   " : "") + name + (seasons.size() > 1 ? "   \u203A" : ""));
        list.setSelection(Math.min(at, adapter.getCount() - 1));
        look.show(adapter.getItem(Math.min(at, adapter.getCount() - 1)));
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int by = event.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : event.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : 0;
        if (by == 0 || seasons.size() < 2) return super.dispatchKeyEvent(event);
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            season = seasons.get((seasons.indexOf(season) + by + seasons.size()) % seasons.size());
            show(null, 0);
        }
        return true;
    }

    private void menu(Item item) {
        List<String> names = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        History history = Library.get().history;
        names.add(item.watched ? "Mark as unwatched" : "Mark as watched");
        actions.add(() -> history.mark(item, !item.watched));
        List<Item> before = new ArrayList<>(), same = new ArrayList<>();
        for (Item one : all) {
            if (one.season == season) same.add(one);
            if (one == item) break;
            before.add(one);
        }
        if (!before.isEmpty()) { names.add("Mark all before this as watched"); actions.add(() -> history.markAll(before, true)); }
        if (item.percent > 0) { names.add("Clear progress"); actions.add(() -> history.clear(item)); }
        new AlertDialog.Builder(this).setTitle(item.heading).setItems(names.toArray(new String[0]), (d, n) -> { actions.get(n).run(); load(false); }).show();
    }
}
