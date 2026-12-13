# Daemon 依赖、会话和回归验证

## 包边界

一级包按 Java 源码中的导入和全限定名统计，包含 shared/plugins 中的宿主契约。root 表示 daemon 根包。完整边表在 [daemon-edges.txt](../scripts/baselines/daemon-edges.txt)。同包引用、反射和运行时调用不在静态图中。

| 调用方 | 原依赖 | 当前归属 |
|---|---|---|
| compositor | ipc、stream | WindowContract 定义窗口常量，Binder 保留数值别名，util 提供 JSON |
| input | stream | UHID 设备、协议和报告辅助类归 input |
| audio、video | stream | 麦克风与相机格式归各自子系统，AAC 配置在传输边界编码 |
| security | stream | HotspotAuthenticator 负责认证，BLE 只保留传输数据 |
| util、platform | stream | 直接使用 util.SimpleJson |

重构前 56 条边，重构后 49 条。移除 8 条，新增 compositor → util。唯一多包强连通分量从 12 个包缩为 9 个，security、util、video 已退出。

- root 仍连接配置、启动装配和各子系统。compositor、input、ipc、platform 仍通过命中目标、平台策略和 Binder 调用互相引用。
- stream 与 sink 仍共享编码输出和帧回调。audio 仍使用插件采集契约。plugin 保留 Moonlight 旧版资源适配和原生库检查。
- 新增边或恢复已删除的边会使检查失败。删除边后需同步删掉基线中的对应行。通用 projection SDK 不得引入其他宿主实现。包图变更需核对调用方和环的变化。

## 会话所有权

| 阶段 | 持有者 | 结束条件 |
|---|---|---|
| 桌面准入 | DesktopOwnership | 本地或物理桌面按 Binder 与 generation 释放。远程按会话 ID 完成 setup 和 disconnect。插件按独占 token 释放 |
| 传输 | RemoteSessionRegistry | 连接替换仅修改当前路由。旧连接退出登记且清理与准备均已返回，才允许外部独占投屏 |
| 远程准备 | OpalCastStandaloneSessionHandler | 登记前由准备流程持有编码器、显示和文件接收器。任何提前退出都回滚。登记后由 ActiveRemoteSession 接管 |
| 远程输入 | ActiveRemoteSession、PerDisplayInputRouter | 读取同一几何快照，先锁输入再锁几何。按键保留原目标。断开先阻止新输入，再释放该会话的键、鼠标和触摸 |
| 窗口 | CompositorEngine、VirtualDisplayPool | 关闭全部窗口时在场景锁内取走该批租约，锁外释放。新场景不属于旧批次。休眠仍按 LRU 和快照策略执行 |
| 剪贴板和文件 | RemoteClipboard、RemoteFileRequests | 交付前复核会话。每次请求单独持有 pull 和 offer，执行结束和入队失败均归还 |
| 插件 | ProjectionSessions、ProjectionSessionGate | close 可重试。排空超时或异常保留登记，旧回调必须同时匹配 owner 与对象身份 |

准入规则见 [桌面矩阵](DESKTOP_SESSION_MATRIX.md)。本地、外接直通以及编码输出继续使用各自路径。窗口拖动、原生事件和编码回调不查询新协议或增加 Binder 往返。独立清理步骤失败时记录诊断并继续，不能把失败视为已确认排空。

## 本地检查

在仓库根目录运行。Android 验证脚本使用本机外置依赖目录，其他机器可用同名 Gradle 任务。

~~~bash
bash scripts/verify-android.sh :bridge:test :helper:testDebugUnitTest :receiver:testDebugUnitTest :helper:assembleDebug :receiver:assembleDebug
python3 scripts/check-file-lines.py
python3 scripts/verify-architecture.py --classes bridge/build/classes/java/main
python3 scripts/verify-opalcast-wire.py
python3 scripts/plugin-policy.py
python3 scripts/test-build-plugins.py
python3 scripts/test-release-isolation.py
python3 scripts/test-cast-soak.py
node --test site/cast/test/*.test.mjs
swift test --package-path macos/OpalDeskMac
bash scripts/verify-official-plugin-build.sh --keep-lab
bash scripts/verify-moonlight-core.sh
bash scripts/verify-android.sh :bridge:testGameStreamEnetNative :bridge:testGameStreamAudioSoak -PgameStreamSoakSeconds=60
bash scripts/cast-benchmark.sh
~~~

源码行数检查覆盖 Git 已跟踪和未忽略的新建第一方源码，每个文件必须少于 800 行，无历史豁免。范围包括测试、构建脚本、网页、配置和本地化资源。第三方 vendor、ENet、Opus 和构建产物不计入，具体扩展名见 [检查脚本](../scripts/check-file-lines.py)。

Java 和 Kotlin 的 Binder 版本、描述符、事务编号与窗口常量应一致。事务 60 已退役。编译后使用 javap 比对 SDK 的公开签名、继承关系、常量和 JVM 描述符。只有经过兼容性审查才可变更基线。查看候选结果可使用 --print-graph . 或 --print-abi --classes bridge/build/classes/java/main。

JVM 基准以 1024 次操作为一批，预热 200 批，采样 501 批。每列是各批次单次平均耗时的分位数，单位 ns。比较时在同一机器和 JDK 上交错执行两版各五次，取各列中位数。共享 CI 仅报告耗时趋势。窗口移动零 resize、缓冲区身份、有效长度、归还次数、队列顺序和租约隔离由确定性检查约束。

## 真机基准与多设备长稳

先在测试设备建立指定投屏。使用 adb devices 确认序列号，使用 adb -s "$PEER" shell dumpsys SurfaceFlinger --list 确认与目标画面对应的图层。使用连续运动内容，保持网络、设备、分辨率、刷新率和编码设置一致。脚本不会改变设备配对或系统设置。每次选择新的输出目录。

~~~bash
python3 scripts/cast-soak.py --host "$HOST" --peer "$PEER" --profile benchmark \
  --scenario wifi-desktop-h264-1080p60 --layer-device "$PEER" --layer "$LAYER" --out out/bench-base
python3 scripts/cast-soak.py --host "$HOST" --peer "$PEER" --profile benchmark \
  --scenario wifi-desktop-h264-1080p60 --layer-device "$PEER" --layer "$LAYER" \
  --baseline out/bench-base/report.json --out out/bench-current
python3 scripts/cast-soak.py --host "$HOST" --peer "$PEER" --peer "$SECOND" \
  --profile soak --scenario desktop-companion --out out/soak-pair
~~~

- benchmark 默认预热 30 秒，每次 120 秒，共 5 次。按接收端 SurfaceFlinger 实际呈现时间去重。帧率中位数下降超过 5% 或帧间隔 P95 上升超过 10% 标记 review，退出码 2。宿主首帧耗时只从编码器准备起算。队列丢弃和积压是会话结束时的计数，不等同于屏幕掉帧。外接直通应选主机上的原生图层。
- smoke、regression、soak、extended 分别为 10 分钟、1 小时、8 小时、24 小时。--seconds、--repeat 和 --interval 可覆盖时长、轮数及资源采样间隔。资源 CSV 记录 PID、RSS、线程、FD、进程 CPU 和显示数。FD 无权限时留空。仅提取白名单日志指标，未开启 Daemon 日志或未经历启停时相应指标可能缺失。
- 可选 --mcp-port 8766 --cycle 60 在已授权的本地 MCP 上周期性检查运行时。令牌来自 OPALDESK_MCP_TOKEN。追加 --window ID 仅对指定测试浮窗执行最大化和恢复。可选 --driver 指向测试台已有的可执行程序，依次收到 start、cycle、stop，后续位置参数为场景名、主机序列号及各 Android 对端序列号。退出非零表示场景失败。常规检查无需此参数。
- 依次覆盖 USB、局域网、桌面、镜像、独立应用、DP/HDMI 和可用插件。编码输出按设备能力覆盖 H.264、HEVC、AV1，1080p60、1440p60 与高刷。回归轮次由测试台或人工执行重连、旋转、改变尺寸和唤醒。macOS 与 Windows/Web 需要独立接收端操作及观测，不能将主机采样当成这些端的呈现数据。
- 离线标记 not_run，进程重启、数据残缺或执行失败标记 incomplete。monitor_only 只表示资源采集完成，sampled 只表示已取得呈现样本。验收还需核对真实场景、输入目标、会话恢复、异常记录和多轮资源是否持续增长。
