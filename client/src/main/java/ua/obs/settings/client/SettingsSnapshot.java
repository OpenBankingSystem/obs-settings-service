package ua.obs.settings.client;

import com.google.protobuf.Duration;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import ua.obs.settings.api.v1.FeatureFlagRule;
import ua.obs.settings.api.v1.GetSnapshotResponse;
import ua.obs.settings.api.v1.ScopeType;
import ua.obs.settings.api.v1.SlotValue;
import ua.obs.settings.api.v1.SettingValue;
import ua.obs.settings.api.v1.SnapshotEntry;

/**
 * Immutable configuration at one version. Resolution: CLIENT, CHANNEL, GLOBAL override, then the catalogue default.
 * Asking for a key outside the loaded namespaces, or with the wrong type, is a programming error and throws.
 */
public final class SettingsSnapshot {
    private final long version;
    private final Map<String, SnapshotEntry> entries;

    SettingsSnapshot(GetSnapshotResponse response) {
        this.version = response.getVersion();
        this.entries = response.getEntriesList().stream().collect(Collectors.toUnmodifiableMap(SnapshotEntry::getKey, e -> e));
    }

    public long version() { return version; }

    public boolean contains(String key) { return entries.containsKey(key); }

    public SettingValue resolve(String key, EvaluationContext context) {
        var entry = entries.get(key);
        if (entry == null) throw new IllegalArgumentException("Unknown setting " + key);
        SlotValue global = null, channel = null, client = null;
        for (var override : entry.getOverridesList()) {
            var scope = override.getScope();
            if (scope.getType() == ScopeType.SCOPE_TYPE_GLOBAL) global = override;
            else if (scope.getType() == ScopeType.SCOPE_TYPE_CHANNEL && context.channel() != null
                    && scope.getValue().equals(context.channel().name().substring("CHANNEL_".length()))) channel = override;
            else if (scope.getType() == ScopeType.SCOPE_TYPE_CLIENT && context.clientId() != null
                    && scope.getValue().equals(context.clientId().toString())) client = override;
        }
        var winner = client != null ? client : channel != null ? channel : global;
        return winner != null ? winner.getValue() : entry.getDefaultValue();
    }

    public boolean getBoolean(String key, EvaluationContext context) { return typed(key, context, SettingValue.KindCase.BOOL_VALUE).getBoolValue(); }

    public long getLong(String key, EvaluationContext context) { return typed(key, context, SettingValue.KindCase.INT_VALUE).getIntValue(); }

    public String getString(String key, EvaluationContext context) {
        return typed(key, context, SettingValue.KindCase.STRING_VALUE).getStringValue();
    }

    public List<String> getList(String key, EvaluationContext context) {
        return List.copyOf(typed(key, context, SettingValue.KindCase.LIST_VALUE).getListValue().getItemsList());
    }

    public java.time.Duration getDuration(String key, EvaluationContext context) {
        Duration d = typed(key, context, SettingValue.KindCase.DURATION_VALUE).getDurationValue();
        return java.time.Duration.ofSeconds(d.getSeconds(), d.getNanos());
    }

    public boolean isEnabled(String flag, EvaluationContext context) {
        return evaluate(flag, typed(flag, context, SettingValue.KindCase.FLAG_VALUE).getFlagValue(), context);
    }

    /** The evaluation order documented on FeatureFlagRule in settings.proto. */
    public static boolean evaluate(String key, FeatureFlagRule rule, EvaluationContext context) {
        if (!rule.getEnabled()) return false;
        String client = context.clientId() == null ? null : context.clientId().toString();
        if (client != null && rule.getDeniedClientIdsList().contains(client)) return false;
        if (rule.getChannelsCount() > 0 && (context.channel() == null || !rule.getChannelsList().contains(context.channel()))) return false;
        if (client != null && rule.getAllowedClientIdsList().contains(client)) return true;
        if (rule.getRolloutPercent() >= 100) return true;
        return client != null && bucket(key, context.clientId()) < rule.getRolloutPercent();
    }

    /** Stable 0-99 bucket: the same client stays enabled while the percentage grows. */
    static int bucket(String key, UUID client) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest((key + ":" + client).getBytes(StandardCharsets.UTF_8));
            long head = ((hash[0] & 0xffL) << 24) | ((hash[1] & 0xffL) << 16) | ((hash[2] & 0xffL) << 8) | (hash[3] & 0xffL);
            return (int) (head % 100);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private SettingValue typed(String key, EvaluationContext context, SettingValue.KindCase kind) {
        var value = resolve(key, context);
        if (value.getKindCase() != kind) throw new IllegalStateException("Setting " + key + " is not " + kind);
        return value;
    }
}
