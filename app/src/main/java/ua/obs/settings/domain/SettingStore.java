package ua.obs.settings.domain;

import java.util.Collection;
import java.util.Map;

/** Write side of the values. Every apply holds {@link #lockVersion()} first, which serializes applies. */
public interface SettingStore {
    long lockVersion();

    /** State of each requested slot by {@link ChangeItem#slot()}; slots never written are absent. */
    Map<String, SlotState> slots(Collection<ChangeItem> items);

    /** Writes exactly what the domain computed: new version, slot revisions and history. */
    void save(AppliedChange change);
}
