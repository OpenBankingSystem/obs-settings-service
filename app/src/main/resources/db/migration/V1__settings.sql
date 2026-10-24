-- Catalogue: one row per key a service knows how to read. Changed only by migrations.
CREATE TABLE settings.setting_definitions (
    key VARCHAR(128) PRIMARY KEY CHECK (key ~ '^[a-z][a-z0-9-]{0,39}(\.[a-z][a-z0-9-]{0,39}){1,5}$'),
    namespace VARCHAR(40) GENERATED ALWAYS AS (split_part(key, '.', 1)) STORED,
    owner_service VARCHAR(64) NOT NULL CHECK (owner_service ~ '^[a-z][a-z0-9-]{1,63}$'),
    type VARCHAR(16) NOT NULL CHECK (type IN ('BOOLEAN','INTEGER','STRING','STRING_LIST','DURATION','FEATURE_FLAG')),
    criticality VARCHAR(16) NOT NULL CHECK (criticality IN ('STANDARD','SECURITY')),
    allowed_scopes VARCHAR(16)[] NOT NULL CHECK (cardinality(allowed_scopes) > 0
        AND allowed_scopes <@ ARRAY['GLOBAL','CHANNEL','CLIENT']::VARCHAR(16)[] AND 'GLOBAL' = ANY(allowed_scopes)),
    default_value JSONB NOT NULL,
    constraints JSONB NOT NULL DEFAULT '{}'::jsonb CHECK (jsonb_typeof(constraints) = 'object'),
    description VARCHAR(500) NOT NULL,
    deprecated BOOLEAN NOT NULL DEFAULT false,
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX setting_definitions_namespace ON settings.setting_definitions (namespace, key);

-- Monotonic version of the whole configuration; the row lock serializes every apply.
CREATE TABLE settings.config_state (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    version BIGINT NOT NULL CHECK (version >= 0)
);
INSERT INTO settings.config_state (id, version) VALUES (1, 0);

CREATE TABLE settings.change_requests (
    sequence BIGINT GENERATED ALWAYS AS IDENTITY UNIQUE,
    id UUID PRIMARY KEY,
    status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING_APPROVAL','APPLIED','REJECTED','CANCELLED','EXPIRED','STALE')),
    author_employee_id UUID NOT NULL,
    idempotency_key VARCHAR(128) NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL CHECK (char_length(request_fingerprint) = 64),
    reason VARCHAR(500) NOT NULL,
    requires_approval BOOLEAN NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL CHECK (expires_at > created_at),
    decided_by UUID,
    decided_at TIMESTAMPTZ,
    decision_comment VARCHAR(500),
    applied_version BIGINT NOT NULL DEFAULT 0 CHECK (applied_version >= 0),
    UNIQUE (author_employee_id, idempotency_key),
    CHECK ((status = 'PENDING_APPROVAL') = (decided_at IS NULL)),
    CHECK ((status = 'APPLIED') = (applied_version > 0)),
    -- Four eyes: whoever approves a request that needs approval is not its author.
    CHECK (NOT (requires_approval AND status = 'APPLIED' AND decided_by = author_employee_id))
);
CREATE INDEX change_requests_pending ON settings.change_requests (expires_at) WHERE status = 'PENDING_APPROVAL';
CREATE INDEX change_requests_status ON settings.change_requests (status, sequence DESC);

CREATE TABLE settings.change_items (
    change_id UUID NOT NULL REFERENCES settings.change_requests (id),
    position INTEGER NOT NULL CHECK (position BETWEEN 0 AND 49),
    key VARCHAR(128) NOT NULL REFERENCES settings.setting_definitions (key),
    scope_type VARCHAR(16) NOT NULL CHECK (scope_type IN ('GLOBAL','CHANNEL','CLIENT')),
    scope_value VARCHAR(64) NOT NULL,
    operation VARCHAR(8) NOT NULL CHECK (operation IN ('SET','RESET')),
    value JSONB,
    expected_revision BIGINT NOT NULL CHECK (expected_revision >= 0),
    PRIMARY KEY (change_id, position),
    UNIQUE (change_id, key, scope_type, scope_value),
    CHECK ((operation = 'SET') = (value IS NOT NULL))
);

-- One row per slot ever written. A NULL value is "no override" and keeps the revision counting.
CREATE TABLE settings.setting_values (
    key VARCHAR(128) NOT NULL REFERENCES settings.setting_definitions (key),
    scope_type VARCHAR(16) NOT NULL CHECK (scope_type IN ('GLOBAL','CHANNEL','CLIENT')),
    scope_value VARCHAR(64) NOT NULL,
    value JSONB,
    revision BIGINT NOT NULL CHECK (revision > 0),
    updated_at TIMESTAMPTZ NOT NULL,
    updated_by UUID NOT NULL,
    change_id UUID NOT NULL REFERENCES settings.change_requests (id),
    PRIMARY KEY (key, scope_type, scope_value)
);

CREATE TABLE settings.setting_history (
    sequence BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    key VARCHAR(128) NOT NULL REFERENCES settings.setting_definitions (key),
    scope_type VARCHAR(16) NOT NULL,
    scope_value VARCHAR(64) NOT NULL,
    old_value JSONB,
    new_value JSONB,
    revision BIGINT NOT NULL,
    change_id UUID NOT NULL REFERENCES settings.change_requests (id),
    version BIGINT NOT NULL,
    author_employee_id UUID NOT NULL,
    approver_employee_id UUID NOT NULL,
    applied_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX setting_history_key ON settings.setting_history (key, sequence DESC);

CREATE FUNCTION settings.history_is_append_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'settings.setting_history is append-only';
END $$;
CREATE TRIGGER setting_history_append_only BEFORE UPDATE OR DELETE OR TRUNCATE ON settings.setting_history
    FOR EACH STATEMENT EXECUTE FUNCTION settings.history_is_append_only();

-- Transactional outbox for audit events and change notifications, ordered per partition key.
CREATE TABLE settings.outbox (
    sequence BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE,
    topic VARCHAR(128) NOT NULL,
    partition_key VARCHAR(200) NOT NULL,
    payload TEXT NOT NULL CHECK (octet_length(payload) <= 65536),
    state VARCHAR(12) NOT NULL DEFAULT 'PENDING' CHECK (state IN ('PENDING','LEASED','PUBLISHED')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    available_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    created_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    lease_owner UUID,
    lease_until TIMESTAMPTZ,
    published_at TIMESTAMPTZ,
    CHECK ((state = 'LEASED') = (lease_owner IS NOT NULL AND lease_until IS NOT NULL)),
    CHECK ((state = 'PUBLISHED') = (published_at IS NOT NULL))
);
CREATE INDEX outbox_due ON settings.outbox (available_at, sequence) WHERE state <> 'PUBLISHED';
CREATE INDEX outbox_key ON settings.outbox (topic, partition_key, sequence) WHERE state <> 'PUBLISHED';
