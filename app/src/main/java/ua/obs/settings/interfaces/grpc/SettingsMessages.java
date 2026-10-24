package ua.obs.settings.interfaces.grpc;

import com.google.protobuf.Timestamp;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import ua.obs.settings.api.v1.EmployeeActor;
import ua.obs.settings.api.v1.StringList;
import ua.obs.settings.domain.CanonicalUuid;
import ua.obs.settings.domain.ChangeItem;
import ua.obs.settings.domain.ChangeOperation;
import ua.obs.settings.domain.ChangeRequest;
import ua.obs.settings.domain.ChangeStatus;
import ua.obs.settings.domain.Channel;
import ua.obs.settings.domain.Constraints;
import ua.obs.settings.domain.Criticality;
import ua.obs.settings.domain.Employee;
import ua.obs.settings.domain.FeatureFlagRule;
import ua.obs.settings.domain.HistoryEntry;
import ua.obs.settings.domain.InvalidValue;
import ua.obs.settings.domain.Role;
import ua.obs.settings.domain.Scope;
import ua.obs.settings.domain.ScopeType;
import ua.obs.settings.domain.SlotValue;
import ua.obs.settings.domain.Setting;
import ua.obs.settings.domain.SettingDefinition;
import ua.obs.settings.domain.SettingKey;
import ua.obs.settings.domain.SettingType;
import ua.obs.settings.domain.SettingValue;

/** Protobuf contract to and from the domain. Unset or unknown enum values are refused rather than guessed. */
final class SettingsMessages {
    private SettingsMessages() { }

    // ------------------------------------------------------------------ requests

    static Employee employee(EmployeeActor actor) {
        if (!actor.isInitialized() || actor.getEmployeeId().isEmpty()) throw new InvalidValue("EMPLOYEE_REQUIRED");
        var roles = EnumSet.noneOf(Role.class);
        // A role this service does not know yet grants nothing here.
        for (String role : actor.getRolesList()) for (Role known : Role.values()) if (known.name().equals(role)) roles.add(known);
        return new Employee(CanonicalUuid.parse(actor.getEmployeeId(), "INVALID_EMPLOYEE"), roles, actor.getSessionId(), actor.getIpAddress());
    }

    static SettingKey key(String key) { return new SettingKey(key); }

    static UUID changeId(String id) { return CanonicalUuid.parse(id, "INVALID_CHANGE_ID"); }

    static Set<String> namespaces(List<String> namespaces) {
        var unique = new LinkedHashSet<>(namespaces);
        if (unique.size() != namespaces.size()) throw new InvalidValue("DUPLICATE_NAMESPACE");
        return unique;
    }

    static List<ChangeItem> items(List<ua.obs.settings.api.v1.ChangeItem> items) {
        if (items.isEmpty() || items.size() > ChangeRequest.MAX_ITEMS) throw new InvalidValue("INVALID_CHANGE_ITEM_COUNT");
        return items.stream().map(item -> {
            var operation = switch (item.getOperation()) {
                case CHANGE_OPERATION_SET -> ChangeOperation.SET;
                case CHANGE_OPERATION_RESET -> ChangeOperation.RESET;
                default -> throw new InvalidValue("INVALID_CHANGE_OPERATION");
            };
            if (operation == ChangeOperation.RESET && item.hasValue()) throw new InvalidValue("INVALID_CHANGE_ITEM");
            SettingValue value = item.hasValue() ? value(item.getValue()) : null;
            return new ChangeItem(key(item.getKey()), scope(item.getScope()), operation, value, item.getExpectedRevision());
        }).toList();
    }

    static Set<ChangeStatus> statuses(List<ua.obs.settings.api.v1.ChangeStatus> statuses) {
        var result = EnumSet.noneOf(ChangeStatus.class);
        for (var status : statuses) result.add(switch (status) {
            case CHANGE_STATUS_PENDING_APPROVAL -> ChangeStatus.PENDING_APPROVAL;
            case CHANGE_STATUS_APPLIED -> ChangeStatus.APPLIED;
            case CHANGE_STATUS_REJECTED -> ChangeStatus.REJECTED;
            case CHANGE_STATUS_CANCELLED -> ChangeStatus.CANCELLED;
            case CHANGE_STATUS_EXPIRED -> ChangeStatus.EXPIRED;
            case CHANGE_STATUS_STALE -> ChangeStatus.STALE;
            default -> throw new InvalidValue("INVALID_CHANGE_STATUS");
        });
        return result;
    }

    static Scope scope(ua.obs.settings.api.v1.Scope scope) {
        var type = switch (scope.getType()) {
            case SCOPE_TYPE_GLOBAL -> ScopeType.GLOBAL;
            case SCOPE_TYPE_CHANNEL -> ScopeType.CHANNEL;
            case SCOPE_TYPE_CLIENT -> ScopeType.CLIENT;
            default -> throw new InvalidValue("INVALID_SCOPE");
        };
        return new Scope(type, scope.getValue());
    }

    static SettingValue value(ua.obs.settings.api.v1.SettingValue value) {
        return switch (value.getKindCase()) {
            case BOOL_VALUE -> new SettingValue.BoolValue(value.getBoolValue());
            case INT_VALUE -> new SettingValue.IntValue(value.getIntValue());
            case STRING_VALUE -> new SettingValue.StringValue(value.getStringValue());
            case LIST_VALUE -> new SettingValue.ListValue(value.getListValue().getItemsList());
            case DURATION_VALUE -> {
                var d = value.getDurationValue();
                if (d.getSeconds() < 0 || d.getNanos() < 0 || d.getNanos() > 999_999_999) throw new InvalidValue("INVALID_DURATION_VALUE");
                yield new SettingValue.DurationValue(Duration.ofSeconds(d.getSeconds(), d.getNanos()));
            }
            case FLAG_VALUE -> {
                var flag = value.getFlagValue();
                var channels = EnumSet.noneOf(Channel.class);
                for (var channel : flag.getChannelsList()) channels.add(channel(channel));
                if (channels.size() != flag.getChannelsCount()) throw new InvalidValue("DUPLICATE_CHANNEL");
                yield new SettingValue.FlagValue(new FeatureFlagRule(flag.getEnabled(), flag.getRolloutPercent(),
                        clients(flag.getAllowedClientIdsList()), clients(flag.getDeniedClientIdsList()), channels));
            }
            case KIND_NOT_SET -> throw new InvalidValue("VALUE_REQUIRED");
        };
    }

    private static Set<UUID> clients(List<String> ids) {
        if (ids.size() > FeatureFlagRule.MAX_TARGETED_CLIENTS) throw new InvalidValue("TOO_MANY_TARGETED_CLIENTS");
        var clients = new TreeSet<UUID>();
        for (String id : ids) if (!clients.add(CanonicalUuid.parse(id, "INVALID_CLIENT_ID"))) throw new InvalidValue("DUPLICATE_CLIENT_ID");
        return clients;
    }

    private static Channel channel(ua.obs.settings.api.v1.Channel channel) {
        return switch (channel) {
            case CHANNEL_WEB -> Channel.WEB;
            case CHANNEL_MOBILE -> Channel.MOBILE;
            case CHANNEL_API -> Channel.API;
            default -> throw new InvalidValue("INVALID_CHANNEL");
        };
    }

    static Long cursor(String token) {
        if (token.isEmpty()) return null;
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(token), StandardCharsets.US_ASCII);
            if (!decoded.startsWith("v1:")) throw new InvalidValue("INVALID_PAGE_TOKEN");
            return Long.parseLong(decoded.substring(3));
        } catch (IllegalArgumentException ex) {
            throw new InvalidValue("INVALID_PAGE_TOKEN");
        }
    }

    static String token(Long cursor) {
        return cursor == null ? "" : Base64.getUrlEncoder().withoutPadding().encodeToString(("v1:" + cursor).getBytes(StandardCharsets.US_ASCII));
    }

    // ------------------------------------------------------------------ responses

    static ua.obs.settings.api.v1.Setting setting(Setting setting) {
        var message = ua.obs.settings.api.v1.Setting.newBuilder().setDefinition(definition(setting.definition()));
        setting.values().forEach(v -> message.addValues(scoped(v)));
        return message.build();
    }

    static ua.obs.settings.api.v1.SnapshotEntry entry(Setting setting) {
        var entry = ua.obs.settings.api.v1.SnapshotEntry.newBuilder().setKey(setting.definition().key().value())
                .setType(type(setting.definition().type())).setDefaultValue(value(setting.definition().defaultValue()));
        setting.values().forEach(v -> entry.addOverrides(scoped(v)));
        return entry.build();
    }

    static ua.obs.settings.api.v1.SettingDefinition definition(SettingDefinition definition) {
        var message = ua.obs.settings.api.v1.SettingDefinition.newBuilder().setKey(definition.key().value())
                .setNamespace(definition.namespace()).setOwnerService(definition.ownerService()).setType(type(definition.type()))
                .setCriticality(definition.criticality() == Criticality.SECURITY ? ua.obs.settings.api.v1.Criticality.CRITICALITY_SECURITY
                        : ua.obs.settings.api.v1.Criticality.CRITICALITY_STANDARD)
                .setDefaultValue(value(definition.defaultValue())).setConstraints(constraints(definition.constraints()))
                .setDescription(definition.description());
        definition.allowedScopes().forEach(s -> message.addAllowedScopes(scopeType(s)));
        return message.build();
    }

    static ua.obs.settings.api.v1.ChangeRequest change(ChangeRequest change) {
        var message = ua.obs.settings.api.v1.ChangeRequest.newBuilder().setChangeId(change.id().toString())
                .setStatus(ua.obs.settings.api.v1.ChangeStatus.valueOf("CHANGE_STATUS_" + change.status().name()))
                .setReason(change.reason()).setAuthorEmployeeId(change.author().toString())
                .setCreatedAt(timestamp(change.createdAt())).setExpiresAt(timestamp(change.expiresAt()))
                .setRequiresApproval(change.requiresApproval()).setAppliedVersion(change.appliedVersion());
        if (change.decidedBy() != null) message.setDecidedByEmployeeId(change.decidedBy().toString());
        if (change.decidedAt() != null) message.setDecidedAt(timestamp(change.decidedAt()));
        if (change.decisionComment() != null) message.setDecisionComment(change.decisionComment());
        for (ChangeItem item : change.items()) {
            var proto = ua.obs.settings.api.v1.ChangeItem.newBuilder().setKey(item.key().value()).setScope(scope(item.scope()))
                    .setOperation(item.operation() == ChangeOperation.SET ? ua.obs.settings.api.v1.ChangeOperation.CHANGE_OPERATION_SET
                            : ua.obs.settings.api.v1.ChangeOperation.CHANGE_OPERATION_RESET)
                    .setExpectedRevision(item.expectedRevision());
            if (item.value() != null) proto.setValue(value(item.value()));
            message.addItems(proto);
        }
        return message.build();
    }

    static ua.obs.settings.api.v1.SettingHistoryEntry history(HistoryEntry entry) {
        var message = ua.obs.settings.api.v1.SettingHistoryEntry.newBuilder().setScope(scope(entry.scope()))
                .setRevision(entry.revision()).setChangeId(entry.changeId().toString()).setVersion(entry.version())
                .setAuthorEmployeeId(entry.author().toString()).setApproverEmployeeId(entry.approver().toString())
                .setAppliedAt(timestamp(entry.appliedAt()));
        if (entry.oldValue() != null) message.setOldValue(value(entry.oldValue()));
        if (entry.newValue() != null) message.setNewValue(value(entry.newValue()));
        return message.build();
    }

    private static ua.obs.settings.api.v1.SlotValue scoped(SlotValue value) {
        return ua.obs.settings.api.v1.SlotValue.newBuilder().setScope(scope(value.scope())).setValue(value(value.value()))
                .setRevision(value.revision()).setUpdatedAt(timestamp(value.updatedAt()))
                .setUpdatedByEmployeeId(value.updatedBy().toString()).setChangeId(value.changeId().toString()).build();
    }

    static ua.obs.settings.api.v1.SettingValue value(SettingValue value) {
        var message = ua.obs.settings.api.v1.SettingValue.newBuilder();
        switch (value) {
            case SettingValue.BoolValue(boolean bool) -> message.setBoolValue(bool);
            case SettingValue.IntValue(long number) -> message.setIntValue(number);
            case SettingValue.StringValue(String text) -> message.setStringValue(text);
            case SettingValue.ListValue(List<String> items) -> message.setListValue(StringList.newBuilder().addAllItems(items));
            case SettingValue.DurationValue(Duration duration) -> message.setDurationValue(duration(duration));
            case SettingValue.FlagValue(FeatureFlagRule rule) -> {
                var flag = ua.obs.settings.api.v1.FeatureFlagRule.newBuilder().setEnabled(rule.enabled()).setRolloutPercent(rule.rolloutPercent());
                rule.allowedClients().forEach(c -> flag.addAllowedClientIds(c.toString()));
                rule.deniedClients().forEach(c -> flag.addDeniedClientIds(c.toString()));
                rule.channels().forEach(c -> flag.addChannels(ua.obs.settings.api.v1.Channel.valueOf("CHANNEL_" + c.name())));
                message.setFlagValue(flag);
            }
        }
        return message.build();
    }

    private static ua.obs.settings.api.v1.Constraints constraints(Constraints c) {
        var message = ua.obs.settings.api.v1.Constraints.newBuilder().addAllAllowedValues(c.allowedValues());
        if (c.min() != null) message.setMin(c.min());
        if (c.max() != null) message.setMax(c.max());
        if (c.minDuration() != null) message.setMinDuration(duration(c.minDuration()));
        if (c.maxDuration() != null) message.setMaxDuration(duration(c.maxDuration()));
        if (c.pattern() != null) message.setPattern(c.pattern());
        if (c.maxLength() != null) message.setMaxLength(c.maxLength());
        if (c.maxItems() != null) message.setMaxItems(c.maxItems());
        return message.build();
    }

    private static ua.obs.settings.api.v1.Scope scope(Scope scope) {
        return ua.obs.settings.api.v1.Scope.newBuilder().setType(scopeType(scope.type())).setValue(scope.value()).build();
    }

    private static ua.obs.settings.api.v1.ScopeType scopeType(ScopeType type) {
        return ua.obs.settings.api.v1.ScopeType.valueOf("SCOPE_TYPE_" + type.name());
    }

    private static ua.obs.settings.api.v1.SettingType type(SettingType type) {
        return ua.obs.settings.api.v1.SettingType.valueOf("SETTING_TYPE_" + type.name());
    }

    private static com.google.protobuf.Duration duration(Duration duration) {
        return com.google.protobuf.Duration.newBuilder().setSeconds(duration.getSeconds()).setNanos(duration.getNano()).build();
    }

    private static Timestamp timestamp(Instant instant) {
        return Timestamp.newBuilder().setSeconds(instant.getEpochSecond()).setNanos(instant.getNano()).build();
    }
}
