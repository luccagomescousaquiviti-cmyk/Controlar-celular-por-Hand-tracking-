package com.controle;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(60, 40, 60, 40);
        TextView t = new TextView(this);
        t.setText("Controle de Mão\n\nPinça e solta: clica\nPinça e arrasta: desliza\nPinça parada 2s: segura");
        t.setTextSize(18);
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        button(box, "1. Ativar Acessibilidade",
                () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        button(box, "2. Ligar o controle", this::start);
        button(box, "3. Ativar o Teclado Grande",
                () -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        button(box, "4. Escolher o Teclado Grande",
                () -> getSystemService(InputMethodManager.class).showInputMethodPicker());
        button(box, "Desligar", () -> stopService(new Intent(this, CameraService.class)));
        setContentView(box);
    }

    private void button(LinearLayout box, String text, Runnable action) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(v -> action.run());
        box.addView(b);
    }

    private void start() {
        if (checkSelfPermission("android.permission.CAMERA") != PackageManager.PERMISSION_GRANTED) {
            String[] ask = Build.VERSION.SDK_INT >= 33
                    ? new String[]{"android.permission.CAMERA", "android.permission.POST_NOTIFICATIONS"}
                    : new String[]{"android.permission.CAMERA"};
            requestPermissions(ask, 1);
            Toast.makeText(this, "Permita a câmera e toque de novo", Toast.LENGTH_LONG).show();
        } else if (TouchService.instance == null) {
            Toast.makeText(this, "Falta ativar a Acessibilidade (botão 1)", Toast.LENGTH_LONG).show();
        } else {
            startForegroundService(new Intent(this, CameraService.class));
            moveTaskToBack(true);
        }
    }
}
