package com.controle;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.SystemClock;
import android.util.Size;
import android.view.Display;
import android.widget.Toast;

import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.lifecycle.LifecycleService;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mediapipe.framework.image.BitmapImageBuilder;
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark;
import com.google.mediapipe.tasks.core.BaseOptions;
import com.google.mediapipe.tasks.core.Delegate;
import com.google.mediapipe.tasks.vision.core.RunningMode;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker;
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Lê a câmera da frente, acha a mão e manda os pontos para o TouchService. */
public class CameraService extends LifecycleService {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private HandLandmarker tracker;
    private ProcessCameraProvider provider;
    private ImageAnalysis analysis;
    private DisplayManager displays;
    private long lastStamp;
    private volatile boolean stopped;

    private final DisplayManager.DisplayListener rotation = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { }
        @Override public void onDisplayRemoved(int id) { }
        @Override public void onDisplayChanged(int id) {
            Display d = displays.getDisplay(Display.DEFAULT_DISPLAY);
            if (analysis != null && d != null) analysis.setTargetRotation(d.getRotation());
        }
    };

    @Override public int onStartCommand(Intent i, int flags, int id) {
        super.onStartCommand(i, flags, id);
        if (i != null && "stop".equals(i.getAction())) {
            stopSelf();
        } else if (displays == null) {
            notifyRunning();
            displays = getSystemService(DisplayManager.class);
            displays.registerDisplayListener(rotation, null);
            worker.execute(this::createTracker);
        }
        return START_NOT_STICKY;
    }

    private void notifyRunning() {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("mao", "Controle de Mão", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, CameraService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "mao")
                .setContentTitle("Controle de Mão ligado (câmera em uso)")
                .setContentText("Toque em Desligar para parar")
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .addAction(new Notification.Action.Builder(null, "Desligar", stop).build())
                .build();
        if (Build.VERSION.SDK_INT >= 30) startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA);
        else startForeground(2, n);
    }

    private HandLandmarker build(Delegate delegate) {
        return HandLandmarker.createFromOptions(this, HandLandmarker.HandLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder()
                        .setModelAssetPath("hand_landmarker.task").setDelegate(delegate).build())
                .setRunningMode(RunningMode.VIDEO)
                .setNumHands(1)
                .setMinHandDetectionConfidence(0.5f)
                .setMinTrackingConfidence(0.4f)
                .build());
    }

    // Criado na mesma thread que analisa: a GPU exige isso.
    private void createTracker() {
        try {
            try {
                tracker = build(Delegate.GPU);
            } catch (Exception e) {
                tracker = build(Delegate.CPU);
            }
            getMainExecutor().execute(this::startCamera);
        } catch (Exception e) {
            fail("Não consegui carregar o rastreador de mãos");
        }
    }

    private void startCamera() {
        if (stopped) return;
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            if (stopped) return;
            try {
                provider = future.get();
                analysis = new ImageAnalysis.Builder()
                        .setTargetResolution(new Size(480, 640))
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build();
                rotation.onDisplayChanged(0);
                analysis.setAnalyzer(worker, this::analyze);
                provider.unbindAll();
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis);
            } catch (Exception e) {
                fail("Não consegui abrir a câmera da frente");
            }
        }, getMainExecutor());
    }

    private void analyze(ImageProxy image) {
        try {
            if (stopped || tracker == null) return;
            Bitmap raw = image.toBitmap();
            Matrix m = new Matrix();
            m.postRotate(image.getImageInfo().getRotationDegrees());
            m.postScale(-1, 1); // espelhado, como um espelho
            Bitmap up = Bitmap.createBitmap(raw, 0, 0, raw.getWidth(), raw.getHeight(), m, true);
            long stamp = Math.max(SystemClock.uptimeMillis(), lastStamp + 1);
            lastStamp = stamp;
            HandLandmarkerResult r = tracker.detectForVideo(new BitmapImageBuilder(up).build(), stamp);
            float[] points = null;
            if (!r.landmarks().isEmpty()) {
                List<NormalizedLandmark> hand = r.landmarks().get(0);
                points = new float[42];
                for (int i = 0; i < 21; i++) {
                    points[i * 2] = hand.get(i).x();
                    points[i * 2 + 1] = hand.get(i).y();
                }
            }
            float aspect = (float) up.getWidth() / up.getHeight();
            float[] out = points;
            getMainExecutor().execute(() -> {
                TouchService t = TouchService.instance;
                if (t != null && !stopped) t.onHand(out, aspect);
            });
        } catch (Exception ignored) {
            // um quadro ruim não derruba o controle
        } finally {
            image.close();
        }
    }

    private void fail(String text) {
        getMainExecutor().execute(() -> {
            Toast.makeText(this, text, Toast.LENGTH_LONG).show();
            stopSelf();
        });
    }

    @Override public void onDestroy() {
        stopped = true;
        if (displays != null) displays.unregisterDisplayListener(rotation);
        if (provider != null) provider.unbindAll();
        worker.execute(() -> {
            if (tracker != null) tracker.close();
            tracker = null;
        });
        worker.shutdown();
        if (TouchService.instance != null) TouchService.instance.hide();
        super.onDestroy();
    }
}
