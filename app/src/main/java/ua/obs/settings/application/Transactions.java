package ua.obs.settings.application;

import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Explicit boundaries: writes, independent writes after a rollback, and consistent read-only snapshots. */
@Component
public class Transactions {
    private final TransactionTemplate write;
    private final TransactionTemplate independent;
    private final TransactionTemplate read;

    public Transactions(PlatformTransactionManager manager) {
        write = new TransactionTemplate(manager);
        write.setTimeout(10);
        independent = new TransactionTemplate(manager);
        independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent.setTimeout(5);
        read = new TransactionTemplate(manager);
        read.setReadOnly(true);
        read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        read.setTimeout(10);
    }

    public <T> T write(Supplier<T> work) { return write.execute(status -> work.get()); }

    public void independently(Runnable work) { independent.executeWithoutResult(status -> work.run()); }

    public <T> T read(Supplier<T> work) { return read.execute(status -> work.get()); }
}
