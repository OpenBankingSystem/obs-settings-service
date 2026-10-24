package ua.obs.settings.application;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import ua.obs.settings.domain.ChangeItem;
import ua.obs.settings.domain.ChangeRequest;
import ua.obs.settings.domain.ChangeRequestRepository;
import ua.obs.settings.domain.ChangeSet;
import ua.obs.settings.domain.Conflict;
import ua.obs.settings.domain.Employee;
import ua.obs.settings.domain.SettingCatalogue;
import ua.obs.settings.domain.SettingStore;

/** Proposes a change set; a STANDARD-only set is applied in the same transaction. */
@Service
public class ProposeChange {
    private final SettingCatalogue catalogue;
    private final SettingStore store;
    private final ChangeRequestRepository changes;
    private final ChangeOutcomes outcomes;
    private final Refusals refusals;
    private final Transactions transactions;
    private final Clock clock;
    private final Duration approvalWindow;

    public ProposeChange(SettingCatalogue catalogue, SettingStore store, ChangeRequestRepository changes, ChangeOutcomes outcomes,
            Refusals refusals, Transactions transactions, Clock clock, @Value("${settings.approval-window:PT72H}") Duration approvalWindow) {
        if (approvalWindow.compareTo(Duration.ofMinutes(5)) < 0 || approvalWindow.compareTo(Duration.ofDays(30)) > 0)
            throw new IllegalArgumentException("SETTINGS_INVALID_APPROVAL_WINDOW");
        this.catalogue = catalogue;
        this.store = store;
        this.changes = changes;
        this.outcomes = outcomes;
        this.refusals = refusals;
        this.transactions = transactions;
        this.clock = clock;
        this.approvalWindow = approvalWindow;
    }

    public ChangeRequest propose(Employee employee, IdempotencyKey key, List<ChangeItem> items, String reason) {
        return refusals.audited(employee, ChangeAttempt.PROPOSE, null, () -> transactions.write(() -> {
            String fingerprint = RequestFingerprint.of(items, reason);
            var replay = changes.byIdempotencyKey(employee.id(), key.value());
            if (replay.isPresent()) return replayed(replay.get(), fingerprint);
            var set = ChangeSet.of(items, catalogue.definitions(ChangeSet.keys(items)));
            // An immediate apply serializes on the version lock before reading revisions; an approval re-checks later.
            long version = set.requiresApproval() ? 0 : store.lockVersion();
            var slots = store.slots(items);
            var now = clock.instant();
            var proposal = ChangeRequest.propose(UUID.randomUUID(), set, slots, reason, employee, now, approvalWindow);
            if (!changes.insert(proposal.change(), key.value(), fingerprint)) {
                return replayed(changes.byIdempotencyKey(employee.id(), key.value())
                        .orElseThrow(() -> new Conflict("IDEMPOTENCY_KEY_REUSED")), fingerprint);
            }
            outcomes.publish(proposal);
            if (set.requiresApproval()) return proposal.change();
            return outcomes.commit(proposal.change().applyImmediately(employee, set, slots, version, now));
        }));
    }

    private static ChangeRequest replayed(ChangeRequestRepository.Receipt receipt, String fingerprint) {
        if (!receipt.fingerprint().equals(fingerprint)) throw new Conflict("IDEMPOTENCY_KEY_REUSED");
        return receipt.change();
    }
}
