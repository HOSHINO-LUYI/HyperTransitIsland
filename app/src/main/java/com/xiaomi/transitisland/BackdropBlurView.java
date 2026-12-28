package com.xiaomi.transitisland;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;

/**
 * v1.6.8：真实"背景模糊"（backdrop blur）视图 —— 方案一「整层模糊一次、多处复用」的落地。
 *
 * 结构：
 *  - 本视图（FrameLayout）：先画半透明染色，再画子视图，最后画细描边；整体按圆角裁剪；
 *  - 子视图 MirrorView：对"背后内容源"（页面的 ScrollView）按当前屏幕位置重绘，
 *    并对本视图施加 RenderEffect 高斯模糊（API 31+）——内容滚动时实时被模糊；
 *  - 模糊内容以约 30% 透明度叠在染色之上，观感即"磨砂玻璃后面透出模糊的内容"。
 *
 * 模糊只作用于本视图覆盖的矩形，由 GPU 完成，无需维护位图缓存。
 * API < 31 自动降级为纯半透明玻璃底（与旧版 bg_nav_glass 观感一致）。
 */
public class BackdropBlurView extends FrameLayout {

    /** 模糊内容叠加强度（约 30%） */
    private static final int CONTENT_ALPHA = 77;

    private View source;
    private float radiusPx = 22f;
    private float cornerPx = 23f;
    private float strokeWidthPx = 1f;
    private int tintColor = 0xB3FFFFFF;
    private int strokeColor = 0xB3FFFFFF;

    private final MirrorView mirror;
    private final Paint tintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bounds = new RectF();
    private View hookedSource;

    public BackdropBlurView(Context c) {
        this(c, null);
    }

    public BackdropBlurView(Context c, android.util.AttributeSet attrs) {
        this(c, attrs, 0);
    }

    public BackdropBlurView(Context c, android.util.AttributeSet attrs, int defStyleAttr) {
        super(c, attrs, defStyleAttr);
        setWillNotDraw(false);
        setClickable(false);
        setFocusable(false);
        tintPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        setClipToOutline(true);
        setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), cornerPx);
            }
        });
        mirror = new MirrorView(c);
        addView(mirror, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    /** 绑定背后内容源与外观参数；可重复调用（切换开关时） */
    public void setup(View src, float radius, float corner, int tint, int stroke, float strokeW) {
        this.source = src;
        this.radiusPx = radius;
        this.cornerPx = corner;
        this.tintColor = tint;
        this.strokeColor = stroke;
        this.strokeWidthPx = strokeW;
        applyEffect();
        hookScroll();
        invalidate();
    }

    private void applyEffect() {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                mirror.setRenderEffect(
                        RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP));
                mirror.setVisibility(VISIBLE);
                return;
            } catch (Throwable t) {
                AppLog.e("BackdropBlurView.applyEffect: " + t);
            }
        }
        // 低版本：不做内容模糊，退化为纯半透明玻璃底
        mirror.setVisibility(GONE);
    }

    /** 背后内容滚动时同步重绘，保证模糊内容与滚动位置一致 */
    private void hookScroll() {
        if (source == null || source == hookedSource) return;
        hookedSource = source;
        try {
            source.setOnScrollChangeListener(
                    (v, scrollX, scrollY, oldScrollX, oldScrollY) -> invalidate());
        } catch (Throwable t) {
            AppLog.e("BackdropBlurView.hookScroll: " + t);
        }
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            super.dispatchDraw(canvas);
            return;
        }
        bounds.set(0, 0, w, h);
        // 1) 半透明染色（不参与模糊，保持边缘清晰）
        tintPaint.setColor(tintColor);
        canvas.drawRoundRect(bounds, cornerPx, cornerPx, tintPaint);
        // 2) 模糊后的背后内容
        super.dispatchDraw(canvas);
        // 3) 细描边
        strokePaint.setColor(strokeColor);
        strokePaint.setStrokeWidth(strokeWidthPx);
        float inset = strokeWidthPx / 2f;
        canvas.drawRoundRect(bounds.left + inset, bounds.top + inset,
                bounds.right - inset, bounds.bottom - inset,
                cornerPx, cornerPx, strokePaint);
    }

    /** 把背后内容源重绘到自身区域，由父级设置的 RenderEffect 统一模糊 */
    private class MirrorView extends View {

        private final int[] myLoc = new int[2];
        private final int[] srcLoc = new int[2];

        MirrorView(Context c) {
            super(c);
            setClickable(false);
            setFocusable(false);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (source == null || source.getVisibility() != VISIBLE
                    || !source.isAttachedToWindow()) {
                return;
            }
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            try {
                int save = canvas.saveLayerAlpha(0, 0, w, h, CONTENT_ALPHA);
                getLocationInWindow(myLoc);
                source.getLocationInWindow(srcLoc);
                canvas.translate(srcLoc[0] - myLoc[0], srcLoc[1] - myLoc[1]);
                source.draw(canvas);
                canvas.restoreToCount(save);
            } catch (Throwable t) {
                AppLog.e("BackdropBlurView.MirrorView.onDraw: " + t);
            }
        }
    }
}
