package ua.obs.settings.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import ua.obs.settings.domain.Channel;
import ua.obs.settings.domain.FeatureFlagRule;
import ua.obs.settings.domain.SettingValue;

class ValueJsonTest {
    @Test void everyTypeRoundTrips() {
        var client = UUID.fromString("0e2b1d6a-9f53-4a40-8a39-1f0f6e0b6a11");
        List<SettingValue> values = List.of(new SettingValue.BoolValue(true), new SettingValue.IntValue(12),
                new SettingValue.StringValue("Тривають роботи"), new SettingValue.ListValue(List.of("pdf", "xlsx")),
                new SettingValue.DurationValue(Duration.ofDays(90)),
                new SettingValue.FlagValue(new FeatureFlagRule(true, 25, Set.of(client), Set.of(), EnumSet.of(Channel.MOBILE))));
        for (var value : values) assertThat(ValueJson.read(value.type(), ValueJson.write(value))).isEqualTo(value);
    }

    @Test void catalogueJsonParses() {
        var constraints = ValueJson.constraints("{\"minDuration\":\"PT1M\",\"maxDuration\":\"PT2H\",\"allowedValues\":[\"pdf\"],\"maxItems\":3}");
        assertThat(constraints.minDuration()).isEqualTo(Duration.ofMinutes(1));
        assertThat(constraints.allowedValues()).containsExactly("pdf");
        assertThat(ValueJson.read(ua.obs.settings.domain.SettingType.DURATION, "\"P90D\"")).isEqualTo(new SettingValue.DurationValue(Duration.ofDays(90)));
    }
}
