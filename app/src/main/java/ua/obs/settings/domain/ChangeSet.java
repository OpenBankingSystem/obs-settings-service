package ua.obs.settings.domain;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Change items checked against the catalogue: every key exists, every value fits its definition. Knows which
 * criticalities it touches, whether the slots are still at the revisions the employee saw, and what applying writes.
 */
public final class ChangeSet {
    private final List<ChangeItem> items;
    private final Set<Criticality> criticalities;

    private ChangeSet(List<ChangeItem> items, Set<Criticality> criticalities) {
        this.items = List.copyOf(items);
        this.criticalities = criticalities;
    }

    public static Set<SettingKey> keys(List<ChangeItem> items) {
        return items.stream().map(ChangeItem::key).collect(Collectors.toUnmodifiableSet());
    }

    public static ChangeSet of(List<ChangeItem> items, Map<SettingKey, SettingDefinition> definitions) {
        var criticalities = EnumSet.noneOf(Criticality.class);
        for (var item : items) {
            var definition = definitions.get(item.key());
            if (definition == null) throw new NotFound("SETTING_NOT_FOUND");
            definition.validate(item.scope(), item.value());
            criticalities.add(definition.criticality());
        }
        return new ChangeSet(items, criticalities);
    }

    /** Empty when the catalogue changed since the proposal so that an item no longer fits. */
    public static Optional<ChangeSet> revalidate(List<ChangeItem> items, Map<SettingKey, SettingDefinition> definitions) {
        try {
            return Optional.of(of(items, definitions));
        } catch (Rejection catalogueChanged) {
            return Optional.empty();
        }
    }

    public List<ChangeItem> items() { return items; }

    public boolean requiresApproval() { return criticalities.contains(Criticality.SECURITY); }

    void requireProposer(Employee employee) { criticalities.forEach(c -> ChangePolicy.requireProposer(employee, c)); }

    boolean current(Map<String, SlotState> slots) {
        return items.stream().allMatch(item -> slots.getOrDefault(item.slot(), SlotState.EMPTY).revision() == item.expectedRevision());
    }

    List<SlotWrite> writes(Map<String, SlotState> slots) {
        return items.stream().map(item -> {
            var before = slots.getOrDefault(item.slot(), SlotState.EMPTY);
            return new SlotWrite(item, before.value(), before.revision() + 1);
        }).toList();
    }
}
