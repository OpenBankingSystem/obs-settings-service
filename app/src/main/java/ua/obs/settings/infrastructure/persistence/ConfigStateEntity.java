package ua.obs.settings.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** The single row holding the configuration version; its row lock serializes applies. */
@Entity
@Table(name = "config_state", schema = "settings")
public class ConfigStateEntity {
    static final short ID = 1;

    @Id
    @Column(name = "id")
    private Short id;

    @Column(name = "version", nullable = false)
    private long version;

    protected ConfigStateEntity() {
    }

    long version() { return version; }

    void advanceTo(long next) {
        if (next != version + 1) throw new IllegalStateException("SETTINGS_VERSION_SKEW");
        version = next;
    }
}
