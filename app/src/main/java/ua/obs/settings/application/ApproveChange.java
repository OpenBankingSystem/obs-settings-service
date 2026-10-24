package ua.obs.settings.application;

import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import ua.obs.settings.domain.ChangeRequest;
import ua.obs.settings.domain.ChangeRequestRepository;
import ua.obs.settings.domain.ChangeSet;
import ua.obs.settings.domain.Employee;
import ua.obs.settings.domain.NotFound;
import ua.obs.settings.domain.SettingCatalogue;
import ua.obs.settings.domain.SettingStore;

/** Second employee's approval; the slots are read under the version lock so the decision cannot be overtaken. */
@Service
public class ApproveChange {
    private final SettingCatalogue catalogue;
    private final SettingStore store;
    private final ChangeRequestRepository changes;
    private final ChangeOutcomes outcomes;
    private final Refusals refusals;
    private final Transactions transactions;
    private final Clock clock;

    public ApproveChange(SettingCatalogue catalogue, SettingStore store, ChangeRequestRepository changes, ChangeOutcomes outcomes,
            Refusals refusals, Transactions transactions, Clock clock) {
        this.catalogue = catalogue;
        this.store = store;
        this.changes = changes;
        this.outcomes = outcomes;
        this.refusals = refusals;
        this.transactions = transactions;
        this.clock = clock;
    }

    public ChangeRequest approve(Employee employee, UUID id, String comment) {
        return refusals.audited(employee, ChangeAttempt.APPROVE, id, () -> transactions.write(() -> {
            var change = changes.lock(id).orElseThrow(() -> new NotFound("CHANGE_NOT_FOUND"));
            var set = ChangeSet.revalidate(change.items(), catalogue.definitions(ChangeSet.keys(change.items())));
            long version = store.lockVersion();
            var slots = store.slots(change.items());
            return outcomes.commit(change.approve(employee, set, slots, version, comment, clock.instant()));
        }));
    }
}
