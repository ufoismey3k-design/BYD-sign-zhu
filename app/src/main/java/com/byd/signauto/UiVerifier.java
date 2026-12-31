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

    /**
     * 已签到的正向关键词。
     * 注意：绝不能把裸「已签到」放进来！「我的」页右上角的橙色「已签到」胶囊
     * 是签到入口按钮，无论今天是否已签都显示这四个字，命中它会造成假成功。
     */
    private static final String[] DONE_KW = {
            "今日已签到", "签到成功", "已经连续签到", "已连续签到", "签到成功!", "签到成功！"
    };
    /** 未签到的关键词 */
    private static final String[] TODO_KW = {
            "立即签到", "去签到", "点击签到", "未签到", "去签到领积分", "待签到"
    };
    /** 签到中心页才有的特征，用来确认确实从「我的」页跳进了签到页 */
    private static final String[] SIGN_PAGE_KW = {
            "每日签到", "签到规则", "签到中心", "签到日历", "连续签到", "今日签到", "签到领积分", "本月签到"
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
        res.status = judgeXml(xml, res);
        return res;
    }

    /** 直接对已有的 UI 树做判定 */
    public static Status judgeXml(String xml, Result res) {
        return judge(xml, res);
    }

    /** 当前 UI 树是否属于签到页 */
    public static boolean isSignPage(String xml) {
        return xml != null && (checkCalendar(xml) != null || containsAny(xml, SIGN_PAGE_KW));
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
        Boolean calendarDone = checkCalendar(xml);
        boolean doneKw = containsAny(xml, DONE_KW);
        boolean todoKw = containsAny(xml, TODO_KW);
        boolean onSignPage = calendarDone != null || containsAny(xml, SIGN_PAGE_KW);

        // 硬门槛：没进签到页就绝不可能判成功。
        // 「我的」页右上角那个橙色「已签到」是入口按钮，不能当完成证据。
        if (!onSignPage) {
            res.detail = "未进入签到页（仍在「我的」页或其它页面，len=" + xml.length() + "）";
            return Status.UNKNOWN;
        }

        // 待签到文案优先于正向关键词（避免「签到中心」里的说明文字干扰）
        if (todoKw) {
            res.detail = "页面显示待签到文案";
            return Status.TODO;
        }
        if (calendarDone != null && calendarDone) {
            res.detail = "日历今日已勾选";
            return Status.SIGNED;
        }
        if (doneKw) {
            res.detail = "签到页明确显示已签到文案";
            return Status.SIGNED;
        }
        // 日历没检测到勾，但也没有明确待签到文案：
        // 可能是勾由图标字体/图片绘制而 uiautomator 看不到，宁可报「未确认」也不谎报成功。
        res.detail = "已在签到页，但今日是否签到无法确认（无明确勾或结果文案）";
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
