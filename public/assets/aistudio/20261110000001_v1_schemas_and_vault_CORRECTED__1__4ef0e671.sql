-- =============================================================================
-- MIGRATION: 20261110000001_v1_schemas_and_vault (CORRECTED DRAFT)
-- STATUS: DESIGN ONLY. NOT EXECUTED. Awaiting your review and approval.
-- OWNER NOTE: objects are owned by postgres (the normal Supabase owner).
--             Confirm before running whether you want a dedicated rimont_admin instead.
-- CHECKSUM NOTE: the migration RUNNER must compute the SHA-256 of this file and
--                call ledger.register_and_verify_migration(). Nothing is hardcoded here.
-- =============================================================================

-- Step 1: Preconditions (version and required Supabase roles)
DO $$
BEGIN
    IF current_setting('server_version_num')::INT < 150000 THEN
        RAISE EXCEPTION 'DATABASE_UNSUPPORTED_VERSION: PostgreSQL 15 or higher is required.';
    END IF;

    IF (SELECT count(*) FROM pg_catalog.pg_roles
        WHERE rolname IN ('anon', 'authenticated', 'service_role')) <> 3 THEN
        RAISE EXCEPTION 'PRECONDITION_FAILED: Roles anon, authenticated and service_role must all exist.';
    END IF;
END $$;

-- Step 2: Schemas (public already exists on Supabase; it is not recreated here)
CREATE SCHEMA IF NOT EXISTS vault;
CREATE SCHEMA IF NOT EXISTS ledger;

-- Step 3: Schema permissions
-- vault: no access for any application role.
REVOKE ALL ON SCHEMA vault FROM PUBLIC, anon, authenticated, service_role;
-- ledger: no direct schema access for anon/authenticated; service_role needs USAGE
-- to call the public posting functions defined in Migration 2.
REVOKE ALL ON SCHEMA ledger FROM PUBLIC, anon, authenticated, service_role;
GRANT USAGE ON SCHEMA ledger TO service_role;
-- public: nobody may create objects there except the owner.
REVOKE CREATE ON SCHEMA public FROM PUBLIC;

-- Step 4: Stop new objects in vault/ledger from silently inheriting grants
ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA vault
    REVOKE ALL ON TABLES FROM PUBLIC, anon, authenticated, service_role;
ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA vault
    REVOKE ALL ON SEQUENCES FROM PUBLIC, anon, authenticated, service_role;
ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA vault
    REVOKE ALL ON FUNCTIONS FROM PUBLIC, anon, authenticated, service_role;
ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA ledger
    REVOKE ALL ON TABLES FROM PUBLIC, anon, authenticated, service_role;
ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA ledger
    REVOKE ALL ON SEQUENCES FROM PUBLIC, anon, authenticated, service_role;
ALTER DEFAULT PRIVILEGES FOR ROLE postgres IN SCHEMA ledger
    REVOKE ALL ON FUNCTIONS FROM PUBLIC, anon, authenticated, service_role;

-- Step 5: Migration tracking table
CREATE TABLE IF NOT EXISTS ledger.schema_migrations (
    version           VARCHAR(64)  PRIMARY KEY,
    name              VARCHAR(255) NOT NULL,
    checksum          VARCHAR(64)  NOT NULL,
    applied_by        VARCHAR(64)  NOT NULL DEFAULT CURRENT_USER,
    applied_at        TIMESTAMPTZ  NOT NULL DEFAULT clock_timestamp(),
    execution_time_ms INTEGER      NOT NULL CHECK (execution_time_ms >= 0),
    CONSTRAINT chk_checksum_sha256 CHECK (checksum ~ '^[0-9a-f]{64}$')
);

ALTER TABLE ledger.schema_migrations OWNER TO postgres;
ALTER TABLE ledger.schema_migrations ENABLE ROW LEVEL SECURITY;  -- no policies = deny by default
REVOKE ALL ON ledger.schema_migrations FROM PUBLIC, anon, authenticated, service_role;
GRANT SELECT ON ledger.schema_migrations TO service_role;

-- Step 6: Make the migration history append-only (no UPDATE, DELETE or TRUNCATE)
CREATE OR REPLACE FUNCTION ledger.trg_protect_schema_migrations()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    RAISE EXCEPTION 'MIGRATION_HISTORY_IMMUTABLE: ledger.schema_migrations is append-only.'
        USING ERRCODE = 'insufficient_privilege';
END;
$$;

ALTER FUNCTION ledger.trg_protect_schema_migrations() OWNER TO postgres;
REVOKE ALL ON FUNCTION ledger.trg_protect_schema_migrations() FROM PUBLIC, anon, authenticated, service_role;

DROP TRIGGER IF EXISTS trg_schema_migrations_no_mutation ON ledger.schema_migrations;
CREATE TRIGGER trg_schema_migrations_no_mutation
    BEFORE UPDATE OR DELETE ON ledger.schema_migrations
    FOR EACH ROW EXECUTE FUNCTION ledger.trg_protect_schema_migrations();

DROP TRIGGER IF EXISTS trg_schema_migrations_no_truncate ON ledger.schema_migrations;
CREATE TRIGGER trg_schema_migrations_no_truncate
    BEFORE TRUNCATE ON ledger.schema_migrations
    FOR EACH STATEMENT EXECUTE FUNCTION ledger.trg_protect_schema_migrations();

-- Step 7: Register-and-verify function (race-safe, called by the migration runner)
CREATE OR REPLACE FUNCTION ledger.register_and_verify_migration(
    p_version           VARCHAR(64),
    p_name              VARCHAR(255),
    p_checksum          VARCHAR(64),
    p_execution_time_ms INTEGER
) RETURNS VOID
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_existing_checksum VARCHAR(64);
BEGIN
    -- Insert first; a concurrent or repeated call simply does nothing.
    INSERT INTO ledger.schema_migrations (version, name, checksum, execution_time_ms)
    VALUES (p_version, p_name, p_checksum, p_execution_time_ms)
    ON CONFLICT (version) DO NOTHING;

    -- Then always compare against what is stored.
    SELECT checksum INTO v_existing_checksum
    FROM ledger.schema_migrations
    WHERE version = p_version;

    IF v_existing_checksum <> p_checksum THEN
        RAISE EXCEPTION 'MIGRATION_INTEGRITY_VIOLATION: Version % was applied with checksum %, but the current script has checksum %.',
            p_version, v_existing_checksum, p_checksum
            USING ERRCODE = 'data_exception';
    END IF;
END;
$$;

ALTER FUNCTION ledger.register_and_verify_migration(VARCHAR, VARCHAR, VARCHAR, INTEGER) OWNER TO postgres;
-- Owner-only: not callable by any application role, including service_role.
REVOKE ALL ON FUNCTION ledger.register_and_verify_migration(VARCHAR, VARCHAR, VARCHAR, INTEGER)
    FROM PUBLIC, anon, authenticated, service_role;

-- Step 8: KYC vault
CREATE TABLE IF NOT EXISTS vault.kyc_vault (
    customer_id                  UUID PRIMARY KEY,
    bvn_encrypted                BYTEA,
    bvn_hash                     VARCHAR(64) UNIQUE,   -- keyed hash / blind index, computed by the backend
    nin_encrypted                BYTEA,
    nin_hash                     VARCHAR(64) UNIQUE,
    id_document_type             VARCHAR(32),
    id_document_number_encrypted BYTEA,
    id_document_hash             VARCHAR(64),
    date_of_birth                DATE NOT NULL,
    residential_address          TEXT NOT NULL,
    verification_status          VARCHAR(32) NOT NULL DEFAULT 'UNVERIFIED',
    encryption_key_id            VARCHAR(64) NOT NULL,
    created_at                   TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    updated_at                   TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT chk_kyc_status CHECK (verification_status IN ('UNVERIFIED', 'SUBMITTED', 'VERIFIED', 'REJECTED')),
    CONSTRAINT chk_kyc_bvn_nin_present CHECK (bvn_hash IS NOT NULL OR nin_hash IS NOT NULL),
    CONSTRAINT chk_kyc_bvn_pair CHECK ((bvn_hash IS NULL) = (bvn_encrypted IS NULL)),
    CONSTRAINT chk_kyc_nin_pair CHECK ((nin_hash IS NULL) = (nin_encrypted IS NULL))
);

ALTER TABLE vault.kyc_vault OWNER TO postgres;
ALTER TABLE vault.kyc_vault ENABLE ROW LEVEL SECURITY;  -- defence in depth, no policies
REVOKE ALL ON vault.kyc_vault FROM PUBLIC, anon, authenticated, service_role;

-- Step 9: KYC access audit log
CREATE TABLE IF NOT EXISTS vault.access_audit_log (
    audit_id         BIGSERIAL PRIMARY KEY,
    customer_id      UUID NOT NULL,
    accessor_role    VARCHAR(64) NOT NULL,
    accessor_user_id VARCHAR(64) NOT NULL,
    reason           TEXT NOT NULL,
    accessed_columns TEXT[] NOT NULL,
    ip_address       INET,
    accessed_at      TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);

ALTER TABLE vault.access_audit_log OWNER TO postgres;
ALTER TABLE vault.access_audit_log ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON vault.access_audit_log FROM PUBLIC, anon, authenticated, service_role;
REVOKE ALL ON ALL SEQUENCES IN SCHEMA vault FROM PUBLIC, anon, authenticated, service_role;

-- Step 10: Audit log is append-only (UPDATE, DELETE and TRUNCATE blocked)
CREATE OR REPLACE FUNCTION vault.trg_prevent_audit_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    RAISE EXCEPTION 'SECURITY_VIOLATION: vault.access_audit_log is append-only.'
        USING ERRCODE = 'insufficient_privilege';
END;
$$;

ALTER FUNCTION vault.trg_prevent_audit_mutation() OWNER TO postgres;
REVOKE ALL ON FUNCTION vault.trg_prevent_audit_mutation() FROM PUBLIC, anon, authenticated, service_role;

DROP TRIGGER IF EXISTS trg_audit_immutable ON vault.access_audit_log;
CREATE TRIGGER trg_audit_immutable
    BEFORE UPDATE OR DELETE ON vault.access_audit_log
    FOR EACH ROW EXECUTE FUNCTION vault.trg_prevent_audit_mutation();

DROP TRIGGER IF EXISTS trg_audit_no_truncate ON vault.access_audit_log;
CREATE TRIGGER trg_audit_no_truncate
    BEFORE TRUNCATE ON vault.access_audit_log
    FOR EACH STATEMENT EXECUTE FUNCTION vault.trg_prevent_audit_mutation();

-- Step 11: Registration is done by the migration runner, NOT by this script:
--   SELECT ledger.register_and_verify_migration(
--       '20261110000001', 'v1_schemas_and_vault', '<lowercase hex sha256 computed by runner>', <elapsed ms>);

-- Outside SQL: confirm in Supabase dashboard (API settings) that only the public
-- schema is exposed to PostgREST, so ledger and vault are never reachable via the API.
