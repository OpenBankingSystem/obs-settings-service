package ua.obs.settings.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChangeRequestJpaRepository extends JpaRepository<ChangeRequestEntity, UUID> {
    /** Concurrent proposals with one idempotency key: the loser inserts nothing instead of aborting its transaction. */
    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = """
            INSERT INTO settings.change_requests (id,status,author_employee_id,idempotency_key,request_fingerprint,reason,
                requires_approval,created_at,expires_at)
            VALUES (:id,:status,:author,:key,:fingerprint,:reason,:approval,:created,:expires)
            ON CONFLICT (author_employee_id,idempotency_key) DO NOTHING""")
    int insertIfAbsent(@Param("id") UUID id, @Param("status") String status, @Param("author") UUID author, @Param("key") String key,
            @Param("fingerprint") String fingerprint, @Param("reason") String reason, @Param("approval") boolean requiresApproval,
            @Param("created") Instant createdAt, @Param("expires") Instant expiresAt);

    Optional<ChangeRequestEntity> findByAuthorAndIdempotencyKey(UUID author, String idempotencyKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ChangeRequestEntity c where c.id = :id")
    Optional<ChangeRequestEntity> lockById(@Param("id") UUID id);

    @Query(nativeQuery = true, value = """
            SELECT * FROM settings.change_requests WHERE status='PENDING_APPROVAL' AND expires_at<=:now
            ORDER BY expires_at LIMIT :limit FOR UPDATE SKIP LOCKED""")
    List<ChangeRequestEntity> lockExpired(@Param("now") Instant now, @Param("limit") int limit);

    @Query("select c from ChangeRequestEntity c where c.status in :statuses order by c.sequence desc")
    List<ChangeRequestEntity> newest(@Param("statuses") Collection<String> statuses, Limit limit);

    @Query("select c from ChangeRequestEntity c where c.status in :statuses and c.sequence < :before order by c.sequence desc")
    List<ChangeRequestEntity> before(@Param("statuses") Collection<String> statuses, @Param("before") long before, Limit limit);
}
