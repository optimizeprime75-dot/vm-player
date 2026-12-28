package app.zenplay.player;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;
import java.util.function.LongConsumer;

/**
 * v4.2.9: custom subtitle delay, shared by both engines.
 * No presets: tap -/+ for 0.1s steps, hold to repeat faster,
 * or type a value in seconds (2.5, -1.25) or milliseconds
 * (2500ms). Range is unified at +/-60s in both engines so an
 * engine switch never truncates the delay. Persisted globally.
 */
public class SubDelay {
    public static final long MAX_MS = 60000L;
    public static final long STEP_MS = 100L;
    private static final String PREF = "subDelayMs";

    public static long clamp(long ms) {
        return Math.max(-MAX_MS, Math.min(MAX_MS, ms));
    }

    public static long get(Context c) {
        return clamp(c.getSharedPreferences("settings", Context.MODE_PRIVATE)
                .getLong(PREF, 0L));
    }

    public static void save(Context c, long ms) {
        c.getSharedPreferences("settings", Context.MODE_PRIVATE)
                .edit().putLong(PREF, clamp(ms)).apply();
    }

    /** "+1.35s" / "-0.50s" / "0.00s". */
    public static String format(long ms) {
        return String.format(Locale.US, "%s%.2fs",
                ms > 0 ? "+" : "", ms / 1000.0);
    }

    /**
     * Parse a typed value: seconds by default ("2.5", "-1.25",
     * "+3"), milliseconds with an ms suffix ("2500ms", "-500ms"),
     * seconds with an s suffix ("2.5s"). Returns null on invalid
     * input so the caller keeps the previous value.
     */
    public static Long parse(String raw) {
        if (raw == null) return null;
        String s = raw.trim().toLowerCase(Locale.US).replace(',', '.');
        if (s.isEmpty()) return null;
        boolean millis = false;
        if (s.endsWith("ms")) {
            millis = true;
            s = s.substring(0, s.length() - 2).trim();
        } else if (s.endsWith("s")) {
            s = s.substring(0, s.length() - 1).trim();
        }
        if (s.isEmpty()) return null;
        try {
            double v = Double.parseDouble(s);
            if (Double.isNaN(v) || Double.isInfinite(v)) return null;
            return clamp(Math.round(millis ? v : v * 1000.0));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Show the shared custom-delay panel; onChange applies live. */
    public static void show(final Activity act, long currentMs,
                            final LongConsumer onChange) {
        final long[] value = {clamp(currentMs)};
        final Handler handler = new Handler(Looper.getMainLooper());

        LinearLayout root = new LinearLayout(act);
        root.setOrientation(LinearLayout.VERTICAL);

        final TextView big = Ui.text(act, format(value[0]), 34, Ui.TEXT, true);
        big.setGravity(Gravity.CENTER);
        root.addView(big);

        TextView hint = Ui.text(act, Lang.t("subtitle_delay_hint"), 13, Ui.MUTED, false);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, Ui.dp(act, 2), 0, Ui.dp(act, 12));
        root.addView(hint);

        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        final Button minus = stepButton(act, "-");
        final Button plus = stepButton(act, "+");
        final Button reset = stepButton(act, Lang.t("subtitle_delay_reset"));
        reset.setTextSize(15);
        row.addView(minus, new LinearLayout.LayoutParams(0, Ui.dp(act, 56), 1));
        LinearLayout.LayoutParams mid = new LinearLayout.LayoutParams(0, Ui.dp(act, 56), 1.4f);
        mid.leftMargin = Ui.dp(act, 8);
        mid.rightMargin = Ui.dp(act, 8);
        row.addView(reset, mid);
        row.addView(plus, new LinearLayout.LayoutParams(0, Ui.dp(act, 56), 1));
        root.addView(row);

        final EditText input = new EditText(act);
        input.setHint(Lang.t("subtitle_delay_type_hint"));
        input.setInputType(InputType.TYPE_CLASS_NUMBER
                | InputType.TYPE_NUMBER_FLAG_SIGNED
                | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        Ui.styleInput(input);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
        ilp.topMargin = Ui.dp(act, 14);
        root.addView(input, ilp);

        final Runnable[] applyUi = new Runnable[1];
        applyUi[0] = () -> {
            big.setText(format(value[0]));
            save(act, value[0]);
            onChange.accept(value[0]);
        };

        bindStep(minus, -STEP_MS, value, handler, applyUi[0]);
        bindStep(plus, STEP_MS, value, handler, applyUi[0]);
        reset.setOnClickListener(v -> {
            value[0] = 0;
            applyUi[0].run();
        });

        Ui.dialog(act)
                .setTitle(Lang.tr("Subtitle delay (subtitle দেরিতে/আগে দেখানো)"))
                .setIcon(R.drawable.ic_timer)
                .setView(root)
                .setPositiveButton(Lang.t("subtitle_delay_apply"), (d, w) -> {
                    String typed = input.getText().toString().trim();
                    if (!typed.isEmpty()) {
                        Long parsed = parse(typed);
                        if (parsed == null) {
                            Toast.makeText(act,
                                    Lang.t("subtitle_delay_invalid"),
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            value[0] = parsed;
                            applyUi[0].run();
                        }
                    }
                })
                .setNegativeButton(Lang.t("cancel"), null)
                .show();
    }

    private static Button stepButton(Activity act, String label) {
        Button b = new Button(act);
        b.setText(label);
        b.setTextSize(22);
        b.setTextColor(Ui.TEXT);
        b.setAllCaps(false);
        b.setBackground(Ui.rounded(Ui.SURFACE2, 16, act));
        return b;
    }

    /** Tap = one 0.1s step; hold = repeat, speeding up. */
    private static void bindStep(final Button b, final long step,
                                 final long[] value, final Handler handler,
                                 final Runnable applyUi) {
        final Runnable[] repeater = new Runnable[1];
        final long[] delay = {350};
        repeater[0] = () -> {
            value[0] = clamp(value[0] + step);
            applyUi.run();
            delay[0] = Math.max(40, delay[0] * 3 / 4);
            handler.postDelayed(repeater[0], delay[0]);
        };
        b.setOnTouchListener((v, e) -> {
            switch (e.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    value[0] = clamp(value[0] + step);
                    applyUi.run();
                    delay[0] = 350;
                    handler.postDelayed(repeater[0], 450);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    handler.removeCallbacks(repeater[0]);
                    return true;
                default:
                    return false;
            }
        });
    }
}
