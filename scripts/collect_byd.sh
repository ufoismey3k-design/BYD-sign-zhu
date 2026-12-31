# 比亚迪签到 - 真实信息收集脚本
# 用法：在电脑上打开 Git Bash / CMD，进入本目录后执行
#   bash collect_byd.sh
# 或逐条手动执行下面的命令，把输出贴回来。

echo "=============================================="
echo " [1/6] 确认设备与 App"
echo "=============================================="
adb devices
adb shell pm list packages | grep -i byd

echo ""
echo "=============================================="
echo " [2/6] 列出比亚迪海洋 App 的 Activity"
echo "  重点找 name 里带 sign / day / check / qiandao / attend 的"
echo "=============================================="
adb shell dumpsys package com.byd.aeri.caranywhere | grep -iE "Activity|sign|day|check|attend|qiandao" | head -60

echo ""
echo "=============================================="
echo " [3/6] 从系统 ShortcutManager 读取所有快捷方式"
echo "=============================================="
adb shell cmd shortcut get-shortcuts --flags 15 com.byd.aeri.caranywhere

echo ""
echo "=============================================="
echo " [4/6] 抓取当前前台 Activity 与窗口"
echo "  请先手动切到比亚迪海洋 App 的【我的】页签，停在有「已签到」按钮的地方"
echo "=============================================="
adb shell dumpsys window windows | grep -iE "mCurrentFocus|mFocusedApp|curActivity"

echo ""
echo "=============================================="
echo " [5/6] 抓取首页 UI 层级，定位「已签到」按钮的点击坐标"
echo "  请先停在比亚迪海洋的【我的】页签（有橙色「已签到」按钮那一屏）"
echo "=============================================="
adb shell uiautomator dump /sdcard/byd_ui.xml
adb shell cat /sdcard/byd_ui.xml > byd_ui_home.xml
echo "已保存到 byd_ui_home.xml，接下来在电脑上搜关键词："
grep -o 'text="[^"]*" [^>]*bounds="[^"]*"' byd_ui_home.xml | grep -E "签到|积分|我的" | head -20

echo ""
echo "=============================================="
echo " [6/6] 抓取签到日历页 UI 层级"
echo "  请先手动点开那个橙色「已签到」按钮，进入签到日历页，然后停住不动"
echo "=============================================="
adb shell uiautomator dump /sdcard/byd_sign.xml
adb shell cat /sdcard/byd_sign.xml > byd_ui_sign.xml
echo "已保存到 byd_ui_sign.xml"
grep -o 'text="[^"]*"' byd_ui_sign.xml | sort -u | head -60

echo ""
echo "=============================================="
echo " 收集完成。请把本脚本的全部输出 + byd_ui_home.xml + byd_ui_sign.xml 发给我"
echo "=============================================="
