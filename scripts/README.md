# 界面信息收集脚本

本目录脚本用于从真机上收集比亚迪 App（`com.byd.aeri.caranywhere`）的界面结构，
方便校准签到按钮的定位规则（例如改版后按钮位置变了）。

## 用法

手机开启 USB 调试并连接电脑，然后：

```bat
collect_byd.bat
```

（Linux / macOS 用 `bash collect_byd.sh`）

## 脚本需要你配合两步（中间会暂停等待操作）

1. **第 5 步前**：手动切到 App 底部「我的」页签，停在有签到按钮的那一屏
2. **第 6 步前**：手动点开那个签到按钮，进入签到日历页后停住不动

## 产出

- `byd_ui_home.xml` —— 「我的」页的 UI 树，含签到按钮的精确坐标
- `byd_ui_sign.xml` —— 签到日历页的 UI 树，含「今日已签到」等文案

> ⚠️ 这两个文件包含你设备的界面信息（昵称、车辆信息等可能出现在 UI 文本里），
> **不要提交到仓库**。仓库的 `.gitignore` 已排除 `byd_ui_*.xml`。

## 也可以手动单独执行

```bash
# 「我的」页的 UI 树
adb shell uiautomator dump /sdcard/u.xml && adb pull /sdcard/u.xml home.xml

# 签到日历页的 UI 树
adb shell uiautomator dump /sdcard/s.xml && adb pull /sdcard/s.xml sign.xml

# 真实 Activity 名
adb shell dumpsys package com.byd.aeri.caranywhere | grep -iE "sign|day|check"

# 快捷方式完整 intent
adb shell dumpsys shortcut | grep -a -A 12 "com.byd.aeri.caranywhere"
```
