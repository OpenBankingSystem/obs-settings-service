package ua.obs.settings.application;

import ua.obs.settings.domain.InvalidValue;

/** Keyset page: size 1-200 (0 means the default 50), cursor from the previous page or null. */
public record PageRequest(int size, Long cursor) {
    public PageRequest {
        if (size == 0) size = 50;
        if (size < 1 || size > 200) throw new InvalidValue("INVALID_PAGE_SIZE");
        if (cursor != null && cursor < 1) throw new InvalidValue("INVALID_PAGE_TOKEN");
    }
}
