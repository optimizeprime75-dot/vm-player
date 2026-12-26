package app.zenplay.player;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import java.util.Locale;

/** Theme-aware UI helpers. Colors are mutable statics loaded by init(). */
public class Ui {
    public static int BG = Color.parseColor("#0B0B10");
    public static int SURFACE = Color.parseColor("#17171F");
    public static int SURFACE2 = Color.parseColor("#1F1F2A");
    public static int ACCENT = Color.parseColor("#FF7A1A");
    public static int TEXT = Color.WHITE;
    public static int MUTED = Color.parseColor("#9A9AA5");
    public static int BORDER = Color.parseColor("#262633");
    public static int ON_ACCENT = Color.WHITE;
    public static String themeName = "dark";
    public static String accentName = "orange";

    public static final String[] ACCENT_NAMES = {"orange", "green", "blue", "purple", "red"};
    public static final int[] ACCENT_COLORS = {
            Color.parseColor("#FF7A1A"), Color.parseColor("#22C55E"),
            Color.parseColor("#3B82F6"), Color.parseColor("#A855F7"),
            Color.parseColor("#EF4444")};

    /** Load theme + accent + language from settings. Call in every Activity onCreate. */
    public static void init(Context c) {
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        themeName = p.getString("theme", "dark");
        accentName = p.getString("accent", "orange");
        // v2.2: English is the default UI language. Migrate existing
        // installs to English once; the user can switch to Bangla in
        // Settings > Language afterwards.
        if (!p.getBoolean("langV22", false)) {
            p.edit().putString("language", "en").putBoolean("langV22", true).apply();
        }
        Lang.lang = p.getString("language", "en");
        for (int i = 0; i < ACCENT_NAMES.length; i++) {
            if (ACCENT_NAMES[i].equals(accentName)) ACCENT = ACCENT_COLORS[i];
        }
        switch (themeName) {
            case "light":
                BG = Color.parseColor("#F4F4F8");
                SURFACE = Color.WHITE;
                SURFACE2 = Color.parseColor("#E8E8F0");
                TEXT = Color.parseColor("#14141C");
                MUTED = Color.parseColor("#5C5C6B");
                BORDER = Color.parseColor("#DDDDE6");
                break;
            case "amoled":
                BG = Color.BLACK;
                SURFACE = Color.parseColor("#0A0A0A");
                SURFACE2 = Color.parseColor("#161616");
                TEXT = Color.WHITE;
                MUTED = Color.parseColor("#8E8E99");
                BORDER = Color.parseColor("#1E1E1E");
                break;
            default: // dark
                BG = Color.parseColor("#0B0B10");
                SURFACE = Color.parseColor("#17171F");
                SURFACE2 = Color.parseColor("#1F1F2A");
                TEXT = Color.WHITE;
                MUTED = Color.parseColor("#9A9AA5");
                BORDER = Color.parseColor("#262633");
        }
    }

    public static String themeSignature(Context c) {
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        return p.getString("theme", "dark") + "|" + p.getString("accent", "orange")
                + "|" + p.getString("language", "en");
    }

    /** VM Player neon logo mark, rounded corners, given size in dp. */
    public static ImageView logoView(Context c, int sizeDp) {
        ImageView iv = new ImageView(c);
        iv.setImageResource(R.drawable.logo_vm);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(rounded(Color.parseColor("#04040E"), sizeDp * 0.22f, c));
        iv.setClipToOutline(true);
        iv.setContentDescription("VM Player");
        int px = dp(c, sizeDp);
        iv.setLayoutParams(new LinearLayout.LayoutParams(px, px));
        return iv;
    }

    public static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable rounded(int color, float radiusDp, Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, Math.round(radiusDp)));
        return d;
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    public static Button button(Context c, String s, boolean accent) {
        Button b = new Button(c);
        b.setText(Lang.strip(s));
        b.setTextSize(15);
        b.setTextColor(accent ? ON_ACCENT : TEXT);
        b.setAllCaps(false);
        b.setMinHeight(dp(c, 48));
        b.setMinimumHeight(dp(c, 48));
        b.setStateListAnimator(null);
        b.setBackground(accent ? rounded(ACCENT, 12, c) : card(c, SURFACE2, 12));
        b.setPadding(dp(c, 16), dp(c, 8), dp(c, 16), dp(c, 8));
        b.setGravity(Gravity.CENTER);
        return b;
    }

    /** Clean card background: fill + hairline border + radius. */
    public static GradientDrawable card(Context c, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, Math.round(radiusDp)));
        d.setStroke(Math.max(1, dp(c, 1) / 2), BORDER);
        return d;
    }

    /** Icon-only button (vector drawable), 48dp touch target. */
    public static android.widget.ImageButton iconButton(Context c, int resId, String desc) {
        android.widget.ImageButton b = new android.widget.ImageButton(c);
        b.setImageResource(resId);
        b.setColorFilter(TEXT);
        b.setContentDescription(desc);
        b.setBackground(card(c, SURFACE2, 12));
        int pad = dp(c, 12);
        b.setPadding(pad, pad, pad, pad);
        b.setMinimumWidth(dp(c, 48));
        b.setMinimumHeight(dp(c, 48));
        attachTooltip(b);
        return b;
    }

    // ---------- Long-press tooltips (v2.4) ----------
    private static PopupWindow tooltipPopup;
    private static View tooltipAnchor;
    private static final Handler tooltipHandler = new Handler(Looper.getMainLooper());
    private static final Runnable tooltipDismiss = Ui::dismissTooltip;

    /**
     * Long-pressing an icon button shows its name in a small dark pill
     * near the button for about 3 seconds. The label is read from the
     * view's contentDescription at press time, so play/pause, grid/list
     * etc. always show the current action in the current UI language.
     * Returning true consumes the long-press: the button action does
     * not fire. Media-item long-press menus are untouched (they are not
     * icon buttons and never get this listener).
     */
    public static void attachTooltip(final View v) {
        if (v == null) return;
        v.setLongClickable(true);
        v.setOnLongClickListener(view -> {
            CharSequence label = view.getContentDescription();
            if (label == null || label.length() == 0) return false;
            showTooltip(view, label.toString());
            return true;
        });
        // Never leak the popup (and its Activity context) past detach.
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {}
            @Override public void onViewDetachedFromWindow(View view) {
                if (tooltipAnchor == view) dismissTooltip();
            }
        });
    }

    public static void dismissTooltip() {
        tooltipHandler.removeCallbacks(tooltipDismiss);
        if (tooltipPopup != null) {
            try { tooltipPopup.dismiss(); } catch (Exception ignored) {}
            tooltipPopup = null;
        }
        tooltipAnchor = null;
    }

    private static void showTooltip(View anchor, String label) {
        try {
            dismissTooltip();
            Context c = anchor.getContext();
            TextView t = text(c, Lang.strip(label), 13, Color.WHITE, false);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setPadding(dp(c, 12), dp(c, 7), dp(c, 12), dp(c, 7));
            t.setBackground(rounded(0xF0262633, 16, c));
            t.setElevation(dp(c, 6));
            int spec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
            t.measure(spec, spec);
            int tw = t.getMeasuredWidth(), th = t.getMeasuredHeight();
            int[] loc = new int[2];
            anchor.getLocationOnScreen(loc);
            int screenW = c.getResources().getDisplayMetrics().widthPixels;
            int x = loc[0] + anchor.getWidth() / 2 - tw / 2;
            x = Math.max(dp(c, 8), Math.min(x, screenW - tw - dp(c, 8)));
            // Above the button when there is room, below otherwise.
            int y = loc[1] - th - dp(c, 8);
            if (y < dp(c, 8)) y = loc[1] + anchor.getHeight() + dp(c, 8);
            PopupWindow pop = new PopupWindow(t, tw, th, false);
            pop.setOutsideTouchable(true);
            pop.setTouchable(false);
            pop.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    Color.TRANSPARENT));
            pop.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y);
            tooltipPopup = pop;
            tooltipAnchor = anchor;
            tooltipHandler.postDelayed(tooltipDismiss, 3000);
        } catch (Exception ignored) {
            // A tooltip must never crash the app.
            dismissTooltip();
        }
    }

    /** Player-overlay icon button: white icon on translucent dark disc. */
    public static android.widget.ImageButton playerIcon(Context c, int resId, String desc) {
        android.widget.ImageButton b = new android.widget.ImageButton(c);
        b.setImageResource(resId);
        b.setColorFilter(Color.WHITE);
        b.setContentDescription(desc);
        b.setBackground(rounded(0x99000000, 24, c));
        int pad = dp(c, 12);
        b.setPadding(pad, pad, pad, pad);
        b.setMinimumWidth(dp(c, 48));
        b.setMinimumHeight(dp(c, 48));
        attachTooltip(b);
        return b;
    }

    /** Big circular accent play/pause button (68dp). */
    public static android.widget.ImageButton bigPlayButton(Context c, String desc) {
        android.widget.ImageButton b = new android.widget.ImageButton(c);
        b.setImageResource(R.drawable.ic_pause);
        b.setColorFilter(ON_ACCENT);
        b.setContentDescription(desc);
        b.setBackground(rounded(ACCENT, 34, c));
        int pad = dp(c, 18);
        b.setPadding(pad, pad, pad, pad);
        b.setMinimumWidth(dp(c, 68));
        b.setMinimumHeight(dp(c, 68));
        attachTooltip(b);
        return b;
    }

    /** Swap a play/pause icon button to reflect the true player state. */
    public static void setPlayIcon(android.widget.ImageButton b, boolean playing,
                                   String playDesc, String pauseDesc) {
        if (b == null) return;
        Object tag = b.getTag();
        if (tag instanceof Boolean && (Boolean) tag == playing) return;
        b.setTag(playing);
        b.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
        b.setContentDescription(playing ? pauseDesc : playDesc);
    }

    /** Icon with a small caption under it (online actions etc.). */
    public static android.widget.LinearLayout iconCaption(Context c, int resId,
                                                          String label, boolean accent) {
        android.widget.LinearLayout box = new android.widget.LinearLayout(c);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setContentDescription(label);
        box.setMinimumHeight(dp(c, 64));
        box.setPadding(dp(c, 4), dp(c, 8), dp(c, 4), dp(c, 8));
        box.setBackground(card(c, accent ? ACCENT : SURFACE, 14));
        android.widget.ImageView icon = new android.widget.ImageView(c);
        icon.setImageResource(resId);
        icon.setColorFilter(accent ? ON_ACCENT : TEXT);
        box.addView(icon, new android.widget.LinearLayout.LayoutParams(dp(c, 24), dp(c, 24)));
        TextView t = text(c, label, 11, accent ? ON_ACCENT : MUTED, true);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setPadding(0, dp(c, 4), 0, 0);
        box.addView(t);
        attachTooltip(box);
        return box;
    }

    /** Section header: title left, optional action text right. */
    public static android.widget.LinearLayout sectionHeader(Context c, String title) {
        android.widget.LinearLayout row = new android.widget.LinearLayout(c);
        row.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(c, 16), 0, dp(c, 8));
        TextView t = text(c, Lang.strip(title), 13, MUTED, true);
        t.setAllCaps(true);
        t.setLetterSpacing(0.08f);
        row.addView(t, new android.widget.LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    public static String fmtTime(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000;
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", h, m, sec);
        return String.format(Locale.US, "%d:%02d", m, sec);
    }

    public static String fmtSize(long bytes) {
        if (bytes <= 0) return "";
        if (bytes < 1024 * 1024) return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024)
            return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024));
        return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }

    // ---------- Side panel menu (v2.6) ----------
    /** One row in a side panel: icon, label, optional value, action. */
    public static class PanelItem {
        public final int icon;
        public final String label;
        public final String sub;
        public final boolean chevron;
        public final boolean checked;
        public final Runnable action;
        public PanelItem(int icon, String label, String sub, boolean chevron,
                         boolean checked, Runnable action) {
            this.icon = icon; this.label = label; this.sub = sub;
            this.chevron = chevron; this.checked = checked; this.action = action;
        }
        public PanelItem(int icon, String label, Runnable action) {
            this(icon, label, null, false, false, action);
        }
    }

    /**
     * Right-side panel (drawer style): anchored to the right edge,
     * ~320dp wide (max 75% of screen), full height, dimmed scrim,
     * slide-in. Tap outside or Back closes. Video keeps playing
     * behind it. Rows: icon in tinted rounded square, label,
     * optional value line, chevron/check on the right.
     */
    public static Dialog showSidePanel(final Activity act, String title,
                                       java.util.List<PanelItem> items) {
        final Dialog dialog = new Dialog(act);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout panel = new LinearLayout(act);
        panel.setOrientation(LinearLayout.VERTICAL);
        // Rounded left corners only.
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(SURFACE);
        float r = dp(act, 20);
        bg.setCornerRadii(new float[]{r, r, 0, 0, 0, 0, r, r});
        bg.setStroke(Math.max(1, dp(act, 1) / 2), BORDER);
        panel.setBackground(bg);
        panel.setPadding(dp(act, 8), dp(act, 14), dp(act, 8), dp(act, 14));

        TextView head = text(act, Lang.strip(title), 18, TEXT, true);
        head.setPadding(dp(act, 12), dp(act, 4), dp(act, 12), dp(act, 10));
        panel.addView(head);

        ScrollView scroll = new ScrollView(act);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        for (final PanelItem item : items) {
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(act, 56));
            row.setPadding(dp(act, 10), dp(act, 7), dp(act, 8), dp(act, 7));
            row.setBackground(card(act, SURFACE, 14));
            row.setClickable(true);
            row.setFocusable(true);
            // Icon in tinted rounded square.
            LinearLayout iconBox = new LinearLayout(act);
            iconBox.setGravity(Gravity.CENTER);
            iconBox.setBackground(rounded(SURFACE2, 12, act));
            ImageView icon = new ImageView(act);
            icon.setImageResource(item.icon);
            icon.setColorFilter(ACCENT);
            iconBox.addView(icon, new LinearLayout.LayoutParams(dp(act, 22), dp(act, 22)));
            row.addView(iconBox, new LinearLayout.LayoutParams(dp(act, 42), dp(act, 42)));
            LinearLayout texts = new LinearLayout(act);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(act, 12), 0, dp(act, 6), 0);
            TextView label = text(act, Lang.strip(item.label), 15, TEXT, false);
            texts.addView(label);
            if (item.sub != null && !item.sub.isEmpty()) {
                TextView sub = text(act, Lang.strip(item.sub), 13, MUTED, false);
                sub.setPadding(0, dp(act, 2), 0, 0);
                texts.addView(sub);
            }
            row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
            if (item.checked) {
                ImageView chk = new ImageView(act);
                chk.setImageResource(R.drawable.ic_check);
                chk.setColorFilter(ACCENT);
                row.addView(chk, new LinearLayout.LayoutParams(dp(act, 22), dp(act, 22)));
            } else if (item.chevron) {
                ImageView ch = new ImageView(act);
                ch.setImageResource(R.drawable.ic_chevron);
                ch.setColorFilter(MUTED);
                row.addView(ch, new LinearLayout.LayoutParams(dp(act, 20), dp(act, 20)));
            }
            row.setOnClickListener(v -> {
                dialog.dismiss();
                if (item.action != null) item.action.run();
            });
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.bottomMargin = dp(act, 2);
            list.addView(row, rlp);
        }

        dialog.setContentView(panel);
        dialog.setCanceledOnTouchOutside(true);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int screenW = act.getResources().getDisplayMetrics().widthPixels;
            int width = Math.min(dp(act, 330), (int) (screenW * 0.78f));
            w.setLayout(width, WindowManager.LayoutParams.MATCH_PARENT);
            w.setGravity(Gravity.END);
            w.setDimAmount(0.5f);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        dialog.show();
        // Slide in from the right.
        panel.setTranslationX(dp(act, 330));
        panel.animate().translationX(0).setDuration(220).start();
        return dialog;
    }

    /** Side-panel choice list with checkmark on the selected row. */
    public static Dialog showSideChoice(Activity act, String title, int icon,
                                        String[] labels, int checked,
                                        final java.util.function.IntConsumer onPick) {
        java.util.List<PanelItem> items = new java.util.ArrayList<>();
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            items.add(new PanelItem(icon, labels[i], null, false, i == checked,
                    () -> onPick.accept(idx)));
        }
        return showSidePanel(act, title, items);
    }

}
