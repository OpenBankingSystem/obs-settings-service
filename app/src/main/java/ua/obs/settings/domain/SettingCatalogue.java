package ua.obs.settings.domain;

import java.util.Collection;
import java.util.Map;

/** Definitions by key; a key missing from the result does not exist. */
public interface SettingCatalogue {
    Map<SettingKey, SettingDefinition> definitions(Collection<SettingKey> keys);
}
