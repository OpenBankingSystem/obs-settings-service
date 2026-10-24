package ua.obs.settings.application;

import java.util.Set;
import ua.obs.settings.domain.InvalidValue;
import ua.obs.settings.domain.SettingKey;

final class Namespaces {
    private Namespaces() { }

    static void validate(Set<String> namespaces, int minimum) {
        if (namespaces.size() < minimum || namespaces.size() > 32) throw new InvalidValue("INVALID_NAMESPACES");
        namespaces.forEach(SettingKey::namespace);
    }
}
