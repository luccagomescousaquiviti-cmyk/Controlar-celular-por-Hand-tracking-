package com.controle;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Desenha o esqueleto laranja e o cursor, deslizando suave entre os quadros da câmera. */
class HandView extends View {
    private static final int[][] BONES = {{0, 1, 2, 3, 4}, {0, 5, 6, 7, 8}, {5, 9, 10, 11, 12},
            {9, 13, 14, 15, 16}, {13, 17, 18, 19, 20}, {0, 17}};
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float[] now = new float[42], target = new float[42];
    private final int[] origin = new int[2];
    private float cx, cy, tx, ty, held;
    private boolean visible, pinch;

    HandView(Context c) {
        super(c);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    void show(float[] points, float x, float y, boolean pinching, float holding) {
        if (points != null) {
            System.arraycopy(points, 0, target, 0, 42);
            if (!visible) {
                System.arraycopy(points, 0, now, 0, 42);
                cx = x;
                cy = y;
            }
        }
        visible = points != null;
        tx = x;
        ty = y;
        pinch = pinching;
        held = holding;
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        if (!visible) return;
        float d = getResources().getDisplayMetrics().density;
        float far = Math.abs(tx - cx) + Math.abs(ty - cy);
        for (int i = 0; i < 42; i++) {
            float diff = target[i] - now[i];
            now[i] += diff * 0.5f;
            far = Math.max(far, Math.abs(diff));
        }
        cx += (tx - cx) * 0.5f;
        cy += (ty - cy) * 0.5f;
        getLocationOnScreen(origin);
        c.translate(-origin[0], -origin[1]);

        // contorno preto por baixo, laranja por cima: aparece em fundo claro e escuro
        for (int pass = 0; pass < 2; pass++) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(pass == 0 ? 0xDD000000 : pinch ? 0xFFFFE14D : 0xFFFF7A00);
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
        c.drawCircle(cx, cy, d * 14, paint);
        paint.setColor(pinch ? 0xFFFFE14D : 0xFFFF7A00);
        c.drawCircle(cx, cy, d * 11, paint);
        paint.setColor(0xFFFFFFFF);
        c.drawCircle(cx, cy, d * 3, paint);
        if (held > 0.15f) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(d * 5);
            c.drawArc(cx - d * 24, cy - d * 24, cx + d * 24, cy + d * 24,
                    -90, 360 * Math.min(held, 1), false, paint);
        }
        if (far > 1) postInvalidateOnAnimation();
    }
}
