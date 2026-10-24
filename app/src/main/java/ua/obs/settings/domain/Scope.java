package ua.obs.settings.domain;

import java.util.Locale;

/** Where a value applies. GLOBAL has no value, CHANNEL names a {@link Channel}, CLIENT a canonical client UUID. */
public record Scope(ScopeType type, String value) {
    public static final Scope GLOBAL = new Scope(ScopeType.GLOBAL, "");

    public Scope {
        if (type == null) throw new InvalidValue("INVALID_SCOPE");
        value = value == null ? "" : value;
        switch (type) {
            case GLOBAL -> { if (!value.isEmpty()) throw new InvalidValue("INVALID_SCOPE"); }
            case CHANNEL -> {
                try { if (!Channel.valueOf(value).name().equals(value)) throw new InvalidValue("INVALID_SCOPE"); }
                catch (IllegalArgumentException ex) { throw new InvalidValue("INVALID_SCOPE"); }
            }
            case CLIENT -> CanonicalUuid.parse(value, "INVALID_SCOPE");
        }
    }

    public static Scope channel(Channel channel) { return new Scope(ScopeType.CHANNEL, channel.name()); }

    public String canonical() { return type.name().toLowerCase(Locale.ROOT) + (value.isEmpty() ? "" : ":" + value); }
}
