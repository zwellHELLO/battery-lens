package com.dsh.batterylens;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import java.util.Locale;

/** 电量圆弧仪表。 */
class GaugeView extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private int soc = -1;
    private float powerW = 0f;
    private float tempC = 0f;
    private boolean have = false;
    private boolean active = false;
    private String status = "";

    GaugeView(Context c) { super(c); }
    GaugeView(Context c, AttributeSet a) { super(c, a); }

    void setData(int soc, float powerW, float tempC, String status, boolean active, boolean have) {
        this.soc = soc;
        this.powerW = powerW;
        this.tempC = tempC;
        this.status = status == null ? "" : status;
        this.active = active;
        this.have = have;
        invalidate();
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f + dp(4);
        float r = Math.min(w, h) * 0.36f;
        float stroke = dp(14);

        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(stroke);
        p.setColor(0xFF232B36);
        oval.set(cx - r, cy - r, cx + r, cy + r);
        c.drawArc(oval, 135, 270, false, p);

        int ringColor = 0xFF22D3A6;
        if (tempC >= 43f) ringColor = 0xFFFF5A6A;
        else if (tempC >= 38f) ringColor = 0xFFFFB020;
        if (have && soc >= 0) {
            p.setColor(active ? ringColor : 0xFF4C8DFF);
            c.drawArc(oval, 135, 270 * Math.min(soc, 100) / 100f, false, p);
        }

        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.CENTER);
        float sd = getResources().getDisplayMetrics().scaledDensity;

        p.setColor(0xFFE8EDF2);
        p.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        p.setTextSize(50 * sd);
        c.drawText(have && soc >= 0 ? soc + "%" : "--%", cx, cy + 14 * dp(1), p);

        p.setTypeface(android.graphics.Typeface.DEFAULT);
        p.setColor(active ? 0xFF22D3A6 : 0xFFC9D2DE);
        p.setTextSize(17 * sd);
        c.drawText(have ? String.format(Locale.US, "%.1f W", powerW) : "-- W", cx, cy + 44 * dp(1), p);

        p.setColor(0xFF8A94A6);
        p.setTextSize(13 * sd);
        String sub = have ? (status.isEmpty() ? "等待状态" : status) : "等待数据";
        if (have && tempC == tempC && tempC > 0) sub += String.format(Locale.US, " · %.1f℃", tempC);
        c.drawText(sub, cx, cy + 66 * dp(1), p);
    }
}
