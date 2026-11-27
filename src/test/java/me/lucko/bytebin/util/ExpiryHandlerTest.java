package me.lucko.bytebin.util;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExpiryHandlerTest {

    private static long minutesFromNow(Date date) {
        return Math.round((date.getTime() - Instant.now().toEpochMilli()) / 60_000.0);
    }

    @Test
    void requestShortensConfiguredLifetime() {
        ExpiryHandler handler = new ExpiryHandler(60 * 24 * 30, Map.of()); // 30 days
        Date expiry = handler.getExpiry("ua", "origin", "host", Duration.ofMinutes(60));
        assertEquals(60, minutesFromNow(expiry));
    }

    @Test
    void requestCannotExtendConfiguredLifetime() {
        ExpiryHandler handler = new ExpiryHandler(60, Map.of());
        Date expiry = handler.getExpiry("ua", "origin", "host", Duration.ofDays(365));
        assertEquals(60, minutesFromNow(expiry));
    }

    @Test
    void requestAppliesWhenContentNeverExpires() {
        ExpiryHandler handler = new ExpiryHandler(-1, Map.of());
        assertNull(handler.getExpiry("ua", "origin", "host", null));
        Date expiry = handler.getExpiry("ua", "origin", "host", Duration.ofMinutes(10));
        assertEquals(10, minutesFromNow(expiry));
    }

    @Test
    void userAgentSpecificLifetimeStillCaps() {
        ExpiryHandler handler = new ExpiryHandler(60 * 24, Map.of("short-lived", 5L));
        Date expiry = handler.getExpiry("short-lived", "origin", "host", Duration.ofMinutes(60));
        assertEquals(5, minutesFromNow(expiry));
    }

    @Test
    void parsesMinutes() {
        assertNull(ExpiryHandler.parseRequestedLifetime(null));
        assertNull(ExpiryHandler.parseRequestedLifetime("  "));
        assertEquals(Duration.ofMinutes(1440), ExpiryHandler.parseRequestedLifetime(" 1440 "));
    }

    @Test
    void rejectsInvalidValues() {
        for (String bad : new String[]{"0", "-5", "1d", "abc", "1.5", "99999999999999999999"}) {
            assertThrows(IllegalArgumentException.class, () -> ExpiryHandler.parseRequestedLifetime(bad), bad);
        }
        assertTrue(ExpiryHandler.parseRequestedLifetime("52560000").toDays() > 36_000);
    }

    @Test
    void neverWithoutKeyFallsBackToConfigured() {
        ExpiryHandler handler = new ExpiryHandler(60, Map.of());
        assertEquals(Duration.ZERO, ExpiryHandler.parseRequestedLifetime("never"));
        Date expiry = handler.getExpiry("ua", "origin", "host", Duration.ZERO, false);
        assertEquals(60, minutesFromNow(expiry));
    }

    @Test
    void unlimitedKeyLiftsTheCap() {
        ExpiryHandler handler = new ExpiryHandler(60, Map.of(), List.of("owner-secret"));
        assertNull(handler.getExpiry("ua", "origin", "host", Duration.ZERO, true));
        Date year = handler.getExpiry("ua", "origin", "host", Duration.ofDays(365), true);
        assertEquals(Duration.ofDays(365).toMinutes(), minutesFromNow(year));
        // no request with a key: the normal lifetime still applies
        assertEquals(60, minutesFromNow(handler.getExpiry("ua", "origin", "host", null, true)));
    }

    @Test
    void matchesOnlyConfiguredKeys() {
        ExpiryHandler handler = new ExpiryHandler(60, Map.of(), List.of("owner-secret", " ", ""));
        assertTrue(handler.isUnlimitedKey("owner-secret"));
        assertFalse(handler.isUnlimitedKey("owner-secreT"));
        assertFalse(handler.isUnlimitedKey(""));
        assertFalse(handler.isUnlimitedKey(" "));
        assertFalse(new ExpiryHandler(60, Map.of()).isUnlimitedKey("owner-secret"));
    }
}
