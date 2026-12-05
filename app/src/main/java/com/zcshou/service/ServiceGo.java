package com.zcshou.service;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.location.Criteria;
import android.location.Location;
import android.location.LocationManager;
import android.location.provider.ProviderProperties;
import android.os.Binder;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Message;
import android.os.Process;
import android.os.SystemClock;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;

import com.elvishew.xlog.XLog;
import com.zcshou.gogogo.MainActivity;
import com.zcshou.gogogo.R;
import com.zcshou.joystick.FloatingOverlayManager;

import java.util.Random;

public class ServiceGo extends Service implements FloatingOverlayManager.OverlayListener {

    public static final String ACTION_KILL_MOCK = "com.zcshou.gogogo.ACTION_KILL_MOCK";
    public static final String ACTION_TOGGLE_BUBBLE = "com.zcshou.gogogo.ACTION_TOGGLE_BUBBLE";

    public static final double DEFAULT_LAT = -23.550520; // São Paulo / Brasil por padrão, WGS-84
    public static final double DEFAULT_LNG = -46.633308;
    public static final double DEFAULT_ALT = 760.0D;
    public static final float DEFAULT_BEA = 0.0F;

    private double mCurLat = DEFAULT_LAT;
    private double mCurLng = DEFAULT_LNG;
    private double mCurAlt = DEFAULT_ALT;
    private float mCurBea = DEFAULT_BEA;
    private double mSpeed = 1.2;

    private static final int HANDLER_MSG_ID = 100;
    private static final String SERVICE_GO_HANDLER_NAME = "ServiceGoLocation";
    private LocationManager mLocManager;
    private HandlerThread mLocHandlerThread;
    private Handler mLocHandler;
    private volatile boolean isStop = false;

    // Notificação
    private static final int SERVICE_GO_NOTE_ID = 101;
    private static final String CHANNEL_ID = "SERVICE_GO_SILENT_CHANNEL";
    private ServiceActionReceiver mReceiver;

    // Gerenciador da Bolha e Joystick
    private FloatingOverlayManager mOverlayManager;

    // Módulo Anti-Detecção: Jitter Gaussiano & Intervalo Realista
    private final Random mRandom = new Random();
    private static final double JITTER_METERS = 0.6; // Oscilação sutil natural de ~0.6m
    private static final int REALISTIC_INTERVAL_MS = 1000; // 1Hz - padrão de receptores GPS de smartphones

    private final ServiceGoBinder mBinder = new ServiceGoBinder();

    public static void stopMockImmediately(Context context) {
        Intent intent = new Intent(context, ServiceGo.class);
        intent.setAction(ACTION_KILL_MOCK);
        context.startService(intent);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return mBinder;
    }

    @Override
    public void onCreate() {
        super.onCreate();

        mLocManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);

        removeTestProviders();
        addTestProviders();

        initHandlerThread();
        initNotification();

        mOverlayManager = new FloatingOverlayManager(this, this);
        mOverlayManager.showBubble();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) {
            String action = intent.getAction();
            if (ACTION_KILL_MOCK.equals(action)) {
                stopSelfAndClean();
                return START_NOT_STICKY;
            }

            mCurLng = intent.getDoubleExtra(MainActivity.LNG_MSG_ID, mCurLng);
            mCurLat = intent.getDoubleExtra(MainActivity.LAT_MSG_ID, mCurLat);
            mCurAlt = intent.getDoubleExtra(MainActivity.ALT_MSG_ID, mCurAlt);

            if (mOverlayManager != null) {
                mOverlayManager.updateCoordsDisplay(mCurLat, mCurLng);
            }
        }
        return START_STICKY;
    }

    private void initHandlerThread() {
        mLocHandlerThread = new HandlerThread(SERVICE_GO_HANDLER_NAME, Process.THREAD_PRIORITY_FOREGROUND);
        mLocHandlerThread.start();

        mLocHandler = new Handler(mLocHandlerThread.getLooper()) {
            @Override
            public void handleMessage(@NonNull Message msg) {
                if (isStop) return;

                sendMockLocations();

                // Próximo envio com intervalo realista (1Hz)
                mLocHandler.sendEmptyMessageDelayed(HANDLER_MSG_ID, REALISTIC_INTERVAL_MS);
            }
        };

        mLocHandler.sendEmptyMessage(HANDLER_MSG_ID);
    }

    private void sendMockLocations() {
        try {
            // Anti-detecção: Aplica micro-jitter gaussiano (ruído de satélite natural)
            double radLat = Math.toRadians(mCurLat);
            double cosLat = Math.cos(radLat);
            if (Math.abs(cosLat) < 0.0001) cosLat = 0.0001;

            double jitterDisLng = (mRandom.nextGaussian() * JITTER_METERS) / (111320.0 * cosLat);
            double jitterDisLat = (mRandom.nextGaussian() * JITTER_METERS) / 110574.0;
            double jitterAlt = (mRandom.nextGaussian() * 0.4);

            double finalLng = mCurLng + jitterDisLng;
            double finalLat = mCurLat + jitterDisLat;
            double finalAlt = mCurAlt + jitterAlt;

            // Variabilidade na acurácia (5m a 10m) e contagem de satélites (8 a 15)
            float accuracy = (float) (5.5f + mRandom.nextFloat() * 5.0f);
            int satellites = 8 + mRandom.nextInt(7);

            long now = System.currentTimeMillis();
            long elapsedNanos = SystemClock.elapsedRealtimeNanos();

            // 1. Provedor GPS
            Location locGPS = new Location(LocationManager.GPS_PROVIDER);
            locGPS.setAccuracy(accuracy);
            locGPS.setAltitude(finalAlt);
            locGPS.setBearing(mCurBea);
            locGPS.setLatitude(finalLat);
            locGPS.setLongitude(finalLng);
            locGPS.setTime(now);
            locGPS.setSpeed((float) mSpeed);
            locGPS.setElapsedRealtimeNanos(elapsedNanos);

            Bundle bundle = new Bundle();
            bundle.putInt("satellites", satellites);
            locGPS.setExtras(bundle);

            mLocManager.setTestProviderLocation(LocationManager.GPS_PROVIDER, locGPS);

            // 2. Provedor Network
            Location locNet = new Location(LocationManager.NETWORK_PROVIDER);
            locNet.setAccuracy(accuracy + 3.0f);
            locNet.setAltitude(finalAlt);
            locNet.setBearing(mCurBea);
            locNet.setLatitude(finalLat);
            locNet.setLongitude(finalLng);
            locNet.setTime(now);
            locNet.setSpeed((float) mSpeed);
            locNet.setElapsedRealtimeNanos(elapsedNanos);

            mLocManager.setTestProviderLocation(LocationManager.NETWORK_PROVIDER, locNet);

        } catch (Exception e) {
            XLog.e("SERVICEGO: Error sending mock location", e);
        }
    }

    @SuppressLint("wrongconstant")
    private void addTestProviders() {
        try {
            // Provedor GPS
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                mLocManager.addTestProvider(LocationManager.GPS_PROVIDER, false, true, false,
                        false, true, true, true, ProviderProperties.POWER_USAGE_HIGH, ProviderProperties.ACCURACY_FINE);
            } else {
                mLocManager.addTestProvider(LocationManager.GPS_PROVIDER, false, true, false,
                        false, true, true, true, Criteria.POWER_HIGH, Criteria.ACCURACY_FINE);
            }
            mLocManager.setTestProviderEnabled(LocationManager.GPS_PROVIDER, true);

            // Provedor Network
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                mLocManager.addTestProvider(LocationManager.NETWORK_PROVIDER, true, false,
                        true, false, true, true, true, ProviderProperties.POWER_USAGE_LOW, ProviderProperties.ACCURACY_COARSE);
            } else {
                mLocManager.addTestProvider(LocationManager.NETWORK_PROVIDER, true, false,
                        true, false, true, true, true, Criteria.POWER_LOW, Criteria.ACCURACY_COARSE);
            }
            mLocManager.setTestProviderEnabled(LocationManager.NETWORK_PROVIDER, true);

        } catch (Exception e) {
            XLog.e("SERVICEGO: Error adding test providers", e);
        }
    }

    private void removeTestProviders() {
        try {
            if (mLocManager != null) {
                try {
                    mLocManager.setTestProviderEnabled(LocationManager.GPS_PROVIDER, false);
                    mLocManager.removeTestProvider(LocationManager.GPS_PROVIDER);
                } catch (Exception ignored) {}

                try {
                    mLocManager.setTestProviderEnabled(LocationManager.NETWORK_PROVIDER, false);
                    mLocManager.removeTestProvider(LocationManager.NETWORK_PROVIDER);
                } catch (Exception ignored) {}
            }
        } catch (Exception e) {
            XLog.e("SERVICEGO: Error removing test providers", e);
        }
    }

    private void initNotification() {
        mReceiver = new ServiceActionReceiver();
        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_KILL_MOCK);
        filter.addAction(ACTION_TOGGLE_BUBBLE);
        registerReceiver(mReceiver, filter);

        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID,
                "Serviço de Otimização",
                NotificationManager.IMPORTANCE_LOW
        );
        channel.setDescription("Otimização de serviços de localização em segundo plano");
        channel.setShowBadge(false);

        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.createNotificationChannel(channel);
        }

        // Intents das Ações
        Intent clickIntent = new Intent(this, MainActivity.class);
        PendingIntent clickPI = PendingIntent.getActivity(this, 1, clickIntent, PendingIntent.FLAG_IMMUTABLE);

        Intent killIntent = new Intent(ACTION_KILL_MOCK);
        PendingIntent killPI = PendingIntent.getBroadcast(this, 2, killIntent, PendingIntent.FLAG_IMMUTABLE);

        // Notificação Camuflada e Discreta
        Notification notification = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.note_camouflaged_title))
                .setContentText(getString(R.string.note_camouflaged_desc))
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(clickPI)
                .addAction(R.drawable.ic_power, getString(R.string.note_kill), killPI)
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();

        startForeground(SERVICE_GO_NOTE_ID, notification);
    }

    public void stopSelfAndClean() {
        isStop = true;
        if (mLocHandler != null) {
            mLocHandler.removeCallbacksAndMessages(null);
        }
        if (mLocHandlerThread != null) {
            mLocHandlerThread.quitSafely();
        }

        removeTestProviders();

        if (mOverlayManager != null) {
            mOverlayManager.destroy();
        }

        try {
            if (mReceiver != null) {
                unregisterReceiver(mReceiver);
                mReceiver = null;
            }
        } catch (Exception ignored) {}

        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override
    public void onDestroy() {
        stopSelfAndClean();
        super.onDestroy();
    }

    // Callbacks do FloatingOverlayManager
    @Override
    public void onMoveInfo(double speed, double disLng, double disLat, double angle) {
        this.mSpeed = speed;
        this.mCurBea = (float) angle;

        double radLat = Math.toRadians(mCurLat);
        double cosLat = Math.cos(radLat);
        if (Math.abs(cosLat) < 0.0001) cosLat = 0.0001;

        this.mCurLng += disLng / (111.320 * cosLat);
        this.mCurLat += disLat / 110.574;

        if (mOverlayManager != null) {
            mOverlayManager.updateCoordsDisplay(mCurLat, mCurLng);
        }
    }

    @Override
    public void onPositionSelected(double lng, double lat, double alt) {
        this.mCurLng = lng;
        this.mCurLat = lat;
        this.mCurAlt = alt;

        if (mOverlayManager != null) {
            mOverlayManager.updateCoordsDisplay(mCurLat, mCurLng);
        }
    }

    @Override
    public void onKillRequested() {
        stopSelfAndClean();
    }

    @Override
    public void onSpeedChanged(double speed) {
        this.mSpeed = speed;
    }

    public class ServiceActionReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && intent.getAction() != null) {
                if (ACTION_KILL_MOCK.equals(intent.getAction())) {
                    stopSelfAndClean();
                } else if (ACTION_TOGGLE_BUBBLE.equals(intent.getAction())) {
                    if (mOverlayManager != null) {
                        mOverlayManager.toggleToolsMenu();
                    }
                }
            }
        }
    }

    public class ServiceGoBinder extends Binder {
        public void setPosition(double lng, double lat, double alt) {
            mCurLng = lng;
            mCurLat = lat;
            mCurAlt = alt;
            if (mOverlayManager != null) {
                mOverlayManager.updateCoordsDisplay(mCurLat, mCurLng);
            }
        }

        public void setSpeed(double speed) {
            mSpeed = speed;
        }

        public void stopService() {
            stopSelfAndClean();
        }
    }
}
