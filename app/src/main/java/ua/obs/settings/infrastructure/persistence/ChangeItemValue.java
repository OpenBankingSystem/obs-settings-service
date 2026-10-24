package ua.obs.settings.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import org.hibernate.annotations.ColumnTransformer;

/** Row of change_items; the position is the list index. */
@Embeddable
public class ChangeItemValue {
    @Column(name = "key", nullable = false)
    private String key;

    @Column(name = "scope_type", nullable = false)
    private String scopeType;

    @Column(name = "scope_value", nullable = false)
    private String scopeValue;

    @Column(name = "operation", nullable = false)
    private String operation;

    @Column(name = "value", columnDefinition = "jsonb")
    @ColumnTransformer(write = "?::jsonb")
    private String value;

    @Column(name = "expected_revision", nullable = false)
    private long expectedRevision;

    protected ChangeItemValue() {
    }

    ChangeItemValue(String key, String scopeType, String scopeValue, String operation, String value, long expectedRevision) {
        this.key = key;
        this.scopeType = scopeType;
        this.scopeValue = scopeValue;
        this.operation = operation;
        this.value = value;
        this.expectedRevision = expectedRevision;
    }

    String key() { return key; }
    String scopeType() { return scopeType; }
    String scopeValue() { return scopeValue; }
    String operation() { return operation; }
    String value() { return value; }
    long expectedRevision() { return expectedRevision; }
}
