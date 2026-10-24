package ua.obs.settings.infrastructure.persistence;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Component;
import ua.obs.settings.domain.HistoryEntry;
import ua.obs.settings.domain.Setting;
import ua.obs.settings.domain.SettingDefinition;
import ua.obs.settings.domain.SettingKey;
import ua.obs.settings.domain.SettingReadModel;
import ua.obs.settings.domain.SettingType;
import ua.obs.settings.domain.SlotValue;

@Component
public class JpaSettingReadModel implements SettingReadModel {
    private static final Comparator<SlotValue> SPECIFICITY = Comparator.<SlotValue, ua.obs.settings.domain.ScopeType>comparing(v -> v.scope().type())
            .thenComparing(v -> v.scope().value());
    private final SettingDefinitionJpaRepository definitions;
    private final SettingValueJpaRepository values;
    private final SettingHistoryJpaRepository history;
    private final ConfigStateJpaRepository config;

    public JpaSettingReadModel(SettingDefinitionJpaRepository definitions, SettingValueJpaRepository values,
            SettingHistoryJpaRepository history, ConfigStateJpaRepository config) {
        this.definitions = definitions;
        this.values = values;
        this.history = history;
        this.config = config;
    }

    @Override public List<Setting> settings(Collection<String> namespaces) {
        var rows = namespaces.isEmpty() ? definitions.findAllByOrderByKey() : definitions.findByNamespaceInOrderByKey(namespaces);
        return assemble(rows.stream().map(PersistenceMapping::definition).toList());
    }

    @Override public Optional<Setting> setting(SettingKey key) {
        return definitions.findById(key.value()).map(e -> assemble(List.of(PersistenceMapping.definition(e))).getFirst());
    }

    @Override public List<HistoryEntry> history(SettingKey key, Long beforeSequence, int limit) {
        var definition = definitions.findById(key.value()).orElseThrow(() -> new IllegalStateException("SETTINGS_DEFINITION_MISSING"));
        var type = SettingType.valueOf(definition.type());
        var rows = beforeSequence == null ? history.findByKeyOrderBySequenceDesc(key.value(), Limit.of(limit))
                : history.findByKeyAndSequenceLessThanOrderBySequenceDesc(key.value(), beforeSequence, Limit.of(limit));
        return rows.stream().map(h -> new HistoryEntry(h.sequence(), PersistenceMapping.scope(h.scopeType(), h.scopeValue()),
                ValueJson.read(type, h.oldValue()), ValueJson.read(type, h.newValue()), h.revision(), h.changeId(), h.version(),
                h.author(), h.approver(), h.appliedAt())).toList();
    }

    @Override public long version() { return config.currentVersion(); }

    private List<Setting> assemble(List<SettingDefinition> found) {
        if (found.isEmpty()) return List.of();
        var types = new HashMap<String, SettingType>();
        found.forEach(d -> types.put(d.key().value(), d.type()));
        var overrides = new HashMap<String, List<SlotValue>>();
        for (var row : values.findByIdKeyInAndValueIsNotNull(types.keySet()))
            overrides.computeIfAbsent(row.id().key(), k -> new ArrayList<>()).add(PersistenceMapping.slotValue(row, types.get(row.id().key())));
        return found.stream().map(d -> new Setting(d, overrides.getOrDefault(d.key().value(), List.of()).stream().sorted(SPECIFICITY).toList()))
                .toList();
    }
}
