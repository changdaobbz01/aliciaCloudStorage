ALTER TABLE cloud_user_profile
    ADD COLUMN max_upload_file_size_bytes BIGINT NOT NULL DEFAULT 1073741824;
