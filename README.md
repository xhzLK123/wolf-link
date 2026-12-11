# Wolf Link · 列车 × 郊狼

纯客户端 Fabric 模组：监听 Minecraft 伤害/生命值同步、列车确认淘汰和对局生命周期通知，通过内置 WebSocket 服务让郊狼官方 App 扫码连接设备。观战切换或画面变化本身不会触发效果。

- Minecraft 1.21.1 / Fabric / Java 21
- 只安装在需要联动的客户端，**服务器不需要安装本模组**
- 受击、被击杀效果分别配置强度、持续时间、冷却和 A/B 通道
- `/wolf` 控制面板、官方 App 扫码配对、默认模拟模式和立即停止
- 面板及 `/wolf status` 显示最近收到的游戏信号与未执行原因
- 128 项自动化规格验证通过；额外通过 Fabric Loader 真实目标类的 Mixin 加载检查，尚未完成列车整合包及实体设备的端到端实测

完整安装与使用步骤见 **[中文说明](README.zh-CN.md)**。

```bat
build.cmd
test.cmd
```

产物：`mod/build/libs/wolf-link-1.0.3.jar`。源码使用 [GPL-3.0-only](LICENSE)，第三方声明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
