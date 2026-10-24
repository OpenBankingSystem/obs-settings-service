package ua.obs.settings.infrastructure.persistence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ConfigStateJpaRepository extends JpaRepository<ConfigStateEntity, Short> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from ConfigStateEntity c where c.id = 1")
    ConfigStateEntity lockCurrent();

    @Query("select c.version from ConfigStateEntity c where c.id = 1")
    long currentVersion();
}
