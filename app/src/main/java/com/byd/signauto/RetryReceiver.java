package com.byd.signauto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 失败/未确认 2 分钟后的单次重试入口。
 */
public class RetryReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        Prefs prefs = new Prefs(context);
        if (!prefs.isAutoEnabled() || prefs.signedToday()) {
            Scheduler.cancelRetry(context);
            return;
        }
        prefs.addLog("失败重试触发");
        Intent svc = new Intent(context, SignService.class);
        svc.setAction(SignService.ACTION_SIGN);
        svc.putExtra(SignService.EXTRA_SOURCE, "retry");
        svc.putExtra(SignService.EXTRA_IS_RETRY, true);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            context.startForegroundService(svc);
        } else {
            context.startService(svc);
        }
    }
}
