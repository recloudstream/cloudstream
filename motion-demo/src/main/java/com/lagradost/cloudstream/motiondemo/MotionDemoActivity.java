package com.lagradost.cloudstream.motiondemo;

import android.app.Activity;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.animation.TimeInterpolator;
import android.graphics.Path;

public final class MotionDemoActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(17, 17, 20));
        getWindow().setNavigationBarColor(Color.rgb(17, 17, 20));
        getWindow().getDecorView().setSystemUiVisibility(0);
        setContentView(new DemoSurface(this));
    }

    private static final class DemoSurface extends View {
        private static final int BG = Color.rgb(17, 17, 20);
        private static final int SURFACE = Color.rgb(29, 29, 34);
        private static final int SURFACE_2 = Color.rgb(39, 39, 45);
        private static final int OUTLINE = Color.rgb(75, 75, 84);
        private static final int TEXT = Color.rgb(244, 243, 248);
        private static final int MUTED = Color.rgb(165, 165, 175);
        private static final int ACCENT = Color.rgb(139, 102, 212);
        private static final String[] TABS = {"Home", "Search", "Library", "Settings"};
        private static final String[] FILTERS = {"Watching", "Plan to Watch", "Completed", "Favourite", "On Hold", "Dropped"};
        private static final String[] MODES = {"Strong Bounce", "Elastic Settle", "Gentle Bounce", "Smooth Slide", "Off"};
        private static final String[] MODE_KEYS = {"spring", "elastic", "soft", "smooth", "off"};

        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private float density;
        private float pagePosition;
        private float filterPosition;
        private int selectedMode;
        private boolean trackingNav;
        private boolean trackingFilter;
        private float downX, downY, startPage, startFilter;
        private float navTop;
        private float filterTop;
        private ValueAnimator animator;
        private ValueAnimator filterAnimator;

        DemoSurface(Context context) {
            super(context);
            density = getResources().getDisplayMetrics().density;
            String saved = context.getSharedPreferences("motion-demo", Context.MODE_PRIVATE).getString("mode", "smooth");
            for (int i = 0; i < MODE_KEYS.length; i++) if (MODE_KEYS[i].equals(saved)) selectedMode = i;
            pagePosition = 0f;
            setLayerType(View.LAYER_TYPE_HARDWARE, null);
        }

        private float d(float value) { return value * density; }
        private void fill(Canvas c, int color) { p.setColor(color); p.setStyle(Paint.Style.FILL); p.setShader(null); }
        private void rounded(Canvas c, float l, float t, float rr, float b, float rad, int color) {
            fill(c, color); c.drawRoundRect(l, t, rr, b, rad, rad, p);
        }
        private void outline(Canvas c, float l, float t, float rr, float b, float rad, int color, float stroke) {
            p.setColor(color); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(d(stroke)); p.setShader(null);
            c.drawRoundRect(l, t, rr, b, rad, rad, p); p.setStyle(Paint.Style.FILL);
        }
        private void text(Canvas c, String value, float x, float baseline, float size, int color, boolean bold) {
            p.setColor(color); p.setStyle(Paint.Style.FILL); p.setShader(null); p.setTextSize(d(size));
            p.setTypeface(bold ? android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
                    : android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL));
            c.drawText(value, x, baseline, p);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            fill(canvas, BG); canvas.drawRect(0, 0, w, h, p);
            navTop = h - d(78);
            canvas.save();
            canvas.clipRect(0, 0, w, navTop);
            for (int i = 0; i < TABS.length; i++) {
                float x = (i - pagePosition) * w;
                if (x > w || x + w < 0) continue;
                canvas.save(); canvas.translate(x, 0); drawPage(canvas, i, w, navTop); canvas.restore();
            }
            canvas.restore();
            drawNavigation(canvas, w, h);
        }

        private void drawPage(Canvas c, int page, float w, float contentBottom) {
            fill(c, BG); c.drawRect(0, 0, w, contentBottom, p);
            float side = d(22), right = w - side;
            text(c, "MOTION DEMO", side, d(34), 11, MUTED, true);
            text(c, TABS[page], side, d(72), 28, TEXT, true);
            switch (page) {
                case 0: drawHome(c, side, right, contentBottom); break;
                case 1: drawSearch(c, side, right, contentBottom); break;
                case 2: drawLibrary(c, side, right, contentBottom); break;
                case 3: drawSettings(c, side, right, contentBottom); break;
            }
        }

        private void drawSearchBar(Canvas c, float side, float right, float top, String hint) {
            rounded(c, side, top, right, top + d(48), d(24), SURFACE);
            outline(c, side, top, right, top + d(48), d(24), OUTLINE, 1);
            text(c, "⌕", side + d(14), top + d(31), 23, TEXT, false);
            text(c, hint, side + d(48), top + d(30), 14, MUTED, false);
        }

        private void drawHome(Canvas c, float side, float right, float bottom) {
            drawSearchBar(c, side, right, d(94), "Search movies and shows");
            text(c, "Featured", side, d(178), 19, TEXT, true);
            float top = d(194), cardBottom = Math.min(bottom - d(118), d(430));
            rounded(c, side, top, right, cardBottom, d(24), SURFACE_2);
            p.setShader(new android.graphics.LinearGradient(side, top, right, cardBottom,
                    new int[]{Color.rgb(68, 48, 91), Color.rgb(31, 35, 47), Color.rgb(27, 27, 31)},
                    null, android.graphics.Shader.TileMode.CLAMP));
            c.drawRoundRect(side, top, right, cardBottom, d(24), d(24), p); p.setShader(null);
            text(c, "FEATURED PICK", side + d(18), top + d(36), 11, Color.rgb(219, 201, 255), true);
            text(c, "A new story", side + d(18), top + d(82), 27, TEXT, true);
            text(c, "Your next movie night starts here.", side + d(18), top + d(108), 14, MUTED, false);
            rounded(c, side + d(18), cardBottom - d(60), side + d(132), cardBottom - d(16), d(24), ACCENT);
            text(c, "▶  Play", side + d(43), cardBottom - d(32), 14, TEXT, true);
            text(c, "Quick test", side, cardBottom + d(38), 18, TEXT, true);
            text(c, "Drag a tab below to scrub between screens.", side, cardBottom + d(63), 13, MUTED, false);
        }

        private void drawSearch(Canvas c, float side, float right, float bottom) {
            drawSearchBar(c, side, right, d(94), "Search titles");
            text(c, "Try a search", side, d(178), 19, TEXT, true);
            text(c, "This is a lightweight placeholder screen.", side, d(204), 13, MUTED, false);
            drawResult(c, side, d(232), right, "Northern Lights", "Movie  ·  2025");
            drawResult(c, side, d(328), right, "The Last Chapter", "Series  ·  2024");
        }

        private void drawResult(Canvas c, float side, float top, float right, String name, String meta) {
            rounded(c, side, top, right, top + d(80), d(18), SURFACE);
            rounded(c, side + d(10), top + d(10), side + d(54), top + d(70), d(10), ACCENT);
            text(c, "▶", side + d(24), top + d(47), 15, TEXT, true);
            text(c, name, side + d(68), top + d(34), 16, TEXT, true);
            text(c, meta, side + d(68), top + d(58), 12, MUTED, false);
        }

        private void drawLibrary(Canvas c, float side, float right, float bottom) {
            drawSearchBar(c, side, right, d(92), "Search your library");
            text(c, "Your library", side, d(176), 19, TEXT, true);
            text(c, "Filter by status", side, d(198), 12, MUTED, false);
            filterTop = d(212);
            float chipW = d(108), gap = d(8), chipH = d(36);
            float maxScroll = Math.max(0, d(FILTERS.length) * (chipW + gap) - (right - side));
            float scroll = Math.max(0, Math.min(maxScroll, (filterPosition) * (chipW + gap)));
            c.save(); c.clipRect(side, filterTop, right, filterTop + chipH);
            for (int i = 0; i < FILTERS.length; i++) {
                float x = side + i * (chipW + gap) - scroll;
                rounded(c, x, filterTop, x + chipW, filterTop + chipH, d(18), i == Math.round(filterPosition) ? ACCENT : SURFACE);
                outline(c, x, filterTop, x + chipW, filterTop + chipH, d(18), OUTLINE, 1);
                text(c, FILTERS[i], x + d(10), filterTop + d(23), 11, TEXT, i == Math.round(filterPosition));
            }
            c.restore();
            int index = Math.max(0, Math.min(FILTERS.length - 1, Math.round(filterPosition)));
            text(c, FILTERS[index], side, d(294), 18, TEXT, true);
            text(c, "0 titles", right - d(52), d(294), 11, MUTED, false);
            rounded(c, side, d(312), right, Math.min(bottom - d(96), d(440)), d(20), SURFACE);
            text(c, "No titles in this tab yet", side + d(20), d(364), 13, MUTED, false);
            text(c, "Swipe across these filters or drag the bottom tabs.", side, Math.min(bottom - d(84), d(470)), 12, MUTED, false);
        }

        private void drawSettings(Canvas c, float side, float right, float bottom) {
            text(c, "Try each motion style", side, d(102), 15, MUTED, false);
            text(c, "The setting controls release/settle only.", side, d(124), 12, MUTED, false);
            text(c, "While dragging, the screen follows your finger.", side, d(143), 12, MUTED, false);
            float rowTop = d(166), rowH = d(54), gap = d(8);
            for (int i = 0; i < MODES.length; i++) {
                float y = rowTop + i * (rowH + gap);
                rounded(c, side, y, right, y + rowH, d(18), i == selectedMode ? Color.rgb(48, 40, 63) : SURFACE);
                outline(c, side, y, right, y + rowH, d(18), i == selectedMode ? ACCENT : OUTLINE, i == selectedMode ? 1.5f : 1f);
                text(c, MODES[i], side + d(16), y + d(33), 15, TEXT, i == selectedMode);
                if (i == selectedMode) text(c, "✓", right - d(34), y + d(33), 17, Color.rgb(205, 180, 255), true);
            }
            text(c, "Long-press a bottom tab, then drag left or right.", side, rowTop + 5 * (rowH + gap) + d(12), 12, MUTED, false);
        }

        private void drawNavigation(Canvas c, float w, float h) {
            float margin = d(12), barTop = navTop + d(8), barBottom = h - d(8);
            rounded(c, margin, barTop, w - margin, barBottom, (barBottom - barTop) / 2f, SURFACE_2);
            outline(c, margin, barTop, w - margin, barBottom, (barBottom - barTop) / 2f, OUTLINE, 1);
            float cell = (w - margin * 2) / 4f, innerTop = barTop + d(5), innerBottom = barBottom - d(5);
            float centerX = margin + (pagePosition + .5f) * cell;
            rounded(c, centerX - cell * .43f, innerTop, centerX + cell * .43f, innerBottom,
                    (innerBottom - innerTop) / 2f, ACCENT);
            String[] symbols = {"⌂", "⌕", "▣", "⚙"};
            for (int i = 0; i < 4; i++) {
                float cx = margin + (i + .5f) * cell;
                text(c, symbols[i], cx - d(9), barTop + d(34), 20, TEXT, false);
                text(c, TABS[i], cx - d(20), barTop + d(52), 9, TEXT, false);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            float x = e.getX(), y = e.getY();
            float w = getWidth(), h = getHeight();
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = x; downY = y; startPage = pagePosition; startFilter = filterPosition;
                    trackingNav = y >= navTop;
                    trackingFilter = !trackingNav && pagePosition > 1.6f && pagePosition < 2.4f && y >= d(185) && y <= d(300);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (trackingNav) {
                        float cell = (w - d(24)) / 4f;
                        pagePosition = clamp(startPage + (x - downX) / cell, 0f, 3f);
                        invalidate();
                    } else if (trackingFilter) {
                        float chipStep = d(116);
                        filterPosition = clamp(startFilter - (x - downX) / chipStep, 0f, FILTERS.length - 1f);
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (trackingNav) {
                        if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) animatePageTo(Math.round(startPage));
                        else {
                            float delta = x - downX;
                            int target;
                            if (Math.abs(delta) < d(10)) {
                                float cell = (w - d(24)) / 4f;
                                target = Math.min(3, Math.max(0, (int)((x - d(12)) / cell)));
                            } else target = Math.round(pagePosition);
                            animatePageTo(target);
                        }
                    } else if (trackingFilter) {
                        if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) animateFilterTo(Math.round(startFilter));
                        else animateFilterTo(Math.round(filterPosition));
                    } else if (e.getActionMasked() == MotionEvent.ACTION_UP && pagePosition > 2.6f) {
                        float rowTop = d(166), rowStep = d(62);
                        int row = (int)((y - rowTop) / rowStep);
                        if (row >= 0 && row < MODES.length && y < rowTop + MODES.length * rowStep) {
                            selectedMode = row;
                            getContext().getSharedPreferences("motion-demo", Context.MODE_PRIVATE).edit().putString("mode", MODE_KEYS[row]).apply();
                            invalidate();
                        }
                    }
                    trackingNav = false; trackingFilter = false;
                    return true;
            }
            return true;
        }

        private void animatePageTo(int target) {
            target = Math.max(0, Math.min(3, target));
            if (animator != null) animator.cancel();
            if (selectedMode == 4 || Math.abs(target - pagePosition) < .001f) {
                pagePosition = target; invalidate(); return;
            }
            float from = pagePosition;
            animator = ValueAnimator.ofFloat(from, target);
            animator.setDuration(modeDuration());
            animator.setInterpolator(modeInterpolator());
            animator.addUpdateListener(a -> { pagePosition = (float)a.getAnimatedValue(); invalidate(); });
            animator.start();
        }

        private void animateFilterTo(int target) {
            target = Math.max(0, Math.min(FILTERS.length - 1, target));
            if (filterAnimator != null) filterAnimator.cancel();
            if (selectedMode == 4 || Math.abs(target - filterPosition) < .001f) {
                filterPosition = target; invalidate(); return;
            }
            filterAnimator = ValueAnimator.ofFloat(filterPosition, target);
            filterAnimator.setDuration(modeDuration());
            filterAnimator.setInterpolator(modeInterpolator());
            filterAnimator.addUpdateListener(a -> { filterPosition = (float)a.getAnimatedValue(); invalidate(); });
            filterAnimator.start();
        }

        private long modeDuration() {
            switch (selectedMode) { case 0: return 420; case 1: return 500; case 2: return 380; default: return 300; }
        }
        private TimeInterpolator modeInterpolator() {
            switch (selectedMode) {
                case 0: return new OvershootInterpolator(1.2f);
                case 1:
                    if (android.os.Build.VERSION.SDK_INT >= 21) {
                        Path path = new Path(); path.moveTo(0f,0f); path.cubicTo(.12f,0f,.20f,1.13f,.43f,1.13f);
                        path.cubicTo(.56f,1.13f,.58f,.98f,.72f,.98f); path.cubicTo(.83f,.98f,.88f,1f,1f,1f);
                        return new PathInterpolator(path);
                    }
                    return new OvershootInterpolator(1.4f);
                case 2: return new OvershootInterpolator(.45f);
                default: return new DecelerateInterpolator();
            }
        }
        private float clamp(float v, float min, float max) { return Math.max(min, Math.min(max, v)); }
    }
}
