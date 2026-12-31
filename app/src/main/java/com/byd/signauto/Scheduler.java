package com.byd.signauto;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

/**
 * 定时调度：AlarmManager.setExactAndAllowWhileIdle，每天在指定时间触发。
 * 若当天已签到成功，则安排到次日，避免重复执行。
 * 另提供失败后 2 分钟的一次性重试闹钟。
 */
public class Scheduler {

    private static final int REQ_ALARM = 2001;
    private static final int REQ_RETRY = 2002;

    public static void schedule(Context ctx) {
        Prefs prefs = new Prefs(ctx);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;

        int hour = prefs.getHour();
        int minute = prefs.getMinute();

        Calendar next = nextCalendar(prefs);
        // 如果今天已经签到成功，且下次触发仍是今天，直接跳到明天
        if (prefs.signedToday() && isSameDay(next, Prefs.today())) {
            next.add(Calendar.DAY_OF_YEAR, 1);
        }
        setExact(am, next.getTimeInMillis(), alarmIntent(ctx));
    }

    public static void cancel(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(alarmIntent(ctx));
        cancelRetry(ctx);
    }

    public static long nextTriggerMillis(Context ctx) {
        Prefs prefs = new Prefs(ctx);
        Calendar next = nextCalendar(prefs);
        if (prefs.signedToday() && isSameDay(next, Prefs.today())) {
            next.add(Calendar.DAY_OF_YEAR, 1);
        }
        return next.getTimeInMillis();
    }

    /** 失败/未确认后安排一次性重试 */
    public static void scheduleRetry(Context ctx, long delayMillis) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        setExact(am, System.currentTimeMillis() + delayMillis, retryIntent(ctx));
    }

    public static void cancelRetry(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am != null) am.cancel(retryIntent(ctx));
    }

    private static Calendar nextCalendar(Prefs prefs) {
        Calendar next = Calendar.getInstance();
        next.set(Calendar.HOUR_OF_DAY, prefs.getHour());
        next.set(Calendar.MINUTE, prefs.getMinute());
        next.set(Calendar.SECOND, 0);
        next.set(Calendar.MILLISECOND, 0);
        if (next.getTimeInMillis() <= System.currentTimeMillis()) {
            next.add(Calendar.DAY_OF_YEAR, 1);
        }
        return next;
    }

    private static boolean isSameDay(Calendar c, String ymd) {
        String s = new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(c.getTime());
        return ymd.equals(s);
    }

    private static void setExact(AlarmManager am, long when, PendingIntent pi) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
                }
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
            }
        } catch (SecurityException e) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
        }
    }

    private static PendingIntent alarmIntent(Context ctx) {
        Intent intent = new Intent(ctx, AlarmReceiver.class);
        int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                : PendingIntent.FLAG_UPDATE_CURRENT;
        return PendingIntent.getBroadcast(ctx, REQ_ALARM, intent, flags);
    }

    private static PendingIntent retryIntent(Context ctx) {
        Intent intent = new Intent(ctx, RetryReceiver.class);
        int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                : PendingIntent.FLAG_UPDATE_CURRENT;
        return PendingIntent.getBroadcast(ctx, REQ_RETRY, intent, flags);
    }
}
