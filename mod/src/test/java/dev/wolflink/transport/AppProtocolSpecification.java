package dev.wolflink.transport;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class AppProtocolSpecification {
    private static final String APP = "0ab794e4-0829-41ed-b515-89dd7da10bd2";
    private static final String TARGET = "ce22c03d-667b-4155-9397-8a78d822d688";

    @Test
    void roundTripsOfficialEnvelopeAndParsesFourFieldStrengthFeedback() {
        AppProtocol.Message report = new AppProtocol.Message("msg", APP, TARGET, "strength-10+0+30+200");
        assertEquals(report, AppProtocol.decode(AppProtocol.encode(report)));
        assertEquals(new AppProtocol.Strength(10, 0, 30, 200), AppProtocol.strength(report.message()));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "[]", "null", "{\"type\":1}",
            "{\"type\":\"msg\",\"clientId\":\"x\",\"targetId\":\"y\"}",
            "{\"type\":\"msg\",\"clientId\":\"x\",\"targetId\":\"y\",\"message\":0}",
            "{\"type\":\"msg\",\"clientId\":\"x\",\"targetId\":\"y\",\"message\":[]}",
            "{\"type\":\"msg\",\"clientId\":\"x\",\"targetId\":\"y\",\"message\":\"ok\",\"message\":\"again\"}",
            "{\"type\":\"msg\",\"clientId\":\"x\",\"targetId\":\"y\",\"message\":\"ok\",\"extra\":\"value\"}",
            "{\"type\":\"msg\",\"clientId\":\"x\",\"targetId\":\"y\",\"message\":\"ok\"}{}",
            "{type:'msg',clientId:'x',targetId:'y',message:'ok'}",
            "{\"type\":\"msg\",\"clientId\":\"x\",\"targetId\":\"y\",\"message\":\"a\\nb\"}",
            "{\"type\":\"cmd\",\"clientId\":\"x\",\"targetId\":\"y\",\"message\":\"ok\"}"
    })
    void rejectsAmbiguousOrUnboundedJsonShapes(String text) {
        assertThrows(IllegalArgumentException.class, () -> AppProtocol.decode(text));
    }

    @Test
    void enforcesEncodedSizeAndIndividualFieldLimits() {
        assertThrows(IllegalArgumentException.class, () -> AppProtocol.decode(" ".repeat(1025)));
        assertThrows(IllegalArgumentException.class, () -> AppProtocol.decode(
                AppProtocol.encode(new AppProtocol.Message("msg", APP, TARGET, "a".repeat(129)))));
        assertThrows(IllegalArgumentException.class, () -> AppProtocol.decode(
                AppProtocol.encode(new AppProtocol.Message("msg", "a".repeat(37), TARGET, "feedback-0"))));
        assertThrows(IllegalArgumentException.class, () -> AppProtocol.decode(
                AppProtocol.encode(new AppProtocol.Message("msg", APP, TARGET, "\u00e9".repeat(100)))));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "strength-1+2+20", "strength--1+0+100+100", "strength-0+0+201+100",
            "strength-201+0+200+200", "strength-20+0+10+100", "strength-0+5+100+4",
            "strength-999999999999+0+100+100", "strength-01+0+100+100",
            "strength-1.0+0+100+100", "strength-0+0+100+100+0", "strength-0+0+100+100\n"
    })
    void validatesReportSyntaxAndPhysicalProtocolLimits(String report) {
        assertThrows(IllegalArgumentException.class, () -> AppProtocol.strength(report));
    }

    @Test
    void encodesOnlyAbsoluteBoundedStrengthsAndSingleHundredMillisecondPulses() {
        assertEquals("clear-1", AppProtocol.clear(1));
        assertEquals("clear-2", AppProtocol.clear(2));
        assertEquals("strength-1+2+0", AppProtocol.absolute(1, 0));
        assertEquals("strength-2+2+100", AppProtocol.absolute(2, 100));
        assertTrue(AppProtocol.pulse(1).matches("pulse-A:\\[\"[0-9A-F]{16}\"\\]"));
        assertTrue(AppProtocol.pulse(2).matches("pulse-B:\\[\"[0-9A-F]{16}\"\\]"));
        assertThrows(IllegalArgumentException.class, () -> AppProtocol.absolute(1, 101));
        assertThrows(IllegalArgumentException.class, () -> AppProtocol.absolute(2, -1));
        assertThrows(IllegalArgumentException.class, () -> AppProtocol.clear(0));
        assertThrows(IllegalArgumentException.class, () -> AppProtocol.pulse(3));
    }

    @Test
    void requiresCanonicalUuidIdentities() {
        assertTrue(AppProtocol.uuid(UUID.randomUUID().toString()));
        assertTrue(AppProtocol.uuid(APP.toUpperCase()));
        assertFalse(AppProtocol.uuid("1-1-1-1-1"));
        assertFalse(AppProtocol.uuid(APP + "/"));
        assertFalse(AppProtocol.uuid(null));
    }
}
