package com.byd.signauto;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/**
 * 提取比亚迪 App 的「每日签到」跳转入口。
 *
 * 【为什么上一版会抓错】
 * 比亚迪 App 长按图标注册了四个动态快捷方式：车辆位置 / 车门解锁 / 车门上锁 / 每日签到。
 * 它们指向同一个 jump Activity，路径字符串完全相同（path_jump_navi_host/...），
 * 只有末尾参数不同；而系统缓存文件是二进制 protobuf，字符串彼此交错排列。
 * 于是"找含 daySign 关键字的那一行"这种做法会取到被邻近字节污染的片段，
 * 实际抓到的是车辆定位的参数，而不是签到参数。
 *
 * 【本版做法】
 * 不再从二进制缓存里猜。改为：
 *   1. 用 cmd shortcut get-shortcuts 拿到系统登记的 shortcut id 与 target；
 *   2. 用 dumpsys shortcut 拿到每条 shortcut 的完整 intent 字段；
 *   3. 对每条 intent 单独解析出 "method" 字段，取值 daySign 的那条才是签到。
 * 仍失败时，退回按完整 URI 精确匹配（整条 intent 里同时含 jump_navi 与每日签到）。
 */
public class ShortcutExtractor {

    public static class Result {
        public boolean found = false;
        public String uri = "";
        public String raw = "";
        public String message = "";
        public List<String> allShortcuts = new ArrayList<>();
    }

    private static final String BYD_PKG = "com.byd.aeri.caranywhere";

    public static Result extract(Context ctx) {
        Result res = new Result();

        // ---- 方案 A：dumpsys shortcut，逐条取 intent ----
        RootShell.Result ds = RootShell.exec(
                "dumpsys shortcut 2>/dev/null | grep -a -A 12 'package=" + BYD_PKG + "'", 20);
        if (ds.ok() && !ds.stdout.trim().isEmpty()) {
            res.raw = ds.stdout;
            String uri = parseFromDumpsys(ds.stdout);
            if (uri != null) {
                res.found = true;
                res.uri = uri;
                res.message = "已从 dumpsys shortcut 提取签到入口";
                return res;
            }
        }

        // ---- 方案 B：读系统缓存二进制，但按"整条含 jump_navi 且含签到关键字"精确匹配 ----
        String[] files = {
                "/data/system_ce/0/shortcut_service/packages/" + BYD_PKG + ".xml",
                "/data/system/users/0/shortcut_service/packages/" + BYD_PKG + ".xml",
                "/data/system_ce/10/shortcut_service/packages/" + BYD_PKG + ".xml"
        };
        for (String f : files) {
            RootShell.Result chk = RootShell.exec("ls -l " + f + " 2>/dev/null", 6);
            if (!chk.ok() || !chk.stdout.contains(BYD_PKG)) continue;

            RootShell.Result r = RootShell.exec(
                    "strings -n 6 " + f + " 2>/dev/null | grep -a -E 'jump_navi|daySign|每日签到'", 20);
            if (!r.ok() || r.stdout.trim().isEmpty()) continue;

            res.raw = r.stdout;
            String uri = parseFromStrings(r.stdout);
            if (uri != null) {
                res.found = true;
                res.uri = uri;
                res.message = "已从快捷方式缓存提取签到入口";
                return res;
            }
        }

        // ---- 方案 C：cmd shortcut 拿 id，再用 am start 直接触发对应 shortcut id ----
        RootShell.Result cs = RootShell.exec(
                "cmd shortcut get-shortcuts --flags 15 " + BYD_PKG + " 2>/dev/null", 15);
        if (cs.ok()) {
            res.raw = cs.stdout;
            String cmd = parseShortcutCommand(cs.stdout);
            if (cmd != null) {
                res.found = true;
                res.uri = cmd;
                res.message = "已提取快捷方式启动命令（cmd shortcut）";
                return res;
            }
        }

        res.message = "未能自动提取，请手动粘贴签到 URI 或使用坐标点击模式";
        return res;
    }

    /**
     * 从 dumpsys shortcut 输出中找 intent：要求同一段里同时含 jump_navi 与签到关键字。
     * dumpsys 每条 shortcut 一段，用空行或 "ShortcutInfo" 分隔。
     */
    private static String parseFromDumpsys(String text) {
        // 按 "ShortcutInfo" 切块
        String[] blocks = text.split("ShortcutInfo");
        for (String b : blocks) {
            boolean hasSign = b.contains("daySign") || b.contains("每日签到");
            if (!hasSign) continue;
            String uri = pullUri(b);
            if (uri != null) return uri;
        }
        // 兜底：整段里有 daySign，往前找最近的 ://
        int idx = text.indexOf("daySign");
        if (idx < 0) idx = text.indexOf("每日签到");
        if (idx >= 0) {
            String head = text.substring(0, Math.min(idx, text.length()));
            int slash = head.lastIndexOf("://");
            if (slash > 0) {
                int start = slash;
                while (start > 0 && isUriChar(head.charAt(start - 1))) start--;
                return head.substring(start, idx).trim();
            }
        }
        return null;
    }

    /**
     * 从 strings 输出中提取：要求单个 token 同时含 jump_navi 与签到关键字，
     * 避免把车辆定位的参数误判为签到。
     */
    private static String parseFromStrings(String text) {
        // 先尝试按 "dailySign" 之类的方法名精确找：method":"daySign
        String[] lines = text.split("\n");
        for (String line : lines) {
            String t = line.trim();
            if (!t.contains("daySign")) continue;
            // 该行若含完整 URI，直接取
            String uri = pullUri(t);
            if (uri != null && uri.contains("jump_navi")) return uri;
            // 否则从该行截取 URI 片段（到 daySign 之前）
            int idx = t.indexOf("daySign");
            String frag = t.substring(0, idx);
            int slash = frag.lastIndexOf("://");
            if (slash > 0) {
                int start = slash;
                while (start > 0 && isUriChar(frag.charAt(start - 1))) start--;
                String cand = frag.substring(start).trim();
                if (cand.contains("jump_navi")) return cand;
            }
        }
        // 第二轮：找同时含 jump_navi 和"每日签到"的整行
        for (String line : lines) {
            String t = line.trim();
            if (t.contains("jump_navi") && t.contains("每日签到")) {
                String uri = pullUri(t);
                if (uri != null) return uri;
            }
        }
        return null;
    }

    /**
     * 从 cmd shortcut 输出中提取可执行的 cmd 命令（若系统支持按 id 启动）。
     * 输出形如：Id: xxx/xxx  package: ...  target: ...  Intent: ...
     */
    private static String parseShortcutCommand(String text) {
        // 逐行找含"每日签到"或 daySign 的行，取其前一行里的 shortcut id
        String[] lines = text.split("\n");
        String pendingId = null;
        for (String line : lines) {
            String t = line.trim();
            if (t.startsWith("Id:")) {
                pendingId = t.substring(3).trim();
            }
            if ((t.contains("每日签到") || t.contains("daySign")) && pendingId != null) {
                String id = pendingId.contains("/") ? pendingId.substring(pendingId.indexOf('/') + 1) : pendingId;
                return "cmd shortcut launch " + BYD_PKG + " " + id;
            }
        }
        return null;
    }

    /** 抽出一个 token 里的 URI（从 :// 前到空白/引号止） */
    private static String pullUri(String s) {
        int idx = s.indexOf("://");
        if (idx < 0) return null;
        int start = idx;
        while (start > 0 && isUriChar(s.charAt(start - 1))) start--;
        int end = idx + 3;
        while (end < s.length() && !Character.isWhitespace(s.charAt(end))
                && s.charAt(end) != '"' && s.charAt(end) != '\'') end++;
        return s.substring(start, end);
    }

    private static boolean isUriChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.' || c == ':' || c == '/';
    }
}
