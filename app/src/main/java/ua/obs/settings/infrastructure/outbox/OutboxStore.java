package ua.obs.settings.infrastructure.outbox;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Append joins the business transaction; the relay uses short independent transactions. Order holds per (topic, key). */
@Component
public class OutboxStore {
    public record Message(UUID eventId, String topic, String key, String payload) {
        @Override public String toString() { return "OutboxMessage[eventId=" + eventId + ", topic=" + topic + "]"; }
    }
    public record Delivery(UUID eventId, String topic, String key, String payload, UUID owner, int attempts) {
        @Override public String toString() { return "OutboxDelivery[eventId=" + eventId + "]"; }
    }
    private final OutboxJpaRepository outbox;
    private final Clock clock;
    private final TransactionTemplate independent;

    public OutboxStore(OutboxJpaRepository outbox, Clock clock, PlatformTransactionManager manager) {
        this.outbox = outbox;
        this.clock = clock;
        independent = new TransactionTemplate(manager);
        independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent.setTimeout(5);
    }

    public void append(Message message) {
        if (!TransactionSynchronizationManager.isActualTransactionActive() || TransactionSynchronizationManager.isCurrentTransactionReadOnly())
            throw new IllegalStateException("OUTBOX_REQUIRES_WRITABLE_TRANSACTION");
        outbox.save(new OutboxMessageEntity(message.eventId(), message.topic(), message.key(), message.payload(), clock.instant()));
    }

    public List<Delivery> claim(int batchSize, long leaseMillis) {
        UUID owner = UUID.randomUUID();
        return independent.execute(tx -> {
            var now = clock.instant();
            return outbox.lockDue(now, batchSize).stream().map(row -> {
                row.lease(owner, now.plusMillis(leaseMillis));
                return new Delivery(row.eventId(), row.topic(), row.partitionKey(), row.payload(), owner, row.attempts());
            }).toList();
        });
    }

    public boolean published(Delivery row) {
        return Boolean.TRUE.equals(independent.execute(tx -> outbox.markPublished(row.eventId(), row.owner(), clock.instant()) == 1));
    }

    public void retry(Delivery row) {
        long delay = Math.min(60000L, 1000L << Math.min(6, Math.max(0, row.attempts() - 1)));
        independent.executeWithoutResult(tx -> {
            var now = clock.instant();
            outbox.release(row.eventId(), row.owner(), now, now.plus(Duration.ofMillis(delay)));
        });
    }
}
