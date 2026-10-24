package ua.obs.settings.infrastructure.outbox;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "outbox", schema = "settings")
public class OutboxMessageEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sequence")
    private Long sequence;

    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    @Column(name = "topic", nullable = false, updatable = false)
    private String topic;

    @Column(name = "partition_key", nullable = false, updatable = false)
    private String partitionKey;

    @Column(name = "payload", nullable = false, updatable = false, columnDefinition = "text")
    private String payload;

    @Column(name = "state", nullable = false)
    private String state;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "available_at", nullable = false)
    private Instant availableAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "lease_owner")
    private UUID leaseOwner;

    @Column(name = "lease_until")
    private Instant leaseUntil;

    @Column(name = "published_at")
    private Instant publishedAt;

    protected OutboxMessageEntity() {
    }

    OutboxMessageEntity(UUID eventId, String topic, String partitionKey, String payload, Instant now) {
        this.eventId = eventId;
        this.topic = topic;
        this.partitionKey = partitionKey;
        this.payload = payload;
        this.state = "PENDING";
        this.availableAt = now;
        this.createdAt = now;
    }

    void lease(UUID owner, Instant until) {
        state = "LEASED";
        leaseOwner = owner;
        leaseUntil = until;
        attempts = attempts == Integer.MAX_VALUE ? attempts : attempts + 1;
    }

    UUID eventId() { return eventId; }
    String topic() { return topic; }
    String partitionKey() { return partitionKey; }
    String payload() { return payload; }
    int attempts() { return attempts; }
}
