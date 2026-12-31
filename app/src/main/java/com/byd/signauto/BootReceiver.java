package com.byd.signauto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 开机/更新后恢复定时。
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        Prefs prefs = new Prefs(context);
        if (prefs.isAutoEnabled()) {
            Scheduler.schedule(context);
            prefs.addLog("开机/更新后恢复定时");
        }
    }
}
