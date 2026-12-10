package dev.wolflink.client;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public final class PairingScreen extends Screen {
    private final Screen parent;
    private BitMatrix qr;
    private String message = "";

    public PairingScreen(Screen parent) {
        super(Component.translatable("wolf_link.pair"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        var bridge = WolfLinkClient.instance.bridge();
        if (bridge == null || bridge.simulation()) {
            message = "请切换为 App 模式并启动连接";
        } else {
            try {
                qr = new QRCodeWriter().encode(bridge.pairingUrl(), BarcodeFormat.QR_CODE, 1, 1,
                        Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M, EncodeHintType.MARGIN, 4));
            } catch (WriterException | IllegalArgumentException error) {
                message = "二维码生成失败";
            }
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), button -> onClose())
                .bounds(width / 2 - 75, height - 25, 150, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, width, height, 0xEC151D28);
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(font, title, width / 2, 8, 0xFFDDA5);
        if (qr != null) {
            int scale = Math.max(1, Math.min((width - 20) / qr.getWidth(), (height - 94) / qr.getHeight()));
            int side = qr.getWidth() * scale;
            int x = (width - side) / 2;
            int y = 28;
            graphics.fill(x, y, x + side, y + side, 0xFFFFFFFF);
            for (int row = 0; row < qr.getHeight(); row++) {
                for (int column = 0; column < qr.getWidth(); column++) {
                    if (qr.get(column, row)) graphics.fill(x + column * scale, y + row * scale,
                            x + (column + 1) * scale, y + (row + 1) * scale, 0xFF000000);
                }
            }
            graphics.drawCenteredString(font, Component.translatable("wolf_link.pair.instructions"), width / 2, height - 62, 0xDDDDDD);
            graphics.drawCenteredString(font, Component.translatable("wolf_link.pair.private"), width / 2, height - 48, 0xE3BFA2);
        } else {
            graphics.drawCenteredString(font, message, width / 2, height / 2, 0xDDDDDD);
        }
    }

    @Override
    public void onClose() { minecraft.setScreen(parent); }
    @Override
    public boolean isPauseScreen() { return false; }
}
