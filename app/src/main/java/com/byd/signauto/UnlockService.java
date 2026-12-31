package com.byd.signauto;

import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 解锁监听服务：定时到点时若手机锁屏，则挂起等待解锁后立即执行签到。
 * 用广播 + 轮询双保险（避免锁屏省电策略导致广播收不到）。
 */
public class UnlockService extends Service {

    private static final long POLL_INTERVAL_MS = 500;
    private static final long MAX_WAIT_MS = 3 * 60 * 1000L;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private BroadcastReceiver receiver;
    private long pendingUntil = 0L;

    @Override
    public void onCreate() {
        super.onCreate();
        receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                maybeTrigger();
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(receiver, filter);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        pendingUntil = System.currentTimeMillis() + MAX_WAIT_MS;
        if (running.compareAndSet(false, true)) {
            startPolling();
        }
        return START_NOT_STICKY;
    }

    private void startPolling() {
        new Thread(() -> {
            try {
                while (running.get() && System.currentTimeMillis() < pendingUntil) {
                    if (maybeTrigger()) {
                        break;
                    }
                    try {
                        Thread.sleep(POLL_INTERVAL_MS);
                    } catch (InterruptedException e) {
                        break;
                    }
                }
            } finally {
                running.set(false);
                stopSelf();
            }
        }, "byd-unlock-poll").start();
    }

    /** 若已解锁且屏幕亮，则触发签到并结束等待 */
    private boolean maybeTrigger() {
        KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        boolean locked = km != null && km.isKeyguardLocked();
        boolean interactive = pm == null || pm.isInteractive();
        if (locked || !interactive) {
            return false;
        }
        if (!running.compareAndSet(true, false)) {
            return true;
        }
        new Prefs(this).addLog("解锁后触发签到（poll）");
        triggerSign();
        stopSelf();
        return true;
    }

    private void triggerSign() {
        Intent sign = new Intent(this, SignService.class);
        sign.setAction(SignService.ACTION_SIGN);
        sign.putExtra(SignService.EXTRA_SOURCE, "unlock");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(sign);
        } else {
            startService(sign);
        }
    }

    @Override
    public void onDestroy() {
        running.set(false);
        if (receiver != null) {
            try { unregisterReceiver(receiver); } catch (Exception ignored) {}
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
