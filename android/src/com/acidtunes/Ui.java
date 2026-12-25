package com.acidtunes;

import android.content.Context;
import android.graphics.*;
import android.view.View;
import android.view.ViewGroup;

/** Small outlined text, no boxes: the phone version of the desktop control strip. */
final class Ui {
    static final int GREEN = 0xFFBFFF8C;
    static final class Item extends View {
        String text; boolean on, box, frame, dim; final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); final float d; int pad;
        Item(Context c, String t, float dp) {
            super(c); d = c.getResources().getDisplayMetrics().density; p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); p.setTextSize(dp * d); p.setStrokeJoin(Paint.Join.ROUND); pad = (int) (8 * d); set(t);
        }
        void set(String t) { if (t.equals(text)) return; text = t; setContentDescription(t); requestLayout(); invalidate(); }
        void on(boolean b) { if (on != b) { on = b; setSelected(b); invalidate(); } }
        @Override protected void onMeasure(int ws, int hs) { int w = (int) Math.ceil(p.measureText(text) + (box ? 18 * d : 0)) + 2 * pad; if (MeasureSpec.getMode(ws) != MeasureSpec.UNSPECIFIED) w = Math.min(w, MeasureSpec.getSize(ws)); setMeasuredDimension(w, (int) (34 * d)); }
        @Override protected void drawableStateChanged() { super.drawableStateChanged(); invalidate(); }
        @Override protected void onDraw(Canvas c) {
            float x = pad, y = getHeight() / 2f - (p.ascent() + p.descent()) / 2; int col = isPressed() || on ? GREEN : dim ? 0xFFB8B8B8 : 0xFFFFFFFF;
            if (frame) { float g = 3 * d, t = getHeight() / 2f - 12 * d, b = getHeight() / 2f + 12 * d; rect(c, g, t, getWidth() - g, b, 3 * d, 0xFF000000); rect(c, g, t, getWidth() - g, b, 1.2f * d, col); }
            if (box) { float s = 12 * d, t = getHeight() / 2f - s / 2; p.setStyle(Paint.Style.FILL); p.setColor(0xFF000000); c.drawRect(x - d, t - d, x + s + d, t + s + d, p); rect(c, x + d / 2, t + d / 2, x + s - d / 2, t + s - d / 2, 1.2f * d, col); if (on) { p.setStyle(Paint.Style.FILL); p.setColor(GREEN); c.drawRect(x + 3 * d, t + 3 * d, x + s - 3 * d, t + s - 3 * d, p); } x += 18 * d; }
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4 * d); p.setColor(0xFF000000); c.drawText(text, x, y, p); p.setStyle(Paint.Style.FILL); p.setColor(col); c.drawText(text, x, y, p);
        }
        private void rect(Canvas c, float l, float t, float r, float b, float w, int col) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(w); p.setColor(col); c.drawRect(l, t, r, b, p); }
    }
    /** Centred rows that wrap. */
    static final class Flow extends ViewGroup {
        Flow(Context c) { super(c); }
        private int run(int width, boolean place) {
            int y = 0, i = 0, n = getChildCount();
            while (i < n) { int w = 0, h = 0, j = i; for (; j < n; j++) { View v = getChildAt(j); if (j > i && w + v.getMeasuredWidth() > width) break; w += v.getMeasuredWidth(); h = Math.max(h, v.getMeasuredHeight()); }
                if (place) { int x = (width - w) / 2; for (int k = i; k < j; k++) { View v = getChildAt(k); v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight()); x += v.getMeasuredWidth(); } }
                y += h; i = j; }
            return y;
        }
        @Override protected void onMeasure(int ws, int hs) { int w = MeasureSpec.getSize(ws); measureChildren(MeasureSpec.makeMeasureSpec(w, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)); setMeasuredDimension(w, run(w, false)); }
        @Override protected void onLayout(boolean ch, int l, int t, int r, int b) { run(r - l, true); }
    }
}
