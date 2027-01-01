[简体中文](./README.md) | **English**

# <img src="site/assets/icon.svg" alt="OpalDesk Icon" width="42" height="42" align="top" /> OpalDesk

**Turn your Android phone or tablet into a desktop workstation.**

Run apps in independent windows on your device, extend your desktop to a USB-C display, or cast and control it from another phone, tablet, or computer with OpalCast. Normal use requires neither root nor an OEM Freeform mode.

[Download stable](https://github.com/lengsukq/OpalDesk/releases/latest) · [Beta releases](https://github.com/Su163/OpalDesk/releases) · [Web receiver](https://lengsukq.github.io/OpalDesk/cast/) · [User guide](docs/USER_GUIDE.md) · [Changelog](CHANGELOG.md)

> **Open to work** · Hangzhou or remote · AI apps, agents & full-stack development · [About & work](https://blog.lengsu.top/about)

## See it in action

<table>
  <tr>
    <td align="center"><img src="site/assets/screenshots/dex-workstation-light.jpg" alt="Local multi-window desktop capture" /><br />Local workstation</td>
    <td align="center"><img src="site/assets/screenshots/cast-desktop-phone-to-tablet.jpg" alt="Phone-to-tablet casting capture" /><br />Phone-to-tablet casting</td>
    <td align="center"><img src="site/assets/screenshots/phone-trackpad.jpg" alt="Phone trackpad capture" /><br />Phone trackpad</td>
  </tr>
</table>

[Product showcase](https://lengsukq.github.io/OpalDesk/) · [Device gallery and interactive layout demo](https://lengsukq.github.io/OpalDesk/overview.html)

Screenshots show actual devices. The web layout demo is illustrative, not a hardware compatibility or performance benchmark.

## Four work modes

| Mode | How to use it |
| --- | --- |
| **DeX desktop** | Arrange, resize, and snap windows. Choose a Dock or taskbar for each slot, with shortcuts and widgets. |
| **Stage Manager** | Switch between groups of apps using the rail, with live previews, drag-to-merge, and group splits. |
| **Multitasking** | Start with a grid, dual primary panes, or a Panorama preset. Drag dividers, switch windows, or zoom an app temporarily. |
| **Canvas** | Arrange windows freely, pan and zoom, jump using the minimap, focus, crop live content, and freely resize. [Canvas guide](docs/CANVAS_MODE.md) |

Layouts can be saved by profile and mode. App DPI, window size, Dock, and menu-bar appearance are independently adjustable. Restoring a workspace does not recover unsaved app content.

## Core features

- **Independent windows:** Apps run on their own virtual displays rather than simply stretching the phone screen. Includes adaptive layouts, Phone/Tablet/Desktop size presets, and per-app display settings.
- **Local and external displays:** Run a workstation directly on a phone or tablet, extend it to a compatible wired display, or show a single app.
- **Cross-device connections:** OpalCast supports desktop, mirroring, and single-app sessions. Maintain multiple device connections and synchronize clipboard, files, and notifications where supported and authorized.
- **Input and personalization:** Keyboard, mouse, touch, and stylus support; phone trackpad, Air Mouse, or Touch View controls; shortcuts, themes, and per-app interface scaling.

## Which version should I download?

| Device | System | Download or open |
| --- | --- | --- |
| Android phone/tablet being controlled | Android 11–17 (API 30–37) | `OpalDesk_v<version>.apk` |
| Android controller | Android 5.0+ (API 21+) | `OpalCast_v<version>.apk` |
| Mac | macOS 14+ | `OpalCast_v<version>-macos.zip` |
| Windows | Windows 10/11 x64, WebView2 | `OpalCast_v<version>-windows-x64-setup.exe`, `.msi`, or portable ZIP |
| Linux or other browser-equipped device | Modern browser with required WebCodecs support | [OpalCast Web](https://lengsukq.github.io/OpalDesk/cast/) (no installation) |

Choose the available assets on the [stable release page](https://github.com/lengsukq/OpalDesk/releases/latest). Use matching host and receiver versions, and reactivate the engine after updating the host. Choose beta packages by build and platform.

## Quick start

1. Install the OpalDesk host and follow its activation guide. Use Shizuku/Sui if configured, or choose on-device Wireless Debugging or computer ADB.
2. Choose a work mode on the host:
   - **Local:** Start the workstation on this device and open apps from the launcher.
   - **USB-C monitor:** Connect a compatible DP Alt Mode device and start an external desktop or single-app view from the console.
   - **Casting:** Put both devices on the same local network. Open OpalCast, select the device, approve pairing, and start a desktop, mirroring, or single-app session.
3. Manage apps using the Dock, window menus, or shortcuts. The phone controls can switch between trackpad, Air Mouse, and Touch View.

See the [full user guide (Chinese)](docs/USER_GUIDE.md) for activation, casting setup, and troubleshooting.

## Plugins and experimental features

Ordinary LAN casting needs no plugin. Official plugins are installed and updated independently:

- **Moonlight** and **IPv6 remote access**.
- **CarPlay, ICCOA CarLink, and AirPlay:** still experimental.
- **Input Lab** (gamepad mapping, remote controls, etc.): beta channel only.

[Plugin guide](plugins/README.md) · [Input Lab](plugins/input-lab/README.md) · [Themes, widgets, and language packs](docs/EXTENSION_CENTER.md)

## Compatibility and troubleshooting

- The core workstation does not require Accessibility Service. Notifications, microphone, camera, Bluetooth, and receiver overlays require permissions only for their respective features. Pair only with trusted devices.
- External displays, refresh rates, codecs, secondary-display app launches, and cross-display input vary by hardware and Android ROM. Some apps and protected content cannot be displayed. There is no dedicated HarmonyOS support.
- Turning the screen off is not locking the phone. The Android 13+ experimental option only attempts to retain the connection where permitted by the system. Locked apps still require you to unlock the phone.

[FAQ and troubleshooting (Chinese)](docs/USER_GUIDE.md#8-常见问题) · [Peripheral routing](docs/native-peripheral-routing.md) · [Device trust](docs/device-trust.md) · [Report an issue](https://github.com/lengsukq/OpalDesk/issues)

## Development and contributions

Issues and pull requests are welcome. Start with the [development and verification guide](docs/DEVELOPMENT.md) and run builds and tests appropriate to your changes.

[Window engine](docs/ANDROID_WINDOW_ENGINE_DESIGN.md) · [Stage Manager](docs/STAGE_MODE.md) · [Cast protocol](shared/opalcast/README.md) · [Plugin SDK](plugins/REGISTRATION.md)

## License

[MIT License](LICENSE). OpalDesk evolved independently from early external-display work in [ExtBridge](https://github.com/duppjuzo/ExtBridge), with its own package identity, version line, and implementation. See the [third-party notices](THIRD_PARTY_NOTICES.md).
