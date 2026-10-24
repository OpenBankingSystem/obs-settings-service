package ua.obs.settings.infrastructure.persistence;

import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SettingHistoryJpaRepository extends JpaRepository<SettingHistoryEntity, Long> {
    List<SettingHistoryEntity> findByKeyOrderBySequenceDesc(String key, Limit limit);

    List<SettingHistoryEntity> findByKeyAndSequenceLessThanOrderBySequenceDesc(String key, long before, Limit limit);
}
