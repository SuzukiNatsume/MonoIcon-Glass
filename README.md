# SukaIcon

[下载 SukaIcon 正式版](https://github.com/SuzukiNatsume/MonoIcon-Glass/releases/latest) · [English](#english)

SukaIcon 基于 [MonoIcon](https://github.com/Jerrey-liang/MonoIcon) 构建，为 **HyperOS 4** 提供完整的 **Liquid Glass** 桌面与系统设置图标、**iOS 27 液态玻璃通知中心 / 控制中心 / 音量滑块与锁屏背景帘幕**，以及 **8 种系统强调色实时切换**。

## 核心功能

- **Liquid Glass 桌面图标**：提供 Original、Dark、Clear Light、Clear Dark、Auto Wallpaper、Auto Time、Tinted Light 和 Tinted Dark 外观。Tinted Light / Tinted Dark 共用色相与着色强度滑块，支持顶部预览实时跟随并复用已缓存的 Clear Light / Clear Dark 图标集通过 256 级查表极速直出。支持单应用静态 2×1、1×2、2×2 大图标，兼容的动态日历、时钟和天气保留 ROM 的实时数据绑定与动画。
- **系统设置及关联页面菜单图标**：为设置首页、小米账号、云服务、个性化、声音与触感、指纹与锁屏、隐私与安全、健康使用设备、反馈等 9 组页面提供预烘焙 Liquid Glass 菜单图标；切换回 Original 时自动恢复系统图标。
- **iOS 27 液态玻璃通知中心、控制中心与音量滑块**：
  - 支持将通知中心与控制中心的「液态玻璃（-100% Clear ～ 0% 默认 ～ +100% Tinted）」与「背景模糊（0% ～ 100%，默认 100%）」完全独立调节，音量滑块自动对齐控制中心。
  - 深色模式下向 Tinted 方向调节遵循 iOS 27 亮白磨砂风格，并搭配柔和宽边距的玻璃边缘折射。
  - 独立开关「通知下拉背景对齐锁屏」：复刻 iOS 27 下拉锁屏壁纸帘幕，支持流畅的圆角展开与通知 ↔ 控制中心横向 120Hz 过渡。
- **8 种系统强调色实时切换（免重启 SystemUI）**：提供蓝色（系统默认）、紫色、粉色、红色、橙色、黄色、绿色、石墨色。同步 HyperOS 系统应用、控制中心快捷开关、MIUIX 液态玻璃高亮标签及类原生 / Google 系应用（Material You），与图标外观完全解耦且支持重启持久保留。
- **通知栏系统图标**：USB 连接等系统通知图标随 Liquid Glass 外观实时切换，不随强调色偏色。

## 使用要求

- HyperOS 4（Android 15+）、arm64 设备
- Root 权限与支持 API 102 的 LSPosed

## 安装与使用

1. 从 [Release 页面](https://github.com/SuzukiNatsume/MonoIcon-Glass/releases/latest) 下载并安装 APK（包名 `io.github.suzukinatsume.monoiconglass`，可覆盖安装同签名旧版；HyperOS 3 用户请保留 [3.0.4](https://github.com/SuzukiNatsume/MonoIcon-Glass/releases/tag/v3.0.4)）。
2. 在 LSPosed 中启用 SukaIcon，勾选「系统界面」和「系统框架」，首次启用「系统框架」后重启手机。系统桌面无需加入作用域。
3. 打开 SukaIcon 并授予 Root 权限。「启用模块」默认开启，主页可一键申请「设置及关联应用图标」的推荐 LSPosed 作用域，也可在右上角随时手动「重启 SystemUI」。
4. 在「图标样式」中独立调整 Liquid Glass 外观、8 种系统强调色、以及通知中心 / 控制中心液态玻璃与锁屏背景帘幕。
5. 主页默认开启「强制同步图标」：系统主题更换图标后自动重新应用当前外观，关闭开关可在冲突时暂停同步。

## 排查与恢复

- 卸载或停用前，建议先在 SukaIcon 内关闭「启用模块」并等待「运行诊断」显示主题图标已恢复；若已卸载，可在系统「主题」中重新应用默认图标主题。
- 图标同步异常时，请检查 LSPosed 作用域、Root 授权与「运行诊断」中的同步阶段及原因。

## 构建与验证

```bash
bash gradlew :app:assembleDebug :app:testDebugUnitTest
```

## 许可

本项目采用 **GPL-3.0-or-later** 许可。[项目许可声明](docs/LICENSE) · [许可证全文](LICENSE) · [第三方许可与署名](docs/THIRD_PARTY_NOTICES.md)

---

## English

SukaIcon (built upon [MonoIcon](https://github.com/Jerrey-liang/MonoIcon)) brings **Liquid Glass** launcher & Settings icons, **iOS 27 Liquid Glass Notification Center / Control Center / Volume Slider & Lockscreen Cover Sheet**, and **live 8-color System Accent switching** to **HyperOS 4**.

### Features

- **Liquid Glass Launcher Icons**: Original, Dark, Clear Light, Clear Dark, Auto Wallpaper, Auto Time, Tinted Light, and Tinted Dark. Tinted Light & Tinted Dark share live-preview Hue and Tint Strength sliders and reuse cached Clear Light / Clear Dark renders via a fast parallel LUT pass. Supports static 2×1, 1×2, and 2×2 large icons and preserves live Calendar, Clock, and Weather bindings.
- **Settings & Linked Page Menu Icons**: Pre-baked Liquid Glass menu icons across 9 HyperOS Settings surfaces (Settings home, Xiaomi Account, Xiaomi Cloud, Personalization, Sound & touch, Fingerprints & screen lock, Privacy & security, Healthy device usage, Feedback). Switching back to Original restores stock icons.
- **iOS 27 Shade, Control Center & Volume Liquid Glass**:
  - Independent Liquid Glass tint (`-100%` Clear to `0%` default to `+100%` Tinted) and background blur (`0%`–`100%`, default `100%`) sliders for Notification Center and Control Center (Volume Slider tracks Control Center).
  - Dark-mode frosted white Tinted look with wider, softer rim refraction faithful to iOS 27.
  - Optional **Match notification shade backdrop to lock screen** toggle (iOS 27 Lockscreen Cover Sheet) with smooth rounded pull-down curtain and 120Hz Notification ↔ Control Center crossfade.
- **Live 8-Color System Accent (No SystemUI Restart)**: Blue (default), Purple, Pink, Red, Orange, Yellow, Green, and Graphite — synced across HyperOS system apps, Control Center quick tiles, MIUIX Liquid Glass tabs, and Material You / Google apps, persisted across reboots and completely decoupled from icon appearance.

### Requirements

- HyperOS 4 (Android 15+), arm64 device, root access, and LSPosed with API 102 support.

### Installation & Setup

1. Download and install the latest APK from [Releases](https://github.com/SuzukiNatsume/MonoIcon-Glass/releases/latest) (HyperOS 3 users should stay on [3.0.4](https://github.com/SuzukiNatsume/MonoIcon-Glass/releases/tag/v3.0.4)).
2. Enable SukaIcon in LSPosed, select **System UI** and **System Framework**, and reboot if enabling **System Framework** for the first time. The launcher does not need to be in scope.
3. Open SukaIcon and grant root access. Tap **Settings and linked app icons** on **Home** to request the recommended Settings scopes.
4. Configure Liquid Glass appearance, System Accent color, and Notification / Control Center glass & lockscreen backdrop independently under **Icon style**.

### Licence

Licensed under **GPL-3.0-or-later**. [Project licence notice](docs/LICENSE) · [Full licence text](LICENSE) · [Third-party licences and credits](docs/THIRD_PARTY_NOTICES.md)
