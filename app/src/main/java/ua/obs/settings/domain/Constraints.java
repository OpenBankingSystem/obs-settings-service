package ua.obs.settings.domain;

import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Guardrails of a definition. Only the fields relevant to its type are set; a value outside them is refused
 * whatever the employee's role, so e.g. a password minimum can never be lowered below the floor the bank fixed in code.
 */
public record Constraints(Long min, Long max, Duration minDuration, Duration maxDuration, String pattern, Integer maxLength,
        List<String> allowedValues, Integer maxItems) {
    public static final Constraints NONE = new Constraints(null, null, null, null, null, null, List.of(), null);

    public Constraints {
        allowedValues = allowedValues == null ? List.of() : List.copyOf(allowedValues);
        if (min != null && max != null && min > max) throw new IllegalArgumentException("CONSTRAINT_MIN_ABOVE_MAX");
        if (minDuration != null && maxDuration != null && minDuration.compareTo(maxDuration) > 0)
            throw new IllegalArgumentException("CONSTRAINT_MIN_ABOVE_MAX");
        if (pattern != null) Pattern.compile(pattern);
    }

    void check(SettingValue value) {
        switch (value) {
            case SettingValue.IntValue(long number) -> {
                if (min != null && number < min) throw new InvalidValue("VALUE_BELOW_MINIMUM");
                if (max != null && number > max) throw new InvalidValue("VALUE_ABOVE_MAXIMUM");
            }
            case SettingValue.DurationValue(Duration duration) -> {
                if (minDuration != null && duration.compareTo(minDuration) < 0) throw new InvalidValue("VALUE_BELOW_MINIMUM");
                if (maxDuration != null && duration.compareTo(maxDuration) > 0) throw new InvalidValue("VALUE_ABOVE_MAXIMUM");
            }
            case SettingValue.StringValue(String text) -> {
                if (maxLength != null && text.length() > maxLength) throw new InvalidValue("VALUE_TOO_LONG");
                matches(text);
            }
            case SettingValue.ListValue(List<String> items) -> {
                if (maxItems != null && items.size() > maxItems) throw new InvalidValue("TOO_MANY_ITEMS");
                for (String item : items) {
                    if (maxLength != null && item.length() > maxLength) throw new InvalidValue("VALUE_TOO_LONG");
                    matches(item);
                }
            }
            case SettingValue.FlagValue flag -> {
                int targeted = flag.rule().allowedClients().size() + flag.rule().deniedClients().size();
                if (maxItems != null && targeted > maxItems) throw new InvalidValue("TOO_MANY_TARGETED_CLIENTS");
            }
            case SettingValue.BoolValue bool -> { }
        }
    }

    private void matches(String text) {
        if (pattern != null && !Pattern.compile(pattern).matcher(text).matches()) throw new InvalidValue("VALUE_FORMAT_MISMATCH");
        if (!allowedValues.isEmpty() && !allowedValues.contains(text)) throw new InvalidValue("VALUE_NOT_ALLOWED");
    }
}
