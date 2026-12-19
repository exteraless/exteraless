package org.telegram.tgnet;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DnsOverHttpsCooldownTest {

    private static final long NOW = 1_800_000_000_000L;

    @Test
    public void neverCrashedIsNotBlocked() {
        assertFalse(DnsOverHttpsCooldown.isBlocked(0L, NOW));
        assertFalse(DnsOverHttpsCooldown.isBlocked(-1L, NOW));
    }

    @Test
    public void justCrashedIsBlocked() {
        assertTrue(DnsOverHttpsCooldown.isBlocked(NOW, NOW));
        assertTrue(DnsOverHttpsCooldown.isBlocked(NOW - 60_000L, NOW));
    }

    @Test
    public void blockedForTheWholeCooldown() {
        assertTrue(DnsOverHttpsCooldown.isBlocked(NOW - DnsOverHttpsCooldown.COOLDOWN_MS + 1, NOW));
    }

    @Test
    public void cooldownEnds() {
        assertFalse(DnsOverHttpsCooldown.isBlocked(NOW - DnsOverHttpsCooldown.COOLDOWN_MS, NOW));
        assertFalse(DnsOverHttpsCooldown.isBlocked(NOW - DnsOverHttpsCooldown.COOLDOWN_MS - 1, NOW));
    }

    @Test
    public void clockMovedBackDoesNotBlock() {
        assertFalse(DnsOverHttpsCooldown.isBlocked(NOW + 60_000L, NOW));
    }

    @Test
    public void cooldownIsHours() {
        assertTrue(DnsOverHttpsCooldown.COOLDOWN_MS >= 60L * 60L * 1000L);
        assertTrue(DnsOverHttpsCooldown.COOLDOWN_MS <= 24L * 60L * 60L * 1000L);
    }
}
