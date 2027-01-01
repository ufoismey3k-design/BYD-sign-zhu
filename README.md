# 比亚迪签到自动化（BydSignAuto）

一个基于 **root + 定时任务** 的比亚迪 App 每日签到自动化工具，做成独立的 Android APK。
纯个人自用性质：不联网、不收集数据、不依赖第三方服务。

> ⚠️ 仅供学习研究。使用本工具产生的一切后果（包括但不限于账号风控、签到失败、设备异常）由使用者自行承担。
> 请遵守比亚迪 App 的用户协议与所在地区法律法规。

---

## 它做什么

- 每天 00:05（可改）自动打开比亚迪 App → 切到「我的」页 → 点击右上角的签到胶囊
- 若入口已是「已签到」则直接跳过，不重复拉起签到页
- 用 `uiautomator dump` 校验签到结果：**先在签到页确认「签到成功」弹窗或日历「今日」格出现勾**，认不出就报「未确认」而不是谎报成功
- 锁屏时挂起，等你解锁后立刻补签；失败或未确认则 2 分钟后自动重试一次
- 定时任务成功后自动熄屏（可在界面关闭）；手动点「立即签到」不会熄屏
- 记录执行历史，结果用系统通知推送

## 两种工作模式

| 模式 | 原理 | 依赖 |
|---|---|---|
| **点击模式（默认，推荐）** | 启动 App → 点底部「我的」页签 → UI 树里找到签到按钮坐标 → `input tap` 点击 → 校验 | 只需 root + App 已登录 |
| **URI 模式（可选）** | `am start` 直接拉起签到日历页 | 需要正确的签到入口 URI |

点击模式不依赖任何 URI，是主推方案。URI 模式需要自己填对 URI，默认关闭。

## 环境要求

- Android 8.0+（minSdk 26），targetSdk 34
- **已 root**（Magisk / KernelSU / APatch 均可）
- 已登录的比亚迪 App（海洋网 / 王朝网等，包名 `com.byd.aeri.caranywhere`）
- 建议：允许自启动、电池优化设为无限制、给通知权限与精确闹钟权限；ColorOS / MIUI 等国产 ROM 还需关闭深度休眠，否则 0 点前后的闹钟可能被延后

## 安装与使用

1. 从本仓库 **Releases** 页面下载 `byd-sign-auto-*.apk` 安装（需与已有安装使用同一签名）
2. 打开 App，在 Root 管理器里给它授予 **root 权限**
3. 确认「使用 URI 拉起」开关是**关**的（默认点击模式）
4. 点「**立即签到**」测试一次，看底部日志与执行历史
5. 开启「每日自动签到」，设定签到时间（默认 00:05，0 点后状态重置）；**从旧版升级时请核对顶部「下次签到」时间**，手动改过的时间不会被自动迁移覆盖
6. 到点自动执行，结果看通知或 App 内「执行历史」

## 构建

需要 JDK 21、Android SDK（platform 34、build-tools 34.0.0）。

```bash
# 1) 签名（可选）—— 不配置也能编出未签名的 release APK
cp local.properties.example local.properties
# 编辑 local.properties 填入你的 keystore 信息
# 或用环境变量：BYD_SIGN_KEYSTORE / BYD_SIGN_STORE_PASSWORD / BYD_SIGN_KEY_ALIAS / BYD_SIGN_KEY_PASSWORD

# 2) 编译
./gradlew assembleRelease

# 3) 产物
# app/build/outputs/apk/release/app-release.apk
```

`local.properties`、`*.jks`、`*.keystore` 都已在 `.gitignore` 中，不会被提交。

GitHub Actions：推送 `v*` tag 或手动触发会构建 release APK 并上传为 Artifact；正式 Release 由维护者手动上传已签名 APK（除非配置了签名 Secrets），避免误发未签名包。

## 项目结构

```
app/src/main/java/com/byd/signauto/
├── MainActivity.java        主界面（状态、开关、时间、历史、日志）
├── SignRunner.java          签到执行器（点击模式 / URI 模式 + 校验）
├── UiFinder.java            从 uiautomator XML 中定位 UI 节点
├── UiVerifier.java          签到结果三态判定（SIGNED / TODO / UNKNOWN）
├── ShortcutExtractor.java   提取签到入口 URI（dumpsys shortcut 逐条比对）
├── Scheduler.java           AlarmManager 每日定时
├── AlarmReceiver.java       定时触发（锁屏则挂起）
├── RetryReceiver.java       失败后 2 分钟单次重试
├── UnlockService.java       解锁后补签（广播 + 轮询双保险）
├── SignService.java         前台服务执行签到
├── BootReceiver.java        开机/更新后恢复定时
├── Prefs.java               配置与执行历史
└── RootShell.java           root (su) 命令执行
```

## 已知限制

- **点击模式依赖 UI 结构**。比亚迪 App 改版（按钮文案、位置、页面结构变化）可能导致定位失败——届时日志会显示「未找到签到按钮」。
- **真机基准（1080×2414，比亚迪海洋）**：未签到时右上角胶囊文案为「签到」，点击后直接弹出「签到成功」窗并把胶囊变为「已签到」；胶囊中心约 `(0.878w, 0.140h)`。签到页是 WebView，加载约需 5 秒。
- **签到结果判据**：必须在签到页出现「签到成功 / 今日已签到 / 已连续签到」或日历「今日」格下方有勾才判成功；未进入签到页绝不报成功，认不出则报「未确认」。
- 执行过程需要把比亚迪 App 短暂切到前台（Android 系统限制），无法做到完全无感后台点击；如需真正后台无感，需 LSPosed hook 签到接口。
- 只在 **比亚迪海洋**（`com.byd.aeri.caranywhere`）上验证过，其他品牌 App 未测试。

## 安全与隐私

- 不联网、不上传任何数据
- 不读取账号密码、不存储任何个人信息
- 所有操作都在本机完成，依赖 root 权限执行 `am start` / `input tap` / `uiautomator dump`
- 源码完全公开，可自行审计

## 许可证

[MIT](LICENSE)
