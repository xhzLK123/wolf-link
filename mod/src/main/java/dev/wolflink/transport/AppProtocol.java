package dev.wolflink.transport;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Independently implemented DG-Lab legacy App wire format; no upstream implementation code. */
final class AppProtocol {
    static final int MAX_FRAME_BYTES = 1024;
    static final int MAX_STRENGTH = 100;
    static final int DEVICE_STRENGTH_MAX = 200;
    private static final Pattern REPORT = Pattern.compile(
            "strength-(0|[1-9][0-9]{0,2})\\+(0|[1-9][0-9]{0,2})\\+(0|[1-9][0-9]{0,2})\\+(0|[1-9][0-9]{0,2})");

    // One 100 ms frame: four frequency bytes followed by four relative-amplitude bytes.
    // These are fixed, conservative protocol values, not a copied waveform collection.
    private static final String SINGLE_PULSE = "0A0A0A0A14141414";

    record Message(String type, String clientId, String targetId, String message) { }
    record Strength(int actualA, int actualB, int softA, int softB) { }

    private AppProtocol() { }

    static Message decode(String text) {
        if (text == null || text.length() > MAX_FRAME_BYTES
                || text.getBytes(StandardCharsets.UTF_8).length > MAX_FRAME_BYTES) {
            throw new IllegalArgumentException("Frame size");
        }
        Map<String, String> fields = new HashMap<>(4);
        try (JsonReader reader = new JsonReader(new StringReader(text))) {
            reader.setLenient(false);
            reader.beginObject();
            while (reader.hasNext()) {
                String name = reader.nextName();
                int limit = switch (name) {
                    case "type" -> 16;
                    case "clientId", "targetId" -> 36;
                    case "message" -> 128;
                    default -> throw new IllegalArgumentException("Unknown field");
                };
                if (fields.containsKey(name) || reader.peek() != JsonToken.STRING) {
                    throw new IllegalArgumentException("Duplicate or non-string field");
                }
                String value = reader.nextString();
                if (value.length() > limit || value.chars().anyMatch(c -> c < 32 || c > 126)) {
                    throw new IllegalArgumentException("Field size or character");
                }
                fields.put(name, value);
            }
            reader.endObject();
            if (fields.size() != 4 || reader.peek() != JsonToken.END_DOCUMENT) {
                throw new IllegalArgumentException("Incomplete or trailing JSON");
            }
        } catch (IOException | IllegalStateException e) {
            throw new IllegalArgumentException("Malformed JSON", e);
        }
        String type = fields.get("type");
        if (!type.equals("bind") && !type.equals("msg") && !type.equals("heartbeat")
                && !type.equals("break") && !type.equals("error")) {
            throw new IllegalArgumentException("Unsupported type");
        }
        return new Message(type, fields.get("clientId"), fields.get("targetId"), fields.get("message"));
    }

    static String encode(Message data) {
        try {
            StringWriter result = new StringWriter();
            try (JsonWriter writer = new JsonWriter(result)) {
                writer.beginObject();
                writer.name("type").value(data.type());
                writer.name("clientId").value(data.clientId());
                writer.name("targetId").value(data.targetId());
                writer.name("message").value(data.message());
                writer.endObject();
            }
            return result.toString();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static Strength strength(String text) {
        Matcher matcher = REPORT.matcher(text);
        if (!matcher.matches()) throw new IllegalArgumentException("Malformed strength report");
        int[] numbers = new int[4];
        for (int i = 0; i < numbers.length; i++) {
            numbers[i] = Integer.parseInt(matcher.group(i + 1));
            if (numbers[i] > DEVICE_STRENGTH_MAX) throw new IllegalArgumentException("Device strength range");
        }
        if (numbers[0] > numbers[2] || numbers[1] > numbers[3]) {
            throw new IllegalArgumentException("Strength exceeds App limit");
        }
        return new Strength(numbers[0], numbers[1], numbers[2], numbers[3]);
    }

    static boolean uuid(String value) {
        if (value == null || value.length() != 36) return false;
        try {
            return UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    static void requireStrength(int value) {
        if (value < 0 || value > MAX_STRENGTH) throw new IllegalArgumentException("Strength must be 0..100");
    }

    static String absolute(int channel, int value) {
        requireChannel(channel);
        requireStrength(value);
        return "strength-" + channel + "+2+" + value;
    }

    static String clear(int channel) {
        requireChannel(channel);
        return "clear-" + channel;
    }

    static String pulse(int channel) {
        requireChannel(channel);
        return "pulse-" + (channel == 1 ? "A" : "B") + ":[\"" + SINGLE_PULSE + "\"]";
    }

    private static void requireChannel(int channel) {
        if (channel != 1 && channel != 2) throw new IllegalArgumentException("Channel must be 1 or 2");
    }
}
