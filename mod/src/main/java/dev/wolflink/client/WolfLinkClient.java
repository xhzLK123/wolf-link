package dev.wolflink.client;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import dev.wolflink.core.EffectEngine;
import dev.wolflink.transport.AppBridge;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class WolfLinkClient implements ClientModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("wolf_link");
    public static WolfLinkClient instance;
    private ClientConfig config;
    private EffectEngine engine;
    private final ClientEventDetector detector = new ClientEventDetector();
    private final ClientMatchContext matchContext = new ClientMatchContext();
    private final ControlPanelOpener panelOpener = new ControlPanelOpener(() ->
            Minecraft.getInstance().setScreen(new WolfLinkScreen(null)));
    private LocalPlayer observedPlayer;
    private ClientLevel observedLevel;
    private volatile AppBridge bridge;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "wolf-link-watchdog");
        thread.setDaemon(true);
        return thread;
    });
    private long demoUntil;
    private long connectionGeneration = -1;
    private volatile long networkEpoch;

    public static long now() { return System.nanoTime() / 1_000_000; }

    @Override
    public void onInitializeClient() {
        instance = this;
        String loadError = null;
        try {
            config = ClientConfig.load();
        } catch (IOException | RuntimeException error) {
            config = new ClientConfig();
            loadError = "配置加载失败，联动已关闭。原配置未覆盖：" + error.getMessage();
            LOGGER.error("Invalid Wolf Link configuration; defaults kept in memory", error);
        }
        engine = new EffectEngine(new EffectEngine.Output() {
            public boolean ready() { AppBridge current = bridge; return current != null && current.ready(); }
            public void apply(int a, int b) { AppBridge current = bridge; if (current != null) current.apply(a, b); }
            public void stop() { AppBridge current = bridge; if (current != null) current.stop(); }
        }, config.settings(), WolfLinkClient::now);
        engine.enable(config.enabled);
        final String startupError = loadError;
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            panelOpener.cancel();
            resetGame();
            if (startupError != null) tell(startupError);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            panelOpener.cancel();
            resetGame();
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            observeClientState(client);
            try {
                panelOpener.tick(client.player != null && client.level != null, client.screen == null);
            } catch (RuntimeException error) {
                LOGGER.error("Failed to open Wolf Link control panel", error);
                tell("控制面板创建失败，请检查 logs/latest.log 中的 Wolf Link 错误");
            }
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> WolfCommands.register(dispatcher));
        worker.scheduleAtFixedRate(this::stepOutput, 100, 100, TimeUnit.MILLISECONDS);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            disconnect();
            worker.shutdownNow();
        });
    }

    private void observeClientState(Minecraft client) {
        long time = now();
        if (client.player == null || client.level == null) {
            if (observedPlayer != null || observedLevel != null) resetGame();
            engine.heartbeat(false);
            return;
        }
        if (observedPlayer != client.player || observedLevel != client.level) {
            resetGame();
            observedPlayer = client.player;
            observedLevel = client.level;
        }
        boolean paused = client.isPaused() || client.screen instanceof PauseScreen;
        ClientMatchContext.State context = matchContext.read(client.player);
        ClientEventDetector.Observation observation = detector.observe(
                context.compatible(), paused, context.activeParticipant(), client.player.isAlive(),
                client.player.isSpectator(), client.player.getHealth(), time);
        if (observation.newLife()) engine.disarm("新的参战状态，请手动重新启用输出");
        boolean demo = config.simulation && time < demoUntil;
        engine.heartbeat(!paused && (demo || observation.outputScope()));
        if (observation.event() != ClientEventDetector.Event.NONE) {
            String event = observation.event() == ClientEventDetector.Event.DEATH ? "death" : "hurt";
            boolean executed = engine.trigger(event);
            detector.outcome(observation.source(), executed, engine.rejectionReason(event));
            if (executed) worker.execute(this::stepOutput);
        }
    }

    private boolean currentPacket(ClientPacketListener listener) {
        Minecraft client = Minecraft.getInstance();
        return client.isSameThread() && client.getConnection() == listener && client.player != null
                && client.player == observedPlayer && client.level == observedLevel
                && !client.isPaused() && !(client.screen instanceof PauseScreen);
    }

    public void onDamagePacket(ClientPacketListener listener, int entityId) {
        if (!currentPacket(listener) || Minecraft.getInstance().player.getId() != entityId) return;
        detector.damage(detector.generation(), now());
    }

    public void onHealthPacket(ClientPacketListener listener, float health) {
        if (!currentPacket(listener)) return;
        ClientMatchContext.State context = matchContext.read(Minecraft.getInstance().player);
        detector.health(detector.generation(), health, now(), context.deathAllowed());
    }

    public void onVanillaDeathPacket(ClientPacketListener listener, int playerId) {
        if (!currentPacket(listener) || Minecraft.getInstance().player.getId() != playerId) return;
        ClientMatchContext.State context = matchContext.read(Minecraft.getInstance().player);
        detector.death(detector.generation(), now(), "原版死亡通知", context.deathAllowed());
    }

    /** Called from the network thread; only immutable metadata crosses to the client thread. */
    public void onSrePayload(Connection connection, String path) {
        long epoch = networkEpoch;
        long receivedAt = now();
        Minecraft client = Minecraft.getInstance();
        client.execute(() -> {
            if (epoch != networkEpoch || now() - receivedAt > 1000 || client.getConnection() == null
                    || client.getConnection().getConnection() != connection || client.player == null
                    || client.level == null) return;
            switch (path) {
                case "on_game_started" -> {
                    detector.roundStarted();
                    demoUntil = 0;
                    engine.disarm("收到列车开局通知，请重新启用输出");
                    engine.heartbeat(false);
                }
                case "on_game_finished" -> {
                    detector.roundFinished();
                    demoUntil = 0;
                    engine.disarm("收到列车结束通知，输出已停止");
                    engine.heartbeat(false);
                }
                case "player_death" -> {
                    if (!currentPacket(client.getConnection())) return;
                    ClientMatchContext.State context = matchContext.read(client.player);
                    detector.death(detector.generation(), receivedAt, "列车确认淘汰通知", context.deathAllowed());
                }
                default -> { }
            }
        });
    }


    private void stepOutput() {
        try {
            AppBridge current = bridge;
            if (current != null) {
                long generation = current.sessionGeneration();
                if (generation != connectionGeneration) {
                    connectionGeneration = generation;
                    engine.disarm("连接发生变化，请手动重新启用输出");
                }
            }
            engine.step();
        } catch (RuntimeException error) {
            LOGGER.error("Wolf Link output stopped after failure", error);
            try { engine.disarm("输出异常，已停用"); } catch (RuntimeException ignored) { }
        }
    }

    private void resetGame() {
        networkEpoch++;
        detector.reset("游戏连接或玩家实例已重置");
        observedPlayer = null;
        observedLevel = null;
        demoUntil = 0;
        engine.heartbeat(false);
        engine.disarm("游戏连接已重置，请重新启用输出");
    }

    public void openControlPanel() {
        panelOpener.request();
    }

    public void showSocketAddress() {
        AppBridge current = bridge;
        if (current == null || current.simulation()) {
            tell("请先切换到 App 模式并启动连接");
            return;
        }
        tell("在 App 的 Socket V3 中输入完整地址：" + current.socketUrl());
    }

    public synchronized void connect() {
        if (bridge != null) {
            tell("当前连接仍存在，请先断开连接，再重新启动");
            return;
        }
        try {
            String host = config.simulation ? "127.0.0.1"
                    : (config.advertisedHost.isEmpty() ? findLanHost() : config.advertisedHost);
            AppBridge next = new AppBridge(config.port, host, config.simulation);
            next.start();
            bridge = next;
            connectionGeneration = next.sessionGeneration();
            tell(config.simulation ? "模拟连接已启动，可使用 /wolf test hurt 或 /wolf test death"
                    : "本机桥接已启动，在 /wolf 界面使用官方 App 扫码");
        } catch (Exception error) {
            LOGGER.error("Failed to start local App bridge", error);
            tell("连接启动失败：" + error.getMessage());
        }
    }

    public synchronized void disconnect() {
        if (engine != null) engine.disarm("连接已停止");
        AppBridge current = bridge;
        bridge = null;
        if (current != null) current.close();
        demoUntil = 0;
    }

    public void enable(boolean enabled) {
        config.enabled = enabled;
        engine.enable(enabled);
        save();
    }

    public void arm() {
        tell(engine.arm() ? "输出已启用；随时使用 /wolf stop 停止" : engine.reason());
    }

    public void stop() {
        demoUntil = 0;
        engine.disarm("已手动停止");
    }

    public void simulate(String event) {
        if (!config.simulation) {
            tell("测试只允许在模拟模式下运行");
            return;
        }
        if (!engine.enabled() || bridge == null || !bridge.ready()) {
            tell("请先启用联动并启动模拟连接");
            return;
        }
        demoUntil = now() + 5500;
        engine.heartbeat(true);
        if (engine.arm()) {
            engine.trigger(event);
            worker.execute(this::stepOutput);
            tell("模拟事件：" + event + "（不会连接设备）");
        }
    }

    public void setConfig(ClientConfig next) {
        next.validate();
        boolean reconnect = next.simulation != config.simulation || next.port != config.port
                || !next.advertisedHost.equals(config.advertisedHost);
        config = next;
        applyConfig(reconnect);
    }

    public void applyConfig(boolean reconnect) {
        config.validate();
        engine.configure(config.settings());
        engine.enable(config.enabled);
        if (reconnect) disconnect();
        save();
    }

    public void reload() {
        try {
            ClientConfig loaded = ClientConfig.load();
            disconnect();
            config = loaded;
            engine.configure(loaded.settings());
            engine.enable(loaded.enabled);
            tell("配置已重新加载；需要重新连接并启用输出");
        } catch (IOException | RuntimeException error) {
            stop();
            tell("配置无效，输出已停止：" + error.getMessage());
        }
    }

    private void save() {
        try { config.save(); }
        catch (IOException | RuntimeException error) {
            engine.disarm("配置保存失败，输出已停止");
            tell("配置保存失败：" + error.getMessage());
        }
    }

    public ClientConfig config() { return config; }
    public EffectEngine engine() { return engine; }
    public AppBridge bridge() { return bridge; }
    public String status() { AppBridge current = bridge; return current == null ? "未连接" : current.status(); }
    public String eventStatus() {
        return matchContext.compatible() ? detector.diagnostic() : "列车同步接口不兼容，自动事件已关闭；请检查 logs/latest.log";
    }

    public static void tell(String message) {
        Minecraft client = Minecraft.getInstance();
        if (client.player != null) client.player.displayClientMessage(Component.literal("[Wolf Link] " + message), false);
    }

    private static String findLanHost() throws IOException {
        for (NetworkInterface network : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!network.isUp() || network.isLoopback() || network.isVirtual()) continue;
            for (var address : Collections.list(network.getInetAddresses())) {
                if (address instanceof Inet4Address && address.isSiteLocalAddress()) return address.getHostAddress();
            }
        }
        throw new IOException("未找到局域网 IPv4 地址，请使用 /wolf host 设置手机可访问的地址");
    }
}
