package com.alicia.cloudstorage.api.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "direct_upload_receipt")
public class DirectUploadReceipt {
    @Id @Column(name = "receipt_key", length = 64) private String receiptKey;
    @Column(name = "owner_id", nullable = false) private Long ownerId;
    @Column(name = "request_id", length = 36, nullable = false) private String requestId;
    @Column(name = "parent_id") private Long parentId;
    @Column(name = "file_name", length = 255) private String fileName;
    @Column(name = "file_size") private Long fileSize;
    @Column(name = "content_type", length = 255) private String contentType;
    @Column(name = "content_sha256", length = 64) private String contentSha256;
    @Column(nullable = false, length = 20) private String status;
    @Column(name = "node_id") private Long nodeId;
    @Column(name = "created_at", nullable = false) private LocalDateTime createdAt;
    @Column(name = "updated_at", nullable = false) private LocalDateTime updatedAt;

    public String getStatus() { return status; }
    public Long getNodeId() { return nodeId; }
    public Long getParentId() { return parentId; }
    public String getFileName() { return fileName; }
    public Long getFileSize() { return fileSize; }
    public String getContentType() { return contentType; }
    public String getContentSha256() { return contentSha256; }
    public void complete(Long id) { nodeId = id; status = "COMPLETED"; updatedAt = LocalDateTime.now(); }
    public void cancel() { status = "CANCELED"; updatedAt = LocalDateTime.now(); }
}
