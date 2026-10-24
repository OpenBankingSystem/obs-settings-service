package ua.obs.settings.application;

import java.util.List;
import ua.obs.settings.domain.Setting;

public record Snapshot(long version, boolean notModified, List<Setting> settings) {
    public Snapshot { settings = List.copyOf(settings); }
}
