CREATE TABLE clip_project (
    id UUID PRIMARY KEY,
    video_id UUID NOT NULL,
    clip_index INTEGER NOT NULL,
    document TEXT NOT NULL,
    revision BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL,
    last_error TEXT,
    rendered_revision BIGINT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_project_video_clip UNIQUE (video_id, clip_index)
);

CREATE INDEX idx_clip_project_video ON clip_project(video_id);

CREATE TABLE project_revision (
    id UUID PRIMARY KEY,
    project_id UUID NOT NULL REFERENCES clip_project(id) ON DELETE CASCADE,
    revision BIGINT NOT NULL,
    document TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_project_revision UNIQUE (project_id, revision)
);

CREATE INDEX idx_project_revision_project ON project_revision(project_id, revision DESC);
