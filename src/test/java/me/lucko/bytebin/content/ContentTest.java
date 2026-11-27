package me.lucko.bytebin.content;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContentTest {

    private static Content withExpiry(Date expiry) {
        return new Content("key", "text/plain", expiry, 0, false, null, "", new byte[]{1});
    }

    @Test
    void expiryIsInclusive() {
        Instant now = Instant.parse("2026-11-27T12:00:00Z");
        assertTrue(withExpiry(Date.from(now.minusSeconds(1))).isExpired(now));
        assertTrue(withExpiry(Date.from(now)).isExpired(now));
        assertFalse(withExpiry(Date.from(now.plusSeconds(1))).isExpired(now));
    }

    @Test
    void contentWithoutExpiryNeverExpires() {
        assertFalse(withExpiry(null).isExpired(Instant.now().plusSeconds(1_000_000_000L)));
    }
}
