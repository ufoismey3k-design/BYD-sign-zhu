package com.byd.signauto;

import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 配置与执行历史（SharedPreferences）。
 */
public class Prefs {

    private static final String NAME = "byd_sign";
    private static final String KEY_URI = "sign_uri";
    private static final String KEY_USE_URI = "use_uri";
    private static final String KEY_AUTO = "auto_enabled";
    private static final String KEY_HOUR = "hour";
    private static final String KEY_MINUTE = "minute";
    private static final String KEY_HISTORY = "history";
    private static final String KEY_LAST_DAY = "last_success_day";
    private static final String KEY_LOG = "log";
    private static final String KEY_LEGACY_URI_CLEARED = "legacy_uri_cleared";

    private static final int MAX_HISTORY = 40;

    private final SharedPreferences sp;

    public Prefs(Context ctx) {
        this.sp = ctx.getApplicationContext().getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public String getUri() {
        return sp.getString(KEY_URI, "");
    }

    public void setUri(String uri) {
        sp.edit().putString(KEY_URI, uri == null ? "" : uri.trim()).apply();
    }

    /** 是否启用 URI 拉起模式（默认关闭，走点击模式） */
    public boolean isUseUri() {
        return sp.getBoolean(KEY_USE_URI, false);
    }

    public void setUseUri(boolean use) {
        sp.edit().putBoolean(KEY_USE_URI, use).apply();
    }

    /** v1.0 遗留错误 URI 是否已清理 */
    public boolean isLegacyUriCleared() {
        return sp.getBoolean(KEY_LEGACY_URI_CLEARED, false);
    }

    public void setLegacyUriCleared(boolean cleared) {
        sp.edit().putBoolean(KEY_LEGACY_URI_CLEARED, cleared).apply();
    }

    public boolean isAutoEnabled() {
        return sp.getBoolean(KEY_AUTO, false);
    }

    public void setAutoEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_AUTO, enabled).apply();
    }

    public int getHour() {
        return sp.getInt(KEY_HOUR, 7);
    }

    public int getMinute() {
        return sp.getInt(KEY_MINUTE, 30);
    }

    public void setTime(int hour, int minute) {
        sp.edit().putInt(KEY_HOUR, hour).putInt(KEY_MINUTE, minute).apply();
    }

    /** 今天是否已经签到成功 */
    public boolean signedToday() {
        return today().equals(sp.getString(KEY_LAST_DAY, ""));
    }

    public void markSignedToday() {
        sp.edit().putString(KEY_LAST_DAY, today()).apply();
    }

    public static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(new Date());
    }

    /** 历史记录，最新在前，格式：时间|状态|来源|说明 */
    public void addHistory(String status, String source, String detail) {
        String ts = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date());
        String line = ts + "|" + status + "|" + source + "|" + detail;
        List<String> list = new ArrayList<>();
        list.add(line);
        String old = sp.getString(KEY_HISTORY, "");
        if (!old.isEmpty()) {
            String[] parts = old.split("\n");
            for (String p : parts) {
                if (!p.isEmpty() && list.size() < MAX_HISTORY) list.add(p);
            }
        }
        sp.edit().putString(KEY_HISTORY, join(list)).apply();
    }

    public List<String> getHistory() {
        List<String> out = new ArrayList<>();
        String raw = sp.getString(KEY_HISTORY, "");
        if (raw.isEmpty()) return out;
        for (String p : raw.split("\n")) {
            if (!p.isEmpty()) out.add(p);
        }
        return out;
    }

    public void addLog(String line) {
        String ts = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
        String old = sp.getString(KEY_LOG, "");
        String merged = ts + " " + line + (old.isEmpty() ? "" : "\n" + old);
        // 只保留最近 30 行
        String[] arr = merged.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length && i < 30; i++) {
            if (i > 0) sb.append("\n");
            sb.append(arr[i]);
        }
        sp.edit().putString(KEY_LOG, sb.toString()).apply();
    }

    public String getLog() {
        return sp.getString(KEY_LOG, "");
    }

    private static String join(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append("\n");
            sb.append(list.get(i));
        }
        return sb.toString();
    }
}
