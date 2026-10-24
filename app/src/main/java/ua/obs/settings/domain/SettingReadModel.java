package ua.obs.settings.domain;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Definitions with their current overrides, history and the configuration version, for reading only. */
public interface SettingReadModel {
    /** Empty namespaces means every namespace. */
    List<Setting> settings(Collection<String> namespaces);

    Optional<Setting> setting(SettingKey key);

    List<HistoryEntry> history(SettingKey key, Long beforeSequence, int limit);

    long version();
}
