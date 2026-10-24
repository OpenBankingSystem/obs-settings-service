package ua.obs.settings.domain;

/** What a (key, scope) slot holds now. A slot never written is {@link #EMPTY}: no override, revision 0. */
public record SlotState(SettingValue value, long revision) {
    public static final SlotState EMPTY = new SlotState(null, 0);

    public SlotState {
        if (revision < 0 || (revision == 0 && value != null)) throw new IllegalArgumentException("INVALID_SLOT_STATE");
    }
}
