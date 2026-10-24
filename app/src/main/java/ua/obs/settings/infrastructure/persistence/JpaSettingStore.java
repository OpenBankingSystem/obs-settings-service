package ua.obs.settings.infrastructure.persistence;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import ua.obs.settings.domain.AppliedChange;
import ua.obs.settings.domain.ChangeItem;
import ua.obs.settings.domain.SettingStore;
import ua.obs.settings.domain.SlotState;
import ua.obs.settings.domain.SlotWrite;

/** Persists what the domain computed. The checks here only catch a caller that skipped the version lock. */
@Component
public class JpaSettingStore implements SettingStore {
    private final ConfigStateJpaRepository config;
    private final SettingValueJpaRepository values;
    private final SettingHistoryJpaRepository history;
    private final JpaSettingCatalogue catalogue;

    public JpaSettingStore(ConfigStateJpaRepository config, SettingValueJpaRepository values, SettingHistoryJpaRepository history,
            JpaSettingCatalogue catalogue) {
        this.config = config;
        this.values = values;
        this.history = history;
        this.catalogue = catalogue;
    }

    @Override public long lockVersion() { return config.lockCurrent().version(); }

    @Override public Map<String, SlotState> slots(Collection<ChangeItem> items) {
        var wanted = new HashMap<String, Boolean>();
        items.forEach(i -> wanted.put(i.slot(), true));
        var types = new HashMap<String, ua.obs.settings.domain.SettingType>();
        var states = new HashMap<String, SlotState>();
        for (var row : values.findByIdKeyIn(items.stream().map(i -> i.key().value()).distinct().toList())) {
            String slot = PersistenceMapping.slotKey(row.id());
            if (!wanted.containsKey(slot)) continue;
            var type = types.computeIfAbsent(row.id().key(), catalogue::type);
            states.put(slot, new SlotState(ValueJson.read(type, row.value()), row.revision()));
        }
        return states;
    }

    @Override public void save(AppliedChange change) {
        config.lockCurrent().advanceTo(change.version());
        for (SlotWrite write : change.writes()) {
            var id = PersistenceMapping.slot(write.item());
            var row = values.findById(id).orElseGet(() -> new SettingValueEntity(id));
            if (row.revision() != write.revision() - 1) throw new IllegalStateException("SETTINGS_SLOT_REVISION_SKEW");
            String next = ValueJson.write(write.newValue());
            row.write(next, write.revision(), change.appliedAt(), change.approver(), change.changeId());
            values.save(row);
            history.save(new SettingHistoryEntity(id, ValueJson.write(write.oldValue()), next, write.revision(), change.changeId(),
                    change.version(), change.author(), change.approver(), change.appliedAt()));
        }
    }
}
