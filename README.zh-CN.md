# Wolf Link · 列车 × 郊狼

纯客户端 Fabric 模组。它只在本地观察玩家自身可见的生命值、受伤动画、存活和观战状态，再通过内置 WebSocket 服务与郊狼官方 App 连接。App 负责蓝牙设备连接。整个实现使用 Java，不需要 Python、C# 或额外后台程序。

## 安装

目标环境：Minecraft **1.21.1**、Java **21**、Fabric Loader **0.19.3 或更高**、Fabric API **0.116.13+1.21.1 或兼容版本**。安装 StarRailExpress **4.5.0** 时，模组会利用其客户端可见的对局状态；StarRailExpress 不是本模组的硬性加载依赖。

将 `mod/build/libs/wolf-link-1.0.2.jar` **只放入需要联动的客户端**的 `mods` 目录。服务器不需要安装 Wolf Link；没有本模组的其他玩家不会受到影响。

**1.0.2 扫码兼容更新：** 默认二维码改用参考项目的原始 `ws://` 拼接格式，并提供“仅 Socket 地址”和官方编码格式两种备选。扫码界面直接显示完整 Socket 地址，可复制，也可用 `/wolf address` 查看；App 弹出“请输入网址”时，填写这个 `ws://...` 地址，不要填写 HTTPS 下载页链接。保留 1.0.1 的 `/wolf` 面板延迟打开修复。升级时退出游戏，移除旧版 Wolf Link JAR，换入 `wolf-link-1.0.2.jar` 后重启；不要同时保留多个版本。

本项目没有修改列车源码或替换其 JAR；也不包含、发布 Dungeon-Minecraft 的源码或列车整合包。

## 先使用模拟模式

首次运行默认 `simulation=true`、`enabled=false`，不会监听网络端口，也不会连接手机或设备。

1. 进入游戏后输入 `/wolf` 打开设置。
2. 保持“模拟”模式，点击“启动连接”和“联动：已关闭”以开启联动。
3. 点击“模拟受击”或“模拟被击杀”，观察状态。
4. 使用“立即停止”或 `/wolf stop` 随时停用输出。下一次输出需要重新手动启用。

模拟测试不依赖有效列车对局，只对模拟连接开放，不能借测试按钮直接触发实体设备。

## 使用官方 App 连接

1. 在手机上的郊狼官方 App 中连接设备。使用支持 Socket 扫码功能的 App；具体设备型号能否使用此功能取决于 App，本扩展未将 V2/V3 直接蓝牙兼容性视作已验证事实。
2. 电脑与手机连接同一局域网。打开 `/wolf`，切换“官方 App”模式，启动连接。
3. 打开“扫码连接”，在官方 App 的 **Socket V3** 入口扫码。默认使用兼容格式；若扫码后提示“请输入网址”，可点击界面的格式按钮切换为“仅 Socket”二维码再扫，或手动填写界面下方完整的 `ws://电脑局域网IP:2060/会话UUID`。同一按钮还可切换到官方文档的编码格式。**目前不实现 Socket V4 的握手，V4 入口不能直接使用。**
4. App 完成绑定，并向模组报告通道强度与软上限后，连接才可用于输出。实际输出同时受模组上限、效果强度和 App 通道软上限限制。
5. 进入列车有效对局，开启联动，再点击“启用输出”或输入 `/wolf arm`。重新连接、暂停、离开游戏、开始新局或修改配置后，都需要重新启用输出。
6. 停止使用时点击“立即停止”，再断开连接。

默认监听 TCP **2060**，只在手动启动 App 连接后监听。若系统询问防火墙权限，允许手机所在的专用局域网访问即可。连接不需要公网端口映射。

多网卡/VPN 环境可能选错自动 IP，可在设置里填写手机可访问的电脑 IPv4，或者执行 `/wolf host 192.168.1.10`，然后重新连接。二维码包含随机会话地址，应仅供本人使用；重新建立桥接会生成新地址。

## 效果与控制

默认参数：最大强度 **10**、受击强度 **5** 持续 **400ms**、被击杀强度 **8** 持续 **1000ms**、受击冷却 **600ms**、仅启用 A 通道。这些是 App 协议中的数值，不代表电流、电压或跨型号等效刺激量。

| 命令 | 作用 |
| --- | --- |
| `/wolf` | 打开控制面板、效果设置和二维码 |
| `/wolf connect` / `/wolf disconnect` | 启动或关闭本机桥接 |
| `/wolf enable` / `/wolf disable` | 开启或关闭联动 |
| `/wolf arm` | 手动启用输出，需要本地有效状态和就绪连接 |
| `/wolf stop` | 立即停止、清空效果并停用输出 |
| `/wolf status` | 查看当前连接与效果状态 |
| `/wolf address` | 查看供 App 手动输入的完整 Socket 地址 |
| `/wolf mode simulation` / `/wolf mode app` | 切换模式并断开旧连接 |
| `/wolf test hurt` / `/wolf test death` | 仅模拟模式可用 |
| `/wolf limit 10` | 设置总上限，范围 0–100 |
| `/wolf effect hurt 5 400` | 设置受击强度与毫秒时长 |
| `/wolf effect death 8 1000` | 设置被击杀强度与毫秒时长 |
| `/wolf channels a` / `b` / `both` | 选择输出通道 |
| `/wolf host 192.168.1.10` / `/wolf port 2060` | 修改局域网连接参数 |
| `/wolf reload` | 重新读取配置并停用输出 |

配置文件位于游戏实例 `config/wolf-link.json`。范围不合法、未知键或类型不正确时不启用输出；原有错误配置不会被自动覆盖。配置中不保存扫码密钥或已启用输出的状态。

## 客户端事件范围与限制

- 本版本不注册服务端入口、不注册 S2C 事件包，也不读取服务器私有事件。服务端不需要安装本模组。
- 安装列车模组时，通过客户端已有同步组件读取 `ACTIVE` 对局状态和本地角色信息，过滤大厅、未参战和已结束的对局；这些数据由列车原有协议提供，不需要服务器安装 Wolf Link。接口不兼容时关闭自动触发，不回退为无条件输出。
- 没有安装列车模组时，使用普通 Minecraft 本地玩家状态作为观察窗口，不识别列车对局。只有手动启用输出后才会联动。
- 本地玩家第一次进入有效、存活、非观战状态时只建立基线，不触发效果。生命值下降或受伤动画重新出现会产生 `hurt`；两种信号在 200ms 内合并，动画自然衰减不会触发新效果，随后仍受配置中的受击冷却限制。
- 本地玩家从存活/非观战变为死亡或观战时产生一次 `death`，同一淘汰不会重复触发；同帧死亡优先于受击。死亡效果最多保留 5 秒观察窗口，但对局结束或主动停止会立即取消。复活、换世界和恢复观察后需要手动重新启用输出。
- 观战切换是客户端可见信号，无法区分所有列车内部原因；角色技能造成的临时观战可能误触发。如果服务器已先同步对局结束，则最后一击可能不触发或被截断；优先停止，不继续猜测服务器内部事件。
- 角色的独立虚拟生命值若不改变客户端实体生命值或受伤动画，其**非致死受击不保证触发**；本地可见的最终死亡/观战切换仍可能触发被击杀效果。
- 暂停、退出世界、断线、桥接故障和调度超时会停止输出；连接恢复后不会自动恢复。新一轮观察需要重新启用输出。
- 效果到时清空波形并归零，保持就绪以接收下一次事件。停止命令会停用输出并归零。
- 每个脉冲帧限制为 100ms，并使用 App 协议清空队列与双通道绝对归零。进程被强制终止、操作系统/网络失联时，软件无法保证停止指令送达；App/设备自身的停止控制始终保留。

## 构建与测试

在本目录执行：

```bat
build.cmd
test.cmd
```

构建使用固定 Gradle 8.12、Loom 1.9.2、Java-WebSocket 1.6.0 和 ZXing core 3.5.3，不需要构建整套列车源码。`build.cmd` / `test.cmd` 将 Gradle 缓存和临时目录定向到父级项目目录，即本机 `D:\WOLF\.cache\gradle` 和 `D:\WOLF\.tmp`。产物位于 `mod/build/libs/`；源码包与测试报告也保留在项目内。构建通过后运行 `powershell -NoProfile -File .\package.ps1`，可将安装 JAR、源码 JAR、完整工程 ZIP、说明、许可证及 SHA-256 校验文件汇集到 `dist/`。

当前共有 **122 项自动化规格验证**通过，验证类按职责命名为 `ClientEventDetectorSpecification`、`ControlPanelOpenerSpecification`、`EffectEngineSpecification`、`AppBridgeSpecification`、`AppPairingSpecification`、`AppProtocolSpecification` 和 `StrengthAcknowledgementsSpecification`。使用模拟状态、模拟输出和本机假 App，只验证逻辑、握手与指令，不接触实体设备。游戏内安装、列车组件接口兼容性、实际状态识别和手机/设备配对仍需按上述步骤实机核验。

## 来源与许可

- StarRailExpress：`https://github.com/catmoon-train/StarRailExpress`，审查提交 `882094d3e595e8634f248aa892d3534f9e2e9185`。
- 郊狼 BLE 协议：`https://github.com/dungeonlab-open/dglab-bluetooth-protocol`，审查提交 `045720d5c5ee4879e25b7bad555c962f97ed423f`。
- 连接设计参考 Dungeon-Minecraft：`https://github.com/zly2006/Dungeon-Minecraft`，审查提交 `eba4072359e142d8291b9d4d2010b9858a6765eb`。该项目为 All Rights Reserved；本项目独立实现，没有复制其代码。
- App Socket 指令另对照官方 `dungeonlab-open/dglab-websocket-server` 文档及其指向的实现核对。

Wolf Link 新增代码采用 **GPL-3.0-only**，完整许可见 `LICENSE`。第三方库保留各自许可，随 JAR 以内嵌依赖形式提供；详见 `THIRD_PARTY_NOTICES.md`。
