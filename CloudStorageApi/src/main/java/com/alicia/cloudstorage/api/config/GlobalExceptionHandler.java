package com.alicia.cloudstorage.api.config;

import com.alicia.cloudstorage.api.principal.PrincipalAccessException;
import com.alicia.cloudstorage.api.dto.ApiErrorResponse;
import com.alicia.cloudstorage.api.identity.IdentityServiceUnavailableException;
import com.alicia.cloudstorage.api.service.CosStorageException;
import com.alicia.cloudstorage.api.service.DirectUploadConflictException;
import com.alicia.cloudstorage.api.service.InvalidDownloadRangeException;
import com.alicia.cloudstorage.api.service.ScopedTrashSnapshotStaleException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.LocalDateTime;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(DirectUploadConflictException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiErrorResponse handleDirectUploadConflict(DirectUploadConflictException ex) {
        return new ApiErrorResponse(409, ex.getMessage(), LocalDateTime.now());
    }

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * 统一处理登录状态和权限相关异常。
     */
    @ExceptionHandler(PrincipalAccessException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public ApiErrorResponse handlePrincipalAccessException(PrincipalAccessException ex) {
        return new ApiErrorResponse(401, ex.getMessage(), LocalDateTime.now());
    }

    /**
     * 统一处理业务参数校验失败异常。
     */
    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiErrorResponse handleIllegalArgumentException(IllegalArgumentException ex) {
        return new ApiErrorResponse(400, ex.getMessage(), LocalDateTime.now());
    }

    @ExceptionHandler(ScopedTrashSnapshotStaleException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiErrorResponse handleScopedTrashSnapshotStale(ScopedTrashSnapshotStaleException ex) {
        return new ApiErrorResponse(409, ex.getMessage(), LocalDateTime.now());
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiErrorResponse handleOptimisticLockingConflict(ObjectOptimisticLockingFailureException ex) {
        return new ApiErrorResponse(409, "资源已被其他操作更新，请刷新后重试。", LocalDateTime.now());
    }

    @ExceptionHandler(IdentityServiceUnavailableException.class)
    @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public ApiErrorResponse handleIdentityServiceUnavailable(IdentityServiceUnavailableException ex) {
        return new ApiErrorResponse(503, ex.getMessage(), LocalDateTime.now());
    }

    /**
     * 统一处理文件系统或本地资源写入失败等服务端状态异常。     */
    @ExceptionHandler(IllegalStateException.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public ApiErrorResponse handleIllegalStateException(IllegalStateException ex) {
        return new ApiErrorResponse(500, ex.getMessage(), LocalDateTime.now());
    }

    /**
     * 统一处理基于注解的请求体验证异常。
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiErrorResponse handleValidationException(MethodArgumentNotValidException ex) {
        FieldError fieldError = ex.getBindingResult().getFieldErrors().stream().findFirst().orElse(null);
        String message = fieldError == null ? "请求参数校验失败。" : fieldError.getDefaultMessage();
        return new ApiErrorResponse(400, message, LocalDateTime.now());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiErrorResponse handleUnreadableMessage(HttpMessageNotReadableException ex) {
        return new ApiErrorResponse(400, "请求内容不正确，请检查请求体格式。", LocalDateTime.now());
    }

    /**
     * 统一处理数据库唯一约束等冲突异常，并尽量返回更友好的冲突提示。
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiErrorResponse handleDataIntegrityViolation(DataIntegrityViolationException ex) {
        String detailMessage = ex.getMostSpecificCause() == null
                ? ex.getMessage()
                : ex.getMostSpecificCause().getMessage();
        String message = detailMessage != null && detailMessage.contains("uk_storage_node_owner_parent_active_name")
                ? "同级目录下已存在同名文件或文件夹。"
                : "提交的数据与现有记录冲突。";

        return new ApiErrorResponse(400, message, LocalDateTime.now());
    }

    /**
     * 统一处理腾讯 COS 访问异常，返回普通用户能理解的云存储错误。
     */
    @ExceptionHandler(CosStorageException.class)
    @ResponseStatus(HttpStatus.BAD_GATEWAY)
    public ApiErrorResponse handleCosStorageException(CosStorageException ex) {
        return new ApiErrorResponse(502, ex.getMessage(), LocalDateTime.now());
    }

    @ExceptionHandler(InvalidDownloadRangeException.class)
    public ResponseEntity<ApiErrorResponse> handleInvalidDownloadRange(InvalidDownloadRangeException ex) {
        return ResponseEntity
                .status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                .header(HttpHeaders.CONTENT_RANGE, "bytes */" + ex.getTotalLength())
                .body(new ApiErrorResponse(416, ex.getMessage(), LocalDateTime.now()));
    }

    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ApiErrorResponse handleRouteNotFound(Exception ex) {
        return new ApiErrorResponse(404, "请求的资源不存在。", LocalDateTime.now());
    }

    /**
     * 兜底处理系统未预期异常，避免堆栈直接暴露给前端。
     */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public ApiErrorResponse handleUnexpectedException(Exception ex) {
        log.error("Unhandled API exception", ex);
        return new ApiErrorResponse(500, "服务器发生未预期错误。", LocalDateTime.now());
    }
}
