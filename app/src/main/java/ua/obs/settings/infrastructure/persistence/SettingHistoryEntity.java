package ua.obs.settings.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.Immutable;

/** Append-only: the table rejects UPDATE and DELETE, and the entity is never modified after insert. */
@Entity
@Immutable
@Table(name = "setting_history", schema = "settings")
public class SettingHistoryEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sequence")
    private Long sequence;

    @Column(name = "key", nullable = false)
    private String key;

    @Column(name = "scope_type", nullable = false)
    private String scopeType;

    @Column(name = "scope_value", nullable = false)
    private String scopeValue;

    @Column(name = "old_value", columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String oldValue;

    @Column(name = "new_value", columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String newValue;

    @Column(name = "revision", nullable = false)
    private long revision;

    @Column(name = "change_id", nullable = false)
    private UUID changeId;

    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "author_employee_id", nullable = false)
    private UUID author;

    @Column(name = "approver_employee_id", nullable = false)
    private UUID approver;

    @Column(name = "applied_at", nullable = false)
    private Instant appliedAt;

    protected SettingHistoryEntity() {
    }

    SettingHistoryEntity(SlotId slot, String oldValue, String newValue, long revision, UUID changeId, long version, UUID author,
            UUID approver, Instant appliedAt) {
        this.key = slot.key();
        this.scopeType = slot.scopeType();
        this.scopeValue = slot.scopeValue();
        this.oldValue = oldValue;
        this.newValue = newValue;
        this.revision = revision;
        this.changeId = changeId;
        this.version = version;
        this.author = author;
        this.approver = approver;
        this.appliedAt = appliedAt;
    }

    long sequence() { return sequence; }
    String scopeType() { return scopeType; }
    String scopeValue() { return scopeValue; }
    String oldValue() { return oldValue; }
    String newValue() { return newValue; }
    long revision() { return revision; }
    UUID changeId() { return changeId; }
    long version() { return version; }
    UUID author() { return author; }
    UUID approver() { return approver; }
    Instant appliedAt() { return appliedAt; }
}
