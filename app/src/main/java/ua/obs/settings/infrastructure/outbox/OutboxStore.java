package ua.obs.settings.infrastructure.outbox;

import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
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
    private final JdbcTemplate jdbc;
    private final DataSource dataSource;
    private final TransactionTemplate independent;

    public OutboxStore(JdbcTemplate jdbc, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        this.dataSource = jdbc.getDataSource();
        independent = new TransactionTemplate(manager);
        independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        independent.setTimeout(5);
    }

    public void append(Message message) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly()
                || !TransactionSynchronizationManager.hasResource(dataSource))
            throw new IllegalStateException("OUTBOX_REQUIRES_LOCAL_WRITABLE_TRANSACTION");
        jdbc.update("INSERT INTO settings.outbox (event_id,topic,partition_key,payload) VALUES (?,?,?,?)",
                message.eventId(), message.topic(), message.key(), message.payload());
    }

    public List<Delivery> claim(int batchSize, long leaseMillis) {
        UUID owner = UUID.randomUUID();
        return independent.execute(tx -> jdbc.query("""
                WITH candidate AS (
                    SELECT e.sequence FROM settings.outbox e
                    WHERE ((e.state='PENDING' AND e.available_at<=clock_timestamp())
                        OR (e.state='LEASED' AND e.lease_until<=clock_timestamp()))
                      AND NOT EXISTS (SELECT 1 FROM settings.outbox prior WHERE prior.topic=e.topic
                          AND prior.partition_key=e.partition_key AND prior.sequence<e.sequence AND prior.state<>'PUBLISHED')
                    ORDER BY e.sequence FOR UPDATE OF e SKIP LOCKED LIMIT ?
                )
                UPDATE settings.outbox e SET state='LEASED',lease_owner=?,
                    lease_until=clock_timestamp()+? * interval '1 millisecond',
                    attempts=LEAST(e.attempts::bigint+1,2147483647)::integer
                FROM candidate WHERE e.sequence=candidate.sequence
                RETURNING e.event_id,e.topic,e.partition_key,e.payload,e.attempts
                """, (rs, n) -> new Delivery(rs.getObject("event_id", UUID.class), rs.getString("topic"), rs.getString("partition_key"),
                        rs.getString("payload"), owner, rs.getInt("attempts")), batchSize, owner, leaseMillis));
    }

    public boolean published(Delivery row) {
        return Boolean.TRUE.equals(independent.execute(tx -> jdbc.update("UPDATE settings.outbox"
                + " SET state='PUBLISHED',published_at=clock_timestamp(),lease_owner=NULL,lease_until=NULL"
                + " WHERE event_id=? AND state='LEASED' AND lease_owner=? AND lease_until>clock_timestamp()", row.eventId(), row.owner()) == 1));
    }

    public void retry(Delivery row) {
        long delay = Math.min(60000L, 1000L << Math.min(6, Math.max(0, row.attempts() - 1)));
        independent.executeWithoutResult(tx -> jdbc.update("UPDATE settings.outbox"
                + " SET state='PENDING',lease_owner=NULL,lease_until=NULL,available_at=clock_timestamp()+? * interval '1 millisecond'"
                + " WHERE event_id=? AND state='LEASED' AND lease_owner=? AND lease_until>clock_timestamp()", delay, row.eventId(), row.owner()));
    }
}
