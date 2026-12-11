package dev.wolflink.client;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import dev.wolflink.transport.AppBridge;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class PairingScreen extends Screen {
    private final Screen parent;
    private BitMatrix qr;
    private String message = "";
    private int format;

    public PairingScreen(Screen parent) {
        super(Component.translatable("wolf_link.pair"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        qr = null;
        AppBridge bridge = WolfLinkClient.instance.bridge();
        if (bridge == null || bridge.simulation()) {
            message = "请切换为 App 模式并启动连接";
        } else {
            try {
                String content = switch (format) {
                    case 1 -> bridge.socketUrl();
                    case 2 -> bridge.encodedPairingUrl();
                    default -> bridge.pairingUrl();
                };
                qr = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 1, 1,
                        Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M, EncodeHintType.MARGIN, 4));
            } catch (WriterException | IllegalArgumentException error) {
                message = "二维码生成失败，请使用下方 Socket 地址";
            }
            int fieldWidth = Math.min(440, width - 24);
            EditBox address = new EditBox(font, (width - fieldWidth) / 2, height - 72, fieldWidth, 18,
                    Component.translatable("wolf_link.pair.address"));
            address.setMaxLength(512);
            address.setValue(bridge.socketUrl());
            address.setEditable(false);
            addRenderableWidget(address);
        }
        int total = Math.min(440, width - 24);
        int cell = (total - 12) / 3;
        int x = (width - total) / 2;
        Button copy = addRenderableWidget(Button.builder(Component.translatable("wolf_link.pair.copy"), button -> {
            AppBridge current = WolfLinkClient.instance.bridge();
            if (current != null) {
                minecraft.keyboardHandler.setClipboard(current.socketUrl());
                button.setMessage(Component.translatable("wolf_link.pair.copied"));
            }
        }).bounds(x, height - 28, cell, 20).build());
        String formatLabel = switch (format) {
            case 1 -> "wolf_link.pair.socket";
            case 2 -> "wolf_link.pair.encoded";
            default -> "wolf_link.pair.legacy";
        };
        Button formatButton = addRenderableWidget(Button.builder(Component.translatable(formatLabel), button -> {
            format = (format + 1) % 3;
            rebuildWidgets();
        }).bounds(x + cell + 6, height - 28, cell, 20).build());
        copy.active = formatButton.active = bridge != null && !bridge.simulation();
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> onClose())
                .bounds(x + 2 * (cell + 6), height - 28, cell, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, 0xEC151D28);
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, title, width / 2, 8, 0xFFDDA5);
        if (qr != null) {
            int scale = Math.max(1, Math.min((width - 24) / qr.getWidth(), (height - 144) / qr.getHeight()));
            int side = qr.getWidth() * scale;
            int x = (width - side) / 2;
            int y = 26;
            graphics.fill(x, y, x + side, y + side, 0xFFFFFFFF);
            for (int row = 0; row < qr.getHeight(); row++) {
                for (int column = 0; column < qr.getWidth(); column++) {
                    if (qr.get(column, row)) graphics.fill(x + column * scale, y + row * scale,
                            x + (column + 1) * scale, y + (row + 1) * scale, 0xFF000000);
                }
            }
        } else {
            graphics.drawCenteredString(font, message, width / 2, 60, 0xDDDDDD);
        }
        graphics.drawWordWrap(font, Component.translatable("wolf_link.pair.manual"), 12, height - 106, width - 24, 0xDDDDDD);
        graphics.drawCenteredString(font, Component.translatable("wolf_link.pair.address"), width / 2, height - 84, 0xC1D7DC);
        graphics.drawCenteredString(font, Component.translatable("wolf_link.pair.private"), width / 2, height - 44, 0xE3BFA2);
    }

    @Override
    public void onClose() { minecraft.setScreen(parent); }
    @Override
    public boolean isPauseScreen() { return false; }
}
