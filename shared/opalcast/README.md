# OpalCast TCP 帧契约

`wire.json` 是协议版本、帧头、负载上限和帧编号的基准。生产端仍用各自的编译期常量，不在运行时读取 JSON。Windows 与 Web 共用 `site/cast/js/protocol.js`。开关和能力协商不在这个契约内：`omittedDeclarations` 只列出某文件中没有声明的编号，不代表该端不支持对应能力。

新增或调整帧时，先更新规范，再用 `python3 scripts/verify-opalcast-wire.py --emit swift` 查看该端的声明，人工核对并同步到源码。可选端为 `host`、`android`、`swift`、`web`。生成命令只写标准输出，不覆盖文件。协议版本还需与根 Gradle 构建配置保持一致。

`test-vectors/frames.tsv` 中每一行依次为帧名、十进制编号、标志、微秒时间戳、Base64 负载（空负载用 `-`）、Base64 完整帧。修改编解码器时保留既有样本；新样本用独立方式核对字节，不要用待测编解码器直接刷新预期。

## 远程桌面主动结束

OpalCast v2 的 `DEVICE_STATE`（0x10）仍使用原有 JSON。主机确认用户退出当前
远程 DeX 桌面时，仅在这条主桌面连接的最后一帧附加 `"sessionEndReason":"dex_user_exit"`；
快照必须包含 `displayMode: 0`（DeX）。主机在有序写入终止帧后关闭连接，写入受阻时
仍会按超时关闭。未收到终止帧的客户端按普通网络中断处理。客户端只在当前已认证的主桌面
会话消费这个原因，返回设备页并取消该会话的重连。其他设备状态、独立应用、镜像与陪伴通道
不受影响。旧客户端可忽略可选字段，不需要提升协议版本或修改帧编号。

在仓库根目录执行：

```sh
python3 scripts/verify-opalcast-wire.py
node --test site/cast/test/opalcast_wire_contract.test.mjs
bash scripts/verify-android.sh :bridge:test --tests '*OpalCastWireContractTest' :receiver:testDebugUnitTest --tests '*OpalCastWireContractTest' --rerun-tasks
swift test --package-path macos/OpalDeskMac --filter OpalCastWireContractTests
```

独立 CI 检查前两项。Python 静态核对各端常量并按帧头格式独立校验向量；后三条命令调用真实编解码器。仅变更共享向量时也需重跑 Gradle 测试，避免复用旧结果。
