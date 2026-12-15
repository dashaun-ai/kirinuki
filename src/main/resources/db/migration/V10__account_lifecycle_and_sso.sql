ALTER TABLE app_user
    ADD COLUMN email_verified BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN active_workspace_id UUID REFERENCES workspace(id),
    ADD COLUMN mfa_secret VARCHAR(64),
    ADD COLUMN mfa_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN security_stamp UUID NOT NULL DEFAULT gen_random_uuid();

UPDATE app_user u
SET active_workspace_id = (
    SELECT m.workspace_id FROM workspace_membership m
    WHERE m.user_id = u.id ORDER BY m.created_at, m.id LIMIT 1
);

CREATE TABLE account_token (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    purpose VARCHAR(32) NOT NULL,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_account_token_user_purpose ON account_token(user_id, purpose);
CREATE INDEX idx_account_token_expiry ON account_token(expires_at) WHERE used_at IS NULL;

CREATE TABLE workspace_invitation (
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL REFERENCES workspace(id) ON DELETE CASCADE,
    normalized_email VARCHAR(320) NOT NULL,
    role VARCHAR(20) NOT NULL,
    token_hash VARCHAR(64) NOT NULL UNIQUE,
    invited_by UUID NOT NULL REFERENCES app_user(id),
    expires_at TIMESTAMPTZ NOT NULL,
    accepted_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_workspace_invitation_workspace ON workspace_invitation(workspace_id);
CREATE UNIQUE INDEX uk_workspace_invitation_pending_email
    ON workspace_invitation(workspace_id, normalized_email) WHERE accepted_at IS NULL;

CREATE TABLE federated_identity (
    id UUID PRIMARY KEY,
    registration_id VARCHAR(100) NOT NULL,
    subject VARCHAR(255) NOT NULL,
    user_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_federated_identity_provider_subject UNIQUE (registration_id, subject),
    CONSTRAINT uk_federated_identity_user_provider UNIQUE (user_id, registration_id)
);

CREATE TABLE mfa_recovery_code (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    code_hash VARCHAR(64) NOT NULL,
    used_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_mfa_recovery_code_user_hash UNIQUE (user_id, code_hash)
);

CREATE TABLE auth_throttle (
    key_hash VARCHAR(64) PRIMARY KEY,
    failure_count INTEGER NOT NULL,
    window_started_at TIMESTAMPTZ NOT NULL,
    locked_until TIMESTAMPTZ
);
