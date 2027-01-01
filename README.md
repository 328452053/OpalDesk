**简体中文** | [English](./README.en.md)

# <img src="site/assets/icon.svg" alt="OpalDesk Icon" width="42" height="42" align="top" /> OpalDesk

**把 Android 手机或平板变成真正的桌面工作站。**

在本机使用独立应用窗口，连接 USB-C 外屏扩展桌面，或通过 OpalCast 在另一台手机、平板、电脑上投屏和控制。常规使用无需 Root，也不依赖厂商的 Freeform 模式。

[下载正式版](https://github.com/lengsukq/OpalDesk/releases/latest) · [内测版](https://github.com/Su163/OpalDesk/releases) · [Web 接收端](https://lengsukq.github.io/OpalDesk/cast/) · [使用指南](docs/USER_GUIDE.md) · [更新日志](CHANGELOG.md)

> **求职 / Open to work** · 杭州或远程 / Hangzhou or remote · AI 应用、Agent、全栈开发 / AI apps, agents & full-stack · [个人介绍与作品 / About & work](https://blog.lengsu.top/about)

## 桌面是什么样子？

<table>
  <tr>
    <td align="center"><img src="site/assets/screenshots/dex-workstation-light.jpg" alt="本机多窗口桌面实拍" /><br />本机工作站</td>
    <td align="center"><img src="site/assets/screenshots/cast-desktop-phone-to-tablet.jpg" alt="手机向平板投屏实拍" /><br />手机到平板投屏</td>
    <td align="center"><img src="site/assets/screenshots/phone-trackpad.jpg" alt="手机触控板实拍" /><br />手机触控板</td>
  </tr>
</table>

[产品舞台](https://lengsukq.github.io/OpalDesk/) · [真机画廊与交互布局演示](https://lengsukq.github.io/OpalDesk/overview.html)

截图来自对应设备的实际运行；网页布局演示仅为示意，不代表真机兼容性或性能。

## 四种工作模式

| 模式 | 适合怎么用 |
| --- | --- |
| **DeX 桌面** | 自由摆放、缩放、吸附窗口；按槽位选 Dock 或任务栏，搭配快捷方式与小组件。 |
| **台前调度** | 将应用组成任务组，在侧栏切换；支持实时预览、拖动合并和组内分屏。 |
| **多任务** | 从网格、双主屏或全景布局开始；拖动分隔线、切换窗口，或临时放大一个应用。 |
| **画布** | 多窗口自由排布，缩放、平移、小地图、鸟瞰与精读，支持实时裁切和自由调整宽高。[画布指南](docs/CANVAS_MODE.md) |

桌面可按槽位与模式保存布局；应用 DPI、窗口大小和 Dock／顶栏外观可分别调整。恢复工作区布局不等于恢复应用未保存的内容。

## 核心能力

- **独立窗口**：应用在各自虚拟屏中运行，不是把整个手机画面简单拉伸。支持自动排版、手机／平板／桌面尺寸预设和单应用显示设置。
- **本机与外接屏**：可在手机、平板上直接使用工作站，也可给兼容的有线显示器建立独立桌面，或只显示一个应用。
- **跨设备互联**：OpalCast 支持桌面、镜像及单应用投屏；可维护多台设备连接，并按授权同步剪贴板、文件和通知等。
- **输入与个性化**：支持键盘、鼠标、触摸、手写笔，手机可作触控板、飞鼠或「画面触控」控制器。提供快捷键、主题和按应用缩放。

## 下载哪个版本？

| 设备 | 系统 | 下载或打开 |
| --- | --- | --- |
| 被控制的 Android 手机／平板 | Android 11–17（API 30–37） | `OpalDesk_v<版本>.apk` |
| 作为控制端的 Android 设备 | Android 5.0+（API 21+） | `OpalCast_v<版本>.apk` |
| Mac | macOS 14+ | `OpalCast_v<版本>-macos.zip` |
| Windows | Windows 10/11 x64、WebView2 | `OpalCast_v<版本>-windows-x64-setup.exe`、`.msi` 或便携 ZIP |
| Linux 或其他可用浏览器的设备 | 支持所需 WebCodecs 的现代浏览器 | [OpalCast Web](https://lengsukq.github.io/OpalDesk/cast/)（无需安装） |

从[正式发布页](https://github.com/lengsukq/OpalDesk/releases/latest)选择实际提供的文件。建议两端使用匹配版本，升级主端后重新激活引擎；内测包按批次和平台选择。

## 快速开始

1. 安装 OpalDesk 主端，打开激活引导。已配置 Shizuku/Sui 可优先使用，也支持手机无线调试或电脑 ADB。
2. 在主端选择工作模式：
   - **本机使用**：点「本机开启」，从应用启动器打开窗口。
   - **USB-C 外接屏**：接入支持 DP Alt Mode 的设备，从控制台开启外接桌面或单应用显示。
   - **跨设备投屏**：两台设备连接同一局域网，打开 OpalCast，选择设备并确认配对，再启动桌面、镜像或单应用会话。
3. 通过 Dock、窗口菜单或快捷键管理应用。手机控制页可切换触控板、飞鼠与画面触控。

激活、投屏设置及排障见[完整使用指南](docs/USER_GUIDE.md)。

## 插件与实验功能

普通局域网投屏不需要插件。官方插件独立安装和更新：

- **Moonlight**、**IPv6 远程连接**。
- **CarPlay、ICCOA CarLink、AirPlay**：仍属实验性。
- **输入实验室**（手柄映射、遥控器等）：仅内测渠道。

[插件中心说明](plugins/README.md) · [输入实验室](plugins/input-lab/README.md) · [主题、组件和语言扩展](docs/EXTENSION_CENTER.md)

## 兼容性与常见问题

- 核心工作站无需无障碍服务。通知、麦克风、摄像头、蓝牙及接收端悬浮窗等权限按实际启用功能申请；仅和可信设备配对。
- 外屏、刷新率、编解码、应用副屏启动以及跨屏输入受硬件和 Android ROM 限制。部分应用或受保护内容可能无法显示，暂不提供鸿蒙专项适配。
- 息屏不等于锁屏；Android 13+ 的实验选项仅尝试在系统允许时保留投屏连接，锁定的应用仍需解锁手机才能使用。

[常见问题与排障](docs/USER_GUIDE.md#8-常见问题) · [外设路由](docs/native-peripheral-routing.md) · [设备信任](docs/device-trust.md) · [反馈问题](https://github.com/lengsukq/OpalDesk/issues)

## 开发与贡献

欢迎提交 Issue 与 PR。请先查看[协作和开发说明](docs/DEVELOPMENT.md)，按改动范围运行构建与测试。

[窗口引擎](docs/ANDROID_WINDOW_ENGINE_DESIGN.md) · [台前调度](docs/STAGE_MODE.md) · [投屏协议](shared/opalcast/README.md) · [插件 SDK](plugins/REGISTRATION.md)

## 许可证

[MIT License](LICENSE)。项目由 [ExtBridge](https://github.com/duppjuzo/ExtBridge) 的早期外接屏探索独立演进，现拥有独立包名、版本和实现。详见[第三方组件声明](THIRD_PARTY_NOTICES.md)。
