package ua.obs.settings.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface ChangeRequestRepository {
    record Page(List<ChangeRequest> changes, Long nextCursor) { }

    /** False when another request already holds the author's idempotency key. */
    boolean insert(ChangeRequest change, String idempotencyKey, String fingerprint);

    record Receipt(ChangeRequest change, String fingerprint) { }

    Optional<Receipt> byIdempotencyKey(UUID author, String idempotencyKey);

    Optional<ChangeRequest> find(UUID id);

    Optional<ChangeRequest> lock(UUID id);

    void update(ChangeRequest change);

    Page list(Set<ChangeStatus> statuses, Long beforeCursor, int limit);

    /** Pending requests whose approval window closed, locked for update and skipping rows others hold. */
    List<ChangeRequest> lockExpired(Instant now, int limit);
}
