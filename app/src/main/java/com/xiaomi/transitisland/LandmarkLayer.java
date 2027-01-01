package com.xiaomi.transitisland;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.View;

/**
 * v1.7.16：应用内行程卡片的「地标建筑动画层」。
 *
 * <p>大岛 / 通知大卡 / 桌面小组件由系统进程用 RemoteViews 绘制，无法播放
 * {@link android.graphics.drawable.AnimatedImageDrawable}，所以这三处仍用动画末帧的
 * 9-patch 静态背景；只有应用内主页行程卡片（本控件）能真正播放建筑生长动画。</p>
 *
 * <p>要点：
 * <ul>
 *   <li>本控件不参与测量（默认 0 高度，父容器 FrameLayout 会按最终尺寸二次测量），
 *       因此绝不会因为图片固有尺寸把卡片撑高；</li>
 *   <li>按 centerCrop 绘制，卡片任意宽高比下建筑都不拉伸；</li>
 *   <li>按圆角裁剪，替代静态 9-patch 的圆角。</li>
 * </ul>
 */
public class LandmarkLayer extends View {

    private Drawable drawable;

    public LandmarkLayer(Context context) {
        super(context);
    }

    public LandmarkLayer(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public LandmarkLayer(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    public void setLandmarkDrawable(Drawable d) {
        if (drawable != null) {
            drawable.setCallback(null);
        }
        drawable = d;
        if (d != null) {
            d.setCallback(this);
        }
        invalidate();
    }

    public void startAnim() {
        if (drawable instanceof Animatable) {
            ((Animatable) drawable).start();
        }
    }

    public void stopAnim() {
        if (drawable instanceof Animatable) {
            ((Animatable) drawable).stop();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        Drawable d = drawable;
        if (d == null) return;
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        int dw = d.getIntrinsicWidth();
        int dh = d.getIntrinsicHeight();
        if (dw <= 0 || dh <= 0) return;

        // v1.7.17：只等比缩小、绝不放大（放大等于超分，地标会糊），居中绘制在角标区域内
        float scale = Math.min(w / (float) dw, h / (float) dh);
        if (scale > 1f) scale = 1f;
        int bw = Math.round(dw * scale);
        int bh = Math.round(dh * scale);

        d.setBounds((w - bw) / 2, (h - bh) / 2, (w + bw) / 2, (h + bh) / 2);
        d.draw(canvas);
    }

    @Override
    protected boolean verifyDrawable(Drawable who) {
        return who == drawable || super.verifyDrawable(who);
    }

    @Override
    public void invalidateDrawable(Drawable who) {
        if (who == drawable) {
            invalidate();
        } else {
            super.invalidateDrawable(who);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopAnim();
        super.onDetachedFromWindow();
    }
}
