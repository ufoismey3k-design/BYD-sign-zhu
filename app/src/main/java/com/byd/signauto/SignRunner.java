package com.byd.signauto;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PowerManager;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import androidx.core.app.NotificationCompat;

import java.util.List;

/**
 * 签到执行器。
 *
 * 两条路径：
 *   A. URI 路径：root 下 am start 拉起签到日历页（需配置真实 URI）。
 *   B. 坐标点击路径：root 下拉起比亚迪 App → uiautomator 找「已签到」
 *      按钮坐标 → input tap 点击 → 进入日历页并校验。
 *      路径 B 不依赖任何 URI，只要 App 已登录即可用，是主推的通用方案。
 *
 * 校验：签到日历页以「今日」格下方是否有勾为准，关键词兜底。
 */
public class SignRunner {

    public enum Outcome { SUCCESS, FAILED, UNCONFIRMED }

    public static class SignResult {
        public Outcome outcome = Outcome.UNCONFIRMED;
        public String detail = "";
        public String source = "";
    }

    private static final String CHANNEL_ID = "byd_sign_result";
    private static final int NOTI_ID = 1001;
    private static final String BYD_PKG = "com.byd.aeri.caranywhere";

    /**
     * 「我的」页右上角橙色签到入口的候选文案。
     * 注意：这个胶囊上的「已签到」是入口标签，不是「今日已完成」的状态证明，
     * 因此它只能用于定位点击目标，不能作为签到成功的判据（见 UiVerifier）。
     */
    private static final String[] SIGN_BUTTON_KW = {
            "已签到", "去签到", "立即签到", "每日签到", "签到"
    };

    public static SignResult sign(Context ctx, String source) {
        Prefs prefs = new Prefs(ctx);
        SignResult result = new SignResult();
        result.source = source;

        if (!RootShell.hasRoot()) {
            result.outcome = Outcome.FAILED;
            result.detail = "无 root 权限";
            finish(ctx, prefs, result);
            return result;
        }

        wakeScreen(ctx);
        UiFinder.setScreenSize(getScreenWidth(ctx), getScreenHeight(ctx));

        // 点击模式是主路径：不依赖任何 URI，最稳。
        // URI 路径仅在用户显式启用「使用 URI 拉起」时才走。
        String uri = prefs.getUri();
        if (prefs.isUseUri() && uri != null && !uri.trim().isEmpty()) {
            if (launchViaUri(uri, prefs)) {
                UiVerifier.Result v = UiVerifier.waitAndVerify(18);
                prefs.addLog("[URI] 校验：" + v.status + " " + v.detail + " len=" + v.uiLength);
                result.outcome = fromVerify(v, result);
                result.detail = "[URI] " + result.detail;
                finish(ctx, prefs, result);
                return result;
            }
            prefs.addLog("[URI] 拉起失败，降级到坐标点击");
        } else if (!prefs.isUseUri() && uri != null && !uri.trim().isEmpty()) {
            prefs.addLog("已忽略历史 URI（未启用 URI 模式），走点击模式");
        }

        result = signByTapping(ctx, prefs);
        finish(ctx, prefs, result);
        return result;
    }

    /**
     * 路径 B：打开 App → 找「已签到」→ tap → 校验。
     */
    private static SignResult signByTapping(Context ctx, Prefs prefs) {
        SignResult result = new SignResult();

        // 1. 拉起 App（动态解析启动 Activity，避免写死类名失效）
        String mainActivity = resolveLauncherActivity(prefs);
        String cmd;
        if (mainActivity != null) {
            cmd = "am start -n " + BYD_PKG + "/" + mainActivity;
        } else {
            cmd = "monkey -p " + BYD_PKG + " -c android.intent.category.LAUNCHER 1";
        }
        RootShell.Result launch = RootShell.exec(cmd, 20);
        prefs.addLog("启动App " + cmd + " exit=" + launch.exitCode);
        sleep(3500);

        // 1.5 切到「我的」页签（首页右上角的「已签到」按钮在「我的」页）
        switchToMineTab(ctx, prefs);

        // 2. 轮询找右上角签到胶囊
        int w = getScreenWidth(ctx);
        int h = getScreenHeight(ctx);
        UiFinder.Hit hit = null;
        for (int i = 0; i < 8 && hit == null; i++) {
            String xml = UiVerifier.dumpUi();
            if (xml != null) {
                hit = UiFinder.findTopRight(xml, w, SIGN_BUTTON_KW);
            }
            if (hit == null) sleep(1500);
        }

        // 兜底：直接用真机实测的右上角胶囊坐标（1080x2414 下约 950,357）
        // 不再用「全页找任意签到文字」的兜底——那会误点顶部横幅文字。
        boolean usedFallback = false;
        int tx, ty;
        if (hit != null) {
            tx = hit.centerX;
            ty = hit.centerY;
            prefs.addLog("找到签到入口 text=" + hit.text + " 坐标=(" + tx + "," + ty + ")");
        } else {
            tx = (int) (w * 0.88);
            ty = (int) (h * 0.148);
            usedFallback = true;
            prefs.addLog("UI树未定位到签到胶囊，使用实测坐标兜底=(" + tx + "," + ty + ")");
        }

        // 3. 点击
        RootShell.Result tap = RootShell.exec("input tap " + tx + " " + ty, 10);
        prefs.addLog("tap exit=" + tap.exitCode + (usedFallback ? " [坐标兜底]" : ""));
        sleep(1200);
        RootShell.Result act = RootShell.exec(
                "dumpsys activity activities | grep -m1 'mResumedActivity'", 10);
        prefs.addLog("点击后前台=" + truncate(act.stdout, 160));

        // 4. 等待进入签到页（仅点入口胶囊不会完成签到）
        String signPageXml = null;
        for (int i = 0; i < 10; i++) {
            String xml = UiVerifier.dumpUi();
            if (UiVerifier.isSignPage(xml)) {
                signPageXml = xml;
                break;
            }
            sleep(1200);
        }
        if (signPageXml == null) {
            result.outcome = Outcome.UNCONFIRMED;
            result.detail = "点击入口后未进入签到页，无法签到";
            prefs.addLog("[点击] " + result.detail);
            return result;
        }
        prefs.addLog("[点击] 已进入签到页");
        sleep(1200);
        String stableXml = UiVerifier.dumpUi();
        if (stableXml != null) signPageXml = stableXml;

        // 5. 若今天已签到则无需再点；否则点页面里的「立即签到」按钮
        UiVerifier.Result stage1 = new UiVerifier.Result();
        UiVerifier.judgeXml(signPageXml, stage1);
        UiVerifier.Result v;
        if (stage1.status == UiVerifier.Status.SIGNED) {
            prefs.addLog("[点击] 签到页显示今日已签，跳过打卡：" + stage1.detail);
            v = stage1;
        } else {
            UiFinder.Hit action = UiFinder.findSignAction(signPageXml, h);
            if (action == null) {
                prefs.addLog("[点击] 签到页未找到「立即签到」按钮，" + stage1.detail);
                v = stage1;
            } else {
                prefs.addLog("[点击] 找到打卡按钮 text=" + action.text
                        + " 坐标=(" + action.centerX + "," + action.centerY + ")");
                RootShell.Result tap2 = RootShell.exec(
                        "input tap " + action.centerX + " " + action.centerY, 10);
                prefs.addLog("[点击] 打卡 tap exit=" + tap2.exitCode);
                v = UiVerifier.waitAndVerify(18);
            }
        }
        prefs.addLog("[点击] 校验：" + v.status + " " + v.detail + " len=" + v.uiLength);
        result.outcome = fromVerify(v, result);
        result.detail = "[点击] " + result.detail;
        return result;
    }

    /**
     * 切到底部导航栏的「我的」页签。
     * 比亚迪海洋 App 底部导航为：发现 / 商城 / 海洋 / 服务 / 我的，「我的」在最右侧。
     */
    private static void switchToMineTab(Context ctx, Prefs prefs) {
        int w = getScreenWidth(ctx);
        int h = getScreenHeight(ctx);

        // 先尝试用 UI 树找「我的」文字节点（最可靠）
        String xml = UiVerifier.dumpUi();
        if (xml != null) {
            List<UiFinder.Hit> hits = UiFinder.findByText(xml, "我的");
            for (UiFinder.Hit hit : hits) {
                // 底部导航栏区域
                if (hit.centerY > h * 0.88 && hit.centerX > w * 0.6) {
                    RootShell.Result tap = RootShell.exec(
                            "input tap " + hit.centerX + " " + hit.centerY, 10);
                    prefs.addLog("点击底部「我的」tab exit=" + tap.exitCode
                            + " 坐标=(" + hit.centerX + "," + hit.centerY + ")");
                    sleep(2500);
                    return;
                }
            }
        }

        // 兜底：直接点屏幕右下角
        int x = (int) (w * 0.90);
        int y = (int) (h * 0.945);
        RootShell.Result tap = RootShell.exec("input tap " + x + " " + y, 10);
        prefs.addLog("兜底点击右下角「我的」exit=" + tap.exitCode + " 坐标=(" + x + "," + y + ")");
        sleep(2500);
    }

    /**
     * 动态解析 App 的启动 Activity，避免写死类名在版本更新后失效。
     */
    private static String resolveLauncherActivity(Prefs prefs) {
        RootShell.Result r = RootShell.exec(
                "cmd package resolve-activity --brief -c android.intent.category.LAUNCHER "
                        + BYD_PKG + " 2>/dev/null | tail -1", 12);
        if (r.ok() && r.stdout.contains("/")) {
            String line = r.stdout.trim();
            int idx = line.lastIndexOf('/');
            if (idx > 0 && idx < line.length() - 1) {
                String act = line.substring(idx + 1).trim();
                if (!act.isEmpty()) {
                    prefs.addLog("启动Activity=" + act);
                    return act;
                }
            }
        }
        prefs.addLog("解析启动Activity失败，使用 monkey 兜底");
        return null;
    }

    /** 用 URI 拉起签到页 */
    private static boolean launchViaUri(String uri, Prefs prefs) {
        String cmd = "am start -a android.intent.action.VIEW -f 0x10000000 -d '"
                + uri.replace("'", "'\\''") + "'";
        RootShell.Result r = RootShell.exec(cmd, 15);
        prefs.addLog("am start exit=" + r.exitCode + " " + truncate(r.all(), 200));
        return r.ok();
    }

    /** 把校验结果转成执行结果 */
    private static Outcome fromVerify(UiVerifier.Result v, SignResult result) {
        switch (v.status) {
            case SIGNED:
                result.outcome = Outcome.SUCCESS;
                result.detail = "界面确认已签到";
                return Outcome.SUCCESS;
            case TODO:
                result.outcome = Outcome.FAILED;
                result.detail = "页面显示仍待签到：" + v.detail;
                return Outcome.FAILED;
            default:
                result.outcome = Outcome.UNCONFIRMED;
                result.detail = "未确认：" + v.detail;
                return Outcome.UNCONFIRMED;
        }
    }

    private static void finish(Context ctx, Prefs prefs, SignResult r) {
        String statusText;
        switch (r.outcome) {
            case SUCCESS:
                statusText = "成功";
                prefs.markSignedToday();
                break;
            case FAILED:
                statusText = "失败";
                break;
            default:
                statusText = "未确认";
                break;
        }
        prefs.addHistory(statusText, sourceLabel(r.source), r.detail);
        prefs.addLog("结果=" + statusText + " " + r.detail);
        notify(ctx, statusText, r.detail);
    }

    private static String sourceLabel(String source) {
        switch (source) {
            case "alarm": return "定时";
            case "manual": return "手动";
            case "unlock": return "解锁";
            case "boot": return "开机";
            default: return source;
        }
    }

    private static void wakeScreen(Context ctx) {
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) {
                @SuppressWarnings("deprecation")
                PowerManager.WakeLock wl = pm.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                        "bydsign:wake");
                wl.acquire(10000);
            }
        } catch (Exception ignored) {
        }
    }

    static int getScreenWidth(Context ctx) {
        try {
            WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            DisplayMetrics dm = new DisplayMetrics();
            wm.getDefaultDisplay().getMetrics(dm);
            return dm.widthPixels;
        } catch (Exception e) {
            return 1080;
        }
    }

    static int getScreenHeight(Context ctx) {
        try {
            WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
            DisplayMetrics dm = new DisplayMetrics();
            wm.getDefaultDisplay().getMetrics(dm);
            return dm.heightPixels;
        } catch (Exception e) {
            return 2400;
        }
    }

    private static void notify(Context ctx, String status, String detail) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID, "签到结果", NotificationManager.IMPORTANCE_DEFAULT);
                ch.setDescription("比亚迪每日签到执行结果");
                nm.createNotificationChannel(ch);
            }

            Intent intent = new Intent(ctx, MainActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                    ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                    : PendingIntent.FLAG_UPDATE_CURRENT;
            PendingIntent pi = PendingIntent.getActivity(ctx, 0, intent, flags);

            NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_check)
                    .setContentTitle("比亚迪签到：" + status)
                    .setContentText(detail)
                    .setAutoCancel(true)
                    .setContentIntent(pi)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT);

            nm.notify(NOTI_ID, b.build());
        } catch (Exception ignored) {
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        s = s.replace("\n", " ");
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
