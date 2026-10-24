package ua.obs.settings.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import ua.obs.settings.api.v1.*;

class SettingsSnapshotTest {
    static final UUID CLIENT = UUID.fromString("0e2b1d6a-9f53-4a40-8a39-1f0f6e0b6a11");

    static SlotValue override(ScopeType type, String scope, SettingValue value) {
        return SlotValue.newBuilder().setScope(Scope.newBuilder().setType(type).setValue(scope)).setValue(value).setRevision(1).build();
    }

    static SettingValue integer(long value) { return SettingValue.newBuilder().setIntValue(value).build(); }

    final SettingsSnapshot snapshot = new SettingsSnapshot(GetSnapshotResponse.newBuilder().setVersion(3)
            .addEntries(SnapshotEntry.newBuilder().setKey("documents.upload.max-size-mb").setType(SettingType.SETTING_TYPE_INTEGER)
                    .setDefaultValue(integer(20))
                    .addOverrides(override(ScopeType.SCOPE_TYPE_GLOBAL, "", integer(25)))
                    .addOverrides(override(ScopeType.SCOPE_TYPE_CHANNEL, "MOBILE", integer(10)))
                    .addOverrides(override(ScopeType.SCOPE_TYPE_CLIENT, CLIENT.toString(), integer(50))))
            .addEntries(SnapshotEntry.newBuilder().setKey("payments.instant.enabled").setType(SettingType.SETTING_TYPE_FEATURE_FLAG)
                    .setDefaultValue(SettingValue.newBuilder().setFlagValue(FeatureFlagRule.newBuilder().setEnabled(true)
                            .setRolloutPercent(0).addAllowedClientIds(CLIENT.toString()).addChannels(Channel.CHANNEL_WEB))))
            .build());

    @Test void mostSpecificScopeWins() {
        assertThat(snapshot.getLong("documents.upload.max-size-mb", EvaluationContext.GLOBAL)).isEqualTo(25);
        assertThat(snapshot.getLong("documents.upload.max-size-mb", EvaluationContext.of(Channel.CHANNEL_MOBILE, UUID.randomUUID()))).isEqualTo(10);
        assertThat(snapshot.getLong("documents.upload.max-size-mb", EvaluationContext.of(Channel.CHANNEL_MOBILE, CLIENT))).isEqualTo(50);
    }

    @Test void wrongTypeOrUnknownKeyIsAProgrammingError() {
        assertThatThrownBy(() -> snapshot.getBoolean("documents.upload.max-size-mb", EvaluationContext.GLOBAL)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> snapshot.getLong("auth.password.min-length", EvaluationContext.GLOBAL)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test void flagTargetsClientsAndChannels() {
        assertThat(snapshot.isEnabled("payments.instant.enabled", EvaluationContext.of(Channel.CHANNEL_WEB, CLIENT))).isTrue();
        assertThat(snapshot.isEnabled("payments.instant.enabled", EvaluationContext.of(Channel.CHANNEL_MOBILE, CLIENT))).isFalse();
        assertThat(snapshot.isEnabled("payments.instant.enabled", EvaluationContext.of(Channel.CHANNEL_WEB, UUID.randomUUID()))).isFalse();
    }

    @Test void rolloutIsStableAndRoughlyProportional() {
        var rule = FeatureFlagRule.newBuilder().setEnabled(true).setRolloutPercent(30).build();
        var clients = IntStream.range(0, 10_000).mapToObj(i -> new UUID(0x0190000000007000L | i, 0x8000000000000000L | (i * 7919L))).toList();
        long enabled = clients.stream().filter(c -> SettingsSnapshot.evaluate("payments.instant.enabled", rule, EvaluationContext.of(null, c))).count();
        assertThat(enabled).isBetween(2700L, 3300L);
        var wider = rule.toBuilder().setRolloutPercent(60).build();
        // Growing the percentage never turns a client off.
        clients.stream().filter(c -> SettingsSnapshot.evaluate("payments.instant.enabled", rule, EvaluationContext.of(null, c)))
                .forEach(c -> assertThat(SettingsSnapshot.evaluate("payments.instant.enabled", wider, EvaluationContext.of(null, c))).isTrue());
        assertThat(SettingsSnapshot.evaluate("x.y", rule, EvaluationContext.GLOBAL)).isFalse();
        assertThat(SettingsSnapshot.evaluate("x.y", rule.toBuilder().setRolloutPercent(100).build(), EvaluationContext.GLOBAL)).isTrue();
    }
}
