package ua.obs.settings.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

/** Catalogue row. Written only by Flyway migrations, hence immutable here. */
@Entity
@Immutable
@Table(name = "setting_definitions", schema = "settings")
public class SettingDefinitionEntity {
    @Id
    @Column(name = "key")
    private String key;

    @Column(name = "namespace", insertable = false, updatable = false)
    private String namespace;

    @Column(name = "owner_service", nullable = false)
    private String ownerService;

    @Column(name = "type", nullable = false)
    private String type;

    @Column(name = "criticality", nullable = false)
    private String criticality;

    @Column(name = "allowed_scopes", nullable = false)
    private String[] allowedScopes;

    @Column(name = "default_value", nullable = false, columnDefinition = "jsonb")
    private String defaultValue;

    @Column(name = "constraints", nullable = false, columnDefinition = "jsonb")
    private String constraints;

    @Column(name = "description", nullable = false)
    private String description;

    @Column(name = "deprecated", nullable = false)
    private boolean deprecated;

    protected SettingDefinitionEntity() {
    }

    String key() { return key; }
    String ownerService() { return ownerService; }
    String type() { return type; }
    String criticality() { return criticality; }
    String[] allowedScopes() { return allowedScopes.clone(); }
    String defaultValue() { return defaultValue; }
    String constraints() { return constraints; }
    String description() { return description; }
    boolean deprecated() { return deprecated; }
}
