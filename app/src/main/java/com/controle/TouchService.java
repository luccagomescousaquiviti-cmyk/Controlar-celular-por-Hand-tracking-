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

/** Transforma a mão em cursor e toques. */
public class TouchService extends AccessibilityService {
    static TouchService instance;

    private static final int IDLE = 0, PRESSED = 1, TOUCHING = 2, BLOCKED = 3;
    private static final long HOLD_MS = 2000, LOST_MS = 600;
    // o dedo virtual encosta antes do círculo fechar, para o app já reconhecer que é "segurar"
    private static final long PRESS_MS = 1100, RELEASE_MS = 200;

    private HandView view;
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final DisplayMetrics screen = new DisplayMetrics();
    private final OneEuro smoothX = new OneEuro(), smoothY = new OneEuro();
    private final float[] drawn = new float[42];
    private float x, y, startX, startY, endX, endY;
    private long pressedAt, seenAt;
    private int mode = IDLE;
    private boolean pinch, sending, holding;
    private long openSince;
    private GestureDescription.StrokeDescription stroke;

    @Override protected void onServiceConnected() { instance = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }

    @Override public void onDestroy() {
        timer.removeCallbacksAndMessages(null);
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
        if (mode == TOUCHING) pinch = false;
        mode = IDLE;
        if (view != null) getSystemService(WindowManager.class).removeView(view);
        view = null;
    }

    /** Chamado a cada quadro da câmera; points é null quando não há mão. */
    void onHand(float[] points, float aspect) {
        show();
        long now = SystemClock.uptimeMillis();
        if (points == null) {
            if (now - seenAt > LOST_MS) {
                pinch = false; // o dedo "levanta" sozinho se a mão sumir
                if (mode == PRESSED || mode == BLOCKED) mode = IDLE;
                smoothX.reset();
                smoothY.reset();
                view.show(null, x, y, false, 0);
            }
            return;
        }
        seenAt = now;
        getSystemService(WindowManager.class).getDefaultDisplay().getRealMetrics(screen);
        float w = screen.widthPixels, h = screen.heightPixels;

        // o cursor segue o nó do indicador, que quase não mexe na hora da pinça
        x = smoothX.filter(reach(points[10]) * (w - 3) + 1, now);
        y = smoothY.filter(reach(points[11]) * (h - 3) + 1, now);

        float palm = dist(points, 0, 9, aspect);
        float ratio = dist(points, 4, 8, aspect) / Math.max(palm, 0.001f);
        boolean was = pinch;
        boolean closed = was ? ratio < 0.55f : ratio < 0.3f;
        if (closed) {
            pinch = true;
            openSince = 0;
        } else if (mode == TOUCHING && was) {
            // arrastando: um quadro borrado não solta, só a mão aberta de verdade
            if (openSince == 0) openSince = now;
            pinch = now - openSince < RELEASE_MS;
        } else {
            pinch = false;
        }

        if (pinch && !was && mode == IDLE) {
            mode = PRESSED;
            startX = x;
            startY = y;
            pressedAt = now;
        }
        if (mode == PRESSED) {
            if (!pinch) {
                tap(startX, startY);
                mode = IDLE;
            } else if (Math.hypot(x - startX, y - startY) > dp(36) || now - pressedAt >= PRESS_MS) {
                holding = now - pressedAt >= PRESS_MS;
                mode = TOUCHING;
                stroke = null;
                endX = startX = Math.round(startX);
                endY = startY = Math.round(startY);
                if (!sending) follow();
            }
        }
        if (mode == BLOCKED && !pinch) mode = IDLE;

        // esqueleto grande o bastante para ver, preso ao cursor
        float scale = Math.min(w, h) * 0.9f;
        for (int i = 0; i < 21; i++) {
            drawn[i * 2] = x + (points[i * 2] - points[10]) * aspect * scale;
            drawn[i * 2 + 1] = y + (points[i * 2 + 1] - points[11]) * scale;
        }
        float held = mode == PRESSED || (mode == TOUCHING && holding && now - pressedAt < HOLD_MS)
                ? (now - pressedAt) / (float) HOLD_MS : 0;
        view.show(drawn, x, y, pinch, held);
    }

    // não precisa levar a mão até a borda da câmera para alcançar a borda da tela
    private static float reach(float n) { return Math.max(0, Math.min(1, (n - 0.2f) / 0.6f)); }

    private static float dist(float[] p, int a, int b, float aspect) {
        return (float) Math.hypot((p[a * 2] - p[b * 2]) * aspect, p[a * 2 + 1] - p[b * 2 + 1]);
    }

    private void tap(float px, float py) {
        Path path = new Path();
        path.moveTo(px, py);
        dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 60)).build(), null, null);
    }

    /** Mantém um dedo virtual na tela, um pedacinho de movimento por vez. */
    private void follow() {
        boolean more = pinch && mode == TOUCHING;
        // segurando: o dedo fica parado até o círculo fechar
        boolean locked = holding && SystemClock.uptimeMillis() - pressedAt < HOLD_MS;
        float wantX = locked ? startX : x, wantY = locked ? startY : y;
        // números inteiros: o Android solta o dedo se um pedaço não começa exatamente onde o outro parou
        float toX = Math.round(endX + limit(wantX - endX)), toY = Math.round(endY + limit(wantY - endY));
        // Um pedaço que continua sem sair do lugar não gera evento, e o Android cancela o toque.
        // Então, com o dedo parado, não manda nada: ele continua encostado, esperando.
        if (more && stroke != null && toX == endX && toY == endY) {
            sending = true;
            timer.postDelayed(this::follow, 16);
            return;
        }
        Path path = new Path();
        path.moveTo(endX, endY);
        path.lineTo(toX, toY);
        stroke = stroke == null
                ? new GestureDescription.StrokeDescription(path, 0, 40, more)
                : stroke.continueStroke(path, 0, 40, more);
        endX = toX;
        endY = toY;
        sending = dispatchGesture(new GestureDescription.Builder().addStroke(stroke).build(),
                new GestureResultCallback() {
                    @Override public void onCompleted(GestureDescription g) {
                        sending = false;
                        if (more) follow();
                        else finished();
                    }
                    @Override public void onCancelled(GestureDescription g) {
                        sending = false;
                        finished();
                    }
                }, null);
        if (!sending) finished();
    }

    private float limit(float step) { return Math.max(-dp(70), Math.min(dp(70), step)); }

    private void finished() {
        stroke = null;
        mode = pinch ? BLOCKED : IDLE; // só começa outro toque depois de abrir a mão
    }
}
