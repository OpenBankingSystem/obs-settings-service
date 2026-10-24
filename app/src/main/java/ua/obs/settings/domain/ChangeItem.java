package ua.obs.settings.domain;

/** One slot of a change set: SET carries a value, RESET removes the override so the scope inherits again. */
public record ChangeItem(SettingKey key, Scope scope, ChangeOperation operation, SettingValue value, long expectedRevision) {
    public ChangeItem {
        if (key == null || scope == null || operation == null) throw new InvalidValue("INVALID_CHANGE_ITEM");
        if ((operation == ChangeOperation.SET) != (value != null)) throw new InvalidValue("INVALID_CHANGE_ITEM");
        if (expectedRevision < 0) throw new InvalidValue("INVALID_EXPECTED_REVISION");
    }

    public String slot() { return key + "@" + scope.canonical(); }

    public String canonical() {
        return slot() + "|" + operation + "|" + (value == null ? "-" : value.canonical()) + "|" + expectedRevision;
    }
}
