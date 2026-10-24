package ua.obs.settings.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SettingDefinitionTest {
    static final SettingDefinition PASSWORD_MIN = new SettingDefinition(new SettingKey("auth.password.min-length"), "obs-auth-service",
            SettingType.INTEGER, Criticality.SECURITY, Set.of(ScopeType.GLOBAL), new SettingValue.IntValue(12),
            new Constraints(8L, 128L, null, null, null, null, List.of(), null), "min", false);
    static final SettingDefinition EXTENSIONS = new SettingDefinition(new SettingKey("documents.upload.allowed-extensions"),
            "obs-document-service", SettingType.STRING_LIST, Criticality.SECURITY, Set.of(ScopeType.GLOBAL, ScopeType.CLIENT),
            new SettingValue.ListValue(List.of("pdf")), new Constraints(null, null, null, null, null, null, List.of("pdf", "png", "xlsx"), 3),
            "ext", false);
    static final SettingDefinition IDLE = new SettingDefinition(new SettingKey("auth.session.idle-timeout"), "obs-auth-service",
            SettingType.DURATION, Criticality.SECURITY, Set.of(ScopeType.GLOBAL, ScopeType.CHANNEL),
            new SettingValue.DurationValue(Duration.ofMinutes(15)),
            new Constraints(null, null, Duration.ofMinutes(1), Duration.ofHours(2), null, null, List.of(), null), "idle", false);

    @Test void guardrailsCannotBeCrossedWhateverTheRole() {
        PASSWORD_MIN.validate(Scope.GLOBAL, new SettingValue.IntValue(14));
        assertCode(() -> PASSWORD_MIN.validate(Scope.GLOBAL, new SettingValue.IntValue(6)), "VALUE_BELOW_MINIMUM");
        assertCode(() -> PASSWORD_MIN.validate(Scope.GLOBAL, new SettingValue.IntValue(500)), "VALUE_ABOVE_MAXIMUM");
        assertCode(() -> IDLE.validate(Scope.GLOBAL, new SettingValue.DurationValue(Duration.ofHours(8))), "VALUE_ABOVE_MAXIMUM");
    }

    @Test void uploadTypesStayInsideTheApprovedSet() {
        EXTENSIONS.validate(Scope.GLOBAL, new SettingValue.ListValue(List.of("pdf", "xlsx")));
        assertCode(() -> EXTENSIONS.validate(Scope.GLOBAL, new SettingValue.ListValue(List.of("pdf", "exe"))), "VALUE_NOT_ALLOWED");
        assertCode(() -> new SettingValue.ListValue(List.of("pdf", "pdf")), "DUPLICATE_LIST_ITEM");
    }

    @Test void scopeAndTypeMustMatchTheDefinition() {
        var client = new Scope(ScopeType.CLIENT, UUID.randomUUID().toString());
        EXTENSIONS.validate(client, new SettingValue.ListValue(List.of("png")));
        assertCode(() -> PASSWORD_MIN.validate(client, new SettingValue.IntValue(12)), "SCOPE_NOT_ALLOWED");
        assertCode(() -> PASSWORD_MIN.validate(Scope.GLOBAL, new SettingValue.BoolValue(true)), "VALUE_TYPE_MISMATCH");
        IDLE.validate(Scope.channel(Channel.MOBILE), new SettingValue.DurationValue(Duration.ofMinutes(5)));
    }

    @Test void scopesAreCanonical() {
        assertCode(() -> new Scope(ScopeType.CHANNEL, "web"), "INVALID_SCOPE");
        assertCode(() -> new Scope(ScopeType.CLIENT, "3F2504E0-4F89-41D3-9A0C-0305E82C3301"), "INVALID_SCOPE");
        assertCode(() -> new Scope(ScopeType.GLOBAL, "x"), "INVALID_SCOPE");
        assertThat(Scope.channel(Channel.WEB).canonical()).isEqualTo("channel:WEB");
    }

    @Test void keysAreDottedLowerCase() {
        assertThat(new SettingKey("payments.instant.enabled").namespace()).isEqualTo("payments");
        assertCode(() -> new SettingKey("Payments.instant"), "INVALID_SETTING_KEY");
        assertCode(() -> new SettingKey("payments"), "INVALID_SETTING_KEY");
    }

    @Test void flagTargetingIsConsistent() {
        UUID client = UUID.randomUUID();
        assertCode(() -> new FeatureFlagRule(true, 101, Set.of(), Set.of(), Set.of()), "INVALID_ROLLOUT_PERCENT");
        assertCode(() -> new FeatureFlagRule(true, 10, Set.of(client), Set.of(client), Set.of()), "CLIENT_BOTH_ALLOWED_AND_DENIED");
    }

    @Test void deprecatedDefinitionsTakeNoNewValues() {
        var old = new SettingDefinition(PASSWORD_MIN.key(), "obs-auth-service", SettingType.INTEGER, Criticality.SECURITY, Set.of(),
                new SettingValue.IntValue(12), PASSWORD_MIN.constraints(), "old", true);
        assertCode(() -> old.validate(Scope.GLOBAL, new SettingValue.IntValue(12)), "SETTING_DEPRECATED");
    }

    static void assertCode(Runnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOf(Rejection.class).extracting(e -> ((Rejection) e).code()).isEqualTo(code);
    }
}
