package dev.wolflink.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class WolfLinkScreen extends Screen {
    private final Screen parent;

    public WolfLinkScreen(Screen parent) {
        super(Component.translatable("wolf_link.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        WolfLinkClient link = WolfLinkClient.instance;
        int total = Math.min(400, width - 24);
        int cell = (total - 8) / 2;
        int x = (width - total) / 2;
        int top = Math.max(44, height / 2 - 60);
        button(x, top, cell, link.config().simulation ? "wolf_link.mode.sim" : "wolf_link.mode.app", () -> {
            ClientConfig next = link.config().copy();
            next.simulation = !next.simulation;
            link.setConfig(next);
            rebuildWidgets();
        });
        button(x + cell + 8, top, cell, link.bridge() == null ? "wolf_link.connect" : "wolf_link.disconnect", () -> {
            if (link.bridge() == null) link.connect(); else link.disconnect();
            rebuildWidgets();
        });
        button(x, top + 24, cell, link.engine().enabled() ? "wolf_link.enabled" : "wolf_link.disabled", () -> {
            link.enable(!link.engine().enabled());
            rebuildWidgets();
        });
        button(x + cell + 8, top + 24, cell, "wolf_link.arm", link::arm);
        button(x, top + 48, cell, "wolf_link.stop", link::stop);
        button(x + cell + 8, top + 48, cell, "wolf_link.settings", () -> {
            link.stop();
            minecraft.setScreen(new LinkSettingsScreen(this));
        });
        Button hurt = button(x, top + 72, cell, "wolf_link.test.hurt", () -> link.simulate("hurt"));
        Button death = button(x + cell + 8, top + 72, cell, "wolf_link.test.death", () -> link.simulate("death"));
        hurt.active = death.active = link.config().simulation;
        button(x, top + 96, cell, "wolf_link.pair", () -> minecraft.setScreen(new PairingScreen(this)));
        button(x + cell + 8, top + 96, cell, "gui.done", this::onClose);
    }

    private Button button(int x, int y, int w, String key, Runnable action) {
        return addRenderableWidget(Button.builder(Component.translatable(key), button -> action.run())
                .bounds(x, y, w, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, 0xEC151D28);
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, title, width / 2, 10, 0xFFDDA5);
        WolfLinkClient link = WolfLinkClient.instance;
        graphics.drawCenteredString(font, font.plainSubstrByWidth(link.status(), width - 20), width / 2, 28, 0xC1D7DC);
        graphics.drawCenteredString(font, font.plainSubstrByWidth(link.eventStatus(), width - 20),
                width / 2, height - 25, 0xC1D7DC);
        graphics.drawCenteredString(font, font.plainSubstrByWidth(link.engine().reason(), width - 20),
                width / 2, height - 12, link.engine().armed() ? 0xFFD39A : 0xB8C2C9);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void onClose() { minecraft.setScreen(parent); }
}
