package ua.obs.settings.domain;

import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;

/** Typed value of one slot. {@link #canonical()} is stable and feeds idempotency fingerprints. */
public sealed interface SettingValue {
    SettingType type();
    String canonical();

    record BoolValue(boolean value) implements SettingValue {
        public SettingType type() { return SettingType.BOOLEAN; }
        public String canonical() { return "b:" + value; }
    }

    record IntValue(long value) implements SettingValue {
        public SettingType type() { return SettingType.INTEGER; }
        public String canonical() { return "i:" + value; }
    }

    record StringValue(String value) implements SettingValue {
        public StringValue {
            if (value == null || value.length() > 1024 || value.codePoints().anyMatch(Character::isISOControl))
                throw new InvalidValue("INVALID_STRING_VALUE");
        }
        public SettingType type() { return SettingType.STRING; }
        public String canonical() { return "s:" + value.length() + ":" + value; }
    }

    record ListValue(List<String> items) implements SettingValue {
        public ListValue {
            if (items == null || items.size() > 200) throw new InvalidValue("INVALID_LIST_VALUE");
            items = List.copyOf(items);
            for (String item : items) if (item.isEmpty() || item.length() > 256 || item.codePoints().anyMatch(Character::isISOControl))
                throw new InvalidValue("INVALID_LIST_VALUE");
            if (items.stream().distinct().count() != items.size()) throw new InvalidValue("DUPLICATE_LIST_ITEM");
        }
        public SettingType type() { return SettingType.STRING_LIST; }
        public String canonical() { return items.stream().map(i -> i.length() + ":" + i).collect(Collectors.joining(",", "l:[", "]")); }
    }

    record DurationValue(Duration value) implements SettingValue {
        public DurationValue {
            if (value == null || value.isNegative() || value.compareTo(Duration.ofDays(3660)) > 0 || value.getNano() % 1_000_000 != 0)
                throw new InvalidValue("INVALID_DURATION_VALUE");
        }
        public SettingType type() { return SettingType.DURATION; }
        public String canonical() { return "d:" + value; }
    }

    record FlagValue(FeatureFlagRule rule) implements SettingValue {
        public FlagValue {
            if (rule == null) throw new InvalidValue("INVALID_FLAG_VALUE");
        }
        public SettingType type() { return SettingType.FEATURE_FLAG; }
        public String canonical() {
            return "f:" + rule.enabled() + ":" + rule.rolloutPercent() + ":" + rule.allowedClients() + ":" + rule.deniedClients() + ":" + rule.channels();
        }
    }
}
