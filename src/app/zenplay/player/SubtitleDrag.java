package app.zenplay.player;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Draggable subtitle position (v4.0.9, user request): press and
 * hold the subtitle text itself for 3 seconds (progress border,
 * cancel by releasing early), then drag it anywhere on screen.
 * Release saves the centre as a fraction of the player size, per
 * orientation, so it survives restart, rotation and engine
 * switch. While drag mode is on, grabbing the subtitle again
 * drags immediately; tapping outside or Back exits the mode.
 *
 * Standing rules kept: no background behind the subtitle (the
 * border exists only while holding/dragging and is removed
 * after), exact text size untouched, touches are taken only
 * when they start on the subtitle text bounds so brightness /
 * volume / double-tap seek / long-press boost elsewhere are
 * unaffected.
 */
public final class SubtitleDrag {
    public static final long HOLD_MS = 3000;
    private static final String PREFS = "settings";

    // ---------- persisted position (pure logic, unit-tested) ----------

    private static String keyX(boolean landscape) {
        return landscape ? "subDragXL" : "subDragXP";
    }

    private static String keyY(boolean landscape) {
        return landscape ? "subDragYL" : "subDragYP";
    }

    public static boolean hasCustom(Context ctx, boolean landscape) {
        SharedPreferences p = ctx.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE);
        return p.contains(keyX(landscape))
                && p.contains(keyY(landscape));
    }

    /** Saved centre fractions {x, y} in 0..1, or null if none. */
    public static float[] load(Context ctx, boolean landscape) {
        if (!hasCustom(ctx, landscape)) return null;
        SharedPreferences p = ctx.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE);
        return new float[]{
                clamp01(p.getFloat(keyX(landscape), 0.5f)),
                clamp01(p.getFloat(keyY(landscape), 0.85f))};
    }

    public static void save(Context ctx, boolean landscape,
                            float cx, float cy) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putFloat(keyX(landscape), clamp01(cx))
                .putFloat(keyY(landscape), clamp01(cy))
                .commit();
        CrashLog.note(ctx, "subtitle drag saved landscape="
                + landscape + " cx=" + clamp01(cx)
                + " cy=" + clamp01(cy));
    }

    /** Clear both orientations; default top/bottom returns. */
    public static void reset(Context ctx) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(keyX(true)).remove(keyY(true))
                .remove(keyX(false)).remove(keyY(false))
                .commit();
        CrashLog.note(ctx, "subtitle drag position reset");
    }

    public static float clamp01(float v) {
        if (Float.isNaN(v)) return 0.5f;
        return Math.max(0f, Math.min(1f, v));
    }

    /**
     * Clamp a centre fraction so a view of viewSize stays fully
     * inside a parent of parentSize (when it fits at all).
     */
    public static float clampCenter(float frac, int parentSize,
                                    int viewSize) {
        if (parentSize <= 0) return clamp01(frac);
        if (viewSize >= parentSize) return 0.5f;
        float half = viewSize / 2f / parentSize;
        return Math.max(half, Math.min(1f - half, clamp01(frac)));
    }

    /** Top-left margin px for a centre fraction, clamped on screen. */
    public static int marginFor(float frac, int parentSize,
                                int viewSize) {
        if (parentSize <= 0) return 0;
        float c = clampCenter(frac, parentSize, viewSize);
        int m = Math.round(c * parentSize - viewSize / 2f);
        return Math.max(0, Math.min(parentSize - viewSize, m));
    }

    // ---------- applying position to the overlay ----------

    /**
     * If a custom position is saved for the current orientation,
     * place the subtitle there and return true; otherwise leave
     * layout to the caller's default top/bottom and return false.
     * Safe before layout: re-applies itself once sizes exist.
     */
    public static boolean applyPosition(final TextView view) {
        if (view == null) return false;
        View parent = view.getParent() instanceof View
                ? (View) view.getParent() : null;
        if (parent == null) return false;
        int pw = parent.getWidth(), ph = parent.getHeight();
        if (pw <= 0 || ph <= 0) {
            // Not laid out yet; retry after layout, but only
            // claim the position if one is actually saved.
            boolean land = view.getResources()
                    .getConfiguration().orientation
                    == android.content.res.Configuration
                            .ORIENTATION_LANDSCAPE;
            if (!hasCustom(view.getContext(), land)) return false;
            view.post(() -> applyPosition(view));
            return true;
        }
        float[] pos = load(view.getContext(), pw > ph);
        if (pos == null) return false;
        int vw = view.getMeasuredWidth();
        int vh = view.getMeasuredHeight();
        if (vw <= 0 || vh <= 0) {
            view.post(() -> applyPosition(view));
            return true;
        }
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        lp.leftMargin = marginFor(pos[0], pw, vw);
        lp.topMargin = marginFor(pos[1], ph, vh);
        view.setLayoutParams(lp);
        return true;
    }

    // ---------- touch controller ----------

    private final Activity act;
    private final TextView view;
    private final Consumer<String> hint;
    private final Runnable shortTap;
    private final BooleanSupplier locked;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private boolean holding = false;    // finger down, counting 3s
    private boolean dragMode = false;   // unlocked, can re-grab
    private boolean dragging = false;   // finger moving the text
    private long holdStartMs = 0;
    private float downX, downY, grabDx, grabDy;
    private float curCx = 0.5f, curCy = 0.85f;

    private final Runnable activate = this::activateDrag;
    private final Runnable progressTick = new Runnable() {
        @Override public void run() {
            if (!holding) return;
            float f = (System.currentTimeMillis() - holdStartMs)
                    / (float) HOLD_MS;
            showBorder(Math.min(1f, f));
            if (f < 1f) ui.postDelayed(this, 100);
        }
    };
    private final Runnable autoExit = this::exitDragMode;

    public SubtitleDrag(Activity act, TextView view,
                        Consumer<String> hint, Runnable shortTap,
                        BooleanSupplier locked) {
        this.act = act;
        this.view = view;
        this.hint = hint;
        this.shortTap = shortTap;
        this.locked = locked;
    }

    public boolean isDragMode() { return dragMode; }

    /** Back press exits drag mode instead of leaving the player. */
    public boolean handleBack() {
        if (!dragMode && !holding) return false;
        cancelHold();
        exitDragMode();
        return true;
    }

    private boolean insideSubtitle(float x, float y) {
        if (view.getVisibility() != View.VISIBLE
                || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return false;
        }
        int pad = Ui.dp(act, 28); // v4.2.7 easier grab
        return x >= view.getLeft() - pad
                && x <= view.getRight() + pad
                && y >= view.getTop() - pad
                && y <= view.getBottom() + pad;
    }

    /**
     * Feed every player touch here first. Returns true when the
     * touch belongs to the subtitle (started on its text, or
     * drag mode is on) and must not reach the other gestures.
     * Coordinates are in the gesture view's space, which is the
     * same full-screen root the subtitle is laid out in.
     */
    public boolean handleTouch(MotionEvent e) {
        if (locked.getAsBoolean()) {
            cancelHold();
            return false;
        }
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                if (dragMode && !insideSubtitle(e.getX(), e.getY())) {
                    exitDragMode();
                    return true; // tap outside exits, nothing else
                }
                if (!insideSubtitle(e.getX(), e.getY())) return false;
                downX = e.getX();
                downY = e.getY();
                grabDx = e.getX() - (view.getLeft()
                        + view.getWidth() / 2f);
                grabDy = e.getY() - (view.getTop()
                        + view.getHeight() / 2f);
                ui.removeCallbacks(autoExit);
                if (dragMode) {
                    dragging = true;
                    showBorder(1f);
                } else {
                    holding = true;
                    holdStartMs = System.currentTimeMillis();
                    showBorder(0f);
                    if (hint != null) hint.accept(
                            Lang.t("subtitle_hold_to_move"));
                    ui.postDelayed(activate, HOLD_MS);
                    ui.postDelayed(progressTick, 100);
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (dragging) {
                    moveTo(e.getX() - grabDx, e.getY() - grabDy);
                    return true;
                }
                if (holding) {
                    float slop = Ui.dp(act, 24);
                    if (Math.abs(e.getX() - downX) > slop
                            || Math.abs(e.getY() - downY) > slop) {
                        // Moved too soon: not a hold. Swallow
                        // this touch so no gesture half-fires.
                        cancelHold();
                    }
                    return true;
                }
                return dragMode;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (dragging) {
                    dragging = false;
                    save(act, isLandscape(), curCx, curCy);
                    showBorder(1f);
                    ui.removeCallbacks(autoExit);
                    ui.postDelayed(autoExit, 8000);
                    return true;
                }
                if (holding) {
                    // Released before 3s: cancel, treat as the
                    // normal tap (controls show/hide).
                    cancelHold();
                    if (e.getActionMasked()
                            == MotionEvent.ACTION_UP
                            && shortTap != null) shortTap.run();
                    return true;
                }
                return dragMode;
            }
            default:
                return holding || dragging;
        }
    }

    private void activateDrag() {
        if (!holding) return;
        holding = false;
        dragMode = true;
        dragging = true;
        showBorder(1f);
        try {
            view.performHapticFeedback(
                    android.view.HapticFeedbackConstants.LONG_PRESS);
        } catch (Exception ignored) {}
        if (hint != null) hint.accept(Lang.t("subtitle_drag_move"));
        CrashLog.note(act, "subtitle drag mode on");
    }

    private void moveTo(float centerXpx, float centerYpx) {
        View parent = view.getParent() instanceof View
                ? (View) view.getParent() : null;
        if (parent == null || parent.getWidth() <= 0
                || parent.getHeight() <= 0) return;
        int pw = parent.getWidth(), ph = parent.getHeight();
        curCx = clampCenter(centerXpx / pw, pw, view.getWidth());
        curCy = clampCenter(centerYpx / ph, ph, view.getHeight());
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        lp.leftMargin = marginFor(curCx, pw, view.getWidth());
        lp.topMargin = marginFor(curCy, ph, view.getHeight());
        view.setLayoutParams(lp);
    }

    private boolean isLandscape() {
        View parent = view.getParent() instanceof View
                ? (View) view.getParent() : null;
        if (parent != null && parent.getWidth() > 0) {
            return parent.getWidth() > parent.getHeight();
        }
        return act.getResources().getConfiguration().orientation
                == android.content.res.Configuration
                        .ORIENTATION_LANDSCAPE;
    }

    private void cancelHold() {
        if (!holding) return;
        holding = false;
        ui.removeCallbacks(activate);
        ui.removeCallbacks(progressTick);
        if (!dragMode) clearBorder();
    }

    private void exitDragMode() {
        if (!dragMode) return;
        dragMode = false;
        dragging = false;
        ui.removeCallbacks(autoExit);
        clearBorder();
        CrashLog.note(act, "subtitle drag mode off");
    }

    /** Border only while holding/dragging; fill stays transparent
     *  so there is never a background behind the subtitle. */
    private void showBorder(float progress) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(Color.TRANSPARENT);
        int alpha = 90 + Math.round(165 * progress);
        int color = (alpha << 24) | (Ui.ACCENT & 0x00FFFFFF);
        d.setStroke(Ui.dp(act, progress >= 1f ? 2 : 1), color);
        d.setCornerRadius(Ui.dp(act, 8));
        view.setBackground(d);
        int p = Ui.dp(act, 6);
        view.setPadding(p, p / 2, p, p / 2);
    }

    private void clearBorder() {
        view.setBackground(null); // standing rule: no background
        view.setPadding(0, 0, 0, 0);
    }
}
