package com.hingehome.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.view.View;

import java.util.Date;

/**
 * The top screen: the clock, date and battery, and a large card for whatever is
 * selected on the bottom screen.
 */
public final class TopScreenView extends View implements LauncherModel.Listener {

    private final LauncherModel model;
    private final float dp;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    private final Rect src = new Rect();

    private int battery = -1;
    private boolean charging;
    private boolean compact;
    private String hint = "";

    private Shader shader;
    private int shaderTheme = -1;
    private int shaderH = -1;
    private long changedAt;

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            invalidate();
            postDelayed(this, 15_000);
        }
    };

    public TopScreenView(Context context) {
        super(context);
        model = LauncherModel.get(context);
        dp = context.getResources().getDisplayMetrics().density;
        stroke.setStyle(Paint.Style.STROKE);
    }

    /** Compact mode is used when both halves share one screen. */
    public void setCompact(boolean compact) {
        this.compact = compact;
        invalidate();
    }

    public void setHint(String hint) {
        this.hint = hint == null ? "" : hint;
        invalidate();
    }

    public void setBattery(int percent, boolean charging) {
        this.battery = percent;
        this.charging = charging;
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        model.addListener(this);
        post(clockTick);
    }

    @Override
    protected void onDetachedFromWindow() {
        model.removeListener(this);
        removeCallbacks(clockTick);
        super.onDetachedFromWindow();
    }

    private Object lastItem;

    @Override
    public void onModelChanged() {
        Object item = model.selectedItem();
        if (item != lastItem) {
            lastItem = item;
            changedAt = SystemClock.uptimeMillis();
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        Theme t = Theme.get(model.themeIndex());
        int w = getWidth();
        int h = getHeight();

        if (shader == null || shaderTheme != model.themeIndex() || shaderH != h) {
            shader = new LinearGradient(0, 0, 0, h, t.bgTop, t.bgBottom, Shader.TileMode.CLAMP);
            shaderTheme = model.themeIndex();
            shaderH = h;
        }
        fill.setShader(shader);
        c.drawRect(0, 0, w, h, fill);
        fill.setShader(null);

        // Gentle rings in the background.
        stroke.setColor(t.accent);
        stroke.setStrokeWidth(2 * dp);
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < 4; i++) {
            float phase = ((now / 40f) + i * 120) % 480;
            stroke.setAlpha((int) (40 * (1 - phase / 480f)));
            c.drawCircle(w * 0.5f, h * 0.55f, h * 0.2f + phase * dp * 0.35f, stroke);
        }

        // Status bar.
        float barH = compact ? 30 * dp : Math.max(34 * dp, h * 0.09f);
        fill.setColor(t.bar);
        c.drawRect(0, 0, w, barH, fill);
        text.setColor(t.barText);
        text.setTextSize(barH * 0.5f);
        text.setFakeBoldText(true);
        Date d = new Date();
        String time = DateFormat.getTimeFormat(getContext()).format(d);
        String date = DateFormat.format("EEE, MMM d", d).toString();
        text.setTextAlign(Paint.Align.LEFT);
        c.drawText(time, 14 * dp, barH * 0.68f, text);
        text.setFakeBoldText(false);
        c.drawText(date, 14 * dp + text.measureText(time) + 18 * dp, barH * 0.68f, text);
        drawBattery(c, t, w - 14 * dp, barH);

        // Card for the selected tile.
        LauncherModel.Item item = model.selectedItem();
        float top = barH + (compact ? 8 * dp : h * 0.06f);
        float bottom = h - (compact ? 8 * dp : Math.max(30 * dp, h * 0.1f));
        float cardH = bottom - top;
        float cardW = Math.min(w - 32 * dp, cardH * 2.6f);
        float appear = Math.min(1f, (now - changedAt) / 180f);
        float rise = (1 - appear) * 10 * dp;
        r.set((w - cardW) / 2f, top + rise, (w + cardW) / 2f, bottom + rise);
        fill.setColor(t.tileEdge);
        c.drawRoundRect(r.left, r.top + 4 * dp, r.right, r.bottom + 4 * dp, 22 * dp, 22 * dp, fill);
        fill.setColor(t.panel);
        c.drawRoundRect(r, 22 * dp, 22 * dp, fill);

        if (item != null) {
            float iconSize = cardH * 0.62f;
            float ix = r.left + cardH * 0.19f;
            float iy = r.centerY() - iconSize / 2f;
            RectF box = new RectF(ix, iy, ix + iconSize, iy + iconSize);
            if (item instanceof LauncherModel.FolderItem) {
                LauncherModel.FolderItem f = (LauncherModel.FolderItem) item;
                fill.setColor(t.folderTile);
                c.drawRoundRect(box, iconSize * 0.18f, iconSize * 0.18f, fill);
                float mini = iconSize / 2f;
                for (int k = 0; k < 4 && k < f.apps.size(); k++) {
                    float mx = box.left + (k % 2) * mini;
                    float my = box.top + (k / 2) * mini;
                    drawIcon(c, t, new RectF(mx + mini * 0.12f, my + mini * 0.12f, mx + mini * 0.88f, my + mini * 0.88f), f.apps.get(k));
                }
            } else {
                drawIcon(c, t, box, (LauncherModel.AppItem) item);
            }

            float tx = box.right + cardH * 0.16f;
            float maxW = r.right - tx - 20 * dp;
            text.setTextAlign(Paint.Align.LEFT);
            text.setColor(t.text);
            text.setFakeBoldText(true);
            text.setTextSize(Math.min(cardH * 0.2f, 34 * dp));
            c.drawText(fit(item.label(), maxW), tx, r.centerY() - text.getTextSize() * 0.15f, text);
            text.setFakeBoldText(false);
            text.setColor(t.subText);
            text.setTextSize(Math.min(cardH * 0.1f, 18 * dp));
            String sub;
            if (item instanceof LauncherModel.FolderItem) {
                int n = ((LauncherModel.FolderItem) item).apps.size();
                sub = "Folder \u00b7 " + n + (n == 1 ? " app" : " apps");
            } else {
                sub = ((LauncherModel.AppItem) item).component.getPackageName();
            }
            c.drawText(fit(sub, maxW), tx, r.centerY() + text.getTextSize() * 1.5f, text);
        } else {
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(t.subText);
            text.setTextSize(18 * dp);
            c.drawText("Loading apps\u2026", r.centerX(), r.centerY(), text);
        }

        if (!compact && !hint.isEmpty()) {
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(t.subText);
            text.setTextSize(Math.min(15 * dp, h * 0.04f));
            c.drawText(fit(hint, w - 24 * dp), w / 2f, h - Math.max(10 * dp, h * 0.035f), text);
        }

        postInvalidateDelayed(appear < 1f ? 16 : 50);
    }

    private void drawIcon(Canvas c, Theme t, RectF box, LauncherModel.AppItem app) {
        Bitmap b = app.icon;
        if (b != null && !b.isRecycled()) {
            float s = Math.min(box.width() / b.getWidth(), box.height() / b.getHeight());
            float bw = b.getWidth() * s;
            float bh = b.getHeight() * s;
            src.set(0, 0, b.getWidth(), b.getHeight());
            c.drawBitmap(b, src, new RectF(box.centerX() - bw / 2f, box.centerY() - bh / 2f,
                    box.centerX() + bw / 2f, box.centerY() + bh / 2f), bmp);
        } else {
            fill.setColor(t.accent);
            c.drawRoundRect(box, box.width() * 0.22f, box.width() * 0.22f, fill);
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(0xFFFFFFFF);
            text.setTextSize(box.height() * 0.5f);
            String letter = app.name.isEmpty() ? "?" : app.name.substring(0, 1).toUpperCase();
            c.drawText(letter, box.centerX(), box.centerY() + box.height() * 0.18f, text);
        }
    }

    private void drawBattery(Canvas c, Theme t, float right, float barH) {
        if (battery < 0) return;
        float bh = barH * 0.42f;
        float bw = bh * 2f;
        float top = (barH - bh) / 2f;
        float left = right - bw;
        stroke.setColor(t.barText);
        stroke.setAlpha(255);
        stroke.setStrokeWidth(1.6f * dp);
        c.drawRoundRect(left, top, right - 3 * dp, top + bh, 3 * dp, 3 * dp, stroke);
        fill.setColor(t.barText);
        c.drawRect(right - 3 * dp, top + bh * 0.3f, right - 1 * dp, top + bh * 0.7f, fill);
        float inner = (bw - 3 * dp - 4 * dp) * Math.max(0, Math.min(100, battery)) / 100f;
        fill.setColor(battery <= 15 && !charging ? 0xFFE5484D : (charging ? 0xFF30A46C : t.barText));
        c.drawRoundRect(left + 2 * dp, top + 2 * dp, left + 2 * dp + inner, top + bh - 2 * dp, 2 * dp, 2 * dp, fill);
        text.setTextAlign(Paint.Align.RIGHT);
        text.setColor(t.barText);
        text.setTextSize(barH * 0.42f);
        c.drawText(battery + "%" + (charging ? " \u26a1" : ""), left - 6 * dp, barH * 0.66f, text);
    }

    private String fit(String s, float maxW) {
        if (text.measureText(s) <= maxW) return s;
        int end = s.length();
        while (end > 0 && text.measureText(s.substring(0, end) + "\u2026") > maxW) end--;
        return s.substring(0, end) + "\u2026";
    }
}
