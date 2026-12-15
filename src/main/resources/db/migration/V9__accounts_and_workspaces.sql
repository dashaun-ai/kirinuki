CREATE TABLE workspace (
    id UUID PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

INSERT INTO workspace (id, name, created_at)
VALUES ('00000000-0000-0000-0000-000000000001', 'Kirinuki workspace', CURRENT_TIMESTAMP);

CREATE TABLE app_user (
    id UUID PRIMARY KEY,
    email VARCHAR(320) NOT NULL,
    normalized_email VARCHAR(320) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    display_name VARCHAR(120) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE workspace_membership (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    workspace_id UUID NOT NULL REFERENCES workspace(id) ON DELETE CASCADE,
    role VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_workspace_membership_user_workspace UNIQUE (user_id, workspace_id)
);

CREATE INDEX idx_workspace_membership_workspace ON workspace_membership(workspace_id);

ALTER TABLE video
    ADD COLUMN workspace_id UUID;

UPDATE video
SET workspace_id = '00000000-0000-0000-0000-000000000001'
WHERE workspace_id IS NULL;

ALTER TABLE video
    ALTER COLUMN workspace_id SET DEFAULT '00000000-0000-0000-0000-000000000001',
    ALTER COLUMN workspace_id SET NOT NULL,
    ADD CONSTRAINT fk_video_workspace FOREIGN KEY (workspace_id) REFERENCES workspace(id),
    DROP CONSTRAINT video_youtube_id_key;

CREATE UNIQUE INDEX uk_video_workspace_youtube ON video(workspace_id, youtube_id);
CREATE INDEX idx_video_workspace_ingested ON video(workspace_id, ingested_at DESC);
