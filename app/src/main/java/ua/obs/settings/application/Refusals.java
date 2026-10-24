package ua.obs.settings.application;

import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import ua.obs.settings.domain.AccessDenied;
import ua.obs.settings.domain.Employee;
import ua.obs.settings.domain.Rejection;

/** Wraps a use case: a business refusal is audited in its own transaction, then propagates unchanged. */
@Component
public class Refusals {
    private static final Logger LOG = LoggerFactory.getLogger(Refusals.class);
    private final RefusalAudit audit;
    private final Transactions transactions;

    public Refusals(RefusalAudit audit, Transactions transactions) {
        this.audit = audit;
        this.transactions = transactions;
    }

    public <T> T audited(Employee employee, ChangeAttempt attempt, UUID changeId, Supplier<T> work) {
        try {
            return work.get();
        } catch (Rejection refused) {
            try {
                transactions.independently(() -> audit.refused(employee, attempt, changeId, refused instanceof AccessDenied, refused.code()));
            } catch (RuntimeException unavailable) {
                LOG.error("Audit of refused {} unavailable: {}", attempt, unavailable.getClass().getSimpleName());
            }
            throw refused;
        }
    }
}
