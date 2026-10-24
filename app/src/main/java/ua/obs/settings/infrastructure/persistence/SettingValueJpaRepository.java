package ua.obs.settings.infrastructure.persistence;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SettingValueJpaRepository extends JpaRepository<SettingValueEntity, SlotId> {
    List<SettingValueEntity> findByIdKeyIn(Collection<String> keys);

    List<SettingValueEntity> findByIdKeyInAndValueIsNotNull(Collection<String> keys);
}
