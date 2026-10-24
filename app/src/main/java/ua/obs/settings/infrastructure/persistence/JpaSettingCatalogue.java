package ua.obs.settings.infrastructure.persistence;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;
import ua.obs.settings.domain.SettingCatalogue;
import ua.obs.settings.domain.SettingDefinition;
import ua.obs.settings.domain.SettingKey;
import ua.obs.settings.domain.SettingType;

@Component
public class JpaSettingCatalogue implements SettingCatalogue {
    private final SettingDefinitionJpaRepository definitions;

    public JpaSettingCatalogue(SettingDefinitionJpaRepository definitions) { this.definitions = definitions; }

    @Override public Map<SettingKey, SettingDefinition> definitions(Collection<SettingKey> keys) {
        var found = new HashMap<SettingKey, SettingDefinition>();
        definitions.findAllById(keys.stream().map(SettingKey::value).toList())
                .forEach(e -> found.put(new SettingKey(e.key()), PersistenceMapping.definition(e)));
        return found;
    }

    /** Value type per key, for decoding stored JSON. */
    SettingType type(String key) {
        return definitions.findById(key).map(e -> SettingType.valueOf(e.type()))
                .orElseThrow(() -> new IllegalStateException("SETTINGS_DEFINITION_MISSING"));
    }
}
