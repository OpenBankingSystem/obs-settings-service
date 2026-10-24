package ua.obs.settings.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.util.Objects;

@Embeddable
public class SlotId implements Serializable {
    @Column(name = "key")
    private String key;

    @Column(name = "scope_type")
    private String scopeType;

    @Column(name = "scope_value")
    private String scopeValue;

    protected SlotId() {
    }

    SlotId(String key, String scopeType, String scopeValue) {
        this.key = key;
        this.scopeType = scopeType;
        this.scopeValue = scopeValue;
    }

    String key() { return key; }
    String scopeType() { return scopeType; }
    String scopeValue() { return scopeValue; }

    @Override public boolean equals(Object other) {
        return other instanceof SlotId id && key.equals(id.key) && scopeType.equals(id.scopeType) && scopeValue.equals(id.scopeValue);
    }

    @Override public int hashCode() { return Objects.hash(key, scopeType, scopeValue); }
}
