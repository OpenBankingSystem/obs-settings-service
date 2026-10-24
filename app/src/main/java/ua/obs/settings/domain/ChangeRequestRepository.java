package ua.obs.settings.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Write side of change requests. */
public interface ChangeRequestRepository {
    record Receipt(ChangeRequest change, String fingerprint) { }

    /** False when another request already holds the author's idempotency key. */
    boolean insert(ChangeRequest change, String idempotencyKey, String fingerprint);

    Optional<Receipt> byIdempotencyKey(UUID author, String idempotencyKey);

    Optional<ChangeRequest> lock(UUID id);

    /** Stores a transition of a request that is still pending in the store. */
    void update(ChangeRequest change);

    /** Pending requests whose approval window closed, locked for update and skipping rows others hold. */
    List<ChangeRequest> lockExpired(Instant now, int limit);
}
