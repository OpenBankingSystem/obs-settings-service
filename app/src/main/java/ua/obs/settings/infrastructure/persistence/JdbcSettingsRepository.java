package ua.obs.settings.infrastructure.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import ua.obs.settings.domain.ChangeItem;
import ua.obs.settings.domain.ChangeRequest;
import ua.obs.settings.domain.Criticality;
import ua.obs.settings.domain.HistoryEntry;
import ua.obs.settings.domain.Scope;
import ua.obs.settings.domain.ScopeType;
import ua.obs.settings.domain.SlotValue;
import ua.obs.settings.domain.Setting;
import ua.obs.settings.domain.SettingDefinition;
import ua.obs.settings.domain.SettingKey;
import ua.obs.settings.domain.SettingType;
import ua.obs.settings.domain.SettingValue;
import ua.obs.settings.domain.SettingsRepository;

@Repository
public class JdbcSettingsRepository implements SettingsRepository {
    private static final String DEFINITION = "SELECT key,owner_service,type,criticality,allowed_scopes,default_value::text AS default_value,"
            + "constraints::text AS constraints,description,deprecated FROM settings.setting_definitions";
    private static final Comparator<SlotValue> SPECIFICITY = Comparator.<SlotValue, ScopeType>comparing(v -> v.scope().type())
            .thenComparing(v -> v.scope().value());
    private final JdbcClient jdbc;

    public JdbcSettingsRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

    @Override public Map<SettingKey, SettingDefinition> definitions(Collection<SettingKey> keys) {
        if (keys.isEmpty()) return Map.of();
        var found = new HashMap<SettingKey, SettingDefinition>();
        jdbc.sql(DEFINITION + " WHERE key IN (:keys)").param("keys", keys.stream().map(SettingKey::value).toList())
                .query(JdbcSettingsRepository::definition).list().forEach(d -> found.put(d.key(), d));
        return found;
    }

    @Override public List<Setting> settings(Collection<String> namespaces) {
        var definitions = namespaces.isEmpty()
                ? jdbc.sql(DEFINITION + " ORDER BY key").query(JdbcSettingsRepository::definition).list()
                : jdbc.sql(DEFINITION + " WHERE namespace IN (:namespaces) ORDER BY key").param("namespaces", List.copyOf(namespaces))
                        .query(JdbcSettingsRepository::definition).list();
        return assemble(definitions);
    }

    @Override public Optional<Setting> setting(SettingKey key) {
        var definitions = jdbc.sql(DEFINITION + " WHERE key=:key").param("key", key.value()).query(JdbcSettingsRepository::definition).list();
        return assemble(definitions).stream().findFirst();
    }

    @Override public Map<String, Long> revisions(Collection<ChangeItem> items) {
        if (items.isEmpty()) return Map.of();
        var revisions = new HashMap<String, Long>();
        jdbc.sql("SELECT key,scope_type,scope_value,revision FROM settings.setting_values WHERE key IN (:keys)")
                .param("keys", items.stream().map(i -> i.key().value()).distinct().toList())
                .query((rs, n) -> Map.entry(new SettingKey(rs.getString("key")) + "@" + scope(rs).canonical(), rs.getLong("revision")))
                .list().forEach(e -> revisions.put(e.getKey(), e.getValue()));
        return revisions;
    }

    @Override public long lockVersion() {
        return jdbc.sql("SELECT version FROM settings.config_state WHERE id=1 FOR UPDATE").query(Long.class).single();
    }

    @Override public long version() {
        return jdbc.sql("SELECT version FROM settings.config_state WHERE id=1").query(Long.class).single();
    }

    @Override public long apply(ChangeRequest change, UUID approver, Instant now) {
        long version = jdbc.sql("UPDATE settings.config_state SET version=version+1 WHERE id=1 RETURNING version").query(Long.class).single();
        var at = OffsetDateTime.ofInstant(now, ZoneOffset.UTC);
        for (ChangeItem item : change.items()) {
            String old = jdbc.sql("SELECT value::text FROM settings.setting_values WHERE key=:key AND scope_type=:type AND scope_value=:value")
                    .param("key", item.key().value()).param("type", item.scope().type().name()).param("value", item.scope().value())
                    .query(String.class).optional().orElse(null);
            String next = ValueJson.write(item.value());
            long revision = jdbc.sql("""
                    INSERT INTO settings.setting_values (key,scope_type,scope_value,value,revision,updated_at,updated_by,change_id)
                    VALUES (:key,:type,:scope,CAST(:value AS jsonb),1,:at,:by,:change)
                    ON CONFLICT (key,scope_type,scope_value) DO UPDATE SET value=EXCLUDED.value,
                        revision=settings.setting_values.revision+1,updated_at=EXCLUDED.updated_at,
                        updated_by=EXCLUDED.updated_by,change_id=EXCLUDED.change_id
                    RETURNING revision""")
                    .param("key", item.key().value()).param("type", item.scope().type().name()).param("scope", item.scope().value())
                    .param("value", next).param("at", at).param("by", approver).param("change", change.id()).query(Long.class).single();
            jdbc.sql("""
                    INSERT INTO settings.setting_history (key,scope_type,scope_value,old_value,new_value,revision,change_id,version,
                        author_employee_id,approver_employee_id,applied_at)
                    VALUES (:key,:type,:scope,CAST(:old AS jsonb),CAST(:next AS jsonb),:revision,:change,:version,:author,:approver,:at)""")
                    .param("key", item.key().value()).param("type", item.scope().type().name()).param("scope", item.scope().value())
                    .param("old", old).param("next", next).param("revision", revision).param("change", change.id())
                    .param("version", version).param("author", change.author()).param("approver", approver).param("at", at).update();
        }
        return version;
    }

    @Override public List<HistoryEntry> history(SettingKey key, Long beforeSequence, int limit) {
        SettingType type = definitions(List.of(key)).get(key).type();
        return jdbc.sql("""
                SELECT sequence,scope_type,scope_value,old_value::text AS old_value,new_value::text AS new_value,revision,change_id,version,
                    author_employee_id,approver_employee_id,applied_at FROM settings.setting_history
                WHERE key=:key AND (CAST(:before AS bigint) IS NULL OR sequence < :before) ORDER BY sequence DESC LIMIT :limit""")
                .param("key", key.value()).param("before", beforeSequence).param("limit", limit)
                .query((rs, n) -> new HistoryEntry(rs.getLong("sequence"), scope(rs), ValueJson.read(type, rs.getString("old_value")),
                        ValueJson.read(type, rs.getString("new_value")), rs.getLong("revision"), rs.getObject("change_id", UUID.class),
                        rs.getLong("version"), rs.getObject("author_employee_id", UUID.class),
                        rs.getObject("approver_employee_id", UUID.class), instant(rs, "applied_at"))).list();
    }

    private List<Setting> assemble(List<SettingDefinition> definitions) {
        if (definitions.isEmpty()) return List.of();
        var byKey = new LinkedHashMap<String, SettingDefinition>();
        definitions.forEach(d -> byKey.put(d.key().value(), d));
        var values = new HashMap<String, List<SlotValue>>();
        jdbc.sql("SELECT key,scope_type,scope_value,value::text AS value,revision,updated_at,updated_by,change_id "
                        + "FROM settings.setting_values WHERE value IS NOT NULL AND key IN (:keys)")
                .param("keys", List.copyOf(byKey.keySet()))
                .query((rs, n) -> {
                    var definition = byKey.get(rs.getString("key"));
                    return Map.entry(definition.key().value(), new SlotValue(scope(rs), ValueJson.read(definition.type(), rs.getString("value")),
                            rs.getLong("revision"), instant(rs, "updated_at"), rs.getObject("updated_by", UUID.class),
                            rs.getObject("change_id", UUID.class)));
                }).list().forEach(e -> values.computeIfAbsent(e.getKey(), k -> new ArrayList<>()).add(e.getValue()));
        return byKey.values().stream().map(d -> new Setting(d,
                values.getOrDefault(d.key().value(), List.of()).stream().sorted(SPECIFICITY).toList())).toList();
    }

    private static SettingDefinition definition(ResultSet rs, int row) throws SQLException {
        var type = SettingType.valueOf(rs.getString("type"));
        var scopes = EnumSet.noneOf(ScopeType.class);
        Arrays.stream((Object[]) rs.getArray("allowed_scopes").getArray()).forEach(s -> scopes.add(ScopeType.valueOf((String) s)));
        SettingValue defaultValue = ValueJson.read(type, rs.getString("default_value"));
        return new SettingDefinition(new SettingKey(rs.getString("key")), rs.getString("owner_service"), type,
                Criticality.valueOf(rs.getString("criticality")), scopes, defaultValue, ValueJson.constraints(rs.getString("constraints")),
                rs.getString("description"), rs.getBoolean("deprecated"));
    }

    static Scope scope(ResultSet rs) throws SQLException {
        return new Scope(ScopeType.valueOf(rs.getString("scope_type")), rs.getString("scope_value"));
    }

    static Instant instant(ResultSet rs, String column) throws SQLException {
        var value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
