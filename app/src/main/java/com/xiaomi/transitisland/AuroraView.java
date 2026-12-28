package com.xiaomi.transitisland;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * v1.6.8：氛围光斑层。
 *
 * 旧版是静态渐变 + RenderEffect 模糊，卡片背后没有可感知的内容变化，"玻璃"看起来只是半透明白底。
 * 本视图改为 4 个柔和径向光斑缓慢漂移（周期 18s，位移幅度约屏宽 6%），毛玻璃卡片与
 * 底部导航栏透出的是持续变化的光斑，玻璃质感更明显；光斑本身已是柔和径向渐变，无需再叠加模糊。
 *
 * 随毛玻璃开关显示/隐藏；窗口不可见（退到后台）时自动停动画，不额外耗电。
 */
public class AuroraView extends View {

    /** 光斑颜色（ARGB，含透明度）与基准位置：x、y 为相对比例，r 为相对屏宽的半径 */
    private static final int[] BLOB_COLORS = {
            0x664C8DFF, 0x4DFF8A65, 0x4D7C4DFF, 0x3322C55E
    };
    private static final float[][] BLOB_BASE = {
            {0.16f, 0.10f, 0.62f},
            {0.90f, 0.34f, 0.56f},
            {0.26f, 0.84f, 0.66f},
            {0.76f, 0.74f, 0.50f}
    };

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ValueAnimator animator;
    private float phase;

    public AuroraView(Context c) {
        super(c);
        setClickable(false);
        setFocusable(false);
    }

    /** 开始漂移动画（幂等） */
    public void start() {
        if (animator != null) return;
        try {
            animator = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2));
            animator.setDuration(18000L);
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.setInterpolator(new LinearInterpolator());
            animator.addUpdateListener(a -> {
                phase = (Float) a.getAnimatedValue();
                invalidate();
            });
            animator.start();
        } catch (Throwable t) {
            AppLog.e("AuroraView.start: " + t);
            animator = null;
        }
    }

    /** 停止漂移动画 */
    public void stop() {
        if (animator == null) return;
        try {
            animator.cancel();
        } catch (Throwable ignored) {
        }
        animator = null;
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) {
            if (getVisibility() == VISIBLE) start();
        } else {
            stop();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        for (int i = 0; i < BLOB_BASE.length; i++) {
            float[] b = BLOB_BASE[i];
            float cx = (b[0] + 0.06f * (float) Math.sin(phase + i * 1.7f)) * w;
            float cy = (b[1] + 0.05f * (float) Math.cos(phase * 0.8f + i * 2.3f)) * h;
            float r = b[2] * w;
            int color = BLOB_COLORS[i];
            paint.setShader(new RadialGradient(cx, cy, r, color, color & 0x00FFFFFF,
                    Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, r, paint);
        }
    }
}
