package dev.wolflink.transport;

import dev.wolflink.core.EffectEngine;
import org.java_websocket.WebSocket;
import org.java_websocket.drafts.Draft_6455;
import org.java_websocket.exceptions.InvalidDataException;
import org.java_websocket.framing.Framedata;
import org.java_websocket.framing.PingFrame;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.handshake.ServerHandshakeBuilder;
import org.java_websocket.server.WebSocketServer;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Single-use, single-peer embedded DG-Lab App transport. Construction never opens a socket.
 * The QR contains a bearer secret: share it only with the person operating the device.
 * A failed/disconnected instance cannot pair again; the user must explicitly connect anew.
 */
public final class AppBridge implements EffectEngine.Output, AutoCloseable {
    public static final int DEFAULT_PORT = 2060;
    private static final long PULSE_NANOS = TimeUnit.MILLISECONDS.toNanos(100);
    private static final int MAX_MESSAGES_PER_SECOND = 64;

    // V3 JSON heartbeats are server notifications, not a documented request/response.
    // WebSocket control Ping/Pong supplies transport liveness instead.
    record Timeouts(long heartbeatMillis, long peerMillis, long outputMillis, long bindingMillis) {
        Timeouts {
            if (heartbeatMillis < 25 || peerMillis <= heartbeatMillis * 2
                    || outputMillis < 100 || bindingMillis < 100) {
                throw new IllegalArgumentException("Invalid transport timeouts");
            }
        }
    }

    private final Object gate = new Object();
    private final int port;
    private final boolean simulation;
    private final String token = UUID.randomUUID().toString();
    private final String socketUrl;
    private final String pairingUrl;
    private final String encodedPairingUrl;
    private final Timeouts timeouts;
    private final StrengthAcknowledgements acknowledgements = new StrengthAcknowledgements();
    private volatile boolean ready;
    private volatile long generation;
    private volatile String status;
    private boolean started;
    private boolean closed;
    private boolean failed;
    private boolean bound;
    private boolean reported;
    private boolean zeroed;
    private boolean stopPending;
    private boolean closePeerPending;
    private boolean waitingPong;
    private WebSocket peer;
    private String appId;
    private Listener listener;
    private ScheduledExecutorService worker;
    private int softA;
    private int softB;
    private int wantedA;
    private int wantedB;
    private int requestedA;
    private int requestedB;
    private long openedAt;
    private long lastApplyAt;
    private long lastPulseAt;
    private long lastPingAt;
    private long lastPongAt;
    private long pingSequence;
    private long pendingPing;
    private long rateWindow;
    private int receivedInWindow;
    private long simulatedApplications;
    private long simulatedStops;
    private int simulatedStrengthA;
    private int simulatedStrengthB;

    public AppBridge(int port, String advertisedHost, boolean simulation) {
        this(port, advertisedHost, simulation, new Timeouts(1000, 4000, 350, 5000));
    }

    AppBridge(int port, String advertisedHost, boolean simulation, Timeouts timeouts) {
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Port must be 1..65535");
        if (advertisedHost == null || advertisedHost.isBlank()
                || advertisedHost.equals("0.0.0.0") || advertisedHost.equals("::")
                || advertisedHost.equals("[::]")) {
            throw new IllegalArgumentException("Advertise a reachable host, not a wildcard address");
        }
        this.port = port;
        this.simulation = simulation;
        this.timeouts = timeouts;
        try {
            URI socket = new URI("ws", null, advertisedHost, port, "/" + token, null, null);
            if (socket.getHost() == null || socket.getPort() != port || socket.getUserInfo() != null
                    || !socket.getPath().equals("/" + token) || socket.getQuery() != null || socket.getFragment() != null) {
                throw new IllegalArgumentException("Invalid advertised host");
            }
            socketUrl = socket.toASCIIString();
            String prefix = "https://www.dungeon-lab.com/app-download.php#DGLAB-SOCKET#";
            pairingUrl = prefix + socketUrl;
            encodedPairingUrl = prefix + URLEncoder.encode(socketUrl, StandardCharsets.UTF_8).replace("+", "%20");
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Invalid advertised host", e);
        }
        ready = simulation;
        status = simulation ? "模拟模式，未监听端口" : "尚未连接";
    }

    /** Explicit user action only; starts asynchronously and reports bind failures through status/generation. */
    public void start() {
        synchronized (gate) {
            if (closed || failed) throw new IllegalStateException("Create a new bridge to reconnect");
            if (started) return;
            started = true;
            if (simulation) return;
            status = "正在启动 App 连接";
            listener = new Listener();
            worker = Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "wolf-link-app-watchdog");
                thread.setDaemon(true);
                return thread;
            });
            worker.scheduleWithFixedDelay(this::pump, 0, 25, TimeUnit.MILLISECONDS);
            listener.start();
        }
    }

    @Override
    public boolean ready() { return ready; }

    @Override
    public void apply(int strengthA, int strengthB) {
        synchronized (gate) {
            try {
                AppProtocol.requireStrength(strengthA);
                AppProtocol.requireStrength(strengthB);
            } catch (IllegalArgumentException e) {
                if (!simulation) failLocked("输出强度非法，已停止，请重新连接");
                throw e;
            }
            if (closed || !ready) return;
            if (simulation) {
                simulatedApplications++;
                simulatedStrengthA = strengthA;
                simulatedStrengthB = strengthB;
                zeroed = strengthA == 0 && strengthB == 0;
                updateSimulationStatusLocked();
                return;
            }
            if (strengthA == 0 && strengthB == 0) {
                stopLocked();
                return;
            }
            wantedA = strengthA;
            wantedB = strengthB;
            requestedA = Math.min(strengthA, Math.min(softA, AppProtocol.MAX_STRENGTH));
            requestedB = Math.min(strengthB, Math.min(softB, AppProtocol.MAX_STRENGTH));
            if (requestedA == 0 && requestedB == 0) {
                stopLocked();
                return;
            }
            lastApplyAt = System.nanoTime();
            zeroed = false;
        }
    }

    /** Coalesces repeated stops into one finite four-message clear/zero batch. Never waits for I/O. */
    @Override
    public void stop() {
        synchronized (gate) {
            if (closed) return;
            stopLocked();
        }
    }

    private void stopLocked() {
        wantedA = wantedB = requestedA = requestedB = 0;
        if (simulation) {
            if (!zeroed) simulatedStops++;
            simulatedStrengthA = simulatedStrengthB = 0;
            zeroed = true;
            updateSimulationStatusLocked();
        } else if (bound && !zeroed) {
            stopPending = true;
        }
    }

    @Override
    public void close() {
        Listener server;
        ScheduledExecutorService scheduler;
        WebSocket closing;
        synchronized (gate) {
            if (closed) return;
            stopLocked();
            closed = true;
            ready = false;
            generation++;
            status = "连接已关闭";
            // send() only enqueues bounded frames; it does not wait for the network.
            sendSafetyLocked();
            closing = peer;
            server = listener;
            scheduler = worker;
        }
        if (scheduler != null) scheduler.shutdownNow();
        // Library close callbacks hold the socket monitor while entering gate. Never reverse that order.
        if (closing != null) closing.close(1000, "closed");
        if (server != null) {
            try {
                // One peer only. The selector join is bounded to 1 ms; no long game-thread wait.
                server.stop(1);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public long sessionGeneration() { return generation; }
    public String socketUrl() { return socketUrl; }
    public String pairingUrl() { return pairingUrl; }
    public String encodedPairingUrl() { return encodedPairingUrl; }
    public String status() { return status; }
    public boolean simulation() { return simulation; }

    long simulatedApplications() { synchronized (gate) { return simulatedApplications; } }
    long simulatedStops() { synchronized (gate) { return simulatedStops; } }

    private void updateSimulationStatusLocked() {
        status = "模拟 A " + simulatedStrengthA + " / B " + simulatedStrengthB
                + "，输出 " + simulatedApplications + " 次 / 停止 " + simulatedStops + " 次";
    }

    private void failLocked(String message) {
        if (closed || failed) return;
        failed = true;
        ready = false;
        generation++;
        status = message;
        wantedA = wantedB = requestedA = requestedB = 0;
        if (bound) {
            zeroed = false;
            stopPending = true;
        }
        closePeerPending = true;
    }

    private void pump() {
        WebSocket closing;
        synchronized (gate) {
            closing = pumpLocked();
        }
        if (closing != null) closing.close(1008, "session_stopped");
    }

    private WebSocket pumpLocked() {
        if (closed) return null;
        try {
            long now = System.nanoTime();
            if (peer != null && !failed) {
                if (!reported && now - openedAt > millis(timeouts.bindingMillis())) {
                    failLocked("App 绑定或上限反馈超时，请重新连接");
                } else if (now - lastPongAt > millis(timeouts.peerMillis())) {
                    failLocked("App 心跳超时，已停止，请重新连接");
                } else if (acknowledgements.expired(now)) {
                    failLocked("App 强度确认超时，已停止，请重新连接");
                } else if ((requestedA != 0 || requestedB != 0)
                        && now - lastApplyAt > millis(timeouts.outputMillis())) {
                    failLocked("输出调度超时，已停止，请重新连接");
                }
            }
            boolean sentSafety = stopPending;
            sendSafetyLocked();
            if (closePeerPending) {
                closePeerPending = false;
                return peer;
            }
            if (failed || sentSafety || peer == null || !peer.isOpen()) return null;
            if (now - lastPingAt >= millis(timeouts.heartbeatMillis()) && !waitingPong) {
                if (peer.hasBufferedData()) {
                    failLocked("App 发送拥塞，已停止，请重新连接");
                    return null;
                }
                pendingPing = ++pingSequence;
                PingFrame ping = new PingFrame();
                ping.setPayload(ByteBuffer.allocate(Long.BYTES).putLong(0, pendingPing));
                peer.sendFrame(ping);
                waitingPong = true;
                lastPingAt = now;
                if (bound) sendLocked("heartbeat", "200");
                return null;
            }
            if (!ready || (requestedA == 0 && requestedB == 0)
                    || now - lastPulseAt < PULSE_NANOS) return null;
            if (peer.hasBufferedData()) {
                failLocked("App 发送拥塞，已停止，请重新连接");
                return null;
            }
            // Always replace, never append a multi-frame waveform. Each channel has at most 100 ms.
            sendLocked("msg", AppProtocol.clear(1));
            sendLocked("msg", AppProtocol.clear(2));
            sendLocked("msg", AppProtocol.absolute(1, requestedA));
            sendLocked("msg", AppProtocol.absolute(2, requestedB));
            acknowledgements.sent(requestedA, requestedB, now);
            if (requestedA != 0) sendLocked("msg", AppProtocol.pulse(1));
            if (requestedB != 0) sendLocked("msg", AppProtocol.pulse(2));
            lastPulseAt = now;
            zeroed = false;
        } catch (RuntimeException e) {
            failLocked("App 通信异常，已停止，请重新连接");
        }
        return null;
    }

    private void sendSafetyLocked() {
        if (!stopPending) return;
        stopPending = false;
        zeroed = true;
        if (!bound || peer == null || !peer.isOpen()) return;
        try {
            sendLocked("msg", AppProtocol.clear(1));
            sendLocked("msg", AppProtocol.clear(2));
            sendLocked("msg", AppProtocol.absolute(1, 0));
            sendLocked("msg", AppProtocol.absolute(2, 0));
            acknowledgements.sent(0, 0, System.nanoTime());
        } catch (RuntimeException e) {
            failLocked("App 清零发送失败，请断开设备并重新连接");
        }
    }

    private void sendLocked(String type, String text) {
        peer.send(AppProtocol.encode(new AppProtocol.Message(type, appId, token, text)));
    }

    private void receiveLocked(WebSocket socket, String raw) {
        if (closed || failed || socket != peer) return;
        long now = System.nanoTime();
        if (now - rateWindow >= TimeUnit.SECONDS.toNanos(1)) {
            rateWindow = now;
            receivedInWindow = 0;
        }
        if (++receivedInWindow > MAX_MESSAGES_PER_SECOND) {
            failLocked("App 消息过于频繁，已停止，请重新连接");
            return;
        }
        try {
            AppProtocol.Message data = AppProtocol.decode(raw);
            if (!AppProtocol.uuid(data.clientId()) || !token.equals(data.targetId())
                    || token.equalsIgnoreCase(data.clientId())) {
                throw new IllegalArgumentException("Binding identity");
            }
            if (!bound) {
                if (!data.type().equals("bind") || !data.message().equals("DGLAB")) {
                    throw new IllegalArgumentException("Expected App bind");
                }
                appId = data.clientId();
                bound = true;
                generation++;
                status = "App 已绑定，等待零强度及软上限反馈";
                sendLocked("bind", "200");
                stopPending = true;
                zeroed = false;
                sendSafetyLocked();
                return;
            }
            if (!appId.equals(data.clientId())) throw new IllegalArgumentException("App identity changed");
            if (data.type().equals("heartbeat") && data.message().equals("200")) return;
            if (data.type().equals("break") || data.type().equals("error")) {
                failLocked("App 已结束连接，请重新连接");
                return;
            }
            if (!data.type().equals("msg")) throw new IllegalArgumentException("Unexpected message type");
            if (data.message().startsWith("strength-")) {
                acceptStrengthLocked(AppProtocol.strength(data.message()));
            } else if (!data.message().matches("feedback-[0-9]")) {
                throw new IllegalArgumentException("Unexpected App message");
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            failLocked("App 协议或强度反馈异常，已停止，请重新连接");
        }
    }

    private void acceptStrengthLocked(AppProtocol.Strength report) {
        int nextA = Math.min(wantedA, Math.min(AppProtocol.MAX_STRENGTH, report.softA()));
        int nextB = Math.min(wantedB, Math.min(AppProtocol.MAX_STRENGTH, report.softB()));
        if (!acknowledgements.accept(report)) {
            failLocked("App 实际强度超过请求或上限，已停止，请重新连接");
            return;
        }
        boolean changed = reported && (softA != report.softA() || softB != report.softB());
        softA = report.softA();
        softB = report.softB();
        requestedA = nextA;
        requestedB = nextB;
        reported = true;
        boolean nextReady = softA > 0 || softB > 0;
        if (ready && !nextReady) {
            failLocked("App 软上限为零，已停止，请重新连接");
            return;
        }
        if (changed) stopLocked();
        if (ready != nextReady || changed) generation++;
        ready = nextReady;
        status = ready ? "App 已连接，上限 A " + Math.min(softA, 100) + " / B " + Math.min(softB, 100)
                : "等待 App 设置非零软上限";
    }

    private static long millis(long value) { return TimeUnit.MILLISECONDS.toNanos(value); }

    private final class Listener extends WebSocketServer {
        Listener() {
            super(new InetSocketAddress("0.0.0.0", port), 1,
                    List.of(new Draft_6455(List.of(), AppProtocol.MAX_FRAME_BYTES)));
            setConnectionLostTimeout(0);
            setTcpNoDelay(true);
            setDaemon(true);
            setMaxPendingConnections(1);
        }

        @Override
        public ServerHandshakeBuilder onWebsocketHandshakeReceivedAsServer(
                WebSocket socket, org.java_websocket.drafts.Draft draft, ClientHandshake request)
                throws InvalidDataException {
            ServerHandshakeBuilder accepted = super.onWebsocketHandshakeReceivedAsServer(socket, draft, request);
            synchronized (gate) {
                if (closed || failed || peer != null || !request.getResourceDescriptor().equals("/" + token)) {
                    throw new InvalidDataException(1008, "pairing_rejected");
                }
                // Reserve before the upgrade finishes, so simultaneous handshakes cannot both succeed.
                peer = socket;
                long now = System.nanoTime();
                openedAt = lastPongAt = lastPingAt = rateWindow = now;
            }
            return accepted;
        }

        @Override
        public void onOpen(WebSocket socket, ClientHandshake request) {
            boolean rejected;
            synchronized (gate) {
                rejected = closed || failed || socket != peer;
                if (!rejected) {
                    generation++;
                    status = "等待 App 绑定";
                    try {
                        socket.send(AppProtocol.encode(new AppProtocol.Message("bind", token, "", "targetId")));
                    } catch (RuntimeException e) {
                        failLocked("App 握手发送失败，请重新连接");
                    }
                }
            }
            if (rejected) socket.close(1008, "pairing_rejected");
        }

        @Override
        public void onMessage(WebSocket socket, String raw) {
            synchronized (gate) { receiveLocked(socket, raw); }
        }

        @Override
        public void onMessage(WebSocket socket, ByteBuffer raw) {
            synchronized (gate) {
                if (socket == peer) failLocked("App 二进制消息被拒绝，请重新连接");
            }
        }

        @Override
        public void onWebsocketPong(WebSocket socket, Framedata frame) {
            super.onWebsocketPong(socket, frame);
            synchronized (gate) {
                if (closed || failed || socket != peer) return;
                ByteBuffer payload = frame.getPayloadData().duplicate();
                if (waitingPong && payload.remaining() == Long.BYTES && payload.getLong() == pendingPing) {
                    waitingPong = false;
                    lastPongAt = System.nanoTime();
                }
            }
        }

        @Override
        public void onClose(WebSocket socket, int code, String reason, boolean remote) {
            synchronized (gate) {
                if (socket != peer) return;
                if (!closed && !failed) failLocked("App 已断开，请手动重新连接");
                peer = null;
                ready = false;
                bound = false;
                waitingPong = false;
            }
        }

        @Override
        public void onError(WebSocket socket, Exception exception) {
            synchronized (gate) {
                if (socket == null || socket == peer) failLocked("App 网络错误，请重新连接");
            }
        }

        @Override
        public void onStart() {
            synchronized (gate) {
                if (!closed && !failed && peer == null) status = "等待 App 扫码连接";
            }
        }
    }
}
