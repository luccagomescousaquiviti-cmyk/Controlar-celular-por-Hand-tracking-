package com.controle;

/** Filtro 1€: tira o tremido quando a mão está parada sem atrasar quando ela corre. */
class OneEuro {
    private float value, speed;
    private long last;

    void reset() { last = 0; }

    float filter(float raw, long now) {
        if (last == 0) {
            last = now;
            speed = 0;
            return value = raw;
        }
        float dt = Math.max(now - last, 1) / 1000f;
        last = now;
        speed += alpha(1f, dt) * ((raw - value) / dt - speed);
        value += alpha(1.2f + 0.008f * Math.abs(speed), dt) * (raw - value);
        return value;
    }

    private static float alpha(float cutoff, float dt) {
        float tau = 1f / (2f * (float) Math.PI * cutoff);
        return 1f / (1f + tau / dt);
    }
}
