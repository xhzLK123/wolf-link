# Wolf Link · 列车 × 郊狼

为 StarRailExpress 提供受击、被击杀事件联动的独立 Fabric 模组。使用 Java 21，内置 WebSocket 服务，由郊狼官方 App 扫码连接设备。

- Minecraft 1.21.1 / Fabric / StarRailExpress 4.5.0
- 分别配置受击、被击杀的强度、持续时间与冷却
- A/B 通道选择、最大强度、主动停止、断线停用
- 游戏内 `/wolf` 控制面板、扫码配对和默认模拟模式
- 93 项自动化测试通过；尚未完成游戏整合包及实体设备实测

完整使用与安装步骤见 **[中文说明](README.zh-CN.md)**。

在 Windows、Java 21 环境中构建：

```bat
build.cmd
```

产物：`mod/build/libs/wolf-link-1.0.0.jar`。服务端与需要联动的客户端都应安装该模组及其前置。

```bat
test.cmd
```

源码使用 [GPL-3.0-only](LICENSE)。第三方来源和许可见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。参考项目与下载的依赖不包含在本仓库中。
