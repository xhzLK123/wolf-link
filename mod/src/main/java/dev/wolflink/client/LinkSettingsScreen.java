package dev.wolflink.client;

import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class LinkSettingsScreen extends Screen {
    private final Screen parent;
    private final Map<String, EditBox> entries = new LinkedHashMap<>();
    private String error = "";
    private boolean channelA;
    private boolean channelB;
    private int left;
    private int top;

    public LinkSettingsScreen(Screen parent) {
        super(Component.translatable("wolf_link.settings"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        entries.clear();
        ClientConfig config = WolfLinkClient.instance.config();
        left = width / 2 - 150;
        top = Math.max(26, height / 2 - 105);
        field("limit", Integer.toString(config.limit));
        field("hurtStrength", Integer.toString(config.hurtStrength));
        field("deathStrength", Integer.toString(config.deathStrength));
        field("hurtMillis", Integer.toString(config.hurtMillis));
        field("deathMillis", Integer.toString(config.deathMillis));
        field("cooldownMillis", Integer.toString(config.cooldownMillis));
        field("advertisedHost", config.advertisedHost);
        field("port", Integer.toString(config.port));
        channelA = config.channelA;
        channelB = config.channelB;
        int y = top + 8 * 21;
        addRenderableWidget(Button.builder(channelLabel("A", channelA), button -> {
            channelA = !channelA;
            button.setMessage(channelLabel("A", channelA));
        }).bounds(left, y, 145, 20).build());
        addRenderableWidget(Button.builder(channelLabel("B", channelB), button -> {
            channelB = !channelB;
            button.setMessage(channelLabel("B", channelB));
        }).bounds(left + 155, y, 145, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("wolf_link.save"), button -> save())
                .bounds(left, y + 24, 145, 20).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), button -> onClose())
                .bounds(left + 155, y + 24, 145, 20).build());
    }

    private void field(String name, String value) {
        EditBox box = new EditBox(font, left + 152, top + entries.size() * 21, 148, 18,
                Component.translatable("wolf_link.config." + name));
        box.setMaxLength(name.equals("advertisedHost") ? 253 : 8);
        box.setValue(value);
        entries.put(name, box);
        addRenderableWidget(box);
    }

    private Component channelLabel(String channel, boolean enabled) {
        return Component.translatable("wolf_link.channel", channel, enabled ? "ON" : "OFF");
    }

    private int number(String name) { return Integer.parseInt(entries.get(name).getValue()); }

    private void save() {
        try {
            ClientConfig next = WolfLinkClient.instance.config().copy();
            next.limit = number("limit");
            next.hurtStrength = number("hurtStrength");
            next.deathStrength = number("deathStrength");
            next.hurtMillis = number("hurtMillis");
            next.deathMillis = number("deathMillis");
            next.cooldownMillis = number("cooldownMillis");
            next.port = number("port");
            next.advertisedHost = entries.get("advertisedHost").getValue().trim();
            next.channelA = channelA;
            next.channelB = channelB;
            WolfLinkClient.instance.setConfig(next);
            onClose();
        } catch (IllegalArgumentException failure) {
            error = failure instanceof NumberFormatException ? "数值必须填写整数" : failure.getMessage();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, 0xEC151D28);
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, title, width / 2, 8, 0xFFDDA5);
        int i = 0;
        for (String name : entries.keySet()) {
            graphics.drawString(font, Component.translatable("wolf_link.config." + name), left, top + i++ * 21 + 5, 0xDDDDDD);
        }
        if (!error.isEmpty()) graphics.drawCenteredString(font, font.plainSubstrByWidth(error, width - 16), width / 2, height - 10, 0xFF7777);
    }

    @Override
    public void onClose() { minecraft.setScreen(parent); }
    @Override
    public boolean isPauseScreen() { return false; }
}
