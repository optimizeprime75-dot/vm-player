package app.zenplay.player;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;

/**
 * MX/VLC-style side vertical indicator for brightness (left) and
 * volume (right) gestures (v2.9). Replaces the old center text pill.
 * Slim translucent pill: rounded track with accent fill rising from
 * the bottom, icon at the bottom, small percent above the icon.
 * Drawn in one custom View so updates during a swipe are a single
 * invalidate() - no layout work, no lag or jitter.
 */
public class SideIndicator extends View {
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float fraction = 0f;
    private int iconRes = 0;
    private Drawable icon;
    private String percent = "";
    // Volume boost (v3.6): tickFraction marks 100% on the track;
    // fill above it is the software boost zone, drawn in boost color.
    private float tickFraction = -1f;
    private final Paint boostPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public SideIndicator(Context c) {
        super(c);
        bgPaint.setColor(0x66000000);
        trackPaint.setColor(0x55FFFFFF);
        fillPaint.setColor(Ui.ACCENT);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setFakeBoldText(true);
        boostPaint.setColor(0xFFFF7043);
        tickPaint.setColor(Color.WHITE);
        setVisibility(GONE);
        setAlpha(0f);
        setClickable(false);
        setFocusable(false);
    }

    /** Update value/icon and redraw. fraction 0..1. */
    public void setValue(float frac, int iconResId, String label) {
        fraction = Math.max(0f, Math.min(1f, frac));
        percent = Math.round(fraction * 100) + "%";
        tickFraction = -1f;
        if (iconResId != iconRes) {
            iconRes = iconResId;
            icon = getContext().getDrawable(iconResId);
            if (icon != null) icon = icon.mutate();
        }
        setContentDescription(label + " " + percent);
        fillPaint.setColor(Ui.ACCENT);
        invalidate();
    }

    /**
     * Volume with boost (v3.6): percent 0..200 scaled to the
     * configured cap; a white tick marks 100% and fill above it
     * uses the boost color. Label already carries the localized
     * "Volume"/"Volume boost" wording from the caller.
     */
    public void setVolumeValue(int percentValue, int maxPercent,
                               int iconResId, String label) {
        int max = Math.max(100, Math.min(200, maxPercent));
        int p = Math.max(0, Math.min(max, percentValue));
        fraction = p / (float) max;
        percent = p + "%";
        tickFraction = max > 100 ? 100f / max : -1f;
        if (iconResId != iconRes) {
            iconRes = iconResId;
            icon = getContext().getDrawable(iconResId);
            if (icon != null) icon = icon.mutate();
        }
        setContentDescription(label + " " + percent);
        fillPaint.setColor(Ui.ACCENT);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        float d = getResources().getDisplayMetrics().density;
        // Translucent pill container.
        rect.set(0, 0, w, h);
        canvas.drawRoundRect(rect, w / 2f, w / 2f, bgPaint);
        float padTop = 14 * d;
        float iconSize = 22 * d;
        float textSize = 12 * d;
        float bottomPad = 12 * d;
        float iconTop = h - bottomPad - iconSize;
        float textBaseline = iconTop - 6 * d;
        float trackBottom = textBaseline - textSize - 8 * d;
        float trackTop = padTop;
        float trackW = 6 * d;
        float trackLeft = (w - trackW) / 2f;
        if (trackBottom > trackTop) {
            rect.set(trackLeft, trackTop, trackLeft + trackW, trackBottom);
            canvas.drawRoundRect(rect, trackW / 2f, trackW / 2f, trackPaint);
            float fillH = (trackBottom - trackTop) * fraction;
            if (fillH > 0) {
                float fillTop = trackBottom - fillH;
                // Keep the rounded cap even at tiny values.
                if (trackBottom - fillTop < trackW) fillTop = trackBottom - trackW;
                rect.set(trackLeft, fillTop, trackLeft + trackW, trackBottom);
                canvas.drawRoundRect(rect, trackW / 2f, trackW / 2f, fillPaint);
                // Boost zone above the 100% tick in boost color.
                if (tickFraction > 0 && fraction > tickFraction) {
                    float tickY = trackBottom
                            - (trackBottom - trackTop) * tickFraction;
                    rect.set(trackLeft, fillTop, trackLeft + trackW, tickY);
                    canvas.drawRoundRect(rect, trackW / 2f, trackW / 2f, boostPaint);
                }
            }
            // White tick at 100% so the boost zone reads clearly.
            if (tickFraction > 0) {
                float tickY = trackBottom
                        - (trackBottom - trackTop) * tickFraction;
                rect.set(trackLeft - 3 * d, tickY - 1 * d,
                        trackLeft + trackW + 3 * d, tickY + 1 * d);
                canvas.drawRoundRect(rect, 1 * d, 1 * d, tickPaint);
            }
        }
        textPaint.setTextSize(percent.length() > 4 ? 10.5f * d : textSize);
        canvas.drawText(percent, w / 2f, textBaseline, textPaint);
        if (icon != null) {
            int left = Math.round((w - iconSize) / 2f);
            int top = Math.round(iconTop);
            icon.setBounds(left, top, left + Math.round(iconSize),
                    top + Math.round(iconSize));
            icon.draw(canvas);
        }
    }
}
