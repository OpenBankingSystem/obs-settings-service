package ua.obs.settings.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Everything a store must write for one applied change set; the configuration moves from version - 1 to version. */
public record AppliedChange(UUID changeId, UUID author, UUID approver, long version, Instant appliedAt, List<SlotWrite> writes) {
    public AppliedChange {
        if (version < 1 || writes.isEmpty()) throw new IllegalArgumentException("INVALID_APPLIED_CHANGE");
        writes = List.copyOf(writes);
    }
}
