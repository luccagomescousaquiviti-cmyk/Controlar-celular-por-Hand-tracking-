package com.controle;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Desenha os esqueletos laranja e os cursores, deslizando suave entre os quadros da câmera. */
class HandView extends View {
    private static final int[][] BONES = {{0, 1, 2, 3, 4}, {0, 5, 6, 7, 8}, {5, 9, 10, 11, 12},
            {9, 13, 14, 15, 16}, {13, 17, 18, 19, 20}, {0, 17}};

    private static class Shape {
        final float[] now = new float[42], target = new float[42];
        float cx, cy, tx, ty, held;
        boolean visible, pinch;
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Shape[] shapes = {new Shape(), new Shape()};
    private final int[] origin = new int[2];

    HandView(Context c) {
        super(c);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    void show(int n, float[] points, float x, float y, boolean pinching, float holding) {
        Shape s = shapes[n];
        if (points != null) {
            System.arraycopy(points, 0, s.target, 0, 42);
            if (!s.visible) {
                System.arraycopy(points, 0, s.now, 0, 42);
                s.cx = x;
                s.cy = y;
            }
        }
        s.visible = points != null;
        s.tx = x;
        s.ty = y;
        s.pinch = pinching;
        s.held = holding;
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        getLocationOnScreen(origin);
        c.translate(-origin[0], -origin[1]);
        boolean moving = false;
        for (Shape s : shapes) {
            if (s.visible) moving |= draw(c, s);
        }
        if (moving) postInvalidateOnAnimation();
    }

    private boolean draw(Canvas c, Shape s) {
        float d = getResources().getDisplayMetrics().density;
        float far = Math.abs(s.tx - s.cx) + Math.abs(s.ty - s.cy);
        float[] now = s.now;
        for (int i = 0; i < 42; i++) {
            float diff = s.target[i] - now[i];
            now[i] += diff * 0.5f;
            far = Math.max(far, Math.abs(diff));
        }
        s.cx += (s.tx - s.cx) * 0.5f;
        s.cy += (s.ty - s.cy) * 0.5f;

        // contorno preto por baixo, laranja por cima: aparece em fundo claro e escuro
        for (int pass = 0; pass < 2; pass++) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(pass == 0 ? 0xDD000000 : s.pinch ? 0xFFFFE14D : 0xFFFF7A00);
            paint.setStrokeWidth(d * (pass == 0 ? 9 : 5));
            for (int[] f : BONES) {
                for (int i = 1; i < f.length; i++) {
                    c.drawLine(now[f[i - 1] * 2], now[f[i - 1] * 2 + 1], now[f[i] * 2], now[f[i] * 2 + 1], paint);
                }
            }
            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < 21; i++) {
                c.drawCircle(now[i * 2], now[i * 2 + 1], d * (pass == 0 ? 7 : 5), paint);
            }
        }
        // o alvo: é aqui que o toque acontece
        paint.setColor(0xFF000000);
        c.drawCircle(s.cx, s.cy, d * 14, paint);
        paint.setColor(s.pinch ? 0xFFFFE14D : 0xFFFF7A00);
        c.drawCircle(s.cx, s.cy, d * 11, paint);
        paint.setColor(0xFFFFFFFF);
        c.drawCircle(s.cx, s.cy, d * 3, paint);
        if (s.held > 0.15f) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(d * 5);
            c.drawArc(s.cx - d * 24, s.cy - d * 24, s.cx + d * 24, s.cy + d * 24,
                    -90, 360 * Math.min(s.held, 1), false, paint);
        }
        return far > 1;
    }
}
