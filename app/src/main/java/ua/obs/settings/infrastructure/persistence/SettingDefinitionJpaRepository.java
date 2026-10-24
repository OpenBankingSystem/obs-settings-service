package ua.obs.settings.infrastructure.persistence;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SettingDefinitionJpaRepository extends JpaRepository<SettingDefinitionEntity, String> {
    List<SettingDefinitionEntity> findAllByOrderByKey();

    List<SettingDefinitionEntity> findByNamespaceInOrderByKey(Collection<String> namespaces);
}
