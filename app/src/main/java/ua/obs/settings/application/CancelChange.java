package ua.obs.settings.application;

import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import ua.obs.settings.domain.ChangeRequest;
import ua.obs.settings.domain.ChangeRequestRepository;
import ua.obs.settings.domain.Employee;
import ua.obs.settings.domain.NotFound;

@Service
public class CancelChange {
    private final ChangeRequestRepository changes;
    private final ChangeOutcomes outcomes;
    private final Refusals refusals;
    private final Transactions transactions;
    private final Clock clock;

    public CancelChange(ChangeRequestRepository changes, ChangeOutcomes outcomes, Refusals refusals, Transactions transactions, Clock clock) {
        this.changes = changes;
        this.outcomes = outcomes;
        this.refusals = refusals;
        this.transactions = transactions;
        this.clock = clock;
    }

    public ChangeRequest cancel(Employee employee, UUID id, String comment) {
        return refusals.audited(employee, ChangeAttempt.CANCEL, id, () -> transactions.write(() -> outcomes.commit(
                changes.lock(id).orElseThrow(() -> new NotFound("CHANGE_NOT_FOUND")).cancel(employee, comment, clock.instant()))));
    }
}
