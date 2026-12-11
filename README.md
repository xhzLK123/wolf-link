# Wolf Link · 列车 × 郊狼

纯客户端 Fabric 模组：在本地观察 StarRailExpress 对玩家可见的受击、观战和死亡状态，并通过内置 WebSocket 服务让郊狼官方 App 扫码连接设备。

- Minecraft 1.21.1 / Fabric / Java 21
- 只安装在需要联动的客户端，**服务器不需要安装本模组**
- 受击、被击杀效果分别配置强度、持续时间、冷却和 A/B 通道
- `/wolf` 控制面板、官方 App 扫码配对、默认模拟模式和立即停止
- 122 项自动化规格验证通过，包含面板时序、三种扫码内容生成/解码与 App 回环连接；尚未完成游戏整合包及实体设备实测

完整安装与使用步骤见 **[中文说明](README.zh-CN.md)**。

```bat
build.cmd
test.cmd
```

产物：`mod/build/libs/wolf-link-1.0.2.jar`。源码使用 [GPL-3.0-only](LICENSE)，第三方声明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
