package com.lowcode.mobilehub.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/**
 * 扫码取景层：挖空中央方形区域 + 四角描边 + 上下扫描线。
 */
public class ScanOverlayView extends View {

    private final Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cornerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path maskPath = new Path();
    private final RectF hole = new RectF();
    private float sweep = 0f;
    private boolean running;

    public ScanOverlayView(Context context) {
        this(context, null);
    }

    public ScanOverlayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        maskPaint.setColor(Color.parseColor("#A6000000"));
        maskPaint.setStyle(Paint.Style.FILL);

        cornerPaint.setColor(Color.WHITE);
        cornerPaint.setStyle(Paint.Style.STROKE);
        cornerPaint.setStrokeWidth(dp(3f));
        cornerPaint.setStrokeCap(Paint.Cap.ROUND);

        linePaint.setColor(Color.parseColor("#4DC3FF"));
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(dp(2f));
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    public RectF getHoleRect() {
        return hole;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float side = Math.min(w, h) * 0.68f;
        float left = (w - side) / 2f;
        float top = (h - side) / 2f - dp(28f);
        hole.set(left, top, left + side, top + side);
        rebuildMask(w, h);
    }

    private void rebuildMask(int w, int h) {
        maskPath.reset();
        maskPath.setFillType(Path.FillType.EVEN_ODD);
        maskPath.addRect(0, 0, w, h, Path.Direction.CW);
        maskPath.addRoundRect(hole, dp(16f), dp(16f), Path.Direction.CW);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawPath(maskPath, maskPaint);

        float len = hole.width() * 0.18f;
        float r = dp(18f);
        // 左上
        canvas.drawLine(hole.left, hole.top + r, hole.left, hole.top + len, cornerPaint);
        canvas.drawLine(hole.left + r, hole.top, hole.left + len, hole.top, cornerPaint);
        // 右上
        canvas.drawLine(hole.right, hole.top + r, hole.right, hole.top + len, cornerPaint);
        canvas.drawLine(hole.right - r, hole.top, hole.right - len, hole.top, cornerPaint);
        // 左下
        canvas.drawLine(hole.left, hole.bottom - r, hole.left, hole.bottom - len, cornerPaint);
        canvas.drawLine(hole.left + r, hole.bottom, hole.left + len, hole.bottom, cornerPaint);
        // 右下
        canvas.drawLine(hole.right, hole.bottom - r, hole.right, hole.bottom - len, cornerPaint);
        canvas.drawLine(hole.right - r, hole.bottom, hole.right - len, hole.bottom, cornerPaint);

        if (running) {
            float y = hole.top + hole.height() * sweep;
            canvas.drawLine(hole.left + dp(6f), y, hole.right - dp(6f), y, linePaint);
        }
    }

    public void start() {
        running = true;
        postInvalidateOnAnimation();
    }

    public void stop() {
        running = false;
    }

    @Override
    public void postInvalidateOnAnimation() {
        super.postInvalidateOnAnimation();
        if (running) {
            sweep += 0.012f;
            if (sweep > 1f) {
                sweep = 0f;
            }
            postInvalidateDelayed(16);
        }
    }
}