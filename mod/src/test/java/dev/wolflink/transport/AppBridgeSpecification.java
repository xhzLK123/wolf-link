package dev.wolflink.transport;

import org.java_websocket.WebSocket;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.framing.Framedata;
import org.java_websocket.handshake.ServerHandshake;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(15)
class AppBridgeSpecification {
    private static final AppBridge.Timeouts TEST_TIMES = new AppBridge.Timeouts(250, 2000, 2000, 2000);

    @Test
    void simulationNeverListensAndStopIsIdempotent() throws Exception {
        try (ServerSocket reserved = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
             AppBridge bridge = new AppBridge(reserved.getLocalPort(), "127.0.0.1", true)) {
            bridge.start();
            assertTrue(bridge.ready());
            assertTrue(bridge.simulation());
            bridge.apply(17, 8);
            assertTrue(bridge.status().contains("A 17 / B 8"));
            bridge.stop();
            bridge.stop();
            assertEquals(1, bridge.simulatedApplications());
            assertEquals(1, bridge.simulatedStops());
            assertTrue(bridge.status().contains("A 0 / B 0"));
            assertThrows(IllegalArgumentException.class, () -> bridge.apply(101, 0));
            assertTrue(bridge.ready());
        }
    }

    @Test
    void constructionDoesNotBindAndQrContainsIndependentRandomCapability() throws Exception {
        int port = freePort();
        try (AppBridge first = new AppBridge(port, "127.0.0.1", false);
             AppBridge second = new AppBridge(port, "127.0.0.1", false);
             ServerSocket available = new ServerSocket(port)) {
            assertFalse(first.ready());
            assertTrue(first.pairingUrl().startsWith("https://www.dungeon-lab.com/app-download.php#DGLAB-SOCKET#"));
            assertNotEquals(socketUrl(first).getPath(), socketUrl(second).getPath());
            assertEquals(4, UUID.fromString(socketUrl(first).getPath().substring(1)).version());
            assertEquals(port, available.getLocalPort());
        }
        assertThrows(IllegalArgumentException.class, () -> new AppBridge(0, "127.0.0.1", false));
        assertThrows(IllegalArgumentException.class, () -> new AppBridge(2060, "0.0.0.0", false));
        assertThrows(IllegalArgumentException.class, () -> new AppBridge(2060, "host/path", false));
    }

    @Test
    void realLoopbackRequiresFeedbackClampsCapsAndBoundsPulseAndStopTraffic() throws Exception {
        try (AppBridge bridge = start(TEST_TIMES); Probe app = connect(bridge, true)) {
            app.bind();
            assertFalse(bridge.ready());
            app.feedback(0, 0, 12, 0);
            await(bridge::ready);
            app.acknowledgeStrengths = true;
            assertTrue(bridge.status().contains("A 12 / B 0"));
            app.frames.clear();
            for (int i = 0; i < 5; i++) {
                for (int n = 0; n < 10; n++) bridge.apply(100, 100);
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(100));
            }
            List<Seen> observed = app.drain();
            List<Seen> pulse = observed.stream().filter(s -> s.frame.message().startsWith("pulse-")).toList();
            assertFalse(pulse.isEmpty());
            assertTrue(pulse.size() <= 6, "Repeated apply must not queue repeated pulses");
            assertTrue(pulse.stream().allMatch(s -> s.frame.message().matches("pulse-A:\\[\"[0-9A-F]{16}\"\\]")));
            for (int i = 1; i < pulse.size(); i++) {
                assertTrue(pulse.get(i).at - pulse.get(i - 1).at >= TimeUnit.MILLISECONDS.toNanos(75));
            }
            assertTrue(observed.stream().anyMatch(s -> s.frame.message().equals("strength-1+2+12")));
            assertTrue(observed.stream().anyMatch(s -> s.frame.message().equals("strength-2+2+0")));
            assertFalse(observed.stream().anyMatch(s -> s.frame.message().equals("strength-1+2+100")));
            assertTrue(observed.stream().allMatch(s -> s.frame.clientId().equals(app.appId)
                    && s.frame.targetId().equals(app.token)));
            app.frames.clear();
            long stoppingAt = System.nanoTime();
            for (int i = 0; i < 100; i++) bridge.stop();
            await(() -> app.frames.stream().anyMatch(s -> s.frame.message().equals("strength-2+2+0")));
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(150));
            List<Seen> stopped = app.drain().stream().filter(s -> s.at >= stoppingAt).toList();
            assertEquals(1, count(stopped, "clear-1"));
            assertEquals(1, count(stopped, "clear-2"));
            assertEquals(1, count(stopped, "strength-1+2+0"));
            assertEquals(1, count(stopped, "strength-2+2+0"));
            assertTrue(bridge.ready(), "An ordinary stop leaves the paired transport available");
        }
    }

    @Test
    void secondPeerAndWrongPathCannotDisplaceCurrentPair() throws Exception {
        try (AppBridge bridge = start(TEST_TIMES); Probe app = connect(bridge, true)) {
            pairReady(bridge, app, 25, 25);
            long generation = bridge.sessionGeneration();
            try (Probe second = new Probe(socketUrl(bridge), true);
                 Probe wrongPath = new Probe(new URI("ws://127.0.0.1:" + socketUrl(bridge).getPort()
                         + "/" + UUID.randomUUID()), true)) {
                second.connectBlocking(2, TimeUnit.SECONDS);
                wrongPath.connectBlocking(2, TimeUnit.SECONDS);
                await(() -> !second.isOpen() && !wrongPath.isOpen());
            }
            assertTrue(bridge.ready());
            assertEquals(generation, bridge.sessionGeneration());
        }
    }

    @Test
    void spoofedBindingTargetIsRejectedBeforeReadiness() throws Exception {
        try (AppBridge bridge = start(TEST_TIMES); Probe app = connect(bridge, true)) {
            long before = bridge.sessionGeneration();
            app.send(AppProtocol.encode(new AppProtocol.Message("bind", app.appId,
                    UUID.randomUUID().toString(), "DGLAB")));
            await(() -> bridge.sessionGeneration() > before);
            assertFalse(bridge.ready());
            await(() -> !app.isOpen());
            assertThrows(IllegalStateException.class, bridge::start);
        }
    }

    @Test
    void changedAppIdentityFailsAndClearsBothChannels() throws Exception {
        try (AppBridge bridge = start(TEST_TIMES); Probe app = connect(bridge, true)) {
            pairReady(bridge, app, 30, 30);
            app.frames.clear();
            long before = bridge.sessionGeneration();
            app.send(AppProtocol.encode(new AppProtocol.Message("msg", UUID.randomUUID().toString(),
                    app.token, "strength-0+0+30+30")));
            await(() -> bridge.sessionGeneration() > before && !bridge.ready());
            assertSafety(app);
            await(() -> !app.isOpen());
        }
    }

    @Test
    void actualStrengthAboveRequestedOrSoftwareCapFailsClosed() throws Exception {
        try (AppBridge bridge = start(TEST_TIMES); Probe app = connect(bridge, true)) {
            pairReady(bridge, app, 200, 200);
            bridge.apply(10, 5);
            app.waitFor(f -> f.message().equals("pulse-A:[\"0A0A0A0A14141414\"]"));
            app.frames.clear();
            app.feedback(11, 5, 200, 200);
            await(() -> !bridge.ready());
            assertSafety(app);
            assertTrue(bridge.status().contains("超过请求"));
        }
    }

    @Test
    void loweringSoftCapBelowActualFailsClosed() throws Exception {
        try (AppBridge bridge = start(TEST_TIMES); Probe app = connect(bridge, true)) {
            pairReady(bridge, app, 50, 50);
            bridge.apply(20, 0);
            app.waitFor(f -> f.message().startsWith("pulse-A:"));
            app.frames.clear();
            app.feedback(20, 0, 10, 50);
            await(() -> !bridge.ready());
            assertSafety(app);
        }
    }

    @Test
    void initialNonzeroActualAndZeroCapsCannotBecomeReady() throws Exception {
        try (AppBridge bridge = start(TEST_TIMES); Probe app = connect(bridge, true)) {
            app.bind();
            app.feedback(0, 0, 0, 0);
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(50));
            assertFalse(bridge.ready());
            app.frames.clear();
            app.feedback(1, 0, 20, 20);
            await(() -> bridge.status().contains("超过请求"));
            assertSafety(app);
            assertFalse(bridge.ready());
        }
    }

    @Test
    void engineSchedulingTimeoutClearsThenRequiresExplicitReconnect() throws Exception {
        AppBridge.Timeouts fast = new AppBridge.Timeouts(100, 1000, 150, 1000);
        try (AppBridge bridge = start(fast); Probe app = connect(bridge, true)) {
            pairReady(bridge, app, 30, 30);
            bridge.apply(10, 10);
            app.waitFor(f -> f.message().startsWith("pulse-B:"));
            app.frames.clear();
            await(() -> !bridge.ready());
            assertSafety(app);
            assertTrue(bridge.status().contains("调度超时"));
            assertThrows(IllegalStateException.class, bridge::start);
        }
    }

    @Test
    void missingPongTimesOutEvenWhenAppKeepsSendingReports() throws Exception {
        AppBridge.Timeouts fast = new AppBridge.Timeouts(50, 250, 1000, 1000);
        try (AppBridge bridge = start(fast); Probe app = connect(bridge, false)) {
            pairReady(bridge, app, 20, 20);
            app.frames.clear();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (bridge.ready() && System.nanoTime() < deadline) {
                app.feedback(0, 0, 20, 20);
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(30));
            }
            assertFalse(bridge.ready());
            assertSafety(app);
            assertTrue(bridge.status().contains("心跳超时"));
        }
    }

    @Test
    void invalidLargeAndBinaryMessagesCannotLeaveOutputReady() throws Exception {
        for (int attack = 0; attack < 3; attack++) {
            try (AppBridge bridge = start(TEST_TIMES); Probe app = connect(bridge, true)) {
                pairReady(bridge, app, 20, 20);
                if (attack == 0) app.send("{\"type\":\"msg\",\"type\":\"bind\"}");
                else if (attack == 1) app.send("x".repeat(AppProtocol.MAX_FRAME_BYTES + 1));
                else app.send(ByteBuffer.wrap(new byte[]{1, 2, 3}));
                await(() -> !bridge.ready());
                await(() -> !app.isOpen());
            }
        }
    }

    @Test
    void excessiveMessageRateFailsClosed() throws Exception {
        try (AppBridge bridge = start(TEST_TIMES); Probe app = connect(bridge, true)) {
            pairReady(bridge, app, 20, 20);
            for (int i = 0; i < 80 && app.isOpen(); i++) {
                app.send(AppProtocol.encode(new AppProtocol.Message("msg", app.appId, app.token, "feedback-0")));
            }
            await(() -> !bridge.ready());
            assertTrue(bridge.status().contains("过于频繁"));
        }
    }

    @Test
    void disconnectInvalidatesSessionAndOldQrCannotReconnect() throws Exception {
        try (AppBridge bridge = start(TEST_TIMES); Probe app = connect(bridge, true)) {
            pairReady(bridge, app, 20, 20);
            long before = bridge.sessionGeneration();
            app.closeBlocking();
            await(() -> !bridge.ready() && bridge.sessionGeneration() > before);
            try (Probe reconnect = new Probe(socketUrl(bridge), true)) {
                reconnect.connectBlocking(2, TimeUnit.SECONDS);
                assertFalse(reconnect.isOpen());
            }
        }
    }

    @Test
    void invalidEngineInputClearsOutputAndCloseReleasesPortQuickly() throws Exception {
        int port;
        AppBridge bridge = start(TEST_TIMES);
        port = socketUrl(bridge).getPort();
        try (bridge; Probe app = connect(bridge, true)) {
            pairReady(bridge, app, 25, 25);
            assertThrows(IllegalArgumentException.class, () -> bridge.apply(0, 101));
            await(() -> !bridge.ready());
            assertSafety(app);
            assertTimeout(Duration.ofMillis(250), bridge::close);
            bridge.close();
        }
        await(() -> portReleased(port));
    }

    private static boolean portReleased(int port) {
        try (ServerSocket available = new ServerSocket()) {
            available.setReuseAddress(true);
            available.bind(new InetSocketAddress("127.0.0.1", port));
            return available.getLocalPort() == port;
        } catch (java.io.IOException e) {
            return false;
        }
    }

    @Test
    void delayedOldFeedbackDuringDownshiftAndStopHasOnlyABoundedAllowance() throws Exception {
        try (AppBridge bridge = start(TEST_TIMES); Probe app = connect(bridge, true)) {
            pairReady(bridge, app, 30, 30);
            app.acknowledgeStrengths = false;
            bridge.apply(10, 0);
            app.waitFor(f -> f.message().equals("strength-1+2+10"));
            app.feedback(10, 0, 30, 30);
            bridge.apply(5, 0);
            app.waitFor(f -> f.message().equals("strength-1+2+5"));
            app.feedback(10, 0, 30, 30); // delayed report from the previously sent command
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(35));
            assertTrue(bridge.ready(), "A normal delayed report must not disconnect the App");
            app.feedback(5, 0, 30, 30);
            bridge.stop();
            app.waitFor(f -> f.message().equals("strength-2+2+0"));
            app.feedback(5, 0, 30, 30); // already in flight when stop cleared both channels
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(35));
            assertTrue(bridge.ready());
            app.feedback(0, 0, 30, 30); // acknowledges the latest zero target, removing old allowances
            app.feedback(5, 0, 30, 30);
            await(() -> !bridge.ready());
            assertSafety(app);
            assertTrue(bridge.status().contains("超过请求"));
        }
    }

    @Test
    void staleReportsAndRepeatedCommandsCannotExtendStrengthAcknowledgementDeadline() throws Exception {
        try (AppBridge bridge = start(TEST_TIMES); Probe app = connect(bridge, true)) {
            pairReady(bridge, app, 30, 30);
            app.acknowledgeStrengths = false;
            bridge.apply(10, 0);
            app.waitFor(f -> f.message().equals("strength-1+2+10"));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (bridge.ready() && System.nanoTime() < deadline) {
                bridge.apply(10, 0);
                app.feedback(0, 0, 30, 30);
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(40));
            }
            assertFalse(bridge.ready());
            assertTrue(bridge.status().contains("强度确认超时"));
            assertSafety(app);
        }
    }

    private static long count(List<Seen> frames, String value) {
        return frames.stream().filter(s -> s.frame.message().equals(value)).count();
    }

    private static AppBridge start(AppBridge.Timeouts timeouts) throws Exception {
        AppBridge bridge = new AppBridge(freePort(), "127.0.0.1", false, timeouts);
        bridge.start();
        await(() -> bridge.status().contains("扫码"));
        return bridge;
    }

    private static Probe connect(AppBridge bridge, boolean answerPings) throws Exception {
        Probe app = new Probe(socketUrl(bridge), answerPings);
        assertTrue(app.connectBlocking(2, TimeUnit.SECONDS), () -> "App connect failed: " + app.failure);
        AppProtocol.Message greeting = app.waitFor(f -> f.type().equals("bind"));
        assertEquals(app.token, greeting.clientId());
        assertEquals("", greeting.targetId());
        assertEquals("targetId", greeting.message());
        return app;
    }

    private static void pairReady(AppBridge bridge, Probe app, int capA, int capB) throws Exception {
        app.bind();
        app.feedback(0, 0, capA, capB);
        await(bridge::ready);
        app.acknowledgeStrengths = true;
    }

    private static void assertSafety(Probe app) throws Exception {
        List<Seen> safety = new ArrayList<>();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (System.nanoTime() < deadline) {
            Seen frame = app.frames.poll(20, TimeUnit.MILLISECONDS);
            if (frame != null) safety.add(frame);
            if (count(safety, "clear-1") > 0 && count(safety, "clear-2") > 0
                    && count(safety, "strength-1+2+0") > 0 && count(safety, "strength-2+2+0") > 0) return;
        }
        fail("Missing clear/zero batch: " + safety);
    }

    private static URI socketUrl(AppBridge bridge) {
        String suffix = bridge.pairingUrl().substring(bridge.pairingUrl().indexOf("#DGLAB-SOCKET#") + 14);
        return URI.create(URLDecoder.decode(suffix, StandardCharsets.UTF_8));
    }

    private static int freePort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) { return socket.getLocalPort(); }
    }

    private static void await(BooleanSupplier condition) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(5));
        }
        assertTrue(condition.getAsBoolean(), "Timed out waiting for transport state");
    }

    private record Seen(long at, AppProtocol.Message frame) { }

    private static final class Probe extends WebSocketClient implements AutoCloseable {
        private final boolean answerPings;
        private final String appId = UUID.randomUUID().toString();
        private final String token;
        private final LinkedBlockingQueue<Seen> frames = new LinkedBlockingQueue<>();
        private volatile boolean acknowledgeStrengths;
        private volatile int capA;
        private volatile int capB;
        private int currentA;
        private int currentB;
        private volatile String failure = "";

        Probe(URI uri, boolean answerPings) {
            super(uri);
            this.answerPings = answerPings;
            token = uri.getPath().substring(1);
            setConnectionLostTimeout(0);
        }

        void bind() throws Exception {
            send(AppProtocol.encode(new AppProtocol.Message("bind", appId, token, "DGLAB")));
            waitFor(f -> f.type().equals("bind") && f.message().equals("200"));
            waitFor(f -> f.message().equals("strength-2+2+0"));
        }

        void feedback(int actualA, int actualB, int capA, int capB) {
            this.capA = capA;
            this.capB = capB;
            if (isOpen()) send(AppProtocol.encode(new AppProtocol.Message("msg", appId, token,
                    "strength-" + actualA + "+" + actualB + "+" + capA + "+" + capB)));
        }

        AppProtocol.Message waitFor(Predicate<AppProtocol.Message> match) throws Exception {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (System.nanoTime() < deadline) {
                Seen seen = frames.poll(20, TimeUnit.MILLISECONDS);
                if (seen != null && match.test(seen.frame)) return seen.frame;
            }
            throw new AssertionError("Expected App message was not received");
        }

        List<Seen> drain() {
            List<Seen> result = new ArrayList<>();
            frames.drainTo(result);
            return result;
        }

        @Override public void onOpen(ServerHandshake handshake) { }
        @Override public void onClose(int code, String reason, boolean remote) {
            failure = "close " + code + " " + reason;
        }
        @Override public void onError(Exception error) { failure = error.toString(); }
        @Override public void onMessage(String raw) {
            AppProtocol.Message message = AppProtocol.decode(raw);
            frames.add(new Seen(System.nanoTime(), message));
            if (!acknowledgeStrengths) return;
            if (message.message().startsWith("strength-1+2+")) {
                currentA = Integer.parseInt(message.message().substring("strength-1+2+".length()));
                feedback(currentA, currentB, capA, capB);
            } else if (message.message().startsWith("strength-2+2+")) {
                currentB = Integer.parseInt(message.message().substring("strength-2+2+".length()));
                feedback(currentA, currentB, capA, capB);
            }
        }
        @Override public void onWebsocketPing(WebSocket connection, Framedata frame) {
            if (answerPings) super.onWebsocketPing(connection, frame);
        }
    }
}
