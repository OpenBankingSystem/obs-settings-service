package ua.obs.settings.domain;

/** One slot after an applied change: the previous value, the new one and the revision it now carries. */
public record SlotWrite(ChangeItem item, SettingValue oldValue, long revision) {
    public SettingValue newValue() { return item.value(); }
}
