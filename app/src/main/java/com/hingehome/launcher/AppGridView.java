package com.hingehome.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.OverScroller;

import java.util.ArrayList;
import java.util.List;

/**
 * The bottom-screen menu: a sideways-scrolling grid of app tiles, filled one
 * column at a time, with a bar of buttons on top. Works with touch and with
 * the Thor's buttons. Menus are drawn inside this view, so they never open on
 * the wrong screen.
 */
public final class AppGridView extends View implements LauncherModel.Listener {

    /** What the grid asks its screen to do. */
    public interface Host {
        void launch(LauncherModel.AppItem app, boolean otherScreen);

        void showAppInfo(LauncherModel.AppItem app);

        void uninstall(LauncherModel.AppItem app);

        void promptRename(LauncherModel.FolderItem folder);

        void openHomeSettings();

        void openAndroidSettings();

        boolean hasOtherScreen();
    }

    private interface MenuAction {
        void run();
    }

    private static final class OverlayMenu {
        final String title;
        final ArrayList<String> labels = new ArrayList<>();
        final ArrayList<MenuAction> actions = new ArrayList<>();
        final ArrayList<RectF> rects = new ArrayList<>();
        int sel;

        OverlayMenu(String title) {
            this.title = title;
        }

        OverlayMenu add(String label, MenuAction action) {
            labels.add(label);
            actions.add(action);
            return this;
        }
    }

    private static final int TOUCH_NONE = 0;
    private static final int TOUCH_PRESSED = 1;
    private static final int TOUCH_SCROLLING = 2;
    private static final int TOUCH_HELD = 3;
    private static final int TOUCH_DRAGGING = 4;
    private static final int TOUCH_BAR = 5;

    private static final int DIR_NONE = 0;
    private static final int DIR_LEFT = 1;
    private static final int DIR_RIGHT = 2;
    private static final int DIR_UP = 3;
    private static final int DIR_DOWN = 4;

    private final LauncherModel model;
    private final Host host;
    private final float dp;
    private final int touchSlop;
    private final OverScroller scroller;
    private VelocityTracker velocity;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF tmp = new RectF();
    private final RectF tmp2 = new RectF();
    private final Rect src = new Rect();

    // Layout, worked out in onSizeChanged / layoutGrid.
    private float barH;
    private float gridTop;
    private float gridH;
    private float cell;
    private float tilePad;
    private float padX;
    private float offY;
    private float scrollX;

    private final RectF btnLeft = new RectF();
    private final RectF btnLeft2 = new RectF();
    private final RectF btnRight = new RectF();
    private int barPressed = -1;

    // Touch.
    private int touchState = TOUCH_NONE;
    private float downX;
    private float downY;
    private float lastX;
    private int downIndex = -1;
    private int dragIndex = -1;
    private float dragX;
    private float dragY;
    private int dropTarget = -1;
    private int mergeTarget = -1;
    private final Runnable longPress = this::onLongPress;

    // Controller stick.
    private int stickDir = DIR_NONE;
    private final Runnable stickRepeat = new Runnable() {
        @Override
        public void run() {
            if (stickDir != DIR_NONE) {
                moveSelection(stickDir);
                postDelayed(this, 110);
            }
        }
    };

    private OverlayMenu menu;

    // Remember what was selected so icon loading never yanks the scroll position.
    private int lastSelected = -1;
    private Object lastList;
    private int lastRows = -1;
    private int lastCount = -1;

    private Shader bgShader;
    private int bgShaderTheme = -1;
    private int bgShaderH = -1;

    public AppGridView(Context context, Host host) {
        super(context);
        this.model = LauncherModel.get(context);
        this.host = host;
        this.dp = context.getResources().getDisplayMetrics().density;
        this.touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        this.scroller = new OverScroller(context);
        setFocusable(true);
        setFocusableInTouchMode(true);
        setHapticFeedbackEnabled(true);
        text.setTextAlign(Paint.Align.CENTER);
        stroke.setStyle(Paint.Style.STROKE);
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        model.addListener(this);
        lastSelected = -1;
        onModelChanged();
    }

    @Override
    protected void onDetachedFromWindow() {
        model.removeListener(this);
        removeCallbacks(longPress);
        stopStick();
        super.onDetachedFromWindow();
    }

    @Override
    public void onModelChanged() {
        if ((touchState == TOUCH_DRAGGING || touchState == TOUCH_HELD)
                && (model.current() != lastList || count() != lastCount)) {
            // The list changed under the finger (an app was installed or removed).
            removeCallbacks(longPress);
            resetTouch();
        }
        layoutGrid();
        lastCount = count();
        int sel = model.selected();
        Object list = model.current();
        if (sel != lastSelected || list != lastList || model.rows() != lastRows) {
            boolean jump = list != lastList || model.rows() != lastRows;
            lastSelected = sel;
            lastList = list;
            lastRows = model.rows();
            if (jump) scrollX = 0;
            ensureVisible(sel, !jump);
        }
        clampScroll();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        bgShader = null;
        layoutGrid();
        ensureVisible(model.selected(), false);
    }

    private void layoutGrid() {
        int w = getWidth();
        int h = getHeight();
        if (w == 0 || h == 0) return;
        barH = Math.max(40 * dp, Math.min(56 * dp, h * 0.13f));
        gridTop = barH + 6 * dp;
        float bottomPad = 14 * dp;
        gridH = h - gridTop - bottomPad;
        int rows = model.rows();
        cell = Math.max(24 * dp, gridH / rows);
        tilePad = cell * 0.08f;
        padX = Math.max(12 * dp, cell * 0.25f);
        offY = (gridH - rows * cell) / 2f;

        float bh = barH - 12 * dp;
        float top = 6 * dp;
        btnLeft.set(8 * dp, top, 8 * dp + bh * 1.25f, top + bh);
        btnLeft2.set(btnLeft.right + 6 * dp, top, btnLeft.right + 6 * dp + bh * 1.25f, top + bh);
        btnRight.set(w - 8 * dp - bh * 2.6f, top, w - 8 * dp, top + bh);
    }

    // ---------------------------------------------------------------- geometry

    private int count() {
        return model.current().size();
    }

    private int columns(int n) {
        int rows = model.rows();
        return (n + rows - 1) / rows;
    }

    private float maxScroll() {
        float content = padX * 2 + columns(count()) * cell;
        return Math.max(0, content - getWidth());
    }

    private void clampScroll() {
        scrollX = Math.max(0, Math.min(maxScroll(), scrollX));
    }

    /** Where slot {@code i} sits on screen (whole cell, before padding). */
    private void slotRect(int i, RectF out) {
        int rows = model.rows();
        int col = i / rows;
        int row = i % rows;
        float x = padX + col * cell - scrollX;
        float y = gridTop + offY + row * cell;
        out.set(x, y, x + cell, y + cell);
    }

    /** The slot under a point, or -1. May be past the end of the list. */
    private int slotAt(float x, float y) {
        if (y < gridTop + offY) return -1;
        int rows = model.rows();
        int col = (int) Math.floor((x + scrollX - padX) / cell);
        int row = (int) Math.floor((y - gridTop - offY) / cell);
        if (col < 0 || row < 0 || row >= rows) return -1;
        return col * rows + row;
    }

    private int itemAt(float x, float y) {
        int s = slotAt(x, y);
        return s >= 0 && s < count() ? s : -1;
    }

    private void ensureVisible(int index, boolean animate) {
        if (getWidth() == 0 || index < 0) return;
        int col = index / model.rows();
        float left = padX + col * cell;
        float right = left + cell;
        float target = scrollX;
        if (left - padX < scrollX) target = left - padX;
        else if (right + padX > scrollX + getWidth()) target = right + padX - getWidth();
        target = Math.max(0, Math.min(maxScroll(), target));
        if (Math.abs(target - scrollX) < 0.5f) return;
        if (animate) {
            scroller.forceFinished(true);
            scroller.startScroll((int) scrollX, 0, (int) (target - scrollX), 0, 220);
            postInvalidateOnAnimation();
        } else {
            scrollX = target;
        }
    }

    @Override
    public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollX = scroller.getCurrX();
            clampScroll();
            postInvalidateOnAnimation();
        }
    }

    // ---------------------------------------------------------------- drawing

    @Override
    protected void onDraw(Canvas c) {
        Theme t = Theme.get(model.themeIndex());
        drawBackground(c, t);

        List<? extends LauncherModel.Item> items = model.current();
        int n = items.size();
        int sel = model.selected();
        long now = SystemClock.uptimeMillis();
        float pulse = 0.5f + 0.5f * (float) Math.sin(now / 260.0);

        if (n == 0) {
            text.setColor(t.subText);
            text.setTextSize(16 * dp);
            c.drawText(model.openFolder() != null ? "This folder is empty" : "Loading apps\u2026",
                    getWidth() / 2f, gridTop + gridH / 2f, text);
        }

        boolean dragging = touchState == TOUCH_DRAGGING && dragIndex >= 0 && dragIndex < n;
        int firstCol = (int) Math.floor((scrollX - padX) / cell) - 1;
        int lastCol = (int) Math.ceil((scrollX + getWidth()) / cell) + 1;
        int rows = model.rows();
        int fromSlot = Math.max(0, firstCol * rows);
        int toSlot = Math.min(n - 1, (lastCol + 1) * rows);

        for (int slot = fromSlot; slot <= toSlot; slot++) {
            int idx = slot;
            boolean placeholder = false;
            if (dragging) {
                // Preview the new order while dragging.
                idx = itemForSlot(slot);
                placeholder = idx == -2;
                if (idx == -1) continue;
            }
            slotRect(slot, tmp);
            if (placeholder) {
                drawPlaceholder(c, t, tmp);
                continue;
            }
            LauncherModel.Item item = items.get(idx);
            boolean isMerge = dragging && idx == mergeTarget;
            drawTile(c, t, tmp, item, 1f, isMerge);
            if (!dragging && idx == sel && touchState != TOUCH_HELD) {
                drawSelection(c, t, tmp, pulse);
            } else if (touchState == TOUCH_HELD && idx == dragIndex) {
                drawSelection(c, t, tmp, 1f);
            }
        }

        if (dragging) {
            float size = cell * 1.12f;
            tmp.set(dragX - size / 2f, dragY - size / 2f, dragX + size / 2f, dragY + size / 2f);
            drawTile(c, t, tmp, items.get(dragIndex), 1f, false);
            drawSelection(c, t, tmp, 1f);
            autoScrollWhileDragging();
        }

        drawScrollIndicator(c, t);
        drawBar(c, t);
        if (menu != null) drawMenu(c, t);

        // Keep the selection glow moving.
        postInvalidateDelayed(dragging ? 16 : 33);
    }

    private void drawBackground(Canvas c, Theme t) {
        int h = getHeight();
        if (bgShader == null || bgShaderTheme != model.themeIndex() || bgShaderH != h) {
            bgShader = new LinearGradient(0, 0, 0, h, t.bgTop, t.bgBottom, Shader.TileMode.CLAMP);
            bgShaderTheme = model.themeIndex();
            bgShaderH = h;
        }
        fill.setShader(bgShader);
        c.drawRect(0, 0, getWidth(), h, fill);
        fill.setShader(null);

        // Soft diagonal stripes that drift a little as you scroll.
        stroke.setColor(t.stripe);
        stroke.setStrokeWidth(10 * dp);
        stroke.setPathEffect(null);
        float gap = 34 * dp;
        float shift = (scrollX * 0.25f) % gap;
        for (float x = -h - shift; x < getWidth() + h; x += gap) {
            c.drawLine(x, h, x + h, 0, stroke);
        }
    }

    private void drawTile(Canvas c, Theme t, RectF cellRect, LauncherModel.Item item, float alpha, boolean mergeHighlight) {
        tmp2.set(cellRect.left + tilePad, cellRect.top + tilePad, cellRect.right - tilePad, cellRect.bottom - tilePad);
        float r = tmp2.width() * 0.16f;
        boolean folder = item instanceof LauncherModel.FolderItem;

        // Shadow under the tile.
        fill.setColor(t.tileEdge);
        fill.setAlpha((int) (255 * alpha));
        c.drawRoundRect(tmp2.left, tmp2.top + 3 * dp, tmp2.right, tmp2.bottom + 3 * dp, r, r, fill);
        fill.setColor(mergeHighlight ? t.accent : (folder ? t.folderTile : t.tile));
        fill.setAlpha((int) (255 * alpha));
        c.drawRoundRect(tmp2, r, r, fill);

        if (folder) {
            LauncherModel.FolderItem f = (LauncherModel.FolderItem) item;
            // Little tab, like a paper folder.
            fill.setColor(t.accent);
            fill.setAlpha(200);
            float tabW = tmp2.width() * 0.34f;
            c.drawRoundRect(tmp2.left + r * 0.6f, tmp2.top + 4 * dp, tmp2.left + r * 0.6f + tabW, tmp2.top + 8 * dp, 2 * dp, 2 * dp, fill);
            float inner = tmp2.width() * 0.74f;
            float gx = tmp2.centerX() - inner / 2f;
            float gy = tmp2.centerY() - inner / 2f + 3 * dp;
            float mini = inner / 2f;
            for (int k = 0; k < 4 && k < f.apps.size(); k++) {
                float mx = gx + (k % 2) * mini;
                float my = gy + (k / 2) * mini;
                RectF m = new RectF(mx + mini * 0.1f, my + mini * 0.1f, mx + mini * 0.9f, my + mini * 0.9f);
                drawIcon(c, t, m, f.apps.get(k), alpha);
            }
        } else {
            float inset = tmp2.width() * 0.14f;
            RectF ic = new RectF(tmp2.left + inset, tmp2.top + inset, tmp2.right - inset, tmp2.bottom - inset);
            drawIcon(c, t, ic, (LauncherModel.AppItem) item, alpha);
        }
    }

    private void drawIcon(Canvas c, Theme t, RectF box, LauncherModel.AppItem app, float alpha) {
        Bitmap b = app.icon;
        if (b != null && !b.isRecycled()) {
            float bw = b.getWidth();
            float bh = b.getHeight();
            float s = Math.min(box.width() / bw, box.height() / bh);
            float w = bw * s;
            float h = bh * s;
            RectF dst = new RectF(box.centerX() - w / 2f, box.centerY() - h / 2f, box.centerX() + w / 2f, box.centerY() + h / 2f);
            src.set(0, 0, b.getWidth(), b.getHeight());
            bmp.setAlpha((int) (255 * alpha));
            c.drawBitmap(b, src, dst, bmp);
        } else {
            fill.setColor(t.accent);
            fill.setAlpha((int) (200 * alpha));
            c.drawRoundRect(box, box.width() * 0.22f, box.width() * 0.22f, fill);
            text.setColor(0xFFFFFFFF);
            text.setTextSize(box.height() * 0.5f);
            text.setFakeBoldText(true);
            String letter = app.name.isEmpty() ? "?" : app.name.substring(0, 1).toUpperCase();
            c.drawText(letter, box.centerX(), box.centerY() + box.height() * 0.18f, text);
            text.setFakeBoldText(false);
        }
    }

    private void drawSelection(Canvas c, Theme t, RectF cellRect, float pulse) {
        float inset = tilePad - 3 * dp;
        tmp2.set(cellRect.left + inset, cellRect.top + inset, cellRect.right - inset, cellRect.bottom - inset);
        float r = tmp2.width() * 0.18f;
        stroke.setPathEffect(null);
        stroke.setColor(t.accent);
        stroke.setAlpha((int) (70 + 80 * pulse));
        stroke.setStrokeWidth(7 * dp);
        c.drawRoundRect(tmp2, r, r, stroke);
        stroke.setAlpha(255);
        stroke.setStrokeWidth(3 * dp);
        c.drawRoundRect(tmp2, r, r, stroke);
    }

    private void drawPlaceholder(Canvas c, Theme t, RectF cellRect) {
        tmp2.set(cellRect.left + tilePad, cellRect.top + tilePad, cellRect.right - tilePad, cellRect.bottom - tilePad);
        float r = tmp2.width() * 0.16f;
        stroke.setColor(t.accent);
        stroke.setAlpha(170);
        stroke.setStrokeWidth(2.5f * dp);
        stroke.setPathEffect(new DashPathEffect(new float[]{8 * dp, 6 * dp}, 0));
        c.drawRoundRect(tmp2, r, r, stroke);
        stroke.setPathEffect(null);
    }

    private void drawScrollIndicator(Canvas c, Theme t) {
        float max = maxScroll();
        if (max <= 0) return;
        float trackW = getWidth() * 0.5f;
        float x0 = (getWidth() - trackW) / 2f;
        float y = getHeight() - 7 * dp;
        fill.setColor(t.subText);
        fill.setAlpha(60);
        c.drawRoundRect(x0, y - 2 * dp, x0 + trackW, y + 2 * dp, 2 * dp, 2 * dp, fill);
        float content = max + getWidth();
        float thumbW = Math.max(24 * dp, trackW * getWidth() / content);
        float tx = x0 + (trackW - thumbW) * (scrollX / max);
        fill.setColor(t.accent);
        fill.setAlpha(230);
        c.drawRoundRect(tx, y - 2 * dp, tx + thumbW, y + 2 * dp, 2 * dp, 2 * dp, fill);
    }

    private void drawBar(Canvas c, Theme t) {
        fill.setColor(t.bar);
        c.drawRect(0, 0, getWidth(), barH, fill);
        fill.setColor(t.tileEdge);
        c.drawRect(0, barH - 1 * dp, getWidth(), barH, fill);

        boolean inFolder = model.openFolder() != null;
        if (inFolder) {
            drawButton(c, t, btnLeft, "\u2039", barPressed == 0, true);
            drawButton(c, t, btnLeft2, "", false, false);
        } else {
            drawButton(c, t, btnLeft, "\u2212", barPressed == 0, true);
            drawButton(c, t, btnLeft2, "+", barPressed == 1, true);
        }
        drawButton(c, t, btnRight, "Settings", barPressed == 2, true);

        String title = inFolder ? model.openFolder().name : count() + " apps";
        text.setColor(t.barText);
        text.setTextSize(Math.min(18 * dp, barH * 0.36f));
        text.setFakeBoldText(true);
        float cx = (btnLeft2.right + btnRight.left) / 2f;
        c.drawText(ellipsize(title, btnRight.left - btnLeft2.right - 16 * dp), cx, barH / 2f + text.getTextSize() * 0.35f, text);
        text.setFakeBoldText(false);
    }

    private void drawButton(Canvas c, Theme t, RectF r, String label, boolean pressed, boolean visible) {
        if (!visible) return;
        float rad = r.height() / 2f;
        fill.setColor(pressed ? t.accent : t.tile);
        c.drawRoundRect(r, rad, rad, fill);
        stroke.setPathEffect(null);
        stroke.setColor(t.tileEdge);
        stroke.setStrokeWidth(1.5f * dp);
        c.drawRoundRect(r, rad, rad, stroke);
        text.setColor(pressed ? 0xFFFFFFFF : t.barText);
        text.setTextSize(label.length() > 1 ? r.height() * 0.42f : r.height() * 0.62f);
        text.setFakeBoldText(true);
        c.drawText(label, r.centerX(), r.centerY() + text.getTextSize() * 0.35f, text);
        text.setFakeBoldText(false);
    }

    private String ellipsize(String s, float maxW) {
        if (text.measureText(s) <= maxW) return s;
        String e = "\u2026";
        int end = s.length();
        while (end > 0 && text.measureText(s.substring(0, end) + e) > maxW) end--;
        return s.substring(0, end) + e;
    }

    private void drawMenu(Canvas c, Theme t) {
        fill.setColor(0x88000000);
        c.drawRect(0, 0, getWidth(), getHeight(), fill);

        int n = menu.labels.size();
        float rowH = Math.max(34 * dp, Math.min(48 * dp, (getHeight() * 0.8f) / (n + 1.3f)));
        float w = Math.min(getWidth() * 0.86f, 420 * dp);
        float h = rowH * (n + 1.3f);
        float left = (getWidth() - w) / 2f;
        float top = (getHeight() - h) / 2f;
        tmp.set(left, top, left + w, top + h);
        fill.setColor(t.panel);
        c.drawRoundRect(tmp, 16 * dp, 16 * dp, fill);

        text.setColor(t.subText);
        text.setTextSize(rowH * 0.36f);
        text.setFakeBoldText(true);
        c.drawText(ellipsize(menu.title, w - 24 * dp), tmp.centerX(), top + rowH * 0.8f, text);
        text.setFakeBoldText(false);

        menu.rects.clear();
        for (int i = 0; i < n; i++) {
            float y = top + rowH * 1.15f + i * rowH;
            RectF r = new RectF(left + 10 * dp, y, left + w - 10 * dp, y + rowH - 4 * dp);
            menu.rects.add(r);
            boolean s = i == menu.sel;
            fill.setColor(s ? t.accent : t.tile);
            c.drawRoundRect(r, rowH * 0.3f, rowH * 0.3f, fill);
            text.setColor(s ? 0xFFFFFFFF : t.text);
            text.setTextSize(rowH * 0.38f);
            c.drawText(ellipsize(menu.labels.get(i), r.width() - 16 * dp), r.centerX(), r.centerY() + text.getTextSize() * 0.35f, text);
        }
    }

    // ---------------------------------------------------------------- touch

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (menu != null) return onMenuTouch(e);
        if (velocity == null) velocity = VelocityTracker.obtain();
        velocity.addMovement(e);
        float x = e.getX();
        float y = e.getY();

        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                scroller.forceFinished(true);
                downX = lastX = x;
                downY = y;
                if (y < barH) {
                    touchState = TOUCH_BAR;
                    barPressed = barButtonAt(x, y);
                    invalidate();
                    return true;
                }
                touchState = TOUCH_PRESSED;
                downIndex = itemAt(x, y);
                if (downIndex >= 0) postDelayed(longPress, ViewConfiguration.getLongPressTimeout());
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                float dx = x - downX;
                float dy = y - downY;
                boolean moved = Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop;
                if (touchState == TOUCH_PRESSED && moved) {
                    removeCallbacks(longPress);
                    touchState = TOUCH_SCROLLING;
                } else if (touchState == TOUCH_HELD && moved) {
                    touchState = TOUCH_DRAGGING;
                    dropTarget = dragIndex;
                    mergeTarget = -1;
                }
                if (touchState == TOUCH_SCROLLING) {
                    scrollX -= x - lastX;
                    clampScroll();
                    invalidate();
                } else if (touchState == TOUCH_DRAGGING) {
                    dragX = x;
                    dragY = y;
                    updateDropTarget();
                    invalidate();
                } else if (touchState == TOUCH_BAR) {
                    int b = barButtonAt(x, y);
                    if (b != barPressed) {
                        barPressed = b;
                        invalidate();
                    }
                }
                lastX = x;
                return true;
            }
            case MotionEvent.ACTION_UP: {
                removeCallbacks(longPress);
                if (touchState == TOUCH_BAR) {
                    int b = barButtonAt(x, y);
                    barPressed = -1;
                    if (b >= 0) onBarButton(b);
                } else if (touchState == TOUCH_SCROLLING) {
                    velocity.computeCurrentVelocity(1000);
                    float vx = velocity.getXVelocity();
                    scroller.fling((int) scrollX, 0, (int) -vx, 0, 0, (int) maxScroll(), 0, 0);
                    postInvalidateOnAnimation();
                } else if (touchState == TOUCH_DRAGGING) {
                    finishDrag();
                } else if (touchState == TOUCH_HELD) {
                    int idx = dragIndex;
                    dragIndex = -1;
                    touchState = TOUCH_NONE;
                    if (idx >= 0) {
                        model.select(idx);
                        openItemMenu(idx);
                    }
                } else if (touchState == TOUCH_PRESSED) {
                    int idx = itemAt(x, y);
                    if (idx >= 0) {
                        if (idx == model.selected()) activate(idx);
                        else {
                            model.select(idx);
                            tick();
                        }
                    }
                }
                resetTouch();
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                removeCallbacks(longPress);
                resetTouch();
                invalidate();
                return true;
            }
            default:
                return true;
        }
    }

    private void resetTouch() {
        touchState = TOUCH_NONE;
        barPressed = -1;
        downIndex = -1;
        dragIndex = -1;
        dropTarget = -1;
        mergeTarget = -1;
        if (velocity != null) {
            velocity.recycle();
            velocity = null;
        }
    }

    private void onLongPress() {
        if (touchState != TOUCH_PRESSED || downIndex < 0) return;
        touchState = TOUCH_HELD;
        dragIndex = downIndex;
        dragX = downX;
        dragY = downY;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        invalidate();
    }

    /**
     * While dragging, which item is drawn in a slot: an item index, -2 for the
     * empty spot where the dragged tile will land, or -1 for nothing.
     */
    private int itemForSlot(int slot) {
        int n = count();
        if (slot < 0 || slot >= n) return -1;
        if (slot == dropTarget) return -2;
        int k = slot;
        if (dropTarget >= 0 && slot > dropTarget) k--;
        int idx = k >= dragIndex ? k + 1 : k;
        return idx < n ? idx : -1;
    }

    private void updateDropTarget() {
        int n = count();
        if (n == 0 || dragIndex < 0 || dragIndex >= n) return;
        int rows = model.rows();
        int col = (int) Math.floor((dragX + scrollX - padX) / cell);
        int row = (int) Math.floor((dragY - gridTop - offY) / cell);
        col = Math.max(0, col);
        row = Math.max(0, Math.min(rows - 1, row));
        int slot = Math.min(n - 1, col * rows + row);

        mergeTarget = -1;
        // Holding a dragged app over the middle of another tile makes a folder.
        boolean canMerge = model.openFolder() == null
                && model.current().get(dragIndex) instanceof LauncherModel.AppItem;
        if (canMerge) {
            int underSlot = slotAt(dragX, dragY);
            int under = itemForSlot(underSlot);
            if (under >= 0 && under != dragIndex) {
                slotRect(underSlot, tmp);
                float inner = cell * 0.27f;
                if (dragX > tmp.left + inner && dragX < tmp.right - inner
                        && dragY > tmp.top + inner && dragY < tmp.bottom - inner) {
                    mergeTarget = under;
                }
            }
        }
        // While over a folder target, the other tiles stay where they are.
        if (mergeTarget < 0) dropTarget = slot;
    }

    private void autoScrollWhileDragging() {
        float edge = cell * 0.6f;
        float speed = 0;
        if (dragX < edge) speed = -(edge - dragX) / edge * 18 * dp;
        else if (dragX > getWidth() - edge) speed = (dragX - (getWidth() - edge)) / edge * 18 * dp;
        if (speed != 0) {
            float before = scrollX;
            scrollX += speed;
            clampScroll();
            if (before != scrollX) updateDropTarget();
        }
    }

    private void finishDrag() {
        int from = dragIndex;
        int merge = mergeTarget;
        int to = dropTarget;
        resetTouch();
        if (from < 0) return;
        if (merge >= 0) {
            if (model.dropOnto(from, merge)) {
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            }
        } else if (to >= 0 && to != from) {
            model.move(from, to);
        } else {
            model.select(from);
        }
    }

    private int barButtonAt(float x, float y) {
        float slop = 6 * dp;
        if (y > barH + slop) return -1;
        boolean inFolder = model.openFolder() != null;
        if (x >= btnLeft.left - slop && x <= btnLeft.right + slop) return 0;
        if (!inFolder && x >= btnLeft2.left - slop && x <= btnLeft2.right + slop) return 1;
        if (x >= btnRight.left - slop && x <= btnRight.right + slop) return 2;
        return -1;
    }

    private void onBarButton(int b) {
        tick();
        boolean inFolder = model.openFolder() != null;
        if (b == 0) {
            if (inFolder) model.exitFolder();
            else model.setRows(model.rows() + 1); // smaller icons, more rows
        } else if (b == 1) {
            model.setRows(model.rows() - 1); // bigger icons
        } else if (b == 2) {
            openSettingsMenu(0);
        }
    }

    private boolean onMenuTouch(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            for (int i = 0; i < menu.rects.size(); i++) {
                if (menu.rects.get(i).contains(e.getX(), e.getY()) && menu.sel != i) {
                    menu.sel = i;
                    invalidate();
                }
            }
        } else if (action == MotionEvent.ACTION_UP) {
            boolean hit = false;
            for (int i = 0; i < menu.rects.size(); i++) {
                if (menu.rects.get(i).contains(e.getX(), e.getY())) {
                    hit = true;
                    runMenu(i);
                    break;
                }
            }
            if (!hit) closeMenu();
        }
        return true;
    }

    // ---------------------------------------------------------------- buttons and stick

    /** Called by the screen that has focus, so the Thor's buttons always work. */
    public boolean handleKey(KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN) {
            int k = e.getKeyCode();
            return k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_B;
        }
        int key = e.getKeyCode();
        if (menu != null) {
            switch (key) {
                case KeyEvent.KEYCODE_DPAD_UP:
                    menu.sel = (menu.sel - 1 + menu.labels.size()) % menu.labels.size();
                    tick();
                    invalidate();
                    return true;
                case KeyEvent.KEYCODE_DPAD_DOWN:
                    menu.sel = (menu.sel + 1) % menu.labels.size();
                    tick();
                    invalidate();
                    return true;
                case KeyEvent.KEYCODE_BUTTON_A:
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                    runMenu(menu.sel);
                    return true;
                case KeyEvent.KEYCODE_BUTTON_B:
                case KeyEvent.KEYCODE_BACK:
                case KeyEvent.KEYCODE_BUTTON_X:
                case KeyEvent.KEYCODE_BUTTON_START:
                    closeMenu();
                    return true;
                default:
                    return key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT;
            }
        }
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                moveSelection(DIR_LEFT);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                moveSelection(DIR_RIGHT);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                moveSelection(DIR_UP);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                moveSelection(DIR_DOWN);
                return true;
            case KeyEvent.KEYCODE_BUTTON_A:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                if (count() > 0) activate(model.selected());
                return true;
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_BACK:
                model.exitFolder();
                return true; // the home screen never closes on Back
            case KeyEvent.KEYCODE_BUTTON_X:
                if (count() > 0) openItemMenu(model.selected());
                return true;
            case KeyEvent.KEYCODE_BUTTON_Y: {
                LauncherModel.Item it = model.selectedItem();
                if (it instanceof LauncherModel.AppItem && host.hasOtherScreen()) {
                    host.launch((LauncherModel.AppItem) it, true);
                }
                return true;
            }
            case KeyEvent.KEYCODE_BUTTON_L1:
                page(-1);
                return true;
            case KeyEvent.KEYCODE_BUTTON_R1:
                page(1);
                return true;
            case KeyEvent.KEYCODE_BUTTON_START:
                openSettingsMenu(0);
                return true;
            case KeyEvent.KEYCODE_BUTTON_SELECT:
                model.setRows(model.rows() >= 5 ? 1 : model.rows() + 1);
                return true;
            default:
                return false;
        }
    }

    /** Left stick and hat: moves the selection and repeats while held. */
    public boolean handleMotion(MotionEvent e) {
        if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK
                || e.getActionMasked() != MotionEvent.ACTION_MOVE) {
            return false;
        }
        float x = e.getAxisValue(MotionEvent.AXIS_X);
        float y = e.getAxisValue(MotionEvent.AXIS_Y);
        float hx = e.getAxisValue(MotionEvent.AXIS_HAT_X);
        float hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
        if (Math.abs(hx) > 0.5f || Math.abs(hy) > 0.5f) {
            x = hx;
            y = hy;
        }
        int dir = DIR_NONE;
        if (Math.abs(x) > 0.55f || Math.abs(y) > 0.55f) {
            if (Math.abs(x) >= Math.abs(y)) dir = x < 0 ? DIR_LEFT : DIR_RIGHT;
            else dir = y < 0 ? DIR_UP : DIR_DOWN;
        }
        if (dir != stickDir) {
            stopStick();
            stickDir = dir;
            if (dir != DIR_NONE) {
                if (menu != null) {
                    if (dir == DIR_UP || dir == DIR_DOWN) {
                        int size = menu.labels.size();
                        menu.sel = (menu.sel + (dir == DIR_UP ? -1 : 1) + size) % size;
                        tick();
                        invalidate();
                    }
                    stickDir = DIR_NONE;
                } else {
                    moveSelection(dir);
                    postDelayed(stickRepeat, 320);
                }
            }
        }
        return true;
    }

    private void stopStick() {
        stickDir = DIR_NONE;
        removeCallbacks(stickRepeat);
    }

    private void moveSelection(int dir) {
        if (menu != null) return;
        int n = count();
        if (n == 0) return;
        int rows = model.rows();
        int s = model.selected();
        int next = s;
        switch (dir) {
            case DIR_LEFT:
                if (s - rows >= 0) next = s - rows;
                break;
            case DIR_RIGHT:
                if (s + rows < n) next = s + rows;
                else if ((s / rows) < (n - 1) / rows) next = n - 1; // shorter last column
                break;
            case DIR_UP:
                if (s % rows > 0) next = s - 1;
                break;
            case DIR_DOWN:
                if (s % rows < rows - 1 && s + 1 < n) next = s + 1;
                break;
            default:
                break;
        }
        if (next != s) {
            model.select(next);
            tick();
        }
    }

    private void page(int direction) {
        int n = count();
        if (n == 0) return;
        int rows = model.rows();
        int visibleCols = Math.max(1, (int) ((getWidth() - padX * 2) / cell));
        int next = model.selected() + direction * visibleCols * rows;
        next = Math.max(0, Math.min(n - 1, next));
        model.select(next);
        tick();
    }

    private void tick() {
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
    }

    // ---------------------------------------------------------------- actions and menus

    private void activate(int index) {
        List<? extends LauncherModel.Item> items = model.current();
        if (index < 0 || index >= items.size()) return;
        LauncherModel.Item it = items.get(index);
        if (it instanceof LauncherModel.FolderItem) {
            model.enterFolder((LauncherModel.FolderItem) it);
        } else {
            host.launch((LauncherModel.AppItem) it, false);
        }
    }

    private void openItemMenu(int index) {
        List<? extends LauncherModel.Item> items = model.current();
        if (index < 0 || index >= items.size()) return;
        final LauncherModel.Item it = items.get(index);
        OverlayMenu m = new OverlayMenu(it.label());
        if (it instanceof LauncherModel.FolderItem) {
            final LauncherModel.FolderItem f = (LauncherModel.FolderItem) it;
            m.add("Open", () -> model.enterFolder(f));
            m.add("Rename", () -> host.promptRename(f));
            m.add("Ungroup", () -> model.ungroup(f));
        } else {
            final LauncherModel.AppItem a = (LauncherModel.AppItem) it;
            final LauncherModel.FolderItem inFolder = model.openFolder();
            m.add("Open", () -> host.launch(a, false));
            if (host.hasOtherScreen()) m.add("Open on the other screen", () -> host.launch(a, true));
            if (inFolder != null) m.add("Take out of folder", () -> model.removeFromFolder(inFolder, a));
            m.add("Hide from menu", () -> model.hide(a));
            m.add("App info", () -> host.showAppInfo(a));
            m.add("Uninstall", () -> host.uninstall(a));
        }
        m.add("Cancel", () -> {
        });
        showMenu(m);
    }

    private void openSettingsMenu(int selectedRow) {
        Theme t = Theme.get(model.themeIndex());
        OverlayMenu m = new OverlayMenu("Settings");
        m.add("Rows of icons: " + model.rows(), () -> {
            model.setRows(model.rows() >= 5 ? 1 : model.rows() + 1);
            openSettingsMenu(0);
        });
        m.add("Color: " + t.name, () -> {
            model.setThemeIndex(model.themeIndex() + 1);
            openSettingsMenu(1);
        });
        m.add("Sort apps A to Z", model::sortAll);
        m.add("Show hidden apps (" + model.hiddenCount() + ")", model::unhideAll);
        m.add("Change home app", host::openHomeSettings);
        m.add("Android settings", host::openAndroidSettings);
        m.add("Close", () -> {
        });
        m.sel = Math.max(0, Math.min(m.labels.size() - 1, selectedRow));
        showMenu(m);
    }

    private void showMenu(OverlayMenu m) {
        menu = m;
        removeCallbacks(longPress);
        resetTouch();
        invalidate();
    }

    private void closeMenu() {
        menu = null;
        invalidate();
    }

    private void runMenu(int i) {
        if (menu == null || i < 0 || i >= menu.actions.size()) return;
        MenuAction a = menu.actions.get(i);
        menu = null; // close first; the action may open another menu
        tick();
        a.run();
        invalidate();
    }

    /** Lets the screen close a menu when the Home button is pressed. */
    public void dismissMenu() {
        if (menu != null) closeMenu();
        stopStick();
    }
}
