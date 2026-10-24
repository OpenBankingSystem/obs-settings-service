package ua.obs.settings.application;

import java.util.regex.Pattern;
import ua.obs.settings.domain.InvalidValue;

/** Backoffice convention: 1-128 of [A-Za-z0-9._:-], scoped to the employee who sent it. */
public record IdempotencyKey(String value) {
    private static final Pattern FORMAT = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    public IdempotencyKey {
        if (value == null || !FORMAT.matcher(value).matches()) throw new InvalidValue("INVALID_IDEMPOTENCY_KEY");
    }
}
