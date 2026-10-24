package ua.obs.settings.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Catalogue, current overrides and their history. */
public interface SettingsRepository {
    Map<SettingKey, SettingDefinition> definitions(Collection<SettingKey> keys);

    List<Setting> settings(Collection<String> namespaces);

    Optional<Setting> setting(SettingKey key);

    /** Revision of each requested slot; 0 for a slot that never had a value. */
    Map<String, Long> revisions(Collection<ChangeItem> items);

    /** Version of the configuration, read under a lock that serializes every apply. */
    long lockVersion();

    long version();

    /** Writes every item, records history and returns the new configuration version. Caller holds {@link #lockVersion()}. */
    long apply(ChangeRequest change, UUID approver, Instant now);

    List<HistoryEntry> history(SettingKey key, Long beforeSequence, int limit);
}
