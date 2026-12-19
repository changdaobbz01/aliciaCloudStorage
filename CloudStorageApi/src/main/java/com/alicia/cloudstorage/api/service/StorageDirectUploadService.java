package com.alicia.cloudstorage.api.service;

import com.alicia.cloudstorage.api.dto.*;
import com.alicia.cloudstorage.api.entity.*;
import com.alicia.cloudstorage.api.repository.*;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import org.springframework.web.multipart.MultipartFile;

/** A durable receipt and database row lock serialize one actor's direct upload attempt. */
@Service
public class StorageDirectUploadService {
    private static final Logger log = LoggerFactory.getLogger(StorageDirectUploadService.class);
    private final DirectUploadReceiptRepository receipts;
    private final StorageNodeRepository nodes;
    private final StorageCommandService commands;
    private final CloudObjectCleanupService cleanup;
    private final CosFileStorageService cos;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final TransactionTemplate reservation;

    public StorageDirectUploadService(DirectUploadReceiptRepository receipts, StorageNodeRepository nodes,
            StorageCommandService commands, CloudObjectCleanupService cleanup, CosFileStorageService cos,
            JdbcTemplate jdbc, PlatformTransactionManager manager) {
        this.receipts = receipts; this.nodes = nodes; this.commands = commands;
        this.cleanup = cleanup; this.cos = cos; this.jdbc = jdbc;
        transaction = new TransactionTemplate(manager);
        reservation = new TransactionTemplate(manager);
        reservation.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public StorageNodeSummaryResponse upload(Long userId, Long parentId, MultipartFile file, String rawId) {
        String id = requestId(rawId);
        if (file == null || file.getOriginalFilename() == null || file.getOriginalFilename().isBlank())
            throw new IllegalArgumentException("请选择要上传的文件。");
        String name = file.getOriginalFilename().trim();
        String mime = file.getContentType() == null ? "application/octet-stream" : file.getContentType();
        if (name.length() > 255 || mime.length() > 255) throw new IllegalArgumentException("文件名称或类型过长。");
        String sha = digest(file);
        reserve(userId, id, parentId, name, file.getSize(), mime, sha);
        return transaction.execute(tx -> {
            DirectUploadReceipt receipt = receipts.lockByKey(key(userId, id)).orElseThrow();
            if ("CANCELED".equals(receipt.getStatus())) throw conflict("该上传任务已取消，请新建上传任务。");
            if (!Objects.equals(parentId, receipt.getParentId()) || !name.equals(receipt.getFileName()) ||
                    !Objects.equals(file.getSize(), receipt.getFileSize()) || !mime.equals(receipt.getContentType()) ||
                    !sha.equals(receipt.getContentSha256()))
                throw conflict("重试的文件内容、名称或目标目录已改变，请新建上传任务。");
            if ("COMPLETED".equals(receipt.getStatus())) return completedNode(userId, receipt);
            StorageNodeSummaryResponse result = commands.uploadFile(userId, parentId, file);
            StorageNode node = nodes.findByIdAndOwnerId(result.id(), userId).orElseThrow();
            String objectKey = node.getStoragePath();
            // The COS write cannot be rolled back by the database. Also clean up if receipt/commit fails.
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    if (status != STATUS_ROLLED_BACK) return;
                    try { cleanup.trackAndDeleteNow(List.of(objectKey), CloudObjectCleanupSource.UPLOAD_METADATA_ROLLBACK); }
                    catch (RuntimeException e) { log.warn("Direct upload rollback cleanup failed", e); cos.deleteObjectQuietly(objectKey); }
                }
            });
            receipt.complete(result.id());
            receipts.saveAndFlush(receipt);
            return result;
        });
    }

    public DirectUploadStatusResponse status(Long userId, String rawId) {
        String id = requestId(rawId);
        return transaction.execute(tx -> response(userId, id, receipts.findById(key(userId, id)).orElse(null)));
    }

    public DirectUploadStatusResponse cancel(Long userId, String rawId) {
        String id = requestId(rawId);
        // The tombstone also prevents a delayed POST from recreating a canceled attempt.
        reserve(userId, id, null, null, null, null, null);
        return transaction.execute(tx -> {
            DirectUploadReceipt receipt = receipts.lockByKey(key(userId, id)).orElseThrow();
            if (!"COMPLETED".equals(receipt.getStatus())) {
                receipt.cancel(); receipts.saveAndFlush(receipt);
            }
            return response(userId, id, receipt);
        });
    }

    private void reserve(Long owner, String id, Long parent, String name, Long size, String mime, String sha) {
        reservation.executeWithoutResult(tx -> jdbc.update("""
            INSERT INTO direct_upload_receipt
            (receipt_key, owner_id, request_id, parent_id, file_name, file_size, content_type, content_sha256,
             status, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'READY', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
            ON DUPLICATE KEY UPDATE receipt_key = receipt_key
            """, key(owner, id), owner, id, parent, name, size, mime, sha));
    }

    private DirectUploadStatusResponse response(Long user, String id, DirectUploadReceipt r) {
        if (r == null) return new DirectUploadStatusResponse(1, id, "READY", null);
        if (!"COMPLETED".equals(r.getStatus())) return new DirectUploadStatusResponse(1, id, r.getStatus(), null);
        try { return new DirectUploadStatusResponse(1, id, "COMPLETED", completedNode(user, r)); }
        catch (DirectUploadConflictException e) { return new DirectUploadStatusResponse(1, id, "UNAVAILABLE", null); }
    }

    private StorageNodeSummaryResponse completedNode(Long user, DirectUploadReceipt r) {
        StorageNode n = nodes.findByIdAndOwnerIdAndDeletedFalse(r.getNodeId(), user)
                .filter(node -> Objects.equals(node.getParentId(), r.getParentId()))
                .orElseThrow(() -> conflict("原上传已完成，但文件已移动或删除，请核对文件列表。"));
        return new StorageNodeSummaryResponse(n.getId(), n.getParentId(), n.getNodeName(), n.getNodeType().name(),
                n.getFileSize(), n.getFileExtension(), n.getMimeType(), n.getUpdatedAt(), n.getDeletedAt());
    }

    private static String key(Long user, String id) { return user + ":" + id; }
    private static String requestId(String value) {
        try {
            UUID id = UUID.fromString(value);
            if (!id.toString().equalsIgnoreCase(value)) throw new IllegalArgumentException();
            return id.toString();
        } catch (RuntimeException e) { throw new IllegalArgumentException("上传任务编号格式不正确。"); }
    }
    private static DirectUploadConflictException conflict(String message) { return new DirectUploadConflictException(message); }
    private static String digest(MultipartFile file) {
        try (var input = file.getInputStream()) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024]; int length;
            while ((length = input.read(buffer)) != -1) digest.update(buffer, 0, length);
            return HexFormat.of().formatHex(digest.digest());
        } catch (IOException | NoSuchAlgorithmException e) { throw new IllegalStateException("无法读取上传文件。", e); }
    }
}
