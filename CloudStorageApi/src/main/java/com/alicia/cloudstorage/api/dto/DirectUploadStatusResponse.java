package com.alicia.cloudstorage.api.dto;

public record DirectUploadStatusResponse(
        int protocolVersion, String requestId, String status, StorageNodeSummaryResponse node
) {}
