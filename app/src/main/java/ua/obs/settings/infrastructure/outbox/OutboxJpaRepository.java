package ua.obs.settings.infrastructure.outbox;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface OutboxJpaRepository extends JpaRepository<OutboxMessageEntity, Long> {
    /** Due rows whose predecessors with the same (topic, key) are published; rows other relays hold are skipped. */
    @Query(nativeQuery = true, value = """
            SELECT e.* FROM settings.outbox e
            WHERE ((e.state='PENDING' AND e.available_at<=:now) OR (e.state='LEASED' AND e.lease_until<=:now))
              AND NOT EXISTS (SELECT 1 FROM settings.outbox prior WHERE prior.topic=e.topic
                  AND prior.partition_key=e.partition_key AND prior.sequence<e.sequence AND prior.state<>'PUBLISHED')
            ORDER BY e.sequence LIMIT :limit FOR UPDATE OF e SKIP LOCKED""")
    List<OutboxMessageEntity> lockDue(@Param("now") Instant now, @Param("limit") int limit);

    @Modifying
    @Query("""
            update OutboxMessageEntity m set m.state = 'PUBLISHED', m.publishedAt = :now, m.leaseOwner = null, m.leaseUntil = null
            where m.eventId = :id and m.state = 'LEASED' and m.leaseOwner = :owner and m.leaseUntil > :now""")
    int markPublished(@Param("id") UUID eventId, @Param("owner") UUID owner, @Param("now") Instant now);

    @Modifying
    @Query("""
            update OutboxMessageEntity m set m.state = 'PENDING', m.availableAt = :available, m.leaseOwner = null, m.leaseUntil = null
            where m.eventId = :id and m.state = 'LEASED' and m.leaseOwner = :owner and m.leaseUntil > :now""")
    int release(@Param("id") UUID eventId, @Param("owner") UUID owner, @Param("now") Instant now, @Param("available") Instant availableAt);
}
