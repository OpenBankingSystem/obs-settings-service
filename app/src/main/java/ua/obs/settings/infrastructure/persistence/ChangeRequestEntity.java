package ua.obs.settings.infrastructure.persistence;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.Generated;

/** Persistence form of the ChangeRequest aggregate. Items are written once, with the request. */
@Entity
@Table(name = "change_requests", schema = "settings")
public class ChangeRequestEntity {
    @Id
    @Column(name = "id")
    private UUID id;

    @Generated
    @Column(name = "sequence", insertable = false, updatable = false)
    private Long sequence;

    @Column(name = "status", nullable = false)
    private String status;

    @Column(name = "author_employee_id", nullable = false, updatable = false)
    private UUID author;

    @Column(name = "idempotency_key", nullable = false, updatable = false)
    private String idempotencyKey;

    @Column(name = "request_fingerprint", nullable = false, updatable = false)
    private String fingerprint;

    @Column(name = "reason", nullable = false, updatable = false)
    private String reason;

    @Column(name = "requires_approval", nullable = false, updatable = false)
    private boolean requiresApproval;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "decided_by")
    private UUID decidedBy;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "decision_comment")
    private String decisionComment;

    @Column(name = "applied_version", nullable = false)
    private long appliedVersion;

    @ElementCollection
    @CollectionTable(name = "change_items", schema = "settings", joinColumns = @JoinColumn(name = "change_id"))
    @OrderColumn(name = "position")
    private List<ChangeItemValue> items = new ArrayList<>();

    protected ChangeRequestEntity() {
    }

    void decide(String status, UUID decidedBy, Instant decidedAt, String decisionComment, long appliedVersion) {
        this.status = status;
        this.decidedBy = decidedBy;
        this.decidedAt = decidedAt;
        this.decisionComment = decisionComment;
        this.appliedVersion = appliedVersion;
    }

    UUID id() { return id; }
    Long sequence() { return sequence; }
    String status() { return status; }
    UUID author() { return author; }
    String fingerprint() { return fingerprint; }
    String reason() { return reason; }
    boolean requiresApproval() { return requiresApproval; }
    Instant createdAt() { return createdAt; }
    Instant expiresAt() { return expiresAt; }
    UUID decidedBy() { return decidedBy; }
    Instant decidedAt() { return decidedAt; }
    String decisionComment() { return decisionComment; }
    long appliedVersion() { return appliedVersion; }
    List<ChangeItemValue> items() { return items; }
}
