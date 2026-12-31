@echo off
chcp 65001 >nul
REM ==========================================================
REM  比亚迪海洋 App 签到 - 信息收集脚本
REM  用法：手机连电脑并开启 USB 调试，在此目录打开 CMD 执行
REM ==========================================================

echo ==========================================================
echo  [1/6] 确认设备与 App
echo ==========================================================
adb devices
adb shell pm list packages | findstr byd

echo.
echo ==========================================================
echo  [2/6] 列出比亚迪海洋 App 的 Activity（找 sign/day/check 类）
echo ==========================================================
adb shell dumpsys package com.byd.aeri.caranywhere ^| findstr /i "Activity sign day check attend"

echo.
echo ==========================================================
echo  [3/6] 系统登记的快捷方式
echo ==========================================================
adb shell cmd shortcut get-shortcuts --flags 15 com.byd.aeri.caranywhere

echo.
echo ==========================================================
echo  [4/6] dumpsys shortcut 全量 intent
echo ==========================================================
adb shell dumpsys shortcut ^| findstr /i /c:"caranywhere" /c:"daySign" /c:"每日签到"

echo.
echo ==========================================================
echo  [5/6] 首页(我的页签)UI 层级
echo  请手动切到比亚迪海洋的【我的】页签，停在有橙色「已签到」按钮那屏
echo ==========================================================
adb shell uiautomator dump /sdcard/byd_ui.xml
adb pull /sdcard/byd_ui.xml byd_ui_home.xml
echo 已保存 byd_ui_home.xml

echo.
echo ==========================================================
echo  [6/6] 签到日历页 UI 层级
echo  请手动点开橙色「已签到」按钮，进入签到日历页后停住
echo ==========================================================
adb shell uiautomator dump /sdcard/byd_sign.xml
adb pull /sdcard/byd_sign.xml byd_ui_sign.xml
echo 已保存 byd_ui_sign.xml

echo.
echo ==========================================================
echo  完成。请把以下内容发给我：
echo   1) 本窗口的全部输出
echo   2) byd_ui_home.xml
echo   3) byd_ui_sign.xml
echo ==========================================================
pause
