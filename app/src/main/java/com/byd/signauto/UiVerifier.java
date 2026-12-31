package com.byd.signauto;

import android.graphics.Rect;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 通过 root 跑 uiautomator dump，解析签到页 UI 并判断今天是否已签到。
 *
 * 【判据来源】
 * 比亚迪海洋 App 签到中心页的官方文案（多来源一致）：
 *   - 标题「签到中心」
 *   - 「今日已签到」
 *   - 「积分 +1」
 *   - 「已连续签到 N 天」
 *   - 弹窗「签到成功!」「已经连续签到1天,获得1积分」
 * 未签到时则显示「立即签到 / 去签到 / 点击签到」。
 *
 * 另有更硬的判据：日历里「今日」格下方有勾（图标字体私有区字符），
 * 页面里能横向对照已签到/漏签的其它格子。
 *
 * 三态：SIGNED / TODO / UNKNOWN。UNKNOWN 绝不谎报成功。
 */
public class UiVerifier {

    public enum Status { SIGNED, TODO, UNKNOWN }

    public static class Result {
        public Status status = Status.UNKNOWN;
        public int uiLength = 0;
        public String detail = "";
    }

    private static final Pattern BOUNDS = Pattern.compile(
            "bounds=\"\\[(-?\\d+),(-?\\d+)\\]\\[(-?\\d+),(-?\\d+)\\]\"");
    private static final Pattern TEXT = Pattern.compile("text=\"([^\"]*)\"");

    /** 已签到的正向关键词（海洋网/王朝网通用） */
    private static final String[] DONE_KW = {
            "今日已签到", "已签到", "签到成功", "已经连续签到", "已连续签到", "积分 +1", "积分+1"
    };
    /** 未签到的关键词 */
    private static final String[] TODO_KW = {
            "立即签到", "去签到", "点击签到", "未签到", "去签到领积分"
    };

    /** 单次 dump 并判定 */
    public static Result checkOnce() {
        Result res = new Result();
        String xml = dumpUi();
        res.uiLength = xml == null ? 0 : xml.length();
        if (xml == null || xml.isEmpty()) {
            res.detail = "dump 为空";
            return res;
        }
        res.status = judge(xml, res);
        return res;
    }

    /**
     * 轮询：先等首帧 2.5s，之后每 1.5s 抓一次，最多 18s，一有明确结论就返回。
     */
    public static Result waitAndVerify(int maxSeconds) {
        sleep(2500);
        long deadline = System.currentTimeMillis() + maxSeconds * 1000L;
        Result last = new Result();
        while (System.currentTimeMillis() < deadline) {
            last = checkOnce();
            if (last.status != Status.UNKNOWN) {
                return last;
            }
            sleep(1500);
        }
        return last;
    }

    public static String dumpUi() {
        RootShell.Result r = RootShell.exec(
                "uiautomator dump /data/local/tmp/byd_ui.xml >/dev/null 2>&1 && cat /data/local/tmp/byd_ui.xml",
                12);
        if (r.ok() && r.stdout != null && r.stdout.contains("<hierarchy")) {
            return r.stdout;
        }
        return null;
    }

    private static Status judge(String xml, Result res) {
        // 1. 关键词兜底
        boolean doneKw = containsAny(xml, DONE_KW);
        boolean todoKw = containsAny(xml, TODO_KW);

        // 2. 日历「今日」格判定（更硬）
        Boolean calendarDone = checkCalendar(xml);

        if (calendarDone != null) {
            if (calendarDone) {
                res.detail = "日历今日已勾选";
                return Status.SIGNED;
            } else {
                res.detail = "日历今日未勾选";
                return Status.TODO;
            }
        }
        if (doneKw) {
            res.detail = "关键词命中已签到文案";
            return Status.SIGNED;
        }
        if (todoKw) {
            res.detail = "关键词命中待签到文案";
            return Status.TODO;
        }
        res.detail = "未确认（无关键词命中 len=" + xml.length() + "）";
        return Status.UNKNOWN;
    }

    /**
     * 找文字为「今日」的节点（全页唯一），看它下方 90px 内有没有其他节点（勾）。
     * 返回 null 表示认不出日历结构。
     */
    private static Boolean checkCalendar(String xml) {
        Pattern node = Pattern.compile("<node[^>]*>");
        Matcher m = node.matcher(xml);
        Rect todayRect = null;
        while (m.find()) {
            String n = m.group();
            Matcher tm = TEXT.matcher(n);
            if (!tm.find()) continue;
            if (!"今日".equals(tm.group(1))) continue;
            Matcher bm = BOUNDS.matcher(n);
            if (bm.find()) {
                todayRect = new Rect(
                        Integer.parseInt(bm.group(1)),
                        Integer.parseInt(bm.group(2)),
                        Integer.parseInt(bm.group(3)),
                        Integer.parseInt(bm.group(4)));
            }
            break;
        }
        if (todayRect == null) {
            return null;
        }
        int todayBottom = todayRect.bottom;

        m = node.matcher(xml);
        while (m.find()) {
            String n = m.group();
            Matcher bm = BOUNDS.matcher(n);
            if (!bm.find()) continue;
            int l = Integer.parseInt(bm.group(1));
            int t = Integer.parseInt(bm.group(2));
            int r = Integer.parseInt(bm.group(3));
            int b = Integer.parseInt(bm.group(4));
            if (t == todayRect.top && l == todayRect.left) continue; // 跳过今日格自己
            boolean below = t >= todayBottom && t <= todayBottom + 90;
            boolean horizontalOverlap = r >= todayRect.left - 5 && l <= todayRect.right + 5;
            if (below && horizontalOverlap) {
                return Boolean.TRUE;
            }
        }
        return Boolean.FALSE;
    }

    private static boolean containsAny(String xml, String[] keywords) {
        for (String kw : keywords) {
            if (xml.contains(kw)) return true;
        }
        return false;
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
