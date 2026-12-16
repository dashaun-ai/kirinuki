CREATE TABLE social_connection (
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL REFERENCES workspace(id) ON DELETE CASCADE,
    platform VARCHAR(20) NOT NULL,
    external_account_id VARCHAR(256) NOT NULL,
    external_account_name VARCHAR(256) NOT NULL,
    access_token TEXT NOT NULL,
    refresh_token TEXT,
    token_expires_at TIMESTAMPTZ,
    scopes TEXT NOT NULL,
    auto_publish BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_social_connection_workspace_platform UNIQUE (workspace_id, platform)
);

CREATE TABLE social_publish_job (
    id UUID PRIMARY KEY,
    workspace_id UUID NOT NULL REFERENCES workspace(id) ON DELETE CASCADE,
    video_id UUID NOT NULL REFERENCES video(id) ON DELETE CASCADE,
    clip_index INTEGER NOT NULL,
    platform VARCHAR(20) NOT NULL,
    connection_id UUID REFERENCES social_connection(id) ON DELETE SET NULL,
    source_path VARCHAR(1024) NOT NULL,
    content TEXT NOT NULL,
    status VARCHAR(20) NOT NULL,
    scheduled_at TIMESTAMPTZ,
    next_attempt_at TIMESTAMPTZ NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 0,
    post_id VARCHAR(256),
    post_url VARCHAR(1024),
    last_error VARCHAR(1024),
    media_token TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT uk_social_publish_clip_platform UNIQUE (video_id, clip_index, platform)
);

CREATE INDEX idx_social_publish_queue ON social_publish_job(status, next_attempt_at);
CREATE INDEX idx_social_publish_video ON social_publish_job(video_id, created_at DESC);
