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
 * - 自动执行成功且开启开关时，延迟 1.5s 自动熄屏，减少打扰
 * - 首次执行失败/未确认时，安排 2 分钟后单次重试
 */
public class SignService extends Service {

    public static final String ACTION_SIGN = "com.byd.signauto.action.SIGN";
    public static final String EXTRA_SOURCE = "source";
    public static final String EXTRA_IS_RETRY = "is_retry";

    private static final String CHANNEL_ID = "byd_sign_fg";
    private static final int FG_ID = 2001;

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String source = intent != null && intent.hasExtra(EXTRA_SOURCE)
                ? intent.getStringExtra(EXTRA_SOURCE) : "manual";
        boolean isRetry = intent != null && intent.getBooleanExtra(EXTRA_IS_RETRY, false);
        Context ctx = getApplicationContext();
        Prefs prefs = new Prefs(ctx);

        startForeground(FG_ID, buildForeground());

        new Thread(() -> {
            try {
                SignRunner.SignResult result = SignRunner.sign(ctx, source);

                if (result.outcome == SignRunner.Outcome.SUCCESS) {
                    Scheduler.cancelRetry(ctx);
                    if (!"manual".equals(source) && prefs.isScreenOffAfter()) {
                        prefs.addLog("自动执行成功，1.5 秒后熄屏");
                        try { Thread.sleep(1500); } catch (InterruptedException ignored) {}
                        RootShell.exec("input keyevent 26", 8);
                    }
                } else if (!isRetry && prefs.isAutoEnabled() && !prefs.signedToday()) {
                    prefs.addLog("执行未成功，安排 2 分钟后重试");
                    Scheduler.scheduleRetry(ctx, 2 * 60 * 1000L);
                } else {
                    Scheduler.cancelRetry(ctx);
                }
            } finally {
                Scheduler.schedule(ctx);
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
