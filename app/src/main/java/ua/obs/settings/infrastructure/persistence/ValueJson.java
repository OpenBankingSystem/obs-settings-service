package ua.obs.settings.infrastructure.persistence;

import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import ua.obs.settings.domain.CanonicalUuid;
import ua.obs.settings.domain.Channel;
import ua.obs.settings.domain.Constraints;
import ua.obs.settings.domain.FeatureFlagRule;
import ua.obs.settings.domain.SettingType;
import ua.obs.settings.domain.SettingValue;

/** JSONB form of values and constraints. A stored value that no longer parses is a defect, not a user error. */
final class ValueJson {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private ValueJson() { }

    static String write(SettingValue value) {
        if (value == null) return null;
        JsonNode node = switch (value) {
            case SettingValue.BoolValue(boolean bool) -> NODES.booleanNode(bool);
            case SettingValue.IntValue(long number) -> NODES.numberNode(number);
            case SettingValue.StringValue(String text) -> NODES.stringNode(text);
            case SettingValue.ListValue(List<String> items) -> strings(items);
            case SettingValue.DurationValue(Duration duration) -> NODES.stringNode(duration.toString());
            case SettingValue.FlagValue(FeatureFlagRule rule) -> {
                ObjectNode flag = NODES.objectNode();
                flag.put("enabled", rule.enabled());
                flag.put("rolloutPercent", rule.rolloutPercent());
                flag.set("allowedClients", strings(rule.allowedClients().stream().map(UUID::toString).toList()));
                flag.set("deniedClients", strings(rule.deniedClients().stream().map(UUID::toString).toList()));
                flag.set("channels", strings(rule.channels().stream().map(Channel::name).toList()));
                yield flag;
            }
        };
        return JSON.writeValueAsString(node);
    }

    static SettingValue read(SettingType type, String json) {
        if (json == null) return null;
        JsonNode node = JSON.readTree(json);
        return switch (type) {
            case BOOLEAN -> { require(node.isBoolean()); yield new SettingValue.BoolValue(node.booleanValue()); }
            case INTEGER -> { require(node.isIntegralNumber() && node.canConvertToLong()); yield new SettingValue.IntValue(node.longValue()); }
            case STRING -> { require(node.isString()); yield new SettingValue.StringValue(node.stringValue()); }
            case STRING_LIST -> new SettingValue.ListValue(strings(node));
            case DURATION -> new SettingValue.DurationValue(duration(node));
            case FEATURE_FLAG -> {
                require(node.isObject());
                var channels = EnumSet.noneOf(Channel.class);
                strings(node.path("channels")).forEach(name -> channels.add(Channel.valueOf(name)));
                yield new SettingValue.FlagValue(new FeatureFlagRule(node.path("enabled").booleanValue(false),
                        node.path("rolloutPercent").intValue(0), clients(node.path("allowedClients")),
                        clients(node.path("deniedClients")), channels));
            }
        };
    }

    static Constraints constraints(String json) {
        JsonNode node = JSON.readTree(json);
        require(node.isObject());
        return new Constraints(number(node.get("min")), number(node.get("max")),
                node.has("minDuration") ? duration(node.get("minDuration")) : null,
                node.has("maxDuration") ? duration(node.get("maxDuration")) : null,
                node.has("pattern") ? node.get("pattern").stringValue() : null,
                node.has("maxLength") ? node.get("maxLength").intValue() : null,
                node.has("allowedValues") ? strings(node.get("allowedValues")) : List.of(),
                node.has("maxItems") ? node.get("maxItems").intValue() : null);
    }

    private static ArrayNode strings(List<String> items) {
        ArrayNode array = NODES.arrayNode();
        items.forEach(array::add);
        return array;
    }

    private static List<String> strings(JsonNode node) {
        if (node == null || node.isMissingNode()) return List.of();
        require(node.isArray());
        var items = new ArrayList<String>();
        for (JsonNode item : node.values()) {
            require(item.isString());
            items.add(item.stringValue());
        }
        return items;
    }

    private static Set<UUID> clients(JsonNode node) {
        var clients = new TreeSet<UUID>();
        strings(node).forEach(text -> clients.add(CanonicalUuid.parse(text, "INVALID_CLIENT_ID")));
        return clients;
    }

    private static Duration duration(JsonNode node) {
        require(node.isString());
        try {
            return Duration.parse(node.stringValue());
        } catch (DateTimeParseException ex) {
            throw new IllegalStateException("SETTINGS_STORED_VALUE_UNREADABLE", ex);
        }
    }

    private static Long number(JsonNode node) {
        if (node == null) return null;
        require(node.isIntegralNumber() && node.canConvertToLong());
        return node.longValue();
    }

    private static void require(boolean condition) {
        if (!condition) throw new IllegalStateException("SETTINGS_STORED_VALUE_UNREADABLE");
    }
}
