# 统一投屏 SDK

## 已实现的宿主边界

插件拥有发现、认证、协议协商、会话编排、音视频封装及网络传输；宿主拥有系统权限、硬件资源与生命周期。通用 SDK 位于 `bridge/src/.../daemon/plugin/sdk/projection/`。

| 契约 / 实现 | 职责 |
| --- | --- |
| ProjectionExtension | 投屏插件公共元数据契约 |
| ProjectionResources | 宿主发放的独占显示、编码、PCM、原生输入能力 |
| ProjectionSession | 协议会话状态、几何、UID 同步、关闭与排空 |
| ProjectionDesktopResources | 实际虚拟显示、现有编码器、输入路由、音频租约 |
| ProjectionSessionGate / ProjectionSessions | 复用原有生命周期及外部会话引用，过期回调不能结束新会话 |
| DesktopOwnership / RemoteSessionRegistry | 原有全局准入与互斥租约；不是新增第二套仲裁器 |
| ProjectionCapabilities / ProjectionEncoderCapabilities | 实际硬件编码能力查询，与 GameStream SDP 解耦 |
| ProjectionNetwork / ProjectionNetworkLease | 选定网络和本地地址下的 TCP/UDP 能力，限量并随会话关闭 |

视频回调保留现有编码缓冲区、有效长度和 release callback，不增加逐帧 IPC 或中间拷贝；原生输入仍通过已有 per-display router。H.264/HEVC 的协商参数与 FEC、加密、包尺寸分开。PCM 维持 48 kHz stereo、UID 隔离和硬件时间戳。网络绑定不改变进程默认网络，CarPlay 在低频监视线程检查链路，媒体路径只读取缓存状态。

## 迁移

- Moonlight API2 使用通用资源、能力、会话接口。原 GameStreamDesktopResources / GameStreamEncoderCapabilities 仅保留 API1 二进制兼容入口；API2 使用真正的通用实现。协议协商、封装和输入解码仍在插件内。
- OpalCast 的 daemon-wide 外部会话断开、几何、占用判断及音频 UID 同步已改为共享会话入口，H.264/HEVC/AV1 视频回调统一经过 ProjectionVideoCallbacks，保留原协议配置字节、帧缓冲区和 release callback。现有多设备/镜像/独立窗口通道仍由原多会话架构管理，未强行套用独占 DeX 资源模型。尚未将 OpalCast 整体搬入插件。
- CarPlay 仅在插件目录保留专用适配，候选入口使用通用资源和网络；已将真实上游 iAP2 bring-up、已配对 RFCOMM 采用、严格预配置证书 pin、控制链路保活、已认证 AirPlay、选定网络 TCP/UDP、真实 timing socket、视频、PCM、HID 路径编入独立实验 DEX。自动 Wi-Fi 入网、ctrl 邀请/事件通道、可信车机描述符和安全呈现协调器尚未端到端集成。现有宿主显示是完整 DeX，不可直接在行车场景启用。
- 安装与注册仍使用现有签名和固定可信 ID。CarPlay 已登记为 API2 的本地签名实验包，支持版本、安装预检、设置检查和卸载；不自动下载、不自动启用、不进入生产发布列表。装载只依赖通用 ProjectionExtension 接口。Moonlight 与 IPv6 仍为正常发布 ID。协议特定配对/启动控制和真实车机联调仍需完成，不能据此宣称任意 ID 自动运行。
- 新 Moonlight API2 的签名元数据与实际入口必须一致；IPv6 仍为 API1。先发布支持 API2 的宿主再发布新 Moonlight 包。保留已有签名资产。未对真实旧版 DEX 做 ART 动态加载验证。

## 构建与验收

```bash
bash scripts/verify-android.sh :bridge:test :helper:testDebugUnitTest :helper:assembleDebug :bridge:dexMoonlightPlugin -PcarplayLab=true :carplay-lab:dexCarPlayLab
bash scripts/verify-official-plugin-build.sh --bridge-only
python3 scripts/test-build-plugins.py
git diff --check
```

CarPlay 采用 opt-in JVM JAR + R8 DEX 构建，解决 AGP AndroidLibrarySourceSet 类型冲突；使用当前 SDK 37.2/37、复用宿主 classpath，不打包宿主 SDK。可通过显式 --experimental-carplay 构建签名 OPL1 包；只有宿主信任的签名才可导入，临时测试签名不能用于生产宿主。插件实现不加入正式 APK 或自动生产发布。

通用 ProjectionSessions.launch 统一资源申请、构造、注册、启动及异常清理：构造失败关闭资源，启动失败由会话 drain，旧回调不能清除新会话。Moonlight 已使用此入口。ProjectionVideoCallbacksTest 验证三种编码的格式字节和 pooled buffer 引用完全一致。使用 scripts/verify-official-plugin-build.sh --device 可在一台已授权连接的 Android 设备上执行隔离 ART 加载检查；它不会安装 APK 或修改真实插件仓库。

本轮 `--device` 最终退出码 0：Moonlight API2（3 个设置）、IPv6 API1（6 个设置）、CarPlay API2（1 个设置）均实际通过 Android ART 签名包预检和动态加载。Bridge 574 项（568 通过、6 跳过），Helper 813 项全部通过，无失败/错误；Native ENet、临时签名包、Helper Debug APK、核心隔离、目录式构建测试与 git diff --check 均通过。实验产物已随脚本清理；未安装 APK、未启用车机连接，未完成真实车机协议及性能验收。

最终 Mac mini 构建成功：Bridge 574 个测试（568 通过，6 跳过），Helper 813 个全部通过，零错误失败；Moonlight DEX 604720 bytes。正式模式临时签名验证、Moonlight native ENet 测试、IPv6 打包和正式核心排除插件实现均通过；无生产签名或发布。新增实际 TCP/UDP loopback、过期会话回调、资源租约测试通过。真实安卓设备连接恢复，但未安装本轮 APK、未做硬件投屏性能或原厂车机验收。
