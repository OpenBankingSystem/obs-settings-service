package ua.obs.settings.domain;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** Catalogue entry. Arrives with a migration of this service, never from the backoffice. */
public record SettingDefinition(SettingKey key, String ownerService, SettingType type, Criticality criticality,
        Set<ScopeType> allowedScopes, SettingValue defaultValue, Constraints constraints, String description, boolean deprecated) {
    public SettingDefinition {
        if (key == null || ownerService == null || type == null || criticality == null || defaultValue == null)
            throw new IllegalArgumentException("INCOMPLETE_DEFINITION");
        allowedScopes = allowedScopes == null || allowedScopes.isEmpty() ? Set.of(ScopeType.GLOBAL)
                : Collections.unmodifiableSet(EnumSet.copyOf(allowedScopes));
        constraints = constraints == null ? Constraints.NONE : constraints;
        if (defaultValue.type() != type) throw new IllegalArgumentException("DEFAULT_TYPE_MISMATCH");
        constraints.check(defaultValue);
    }

    public String namespace() { return key.namespace(); }

    /** Refuses a value of another type, a scope the definition does not offer, or a value outside its guardrails. */
    public void validate(Scope scope, SettingValue value) {
        if (deprecated) throw new PreconditionFailed("SETTING_DEPRECATED");
        if (!allowedScopes.contains(scope.type())) throw new InvalidValue("SCOPE_NOT_ALLOWED");
        if (value == null) return;
        if (value.type() != type) throw new InvalidValue("VALUE_TYPE_MISMATCH");
        constraints.check(value);
    }
}
