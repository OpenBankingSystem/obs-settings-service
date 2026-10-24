package ua.obs.settings.domain;

import java.util.List;

/** A definition with its explicit overrides, ordered from the least to the most specific scope. */
public record Setting(SettingDefinition definition, List<SlotValue> values) {
    public Setting { values = List.copyOf(values); }
}
