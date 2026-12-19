CREATE TABLE direct_upload_receipt (
    receipt_key VARCHAR(64) PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    request_id VARCHAR(36) NOT NULL,
    parent_id BIGINT NULL,
    file_name VARCHAR(255) NULL,
    file_size BIGINT NULL,
    content_type VARCHAR(255) NULL,
    content_sha256 VARCHAR(64) NULL,
    status VARCHAR(20) NOT NULL,
    node_id BIGINT NULL,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_direct_upload_owner_request UNIQUE (owner_id, request_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
