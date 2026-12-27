package app.zenplay.player;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * CloudStream-style subtitle dialogue list (v3.0): every cue of the
 * loaded external subtitle file with its timestamp, the current line
 * highlighted and auto-scrolled as the video plays, tap a line to
 * jump the video to that dialogue. Opens as the app's usual right
 * side panel; the video keeps playing behind it. ListView recycling
 * keeps 2000+ cue files smooth.
 */
public class SubtitleLines {

    public interface Host {
        long positionMs();
        long delayMs();
        /** Seek to an absolute video position and keep/start playing. */
        void seekTo(long posMs);
    }

    public static Dialog show(final Activity act, final List<Subtitles.Cue> cues,
                              final Host host) {
        final Dialog dialog = new Dialog(act);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout panel = new LinearLayout(act);
        panel.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Ui.SURFACE);
        float r = Ui.dp(act, 20);
        bg.setCornerRadii(new float[]{r, r, 0, 0, 0, 0, r, r});
        bg.setStroke(Math.max(1, Ui.dp(act, 1) / 2), Ui.BORDER);
        panel.setBackground(bg);
        panel.setPadding(Ui.dp(act, 10), Ui.dp(act, 14), Ui.dp(act, 10), Ui.dp(act, 10));

        // Header: icon + title + cue count
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(act, 6), 0, Ui.dp(act, 6), Ui.dp(act, 8));
        ImageView icon = new ImageView(act);
        icon.setImageResource(R.drawable.ic_subtitles);
        icon.setColorFilter(Ui.ACCENT);
        head.addView(icon, new LinearLayout.LayoutParams(Ui.dp(act, 24), Ui.dp(act, 24)));
        TextView title = Ui.text(act, Lang.t("subtitle_lines"), 18, Ui.TEXT, true);
        title.setPadding(Ui.dp(act, 10), 0, 0, 0);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        final TextView count = Ui.text(act, cues.size() + " " + Lang.t("lines"),
                13, Ui.MUTED, false);
        head.addView(count);
        panel.addView(head);

        // Search box
        final EditText search = new EditText(act);
        Ui.styleInput(search);
        search.setHint(Lang.t("search_dialogue"));
        search.setSingleLine(true);
        search.setTextSize(15);
        search.setTextColor(Ui.TEXT);
        search.setHintTextColor(Ui.MUTED);
        search.setBackground(Ui.rounded(Ui.SURFACE2, 12, act));
        search.setPadding(Ui.dp(act, 12), Ui.dp(act, 10), Ui.dp(act, 12), Ui.dp(act, 10));
        LinearLayout.LayoutParams searchLp = new LinearLayout.LayoutParams(-1, -2);
        searchLp.bottomMargin = Ui.dp(act, 8);
        panel.addView(search, searchLp);

        final ListView list = new ListView(act);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setVerticalScrollBarEnabled(false);
        list.setCacheColorHint(Color.TRANSPARENT);
        panel.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        final TextView empty = Ui.text(act, Lang.t("no_dialogue_found"), 14, Ui.MUTED, false);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(0, Ui.dp(act, 24), 0, Ui.dp(act, 24));
        empty.setVisibility(View.GONE);
        panel.addView(empty);

        // "Back to current line" chip, shown after manual scrolling.
        final TextView followChip = Ui.text(act, Lang.t("back_to_current_line"),
                14, Ui.ON_ACCENT, true);
        followChip.setGravity(Gravity.CENTER);
        followChip.setBackground(Ui.rounded(Ui.ACCENT, 20, act));
        followChip.setPadding(Ui.dp(act, 16), Ui.dp(act, 9), Ui.dp(act, 16), Ui.dp(act, 9));
        followChip.setVisibility(View.GONE);
        LinearLayout.LayoutParams chipLp = new LinearLayout.LayoutParams(-2, -2);
        chipLp.gravity = Gravity.CENTER_HORIZONTAL;
        chipLp.topMargin = Ui.dp(act, 8);
        panel.addView(followChip, chipLp);

        final CueAdapter adapter = new CueAdapter(act, cues);
        list.setAdapter(adapter);

        final boolean[] follow = {true};
        final int[] currentCue = {-1};
        final Handler ui = new Handler(Looper.getMainLooper());

        final Runnable refresher = new Runnable() {
            @Override public void run() {
                if (!dialog.isShowing()) return;
                long eff = host.positionMs() - host.delayMs();
                int idx = Subtitles.indexAt(cues, eff);
                // Only highlight while the cue is actually on screen.
                boolean onScreen = idx >= 0 && eff <= cues.get(idx).end;
                int shown = onScreen ? idx : -1;
                if (shown != currentCue[0]) {
                    currentCue[0] = shown;
                    adapter.setCurrentCue(shown);
                    if (follow[0] && shown >= 0) {
                        int row = adapter.rowOfCue(shown);
                        if (row >= 0) list.smoothScrollToPositionFromTop(
                                row, list.getHeight() / 3, 300);
                    }
                }
                ui.postDelayed(this, 300);
            }
        };

        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView v, int state) {
                if (state == SCROLL_STATE_TOUCH_SCROLL && follow[0]) {
                    follow[0] = false;
                    followChip.setVisibility(View.VISIBLE);
                }
            }
            @Override public void onScroll(AbsListView v, int first, int visible, int total) {}
        });

        followChip.setOnClickListener(v -> {
            follow[0] = true;
            followChip.setVisibility(View.GONE);
            if (currentCue[0] >= 0) {
                int row = adapter.rowOfCue(currentCue[0]);
                if (row >= 0) list.smoothScrollToPositionFromTop(
                        row, list.getHeight() / 3, 300);
            }
        });

        list.setOnItemClickListener((parent, view, position, id) -> {
            int cueIdx = adapter.cueAt(position);
            if (cueIdx < 0 || cueIdx >= cues.size()) return;
            // Land where the dialogue appears: cue start + delay.
            long target = Math.max(0, cues.get(cueIdx).start + host.delayMs());
            host.seekTo(target);
            follow[0] = true;
            followChip.setVisibility(View.GONE);
            currentCue[0] = -1; // force refresh/highlight on next tick
        });

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                adapter.setFilter(s == null ? "" : s.toString());
                count.setText(adapter.getCount() + " / " + cues.size()
                        + " " + Lang.t("lines"));
                empty.setVisibility(adapter.getCount() == 0 ? View.VISIBLE : View.GONE);
                list.setVisibility(adapter.getCount() == 0 ? View.GONE : View.VISIBLE);
            }
        });

        dialog.setContentView(panel);
        dialog.setCanceledOnTouchOutside(true);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int screenW = act.getResources().getDisplayMetrics().widthPixels;
            // Wider than the menu panel so dialogue text fits, but never
            // the whole screen - video stays visible on the left.
            int width = Math.min(Ui.dp(act, 420), (int) (screenW * 0.85f));
            w.setLayout(width, WindowManager.LayoutParams.MATCH_PARENT);
            w.setGravity(Gravity.END);
            w.setDimAmount(0.35f);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.setOnDismissListener(d -> ui.removeCallbacks(refresher));
        dialog.show();
        panel.setTranslationX(Ui.dp(act, 420));
        panel.animate().translationX(0).setDuration(220).start();

        // Jump straight to the line playing now.
        long eff = host.positionMs() - host.delayMs();
        int idx = Subtitles.indexAt(cues, eff);
        if (idx >= 0) {
            currentCue[0] = eff <= cues.get(idx).end ? idx : -1;
            adapter.setCurrentCue(currentCue[0]);
            final int row = adapter.rowOfCue(idx);
            if (row >= 0) list.post(() -> list.setSelectionFromTop(
                    row, list.getHeight() / 3));
        }
        ui.postDelayed(refresher, 300);
        return dialog;
    }

    private static class CueAdapter extends BaseAdapter {
        private final Activity act;
        private final List<Subtitles.Cue> cues;
        private final ArrayList<Integer> rows = new ArrayList<>(); // cue indices shown
        private int currentCue = -1;

        CueAdapter(Activity act, List<Subtitles.Cue> cues) {
            this.act = act;
            this.cues = cues;
            setFilter("");
        }

        void setFilter(String query) {
            rows.clear();
            String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
            for (int i = 0; i < cues.size(); i++) {
                if (q.isEmpty()
                        || cues.get(i).text.toLowerCase(Locale.US).contains(q)) {
                    rows.add(i);
                }
            }
            notifyDataSetChanged();
        }

        void setCurrentCue(int cueIdx) {
            if (currentCue != cueIdx) {
                currentCue = cueIdx;
                notifyDataSetChanged();
            }
        }

        int cueAt(int row) {
            return row >= 0 && row < rows.size() ? rows.get(row) : -1;
        }

        int rowOfCue(int cueIdx) {
            // rows is ascending; binary search.
            int lo = 0, hi = rows.size() - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                int v = rows.get(mid);
                if (v == cueIdx) return mid;
                if (v < cueIdx) lo = mid + 1; else hi = mid - 1;
            }
            return -1;
        }

        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int position) { return cues.get(rows.get(position)); }
        @Override public long getItemId(int position) { return rows.get(position); }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout row;
            TextView time, text;
            if (convertView instanceof LinearLayout) {
                row = (LinearLayout) convertView;
                time = (TextView) row.getChildAt(0);
                text = (TextView) row.getChildAt(1);
            } else {
                row = new LinearLayout(act);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(Ui.dp(act, 10), Ui.dp(act, 9), Ui.dp(act, 10), Ui.dp(act, 9));
                time = Ui.text(act, "", 13, Ui.ACCENT, true);
                time.setMinWidth(Ui.dp(act, 52));
                row.addView(time);
                text = Ui.text(act, "", 15, Ui.TEXT, false);
                text.setLineSpacing(0, 1.15f);
                row.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
            }
            int cueIdx = rows.get(position);
            Subtitles.Cue cue = cues.get(cueIdx);
            time.setText(Subtitles.fmtCueTime(cue.start));
            text.setText(cue.text);
            boolean current = cueIdx == currentCue;
            row.setBackground(current ? Ui.rounded(Ui.SURFACE2, 12, act) : null);
            text.setTextColor(current ? Ui.ACCENT : Ui.TEXT);
            time.setTextColor(current ? Ui.ACCENT : Ui.MUTED);
            return row;
        }
    }
}
