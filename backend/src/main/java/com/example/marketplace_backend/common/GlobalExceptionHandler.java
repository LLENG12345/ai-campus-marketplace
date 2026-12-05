package com.example.marketplace_backend.common;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;

@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private ResponseEntity<ApiResponse<Void>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(ApiResponse.error(status.value(), message));
    }

    @ExceptionHandler(BusinessException.class)
    ResponseEntity<ApiResponse<Void>> business(BusinessException ex) {
        var builder = ResponseEntity.status(ex.getStatus());
        if (ex.getRetryAfterSeconds() != null) {
            builder.header("Retry-After", String.valueOf(ex.getRetryAfterSeconds()));
        }
        return builder.body(ApiResponse.error(ex.getStatus().value(), ex.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiResponse<Void>> validation(MethodArgumentNotValidException ex) {
        var fieldErrors = ex.getBindingResult().getFieldErrors();
        if (!fieldErrors.isEmpty()) {
            var field = fieldErrors.get(0);
            return error(HttpStatus.BAD_REQUEST, field.getField() + ": " + field.getDefaultMessage());
        }
        var globalErrors = ex.getBindingResult().getGlobalErrors();
        String message = globalErrors.isEmpty() ? "请求参数不合法" : globalErrors.get(0).getDefaultMessage();
        return error(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            HandlerMethodValidationException.class, ServletRequestBindingException.class, MultipartException.class})
    ResponseEntity<ApiResponse<Void>> invalidRequest(Exception ex) {
        return error(HttpStatus.BAD_REQUEST, "请求参数不合法，或包含不允许修改的字段");
    }

    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<ApiResponse<Void>> authentication(AuthenticationException ex) {
        return error(HttpStatus.UNAUTHORIZED, "用户名或密码错误，或账号不可用");
    }

    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ApiResponse<Void>> forbidden(AccessDeniedException ex) {
        return error(HttpStatus.FORBIDDEN, "无权执行此操作");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ApiResponse<Void>> conflict(DataIntegrityViolationException ex) {
        return error(HttpStatus.CONFLICT, "数据已存在或仍被引用，请刷新并检查输入");
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    ResponseEntity<ApiResponse<Void>> notFound(Exception ex) {
        return error(HttpStatus.NOT_FOUND, "资源不存在");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiResponse<Void>> method(Exception ex) {
        return error(HttpStatus.METHOD_NOT_ALLOWED, "不支持此请求方法");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ApiResponse<Void>> mediaType(Exception ex) {
        return error(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "请求类型不受支持，图片上传请使用 multipart/form-data，其余写入使用 application/json");
    }

    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    ResponseEntity<ApiResponse<Void>> uploadSize(Exception ex) { return error(HttpStatus.PAYLOAD_TOO_LARGE, "图片不能超过 5MB"); }

    @ExceptionHandler(org.springframework.web.multipart.support.MissingServletRequestPartException.class)
    ResponseEntity<ApiResponse<Void>> missingPart(Exception ex) { return error(HttpStatus.BAD_REQUEST, "请上传名为 file 的图片字段"); }

    @ExceptionHandler({org.springframework.orm.ObjectOptimisticLockingFailureException.class,
            PessimisticLockingFailureException.class, CannotAcquireLockException.class})
    ResponseEntity<ApiResponse<Void>> concurrentUpdate(Exception ex) { return error(HttpStatus.CONFLICT, "数据已变化或当前操作繁忙，请刷新后重试"); }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiResponse<Void>> unexpected(Exception ex) {
        log.error("Unhandled API error", ex);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "服务器内部错误");
    }
}
