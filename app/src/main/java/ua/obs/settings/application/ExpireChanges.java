package ua.obs.settings.application;

import java.time.Clock;
import org.springframework.stereotype.Service;
import ua.obs.settings.domain.ChangeRequestRepository;

/** Closes pending requests whose approval window passed. */
@Service
public class ExpireChanges {
    private final ChangeRequestRepository changes;
    private final ChangeOutcomes outcomes;
    private final Transactions transactions;
    private final Clock clock;

    public ExpireChanges(ChangeRequestRepository changes, ChangeOutcomes outcomes, Transactions transactions, Clock clock) {
        this.changes = changes;
        this.outcomes = outcomes;
        this.transactions = transactions;
        this.clock = clock;
    }

    /** Returns how many requests it closed. */
    public int expireDue(int limit) {
        return transactions.write(() -> {
            var now = clock.instant();
            var due = changes.lockExpired(now, limit);
            due.forEach(change -> outcomes.commit(change.expireAt(now)));
            return due.size();
        });
    }
}
