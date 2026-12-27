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
        // v3.4 migration: dark/light/amoled -> named themes; named
        // accents -> hex. Existing choices are kept.
        themeName = Customize.migrateTheme(p.getString("theme", "dark"));
        accentName = Customize.migrateAccent(p.getString("accent", "orange"));
        if (!themeName.equals(p.getString("theme", ""))) {
            p.edit().putString("theme", themeName).apply();
        }
        if (!accentName.equals(p.getString("accent", ""))) {
            p.edit().putString("accent", accentName).apply();
        }
        if (!p.getBoolean("langV22", false)) {
            p.edit().putString("language", "en").putBoolean("langV22", true).apply();
        }
        Lang.lang = p.getString("language", "en");
        if (!Customize.isKnownLanguage(Lang.lang)) Lang.lang = "en";
        Lang.init(c);
        Integer acc = Customize.parseHex(accentName);
        ACCENT = acc != null ? acc : Color.parseColor("#FF7A1A");
        ON_ACCENT = Customize.onColor(ACCENT);
        String[] t = Customize.theme(themeName);
        BG = Color.parseColor(t[2]);
        SURFACE = Color.parseColor(t[3]);
        SURFACE2 = Color.parseColor(t[4]);
        TEXT = Color.parseColor(t[5]);
        MUTED = Color.parseColor(t[6]);
        BORDER = Color.parseColor(t[7]);
    }

    /** RTL mirroring for Arabic/Urdu/Persian/Hebrew UI languages. */
    public static void applyDirection(Activity act) {
        try {
            act.getWindow().getDecorView().setLayoutDirection(
                    Lang.isRtl() ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        } catch (Exception ignored) {}
    }

    public static String themeSignature(Context c) {
        SharedPreferences p = c.getSharedPreferences("settings", Context.MODE_PRIVATE);
        return p.getString("theme", "midnight") + "|" + p.getString("accent", "#FF7A1A")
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

    /**
     * Selection tick badge (v3.6): accent circle with a check when
     * selected, empty ring when not. Placed at the top-end corner
     * of a thumbnail/card by the caller (FrameLayout gravity
     * TOP|END, so RTL mirrors the corner correctly).
     */
    public static ImageView selectionBadge(Context c) {
        ImageView iv = new ImageView(c);
        iv.setImageResource(R.drawable.ic_check);
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setPadding(dp(c, 5), dp(c, 5), dp(c, 5), dp(c, 5));
        iv.setVisibility(View.GONE);
        return iv;
    }

    /** Show/hide + style a selection badge; pops subtly on select. */
    public static void updateSelectionBadge(ImageView badge, boolean inSelectionMode,
                                            boolean selected) {
        if (badge == null) return;
        if (!inSelectionMode) {
            badge.setVisibility(View.GONE);
            badge.setTag(null);
            return;
        }
        badge.setVisibility(View.VISIBLE);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        if (selected) {
            d.setColor(ACCENT);
            d.setStroke(Math.max(1, dp(badge.getContext(), 2)), Color.WHITE);
            badge.setColorFilter(ON_ACCENT);
        } else {
            d.setColor(0x55000000);
            d.setStroke(Math.max(1, dp(badge.getContext(), 2)), Color.WHITE);
            badge.setColorFilter(Color.TRANSPARENT);
        }
        badge.setBackground(d);
        badge.setContentDescription(Lang.t(selected ? "selected" : "select"));
        Object prev = badge.getTag();
        badge.setTag(selected);
        if (selected && !Boolean.TRUE.equals(prev)) {
            badge.setScaleX(0.6f);
            badge.setScaleY(0.6f);
            badge.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
        }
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


    // ---------- Custom dialogs (v3.4.1) ----------
    // Every dialog/picker/confirm/error in the app goes through this
    // builder instead of the plain gray default AlertDialog: rounded
    // theme surface, accent icon header, card option rows with a
    // check circle, pill buttons. API mirrors the AlertDialog.Builder
    // subset the app used, so call sites only change the constructor.

    public static DialogBuilder dialog(Activity act) { return new DialogBuilder(act); }

    /** Accent-tinted translucent version of a color (for selected rows). */
    public static int tint(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    /** Rounded filled text field with accent focus border. */
    public static void styleInput(android.widget.EditText e) {
        Context c = e.getContext();
        e.setTextColor(TEXT);
        e.setHintTextColor(MUTED);
        e.setTextSize(15);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(SURFACE2);
        bg.setCornerRadius(dp(c, 14));
        bg.setStroke(Math.max(1, dp(c, 1) / 2), BORDER);
        e.setBackground(bg);
        e.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        e.setMinHeight(dp(c, 52));
        e.setOnFocusChangeListener((v, focused) -> {
            GradientDrawable b = new GradientDrawable();
            b.setColor(SURFACE2);
            b.setCornerRadius(dp(c, 14));
            b.setStroke(dp(c, focused ? 2 : 1), focused ? ACCENT : BORDER);
            v.setBackground(b);
        });
    }

    /** Accent-tinted slider. */
    public static void styleSeek(android.widget.SeekBar s) {
        try {
            s.setProgressTintList(android.content.res.ColorStateList.valueOf(ACCENT));
            s.setProgressBackgroundTintList(
                    android.content.res.ColorStateList.valueOf(BORDER));
            s.setThumbTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        } catch (Exception ignored) {}
    }

    public static class DialogBuilder {
        private final Activity act;
        private CharSequence title, message;
        private View contentView;
        private CharSequence[] items;
        private int checkedItem = -1;
        private boolean singleChoice = false;
        private android.content.DialogInterface.OnClickListener itemListener;
        private CharSequence posText, negText, neuText;
        private android.content.DialogInterface.OnClickListener posListener, negListener, neuListener;
        private boolean cancelable = true;
        private boolean destructive = false;
        private int iconRes = R.drawable.ic_info;

        public DialogBuilder(Activity act) { this.act = act; }
        public DialogBuilder setTitle(CharSequence t) { title = t; return this; }
        public DialogBuilder setMessage(CharSequence m) { message = m; return this; }
        public DialogBuilder setView(View v) { contentView = v; return this; }
        public DialogBuilder setIcon(int res) { iconRes = res; return this; }
        public DialogBuilder setCancelable(boolean c) { cancelable = c; return this; }
        /** Primary button in danger red (delete confirms, v3.5). */
        public DialogBuilder setDestructive(boolean d) { destructive = d; return this; }
        public DialogBuilder setItems(CharSequence[] it,
                android.content.DialogInterface.OnClickListener l) {
            items = it; itemListener = l; singleChoice = false; return this;
        }
        public DialogBuilder setSingleChoiceItems(CharSequence[] it, int checked,
                android.content.DialogInterface.OnClickListener l) {
            items = it; checkedItem = checked; itemListener = l; singleChoice = true;
            return this;
        }
        public DialogBuilder setPositiveButton(CharSequence t,
                android.content.DialogInterface.OnClickListener l) {
            posText = t; posListener = l; return this;
        }
        public DialogBuilder setNegativeButton(CharSequence t,
                android.content.DialogInterface.OnClickListener l) {
            negText = t; negListener = l; return this;
        }
        public DialogBuilder setNeutralButton(CharSequence t,
                android.content.DialogInterface.OnClickListener l) {
            neuText = t; neuListener = l; return this;
        }

        public Dialog create() {
            final Dialog dialog = new Dialog(act);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            dialog.setCancelable(cancelable);
            dialog.setCanceledOnTouchOutside(cancelable);

            LinearLayout root = new LinearLayout(act);
            root.setOrientation(LinearLayout.VERTICAL);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(SURFACE);
            bg.setCornerRadius(dp(act, 26));
            bg.setStroke(Math.max(1, dp(act, 1) / 2), BORDER);
            root.setBackground(bg);
            root.setPadding(dp(act, 20), dp(act, 18), dp(act, 20), dp(act, 16));
            root.setLayoutDirection(Lang.isRtl()
                    ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);

            // Header: accent icon circle + title + close X.
            if (title != null && title.length() > 0) {
                LinearLayout head = new LinearLayout(act);
                head.setOrientation(LinearLayout.HORIZONTAL);
                head.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout iconBox = new LinearLayout(act);
                iconBox.setGravity(Gravity.CENTER);
                GradientDrawable circle = new GradientDrawable();
                circle.setShape(GradientDrawable.OVAL);
                circle.setColor(tint(ACCENT, 36));
                iconBox.setBackground(circle);
                ImageView icon = new ImageView(act);
                icon.setImageResource(iconRes);
                icon.setColorFilter(ACCENT);
                iconBox.addView(icon, new LinearLayout.LayoutParams(dp(act, 22), dp(act, 22)));
                head.addView(iconBox, new LinearLayout.LayoutParams(dp(act, 44), dp(act, 44)));
                TextView t = text(act, Lang.strip(title.toString()), 18, TEXT, true);
                t.setPadding(dp(act, 12), 0, dp(act, 8), 0);
                head.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
                if (cancelable) {
                    android.widget.ImageButton close = new android.widget.ImageButton(act);
                    close.setImageResource(R.drawable.ic_close);
                    close.setColorFilter(MUTED);
                    close.setBackground(rounded(SURFACE2, 20, act));
                    close.setContentDescription(Lang.t("cancel"));
                    int pad = dp(act, 10);
                    close.setPadding(pad, pad, pad, pad);
                    close.setOnClickListener(v -> dialog.dismiss());
                    head.addView(close, new LinearLayout.LayoutParams(dp(act, 40), dp(act, 40)));
                }
                root.addView(head);
            }

            // Body in a scroll view capped to most of the screen.
            ScrollView scroll = new ScrollView(act);
            scroll.setVerticalScrollBarEnabled(false);
            LinearLayout body = new LinearLayout(act);
            body.setOrientation(LinearLayout.VERTICAL);
            scroll.addView(body);
            int maxH = (int) (act.getResources().getDisplayMetrics().heightPixels * 0.72f);
            LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(-1, -2);
            scrollLp.topMargin = dp(act, title != null ? 12 : 2);
            root.addView(scroll, scrollLp);
            // Cap height after layout so short dialogs stay short.
            scroll.getViewTreeObserver().addOnGlobalLayoutListener(
                    new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                        @Override public void onGlobalLayout() {
                            scroll.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                            if (scroll.getHeight() > maxH) {
                                LinearLayout.LayoutParams lp =
                                        (LinearLayout.LayoutParams) scroll.getLayoutParams();
                                lp.height = maxH;
                                scroll.setLayoutParams(lp);
                            }
                        }
                    });

            if (message != null && message.length() > 0) {
                TextView m = text(act, Lang.strip(message.toString()), 15, MUTED, false);
                m.setLineSpacing(dp(act, 3), 1f);
                m.setTextIsSelectable(true);
                body.addView(m);
            }
            if (items != null) {
                for (int i = 0; i < items.length; i++) {
                    final int idx = i;
                    boolean selected = singleChoice && i == checkedItem;
                    LinearLayout row = new LinearLayout(act);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setMinimumHeight(dp(act, 54));
                    row.setPadding(dp(act, 14), dp(act, 10), dp(act, 12), dp(act, 10));
                    GradientDrawable rowBg = new GradientDrawable();
                    rowBg.setColor(selected ? tint(ACCENT, 34) : SURFACE2);
                    rowBg.setCornerRadius(dp(act, 16));
                    rowBg.setStroke(dp(act, selected ? 2 : 1),
                            selected ? ACCENT : BORDER);
                    row.setBackground(rowBg);
                    row.setClickable(true);
                    row.setFocusable(true);
                    TextView label = text(act, Lang.strip(String.valueOf(items[i])),
                            15, TEXT, selected);
                    row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
                    if (singleChoice) {
                        LinearLayout checkBox = new LinearLayout(act);
                        checkBox.setGravity(Gravity.CENTER);
                        GradientDrawable cc = new GradientDrawable();
                        cc.setShape(GradientDrawable.OVAL);
                        cc.setColor(selected ? ACCENT : Color.TRANSPARENT);
                        cc.setStroke(dp(act, 2), selected ? ACCENT : MUTED);
                        checkBox.setBackground(cc);
                        if (selected) {
                            ImageView chk = new ImageView(act);
                            chk.setImageResource(R.drawable.ic_check);
                            chk.setColorFilter(ON_ACCENT);
                            checkBox.addView(chk,
                                    new LinearLayout.LayoutParams(dp(act, 16), dp(act, 16)));
                        }
                        row.addView(checkBox,
                                new LinearLayout.LayoutParams(dp(act, 26), dp(act, 26)));
                    }
                    row.setOnClickListener(v -> {
                        dialog.dismiss();
                        if (itemListener != null) itemListener.onClick(dialog, idx);
                    });
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                    rlp.bottomMargin = dp(act, 8);
                    body.addView(row, rlp);
                }
            }
            if (contentView != null) {
                if (contentView.getParent() instanceof ViewGroup)
                    ((ViewGroup) contentView.getParent()).removeView(contentView);
                body.addView(contentView, new LinearLayout.LayoutParams(-1, -2));
            }

            // Pill buttons: ghost left, primary accent right.
            int buttonCount = (posText != null ? 1 : 0) + (negText != null ? 1 : 0)
                    + (neuText != null ? 1 : 0);
            if (buttonCount > 0) {
                LinearLayout buttons = new LinearLayout(act);
                buttons.setOrientation(LinearLayout.HORIZONTAL);
                buttons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                buttons.setPadding(0, dp(act, 14), 0, 0);
                if (neuText != null)
                    buttons.addView(pillButton(dialog, neuText, false, neuListener,
                            android.content.DialogInterface.BUTTON_NEUTRAL));
                if (negText != null)
                    buttons.addView(pillButton(dialog, negText, false, negListener,
                            android.content.DialogInterface.BUTTON_NEGATIVE));
                if (posText != null)
                    buttons.addView(pillButton(dialog, posText, true, posListener,
                            android.content.DialogInterface.BUTTON_POSITIVE));
                root.addView(buttons);
            }

            dialog.setContentView(root);
            Window w = dialog.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                int screenW = act.getResources().getDisplayMetrics().widthPixels;
                int width = Math.min(dp(act, 560), (int) (screenW * 0.92f));
                w.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
                w.setGravity(Gravity.CENTER);
                w.setDimAmount(0.55f);
                w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            }
            return dialog;
        }

        private Button pillButton(final Dialog dialog, CharSequence label, boolean primary,
                final android.content.DialogInterface.OnClickListener listener, final int which) {
            Button b = new Button(act);
            b.setText(Lang.strip(label.toString()));
            b.setTextSize(15);
            b.setAllCaps(false);
            b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            b.setTextColor(primary ? (destructive ? Color.WHITE : ON_ACCENT) : TEXT);
            b.setStateListAnimator(null);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(primary ? (destructive ? Color.parseColor("#D32F2F") : ACCENT) : SURFACE2);
            bg.setCornerRadius(dp(act, 24));
            if (!primary) bg.setStroke(Math.max(1, dp(act, 1) / 2), BORDER);
            b.setBackground(bg);
            b.setPadding(dp(act, 20), dp(act, 10), dp(act, 20), dp(act, 10));
            b.setMinHeight(dp(act, 48));
            b.setMinimumHeight(dp(act, 48));
            b.setOnClickListener(v -> {
                dialog.dismiss();
                if (listener != null) listener.onClick(dialog, which);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = dp(act, 8);
            b.setLayoutParams(lp);
            return b;
        }

        public Dialog show() {
            Dialog d = create();
            d.show();
            return d;
        }
    }

}
