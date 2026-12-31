package com.byd.signauto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 定时闹钟触发：若已签到则跳过；否则启动 SignService（前台服务执行）。
 * 若当前锁屏，则启动 UnlockService 等待解锁后执行。
 */
public class AlarmReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        Prefs prefs = new Prefs(context);
        if (!prefs.isAutoEnabled()) {
            return;
        }
        if (prefs.signedToday()) {
            prefs.addLog("定时到点：今日已签到，跳过");
            Scheduler.schedule(context);
            return;
        }

        // 锁屏则挂起等待解锁
        android.app.KeyguardManager km =
                (android.app.KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
        if (km != null && km.isKeyguardLocked()) {
            prefs.addLog("定时到点：锁屏，挂起等待解锁");
            Intent wait = new Intent(context, UnlockService.class);
            context.startService(wait);
        } else {
            prefs.addLog("定时到点：立即执行");
            Intent svc = new Intent(context, SignService.class);
            svc.setAction(SignService.ACTION_SIGN);
            svc.putExtra(SignService.EXTRA_SOURCE, "alarm");
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                context.startForegroundService(svc);
            } else {
                context.startService(svc);
            }
        }
        // 无论结果如何都安排下一次
        Scheduler.schedule(context);
    }
}
