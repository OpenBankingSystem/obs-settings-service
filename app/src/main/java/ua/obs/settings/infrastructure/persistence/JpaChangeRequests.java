package ua.obs.settings.infrastructure.persistence;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import ua.obs.settings.domain.ChangeRequest;
import ua.obs.settings.domain.ChangeRequestReadModel;
import ua.obs.settings.domain.ChangeRequestRepository;
import ua.obs.settings.domain.ChangeStatus;

/** One adapter for both ports: the write side for use cases, the read model for the backoffice queries. */
@Component
public class JpaChangeRequests implements ChangeRequestRepository, ChangeRequestReadModel {
    private final ChangeRequestJpaRepository requests;
    private final JpaSettingCatalogue catalogue;

    public JpaChangeRequests(ChangeRequestJpaRepository requests, JpaSettingCatalogue catalogue) {
        this.requests = requests;
        this.catalogue = catalogue;
    }

    @Override public boolean insert(ChangeRequest change, String idempotencyKey, String fingerprint) {
        int inserted = requests.insertIfAbsent(change.id(), change.status().name(), change.author(), idempotencyKey, fingerprint,
                change.reason(), change.requiresApproval(), change.createdAt(), change.expiresAt());
        if (inserted == 0) return false;
        var entity = requests.findById(change.id()).orElseThrow(() -> new IllegalStateException("SETTINGS_CHANGE_NOT_INSERTED"));
        change.items().forEach(item -> entity.items().add(PersistenceMapping.item(item)));
        return true;
    }

    @Override public Optional<Receipt> byIdempotencyKey(UUID author, String idempotencyKey) {
        return requests.findByAuthorAndIdempotencyKey(author, idempotencyKey).map(e -> new Receipt(domain(e), e.fingerprint()));
    }

    @Override public Optional<ChangeRequest> lock(UUID id) { return requests.lockById(id).map(this::domain); }

    @Override public void update(ChangeRequest change) {
        var entity = requests.findById(change.id()).orElseThrow(() -> new IllegalStateException("SETTINGS_CHANGE_MISSING"));
        if (!ChangeStatus.PENDING_APPROVAL.name().equals(entity.status())) throw new IllegalStateException("SETTINGS_CHANGE_NOT_PENDING");
        entity.decide(change.status().name(), change.decidedBy(), change.decidedAt(), change.decisionComment(), change.appliedVersion());
    }

    @Override public List<ChangeRequest> lockExpired(Instant now, int limit) {
        return requests.lockExpired(now, limit).stream().map(this::domain).toList();
    }

    @Override public Optional<ChangeRequest> find(UUID id) { return requests.findById(id).map(this::domain); }

    @Override public Page list(Set<ChangeStatus> statuses, Long beforeCursor, int limit) {
        var names = (statuses.isEmpty() ? Arrays.asList(ChangeStatus.values()) : List.copyOf(statuses)).stream().map(Enum::name).toList();
        var rows = beforeCursor == null ? requests.newest(names, Limit.of(limit + 1)) : requests.before(names, beforeCursor, Limit.of(limit + 1));
        boolean more = rows.size() > limit;
        var page = more ? rows.subList(0, limit) : rows;
        return new Page(page.stream().map(this::domain).toList(), more ? page.getLast().sequence() : null);
    }

    private ChangeRequest domain(ChangeRequestEntity entity) { return PersistenceMapping.change(entity, catalogue::type); }
}
