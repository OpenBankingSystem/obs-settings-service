package ua.obs.settings.domain;

import java.util.regex.Pattern;

/** Dotted lower-case key, e.g. {@code auth.password.min-length}; the first segment is the namespace. */
public record SettingKey(String value) {
    private static final Pattern FORMAT = Pattern.compile("[a-z][a-z0-9-]{0,39}(\\.[a-z][a-z0-9-]{0,39}){1,5}");
    private static final Pattern NAMESPACE = Pattern.compile("[a-z][a-z0-9-]{0,39}");

    public SettingKey {
        if (value == null || value.length() > 128 || !FORMAT.matcher(value).matches()) throw new InvalidValue("INVALID_SETTING_KEY");
    }

    public String namespace() { return value.substring(0, value.indexOf('.')); }

    public static String namespace(String value) {
        if (value == null || !NAMESPACE.matcher(value).matches()) throw new InvalidValue("INVALID_NAMESPACE");
        return value;
    }

    @Override public String toString() { return value; }
}
