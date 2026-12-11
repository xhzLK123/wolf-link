package dev.wolflink.client;

import java.util.function.Consumer;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public final class WolfCommands {
    private WolfCommands() { }

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        var root = literal("wolf").executes(context -> {
            client().openControlPanel();
            return 1;
        });
        root.then(literal("connect").executes(context -> run(() -> client().connect())));
        root.then(literal("disconnect").executes(context -> run(() -> client().disconnect())));
        root.then(literal("enable").executes(context -> run(() -> client().enable(true))));
        root.then(literal("disable").executes(context -> run(() -> client().enable(false))));
        root.then(literal("arm").executes(context -> run(() -> client().arm())));
        root.then(literal("stop").executes(context -> run(() -> client().stop())));
        root.then(literal("reload").executes(context -> run(() -> client().reload())));
        root.then(literal("address").executes(context -> run(() -> client().showSocketAddress())));
        root.then(literal("status").executes(context -> run(() -> {
            WolfLinkClient.tell(client().status() + " · " + client().engine().reason());
            WolfLinkClient.tell(client().eventStatus());
        })));
        root.then(literal("mode")
                .then(literal("simulation").executes(context -> change(config -> config.simulation = true)))
                .then(literal("app").executes(context -> change(config -> config.simulation = false))));
        root.then(literal("host").then(argument("address", StringArgumentType.word()).executes(context ->
                change(config -> config.advertisedHost = StringArgumentType.getString(context, "address")))));
        root.then(literal("port").then(argument("port", IntegerArgumentType.integer(1024, 65535)).executes(context ->
                change(config -> config.port = IntegerArgumentType.getInteger(context, "port")))));
        root.then(literal("limit").then(argument("strength", IntegerArgumentType.integer(0, 100)).executes(context ->
                change(config -> {
                    config.limit = IntegerArgumentType.getInteger(context, "strength");
                    config.hurtStrength = Math.min(config.hurtStrength, config.limit);
                    config.deathStrength = Math.min(config.deathStrength, config.limit);
                }))));
        root.then(literal("channels")
                .then(literal("a").executes(context -> channels(true, false)))
                .then(literal("b").executes(context -> channels(false, true)))
                .then(literal("both").executes(context -> channels(true, true))));
        var effects = literal("effect");
        var tests = literal("test");
        for (String event : new String[]{"hurt", "death"}) {
            tests.then(literal(event).executes(context -> run(() -> client().simulate(event))));
            effects.then(literal(event).then(argument("strength", IntegerArgumentType.integer(0, 100))
                    .then(argument("milliseconds", IntegerArgumentType.integer(100, 5000)).executes(context ->
                            change(config -> {
                                int strength = IntegerArgumentType.getInteger(context, "strength");
                                int duration = IntegerArgumentType.getInteger(context, "milliseconds");
                                if (event.equals("hurt")) {
                                    config.hurtStrength = strength;
                                    config.hurtMillis = duration;
                                } else {
                                    config.deathStrength = strength;
                                    config.deathMillis = duration;
                                }
                            })))));
        }
        root.then(effects);
        root.then(tests);
        dispatcher.register(root);
    }

    private static WolfLinkClient client() { return WolfLinkClient.instance; }

    private static int channels(boolean a, boolean b) {
        return change(config -> { config.channelA = a; config.channelB = b; });
    }

    private static int change(Consumer<ClientConfig> operation) {
        return run(() -> {
            ClientConfig next = client().config().copy();
            operation.accept(next);
            client().setConfig(next);
            WolfLinkClient.tell("配置已保存，输出已停用；请按需重新连接、启用输出");
        });
    }

    private static int run(Runnable operation) {
        try {
            operation.run();
            return 1;
        } catch (IllegalArgumentException error) {
            WolfLinkClient.tell(error.getMessage());
            return 0;
        }
    }
}
