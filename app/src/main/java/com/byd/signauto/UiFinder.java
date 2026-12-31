package com.byd.signauto;

import android.graphics.Rect;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从 uiautomator dump 的 XML 中定位 UI 元素。
 *
 * 比亚迪海洋 App 的「我的」页右上角有一个橙色胶囊按钮，文字是「已签到」
 * （已签到时）或「签到」（未签时）。这是一个 ViewGroup 上的 TextView，
 * 因此定位时优先按 text 精确匹配，取其 bounds 中心点做点击坐标。
 */
public class UiFinder {

    private static final Pattern NODE = Pattern.compile("<node[^>]*>");
    private static final Pattern TEXT = Pattern.compile("text=\"([^\"]*)\"");
    private static final Pattern BOUNDS = Pattern.compile(
            "bounds=\"\\[(-?\\d+),(-?\\d+)\\]\\[(-?\\d+),(-?\\d+)\\]\"");
    private static final Pattern CLICKABLE = Pattern.compile("clickable=\"([^\"]*)\"");
    private static final Pattern DESC = Pattern.compile("content-desc=\"([^\"]*)\"");

    public static class Hit {
        public String text = "";
        public Rect rect = new Rect();
        public int centerX, centerY;
        public boolean clickable = false;
    }

    /** 找出所有 text 命中任一关键词的节点 */
    public static List<Hit> findByText(String xml, String... keywords) {
        List<Hit> out = new ArrayList<>();
        if (xml == null || xml.isEmpty()) return out;
        Matcher m = NODE.matcher(xml);
        while (m.find()) {
            String n = m.group();
            String t = textOf(n);
            if (t.isEmpty()) continue;
            for (String kw : keywords) {
                if (t.contains(kw)) {
                    Hit h = toHit(n, t);
                    if (h != null) out.add(h);
                    break;
                }
            }
        }
        return out;
    }

    /**
     * 找出「我的」页右上角的橙色签到胶囊。
     * 真机实测（1080x2414）：
     *   未签到 text="签到"    bounds=[876,305][1019,372] 中心(947,338)
     *   已签到 text="已签到"  bounds=[845,305][1019,372] 中心(932,338)
     * 即 x≈0.878w、y≈0.140h，尺寸约 174x67px。
     * 收紧到右上角并要求是小尺寸控件，避免命中顶部横幅文字或大容器。
     */
    public static Hit findTopRight(String xml, int screenWidth, String... keywords) {
        List<Hit> hits = findByText(xml, keywords);
        Hit best = null;
        int bestScore = Integer.MIN_VALUE;
        for (Hit h : hits) {
            if (h.centerX < screenWidth * 0.70) continue;
            if (h.centerY < screenHeightEstimate * 0.06 || h.centerY > screenHeightEstimate * 0.24) continue;
            // 排除整页/大卡片容器，胶囊是很小的控件
            if (h.rect.width() > screenWidth * 0.45 || h.rect.height() > screenHeightEstimate * 0.10) continue;
            // 精确文案优先：「已签到」比泛词「签到」更可能是那个胶囊按钮
            int score = h.centerX;
            if (h.text.equals("签到") || h.text.equals("已签到")
                    || h.text.equals("去签到") || h.text.equals("立即签到")) {
                score += 100000;
            }
            if (score > bestScore) {
                bestScore = score;
                best = h;
            }
        }
        return best;
    }

    /** 在指定文本节点附近（同一父容器）找可点击的祖先 */
    public static Hit findClickableAncestor(String xml, String keyword) {
        if (xml == null) return null;
        // 简单策略：找 text 含 keyword 的节点，取其 bounds；
        // 若不可点击，则在其外扩区域内找最近的 clickable 节点
        List<Hit> hits = findByText(xml, keyword);
        if (hits.isEmpty()) return null;
        Hit target = hits.get(0);

        Matcher m = NODE.matcher(xml);
        Hit best = null;
        int bestDist = Integer.MAX_VALUE;
        while (m.find()) {
            String n = m.group();
            Matcher cm = CLICKABLE.matcher(n);
            if (!cm.find() || !"true".equals(cm.group(1))) continue;
            Matcher bm = BOUNDS.matcher(n);
            if (!bm.find()) continue;
            Rect r = new Rect(
                    Integer.parseInt(bm.group(1)), Integer.parseInt(bm.group(2)),
                    Integer.parseInt(bm.group(3)), Integer.parseInt(bm.group(4)));
            int cx = (r.left + r.right) / 2;
            int cy = (r.top + r.bottom) / 2;
            // 目标点是否落在该可点击区域内（或非常接近）
            boolean inside = r.left <= target.centerX && target.centerX <= r.right
                    && r.top <= target.centerY && target.centerY <= r.bottom;
            int dist = inside ? 0 : Math.abs(cx - target.centerX) + Math.abs(cy - target.centerY);
            if (dist < bestDist) {
                bestDist = dist;
                Hit h = toHit(n, textOf(n));
                if (h != null) {
                    h.clickable = true;
                    best = h;
                }
            }
        }
        return best != null ? best : target;
    }

    /**
     * 在签到页里找「立即签到 / 去签到」这类真正执行打卡的按钮。
     * 排除「已签到」「签到中心」等状态/标题文案，且限定在页面中部，
     * 避免误点顶部返回栏或底部导航。
     */
    public static Hit findSignAction(String xml, int screenHeight) {
        if (xml == null || xml.isEmpty()) return null;
        String[] actionKw = {"立即签到", "去签到", "点击签到", "签到领积分", "签到"};
        String[] excludeKw = {"已签到", "签到中心", "签到日历", "连续签到", "每日签到", "签到记录", "签到规则"};

        Hit best = null;
        int bestScore = Integer.MIN_VALUE;
        Matcher m = NODE.matcher(xml);
        while (m.find()) {
            String n = m.group();
            String t = textOf(n);
            if (t.isEmpty()) continue;
            if (containsAny(t, excludeKw)) continue;
            boolean matched = false;
            for (String kw : actionKw) {
                if (t.contains(kw)) { matched = true; break; }
            }
            if (!matched) continue;
            Hit h = toHit(n, t);
            if (h == null) continue;
            if (h.centerY < screenHeight * 0.22 || h.centerY > screenHeight * 0.90) continue;
            if (h.rect.width() > 0 || h.rect.height() > 0) {
                // 优先 clickable、其次精确短文案（大按钮通常文字就是「立即签到」）
                int score = (h.clickable ? 1000 : 0) + (t.length() <= 6 ? 500 : 0) - t.length();
                if (score > bestScore) {
                    bestScore = score;
                    best = h;
                }
            }
        }
        return best;
    }

    private static boolean containsAny(String s, String[] kws) {
        for (String kw : kws) if (s.contains(kw)) return true;
        return false;
    }

    /** 页面上是否出现某段文本 */
    public static boolean containsText(String xml, String... keywords) {
        if (xml == null) return false;
        for (String kw : keywords) {
            if (xml.contains(kw)) return true;
        }
        return false;
    }

    private static int screenHeightEstimate = 2400;

    public static void setScreenSize(int w, int h) {
        screenHeightEstimate = h;
    }

    private static String textOf(String node) {
        Matcher m = TEXT.matcher(node);
        if (m.find()) return m.group(1);
        Matcher d = DESC.matcher(node);
        if (d.find()) return d.group(1);
        return "";
    }

    private static Hit toHit(String node, String text) {
        Matcher bm = BOUNDS.matcher(node);
        if (!bm.find()) return null;
        Hit h = new Hit();
        h.text = text;
        h.rect = new Rect(
                Integer.parseInt(bm.group(1)), Integer.parseInt(bm.group(2)),
                Integer.parseInt(bm.group(3)), Integer.parseInt(bm.group(4)));
        h.centerX = (h.rect.left + h.rect.right) / 2;
        h.centerY = (h.rect.top + h.rect.bottom) / 2;
        Matcher cm = CLICKABLE.matcher(node);
        h.clickable = cm.find() && "true".equals(cm.group(1));
        return h;
    }
}
