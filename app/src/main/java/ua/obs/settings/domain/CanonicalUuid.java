package ua.obs.settings.domain;

import java.util.UUID;

public final class CanonicalUuid {
    private CanonicalUuid() { }

    /** Lower-case RFC 9562 text form only; a lenient parse would let two strings name one client. */
    public static UUID parse(String value, String code) {
        if (value == null || value.length() != 36) throw new InvalidValue(code);
        try {
            UUID parsed = UUID.fromString(value);
            if (!parsed.toString().equals(value) || parsed.variant() != 2) throw new InvalidValue(code);
            return parsed;
        } catch (IllegalArgumentException ex) {
            throw new InvalidValue(code);
        }
    }
}
