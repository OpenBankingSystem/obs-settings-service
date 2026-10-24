package ua.obs.settings.infrastructure.outbox;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;

/** UUIDv7, as the audit contract requires for event ids. */
public final class EventIds {
    private static final SecureRandom RANDOM = new SecureRandom();

    private EventIds() { }

    public static UUID next(Instant now) {
        return new UUID((now.toEpochMilli() << 16) | 0x7000L | RANDOM.nextInt(4096),
                (RANDOM.nextLong() & 0x3fffffffffffffffL) | 0x8000000000000000L);
    }
}
