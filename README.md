# GlassIcon

GlassIcon 是基于 [MonoIcon](https://github.com/Jerrey-liang/MonoIcon) 的 HyperOS 4 桌面主题模块。包名为 `io.github.suzukinatsume.monoiconglass`，可覆盖安装相同签名的 MonoIcon Glass。

## 使用

1. 在主用户安装 APK。LSPosed 启用 GlassIcon，作用域选择系统框架和系统界面。首次修改系统框架作用域后重启。
2. 打开 GlassIcon，按提示允许读取应用列表。选择暗色、透明亮色、透明暗色或跟随系统的自动模式，点击「应用或刷新图标」并授予 Root 权限。
3. 如果主题已被其他应用更换，同步会暂停。确认当前主题后再重新应用。请勿同时启用其他会写入同一主题文件的模块。
4. 停用 LSPosed 模块或卸载前，先点击「停用并恢复原主题图标」，等待恢复完成。保留 Root 授权直到恢复成功。

## 工作方式

系统框架观察主题文件变化，系统界面通知应用安装、更新、移除和深浅色变化。模块从本机 APK 读取彩色前景和背景、原图或单色层，生成连续圆角矩形 PNG，写入系统主题。分离失败时将原图放入统一底板，无法读取时使用名称首字符。自动模式只在两种透明外观之间切换。支持普通图标和当前主题中可用的单应用静态大图标。实际透明度取决于桌面合成，图标没有实时背景模糊。

不包含联网更新、图标包、壁纸取色、通知图标替换或旧版桌面 Hook。为兼容旧备份，沿用原有主题归档标记和恢复目录。

## 构建与测试

使用 Android SDK 37.2。运行 `bash gradlew :app:assembleDebug :app:testDebugUnitTest`。连接测试设备后运行 `bash gradlew :app:connectedDebugAndroidTest` 检查 PNG 透明度。无发布签名配置时 Release APK 未签名。

基于上游 GPL-3.0-or-later 代码，见 [许可全文](LICENSE) 和 [历史第三方声明](docs/THIRD_PARTY_NOTICES.md)。

### 自动识别图案

外观设置和图案分类彼此独立。渲染器根据原图的透明度、边缘覆盖率、亮度分布和色彩变化，选取满版图、已有暗底、连续色调插画、彩色底板、深色线条、多色标志或单色剪影的处理方式。包名只用于查找资源和管理缓存。信息不足时分类可能有误，特别是把多层图形压平为单张位图的应用。

单元测试覆盖不同尺寸、色相、轮廓和透明度的合成图案。真机 PNG 测试通过 `bash gradlew :app:connectedDebugAndroidTest` 运行。
