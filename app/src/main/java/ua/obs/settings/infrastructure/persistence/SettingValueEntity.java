package ua.obs.settings.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.ColumnTransformer;

/** Current state of one slot; a null value is "no override" and keeps the revision counting. */
@Entity
@Table(name = "setting_values", schema = "settings")
public class SettingValueEntity {
    @EmbeddedId
    private SlotId id;

    @Column(name = "value", columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String value;

    @Column(name = "revision", nullable = false)
    private long revision;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "updated_by", nullable = false)
    private UUID updatedBy;

    @Column(name = "change_id", nullable = false)
    private UUID changeId;

    protected SettingValueEntity() {
    }

    SettingValueEntity(SlotId id) {
        this.id = id;
    }

    void write(String value, long revision, Instant at, UUID by, UUID change) {
        this.value = value;
        this.revision = revision;
        this.updatedAt = at;
        this.updatedBy = by;
        this.changeId = change;
    }

    SlotId id() { return id; }
    String value() { return value; }
    long revision() { return revision; }
    Instant updatedAt() { return updatedAt; }
    UUID updatedBy() { return updatedBy; }
    UUID changeId() { return changeId; }
}
