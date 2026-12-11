package dev.wolflink.transport;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.EncodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppPairingSpecification {
    private static final String PREFIX = "https://www.dungeon-lab.com/app-download.php#DGLAB-SOCKET#";

    @Test
    void compatibleQrContainsTheLiteralSocketAddressAcceptedByLegacyApps() {
        try (AppBridge bridge = new AppBridge(2060, "192.168.1.10", false)) {
            assertEquals(PREFIX + bridge.socketUrl(), bridge.pairingUrl());
            assertTrue(bridge.socketUrl().startsWith("ws://192.168.1.10:2060/"));
            assertFalse(bridge.pairingUrl().contains("ws%3A"));
            assertEquals(2060, URI.create(bridge.socketUrl()).getPort());
        }
    }

    @Test
    void modernEncodedQrDecodesToExactlyTheSamePrivateSocketEndpoint() {
        try (AppBridge bridge = new AppBridge(2060, "192.168.1.10", false)) {
            assertTrue(bridge.encodedPairingUrl().startsWith(PREFIX + "ws%3A%2F%2F"));
            String suffix = bridge.encodedPairingUrl().substring(PREFIX.length());
            assertEquals(bridge.socketUrl(), URLDecoder.decode(suffix, StandardCharsets.UTF_8));
        }
    }

    @Test
    void manualIpv6AddressRetainsItsPortAndSessionPath() {
        try (AppBridge bridge = new AppBridge(2060, "::1", false)) {
            URI address = URI.create(bridge.socketUrl());
            assertEquals(2060, address.getPort());
            assertTrue(address.getPath().matches("/[0-9a-f-]{36}"));
            assertEquals(PREFIX + bridge.socketUrl(), bridge.pairingUrl());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"compatible", "socket", "encoded"})
    void renderedQrModulesRoundTripWithoutChangingAnyAddressFormat(String format) throws Exception {
        try (AppBridge bridge = new AppBridge(2060, "192.168.1.10", false)) {
            String content = switch (format) {
                case "socket" -> bridge.socketUrl();
                case "encoded" -> bridge.encodedPairingUrl();
                default -> bridge.pairingUrl();
            };
            BitMatrix modules = new QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 1, 1,
                    Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M, EncodeHintType.MARGIN, 4));
            LuminanceSource image = new LuminanceSource(modules.getWidth() * 4, modules.getHeight() * 4) {
                @Override
                public byte[] getRow(int y, byte[] row) {
                    if (row == null || row.length < getWidth()) row = new byte[getWidth()];
                    for (int x = 0; x < getWidth(); x++) row[x] = modules.get(x / 4, y / 4) ? 0 : (byte) 255;
                    return row;
                }

                @Override
                public byte[] getMatrix() {
                    byte[] pixels = new byte[getWidth() * getHeight()];
                    for (int y = 0; y < getHeight(); y++) {
                        System.arraycopy(getRow(y, null), 0, pixels, y * getWidth(), getWidth());
                    }
                    return pixels;
                }
            };
            BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(image));
            assertEquals(content, new QRCodeReader().decode(bitmap, Map.of(DecodeHintType.PURE_BARCODE, true)).getText());
        }
    }
}
