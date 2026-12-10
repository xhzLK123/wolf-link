package dev.wolflink.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.wolflink.core.EffectEngine;
import net.fabricmc.loader.api.FabricLoader;

public final class ClientConfig {
    public static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("wolf-link.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public boolean enabled = false;
    public boolean simulation = true;
    public int port = 2060;
    public String advertisedHost = "";
    public int limit = 10;
    public int hurtStrength = 5;
    public int deathStrength = 8;
    public int hurtMillis = 400;
    public int deathMillis = 1000;
    public int cooldownMillis = 600;
    public boolean channelA = true;
    public boolean channelB = false;

    public EffectEngine.Settings settings() {
        return new EffectEngine.Settings(limit, hurtStrength, deathStrength, hurtMillis, deathMillis,
                cooldownMillis, channelA, channelB);
    }

    public void validate() {
        settings();
        if (port < 1024 || port > 65535) throw new IllegalArgumentException("端口必须在 1024–65535 之间");
        if (advertisedHost == null || (!advertisedHost.isEmpty()
                && !advertisedHost.matches("[A-Za-z0-9.-]{1,253}"))) {
            throw new IllegalArgumentException("发布地址只能填写 IPv4 或主机名");
        }
    }

    public static ClientConfig load() throws IOException {
        if (!Files.exists(FILE)) {
            ClientConfig result = new ClientConfig();
            result.save();
            return result;
        }
        // Gson's default primitive parsing accepts decimal truncation; require exact JSON types here.
        JsonObject object = JsonParser.parseString(Files.readString(FILE, StandardCharsets.UTF_8)).getAsJsonObject();
        for (var entry : object.entrySet()) {
            String key = entry.getKey();
            var value = entry.getValue();
            if (key.equals("enabled") || key.equals("simulation") || key.equals("channelA") || key.equals("channelB")) {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
                    throw new IllegalArgumentException(key + " 必须是布尔值");
                }
            } else if (key.equals("advertisedHost")) {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                    throw new IllegalArgumentException("advertisedHost 必须是字符串");
                }
            } else if (key.equals("port") || key.equals("limit") || key.equals("hurtStrength")
                    || key.equals("deathStrength") || key.equals("hurtMillis") || key.equals("deathMillis")
                    || key.equals("cooldownMillis")) {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()
                        || !value.getAsString().matches("-?[0-9]{1,8}")) {
                    throw new IllegalArgumentException(key + " 必须是整数");
                }
            } else throw new IllegalArgumentException("未知配置项: " + key);
        }
        ClientConfig result = GSON.fromJson(object, ClientConfig.class);
        result.validate();
        return result;
    }

    public ClientConfig copy() {
        return GSON.fromJson(GSON.toJsonTree(this), ClientConfig.class);
    }

    public void save() throws IOException {
        validate();
        Files.createDirectories(FILE.getParent());
        Files.writeString(FILE, GSON.toJson(this) + System.lineSeparator(), StandardCharsets.UTF_8);
    }
}
