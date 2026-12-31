package com.byd.signauto;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

import androidx.core.app.NotificationCompat;

/**
 * 前台服务：执行签到（耗时较长，避免后台被杀）。
 */
public class SignService extends Service {

    public static final String ACTION_SIGN = "com.byd.signauto.action.SIGN";
    public static final String EXTRA_SOURCE = "source";

    private static final String CHANNEL_ID = "byd_sign_fg";
    private static final int FG_ID = 2001;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String source = intent != null && intent.hasExtra(EXTRA_SOURCE)
                ? intent.getStringExtra(EXTRA_SOURCE) : "manual";

        startForeground(FG_ID, buildForeground());

        new Thread(() -> {
            try {
                SignRunner.sign(getApplicationContext(), source);
            } finally {
                // 签到结束后重新排下一次
                Scheduler.schedule(getApplicationContext());
                stopSelf();
            }
        }, "byd-sign").start();

        return START_NOT_STICKY;
    }

    private Notification buildForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID, "签到执行中", NotificationManager.IMPORTANCE_LOW);
                nm.createNotificationChannel(ch);
            }
        }
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_check)
                .setContentTitle("比亚迪签到")
                .setContentText("正在执行签到…")
                .setOngoing(true)
                .build();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
