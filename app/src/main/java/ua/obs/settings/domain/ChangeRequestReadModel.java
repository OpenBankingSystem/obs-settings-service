package ua.obs.settings.domain;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface ChangeRequestReadModel {
    record Page(List<ChangeRequest> changes, Long nextCursor) { }

    Optional<ChangeRequest> find(UUID id);

    /** Newest first; empty statuses means every status. */
    Page list(Set<ChangeStatus> statuses, Long beforeCursor, int limit);
}
