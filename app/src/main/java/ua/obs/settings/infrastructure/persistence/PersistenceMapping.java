package ua.obs.settings.infrastructure.persistence;

import java.util.Arrays;
import java.util.EnumSet;
import ua.obs.settings.domain.ChangeItem;
import ua.obs.settings.domain.ChangeOperation;
import ua.obs.settings.domain.ChangeRequest;
import ua.obs.settings.domain.ChangeStatus;
import ua.obs.settings.domain.Criticality;
import ua.obs.settings.domain.Scope;
import ua.obs.settings.domain.ScopeType;
import ua.obs.settings.domain.SettingDefinition;
import ua.obs.settings.domain.SettingKey;
import ua.obs.settings.domain.SettingType;
import ua.obs.settings.domain.SlotValue;

/** Entities to domain objects and back. The domain never sees an entity. */
final class PersistenceMapping {
    private PersistenceMapping() { }

    static SettingDefinition definition(SettingDefinitionEntity e) {
        var type = SettingType.valueOf(e.type());
        var scopes = EnumSet.noneOf(ScopeType.class);
        Arrays.stream(e.allowedScopes()).forEach(s -> scopes.add(ScopeType.valueOf(s)));
        return new SettingDefinition(new SettingKey(e.key()), e.ownerService(), type, Criticality.valueOf(e.criticality()), scopes,
                ValueJson.read(type, e.defaultValue()), ValueJson.constraints(e.constraints()), e.description(), e.deprecated());
    }

    static SlotId slot(ChangeItem item) {
        return new SlotId(item.key().value(), item.scope().type().name(), item.scope().value());
    }

    static String slotKey(SlotId id) {
        return new SettingKey(id.key()) + "@" + scope(id.scopeType(), id.scopeValue()).canonical();
    }

    static Scope scope(String type, String value) { return new Scope(ScopeType.valueOf(type), value); }

    static SlotValue slotValue(SettingValueEntity e, SettingType type) {
        return new SlotValue(scope(e.id().scopeType(), e.id().scopeValue()), ValueJson.read(type, e.value()), e.revision(), e.updatedAt(),
                e.updatedBy(), e.changeId());
    }

    static ChangeItemValue item(ChangeItem item) {
        return new ChangeItemValue(item.key().value(), item.scope().type().name(), item.scope().value(), item.operation().name(),
                ValueJson.write(item.value()), item.expectedRevision());
    }

    static ChangeRequest change(ChangeRequestEntity e, java.util.function.Function<String, SettingType> types) {
        var items = e.items().stream().map(i -> new ChangeItem(new SettingKey(i.key()), scope(i.scopeType(), i.scopeValue()),
                ChangeOperation.valueOf(i.operation()), ValueJson.read(types.apply(i.key()), i.value()), i.expectedRevision())).toList();
        return ChangeRequest.restore(e.id(), ChangeStatus.valueOf(e.status()), items, e.reason(), e.author(), e.createdAt(), e.expiresAt(),
                e.requiresApproval(), e.decidedBy(), e.decidedAt(), e.decisionComment(), e.appliedVersion());
    }
}
