package app.zenplay.player;

import android.content.Context;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

/**
 * MX/VLC-style double-tap seek indicator (v3.2).
 *
 * Double-tapping the left half shows a rewind pill on the LEFT side,
 * the right half a forward pill on the RIGHT side - never the old
 * centre "10s" text. Repeated taps in the same direction within
 * ~800ms accumulate (+10s, +20s, +30s / -10s, -20s ...); changing
 * direction or pausing resets the count. The pill fades/scales in,
 * then fades out after the idle window. It never takes touches, so
 * controls and gestures keep working underneath it.
 */
public class SeekSideIndicator {
    private static final long IDLE_MS = 800;

    private final Context ctx;
    private final LinearLayout leftPill, rightPill;
    private final android.widget.TextView leftText, rightText;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable hideRunnable = this::hideNow;

    private int cumulativeSec = 0;
    private boolean lastForward = true;
    private long lastTapAtMs = 0;

    public SeekSideIndicator(Context ctx, FrameLayout root) {
        this.ctx = ctx;
        leftText = new android.widget.TextView(ctx);
        rightText = new android.widget.TextView(ctx);
        leftPill = buildPill(R.drawable.ic_rewind, leftText);
        rightPill = buildPill(R.drawable.ic_forward, rightText);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Ui.dp(ctx, 96), Ui.dp(ctx, 96),
                Gravity.CENTER_VERTICAL | Gravity.START);
        lp.leftMargin = Ui.dp(ctx, 28);
        root.addView(leftPill, lp);

        FrameLayout.LayoutParams rp = new FrameLayout.LayoutParams(
                Ui.dp(ctx, 96), Ui.dp(ctx, 96),
                Gravity.CENTER_VERTICAL | Gravity.END);
        rp.rightMargin = Ui.dp(ctx, 28);
        root.addView(rightPill, rp);
    }

    private LinearLayout buildPill(int iconRes, android.widget.TextView label) {
        LinearLayout pill = new LinearLayout(ctx);
        pill.setOrientation(LinearLayout.VERTICAL);
        pill.setGravity(Gravity.CENTER);
        pill.setBackground(Ui.rounded(0x99000000, 48, ctx));
        pill.setClickable(false);
        pill.setFocusable(false);
        pill.setVisibility(View.GONE);

        ImageView icon = new ImageView(ctx);
        icon.setImageResource(iconRes);
        icon.setColorFilter(Color.WHITE);
        pill.addView(icon, new LinearLayout.LayoutParams(
                Ui.dp(ctx, 34), Ui.dp(ctx, 34)));

        label.setTextColor(Color.WHITE);
        label.setTextSize(17);
        label.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        label.setGravity(Gravity.CENTER);
        pill.addView(label, new LinearLayout.LayoutParams(-2, -2));
        return pill;
    }

    /**
     * Show the indicator for one double-tap of {@code stepSec} seconds.
     * Returns the cumulative seconds now displayed (signed).
     */
    public int show(boolean forward, int stepSec) {
        long now = System.currentTimeMillis();
        if (forward != lastForward || now - lastTapAtMs > IDLE_MS) {
            cumulativeSec = 0;
        }
        lastForward = forward;
        lastTapAtMs = now;
        cumulativeSec += Math.max(1, stepSec);

        LinearLayout pill = forward ? rightPill : leftPill;
        LinearLayout other = forward ? leftPill : rightPill;
        android.widget.TextView label = forward ? rightText : leftText;
        label.setText((forward ? "+" : "-") + cumulativeSec + "s");
        pill.setContentDescription((forward ? Lang.t("forward") : Lang.t("rewind"))
                + " " + cumulativeSec + "s");

        other.animate().cancel();
        other.setVisibility(View.GONE);
        ui.removeCallbacks(hideRunnable);

        pill.animate().cancel();
        if (pill.getVisibility() != View.VISIBLE) {
            pill.setAlpha(0f);
            pill.setScaleX(0.8f);
            pill.setScaleY(0.8f);
            pill.setVisibility(View.VISIBLE);
        }
        pill.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(140).start();
        ui.postDelayed(hideRunnable, IDLE_MS);
        return forward ? cumulativeSec : -cumulativeSec;
    }

    public void hide() {
        ui.removeCallbacks(hideRunnable);
        hideNow();
    }

    private void hideNow() {
        cumulativeSec = 0;
        lastTapAtMs = 0;
        for (LinearLayout pill : new LinearLayout[]{leftPill, rightPill}) {
            if (pill.getVisibility() == View.VISIBLE) {
                pill.animate().cancel();
                pill.animate().alpha(0f).setDuration(180)
                        .withEndAction(() -> pill.setVisibility(View.GONE)).start();
            }
        }
    }
}
