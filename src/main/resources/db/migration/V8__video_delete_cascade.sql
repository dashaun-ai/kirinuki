ALTER TABLE clip_review
    DROP CONSTRAINT IF EXISTS clip_review_video_id_fkey,
    ADD CONSTRAINT fk_clip_review_video
        FOREIGN KEY (video_id) REFERENCES video(id) ON DELETE CASCADE;

ALTER TABLE designed_edit
    ADD CONSTRAINT fk_designed_edit_video
        FOREIGN KEY (video_id) REFERENCES video(id) ON DELETE CASCADE;

ALTER TABLE clip_project
    ADD CONSTRAINT fk_clip_project_video
        FOREIGN KEY (video_id) REFERENCES video(id) ON DELETE CASCADE;
