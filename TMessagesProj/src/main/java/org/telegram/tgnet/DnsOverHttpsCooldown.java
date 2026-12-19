package org.telegram.tgnet;

/**
 * How long the default DNS-over-HTTPS lookup stays off after the helper process (DnsOverHttpsService) died.
 *
 * The client cannot tell a broken TLS stack from any other death of the helper, and a device where the platform
 * SSLContext crashes natively would pay a process crash on every DNS bootstrap. A cooldown keeps the lookup off for a
 * while; after it one attempt is allowed again, so a ROM update fixes the device without a reinstall.
 */
final class DnsOverHttpsCooldown {

    static final long COOLDOWN_MS = 6L * 60L * 60L * 1000L;

    private DnsOverHttpsCooldown() {
    }

    /**
     * Whether the helper is still in cooldown after a crash at {@code lastCrashAt} (0: never crashed). A clock that
     * moved backwards blocks nothing: one extra attempt is cheaper than a device that never tries the lookup again.
     */
    static boolean isBlocked(long lastCrashAt, long now) {
        if (lastCrashAt <= 0) {
            return false;
        }
        if (now < lastCrashAt) {
            return false;
        }
        return now - lastCrashAt < COOLDOWN_MS;
    }
}
