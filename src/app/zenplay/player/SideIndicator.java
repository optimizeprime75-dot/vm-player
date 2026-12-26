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

    public SideIndicator(Context c) {
        super(c);
        bgPaint.setColor(0x66000000);
        trackPaint.setColor(0x55FFFFFF);
        fillPaint.setColor(Ui.ACCENT);
        textPaint.setColor(Color.WHITE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setFakeBoldText(true);
        setVisibility(GONE);
        setAlpha(0f);
        setClickable(false);
        setFocusable(false);
    }

    /** Update value/icon and redraw. fraction 0..1. */
    public void setValue(float frac, int iconResId, String label) {
        fraction = Math.max(0f, Math.min(1f, frac));
        percent = Math.round(fraction * 100) + "%";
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
            }
        }
        textPaint.setTextSize(textSize);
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
