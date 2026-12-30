package com.controle;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

/** Transforma até duas mãos em cursores e dedos na tela. */
public class TouchService extends AccessibilityService {
    static TouchService instance;

    private static final int IDLE = 0, PRESSED = 1, TOUCHING = 2, BLOCKED = 3;
    private static final long HOLD_MS = 2000, LOST_MS = 600;
    // o dedo virtual encosta antes do círculo fechar, para o app já reconhecer que é "segurar"
    private static final long PRESS_MS = 1100, RELEASE_MS = 80;

    /** Tudo que pertence a uma mão. */
    private static class Finger {
        final OneEuro smoothX = new OneEuro(), smoothY = new OneEuro();
        final float[] drawn = new float[42];
        float x, y, startX, startY, endX, endY, lastPx, lastPy;
        long pressedAt, seenAt, openSince;
        int mode = IDLE;
        boolean active, pinch, holding;
        boolean want, tapOnce; // want: o dedo virtual deve estar encostado
        GestureDescription.StrokeDescription stroke;
    }

    private final Finger[] fingers = {new Finger(), new Finger()};
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final Runnable pumpTask = this::pump;
    private final DisplayMetrics screen = new DisplayMetrics();
    private HandView view;
    private boolean sending;

    @Override protected void onServiceConnected() { instance = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        hide();
        instance = null;
        super.onDestroy();
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    private void show() {
        if (view != null) return;
        view = new HandView(this);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        if (Build.VERSION.SDK_INT >= 28) {
            p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        getSystemService(WindowManager.class).addView(view, p);
    }

    void hide() {
        for (Finger f : fingers) release(f);
        pump();
        if (view != null) getSystemService(WindowManager.class).removeView(view);
        view = null;
    }

    private void release(Finger f) {
        f.active = false;
        f.pinch = false;
        f.want = false;
        f.mode = IDLE;
        f.smoothX.reset();
        f.smoothY.reset();
    }

    /** Chamado a cada quadro da câmera com zero, uma ou duas mãos. */
    void onHands(float[][] hands, float aspect) {
        show();
        long now = SystemClock.uptimeMillis();
        getSystemService(WindowManager.class).getDefaultDisplay().getRealMetrics(screen);

        float[][] mine = match(hands, aspect);
        for (int n = 0; n < 2; n++) {
            Finger f = fingers[n];
            if (mine[n] != null) {
                update(n, f, mine[n], aspect, now);
            } else if (f.active && now - f.seenAt > LOST_MS) {
                release(f); // o dedo levanta sozinho se a mão sumir
                view.show(n, null, 0, 0, false, 0);
            }
        }
        pump();
    }

    /** Cada mão detectada fica com o dedo que estava mais perto, para as duas não trocarem. */
    private float[][] match(float[][] hands, float aspect) {
        float[][] out = new float[2][];
        if (hands.length == 0) return out;
        float[] a = hands[0];
        float[] b = hands.length > 1 ? hands[1] : null;
        // às vezes a mesma mão é vista duas vezes
        if (b != null && Math.hypot((a[10] - b[10]) * aspect, a[11] - b[11]) < 0.07) b = null;
        float straight = cost(fingers[0], a) + cost(fingers[1], b);
        float crossed = cost(fingers[1], a) + cost(fingers[0], b);
        int first = straight <= crossed ? 0 : 1;
        out[first] = a;
        out[1 - first] = b;
        return out;
    }

    private static float cost(Finger f, float[] hand) {
        if (hand == null) return 0;
        if (!f.active) return 0.5f;
        return (float) Math.hypot(hand[10] - f.lastPx, hand[11] - f.lastPy);
    }

    private void update(int n, Finger f, float[] points, float aspect, long now) {
        f.active = true;
        f.seenAt = now;
        f.lastPx = points[10];
        f.lastPy = points[11];
        float w = screen.widthPixels, h = screen.heightPixels;

        // o cursor segue o nó do indicador, que quase não mexe na hora da pinça
        f.x = f.smoothX.filter(reach(points[10]) * (w - 3) + 1, now);
        f.y = f.smoothY.filter(reach(points[11]) * (h - 3) + 1, now);

        float palm = dist(points, 0, 9, aspect);
        float ratio = dist(points, 4, 8, aspect) / Math.max(palm, 0.001f);
        boolean was = f.pinch;
        boolean closed = was ? ratio < 0.43f : ratio < 0.3f;
        if (closed) {
            f.pinch = true;
            f.openSince = 0;
        } else if (f.mode == TOUCHING && was) {
            // arrastando: um quadro borrado não solta, só a mão aberta de verdade
            if (f.openSince == 0) f.openSince = now;
            f.pinch = now - f.openSince < RELEASE_MS;
        } else {
            f.pinch = false;
        }

        if (f.pinch && !was && f.mode == IDLE && f.stroke == null) {
            f.mode = PRESSED;
            f.startX = f.x;
            f.startY = f.y;
            f.pressedAt = now;
        }
        if (f.mode == PRESSED) {
            boolean moved = Math.hypot(f.x - f.startX, f.y - f.startY) > dp(36);
            if (!f.pinch) { // clique
                f.startX = Math.round(f.startX);
                f.startY = Math.round(f.startY);
                f.holding = false;
                f.want = f.tapOnce = true;
                f.mode = IDLE;
            } else if (moved || now - f.pressedAt >= PRESS_MS) {
                f.holding = now - f.pressedAt >= PRESS_MS;
                f.startX = Math.round(f.startX);
                f.startY = Math.round(f.startY);
                f.want = true;
                f.tapOnce = false;
                f.mode = TOUCHING;
            }
        }
        if (f.mode == TOUCHING && !f.pinch) {
            f.want = false;
            f.mode = IDLE;
        }
        if (f.mode == BLOCKED && !f.pinch) f.mode = IDLE;

        // esqueleto grande o bastante para ver, preso ao cursor
        float scale = Math.min(w, h) * 0.9f;
        for (int i = 0; i < 21; i++) {
            f.drawn[i * 2] = f.x + (points[i * 2] - points[10]) * aspect * scale;
            f.drawn[i * 2 + 1] = f.y + (points[i * 2 + 1] - points[11]) * scale;
        }
        boolean counting = f.mode == PRESSED
                || (f.mode == TOUCHING && f.holding && now - f.pressedAt < HOLD_MS);
        // o amarelo apaga na hora em que os dedos abrem
        view.show(n, f.drawn, f.x, f.y, closed, counting ? (now - f.pressedAt) / (float) HOLD_MS : 0);
    }

    // não precisa levar a mão até a borda da câmera para alcançar a borda da tela
    private static float reach(float v) { return Math.max(0, Math.min(1, (v - 0.2f) / 0.6f)); }

    private static float dist(float[] p, int a, int b, float aspect) {
        return (float) Math.hypot((p[a * 2] - p[b * 2]) * aspect, p[a * 2 + 1] - p[b * 2 + 1]);
    }

    private float limit(float step) { return Math.max(-dp(70), Math.min(dp(70), step)); }

    /**
     * Manda o próximo pedacinho de movimento. Os dois dedos vão sempre no mesmo gesto,
     * porque um gesto novo que deixa um dedo de fora cancela o toque dele.
     */
    private void pump() {
        timer.removeCallbacks(pumpTask);
        if (sending) return;
        GestureDescription.Builder gesture = new GestureDescription.Builder();
        boolean any = false, changed = false;
        GestureDescription.StrokeDescription[] next = new GestureDescription.StrokeDescription[2];
        float[] nextX = new float[2], nextY = new float[2];
        for (int n = 0; n < 2; n++) {
            Finger f = fingers[n];
            Path path = new Path();
            if (f.stroke == null) {
                if (!f.want) continue;
                f.endX = f.startX;
                f.endY = f.startY;
                path.moveTo(f.endX, f.endY);
                // começa 1ms depois: assim dá para encostar um dedo com o outro já na tela
                next[n] = new GestureDescription.StrokeDescription(path, 1, 39, true);
                nextX[n] = f.endX;
                nextY[n] = f.endY;
                changed = true;
            } else {
                float toX = f.endX, toY = f.endY;
                boolean locked = f.holding && SystemClock.uptimeMillis() - f.pressedAt < HOLD_MS;
                if (f.mode == TOUCHING && !locked) {
                    toX = Math.round(f.endX + limit(f.x - f.endX));
                    toY = Math.round(f.endY + limit(f.y - f.endY));
                }
                path.moveTo(f.endX, f.endY);
                path.lineTo(toX, toY);
                next[n] = f.stroke.continueStroke(path, 0, 40, f.want);
                if (!f.want || toX != f.endX || toY != f.endY) changed = true;
                nextX[n] = toX;
                nextY[n] = toY;
            }
            gesture.addStroke(next[n]);
            any = true;
        }
        if (!any) return;
        if (!changed) {
            // Um gesto em que nada muda é cancelado pelo Android: espera com o dedo encostado.
            timer.postDelayed(pumpTask, 16);
            return;
        }
        for (int n = 0; n < 2; n++) {
            Finger f = fingers[n];
            if (next[n] == null) continue;
            if (f.stroke == null && f.tapOnce) f.want = f.tapOnce = false; // o clique levanta no próximo
            f.stroke = next[n];
            f.endX = nextX[n];
            f.endY = nextY[n];
        }
        sending = dispatchGesture(gesture.build(), new GestureResultCallback() {
            @Override public void onCompleted(GestureDescription g) {
                sending = false;
                for (Finger f : fingers) {
                    if (f.stroke != null && !f.stroke.willContinue()) f.stroke = null;
                }
                pump();
            }
            @Override public void onCancelled(GestureDescription g) {
                sending = false;
                cancelled();
            }
        }, null);
        if (!sending) cancelled();
    }

    private void cancelled() {
        for (Finger f : fingers) {
            f.stroke = null;
            f.want = f.tapOnce = false;
            f.mode = f.pinch ? BLOCKED : IDLE; // só começa outro toque depois de abrir a mão
        }
    }
}
