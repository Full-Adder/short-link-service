package com.shortlink.common.error;

import com.shortlink.common.api.ApiResponse;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.List;

/**
 * 全局异常出口。约定：
 * 1) 对外只暴露 code / message / traceId，绝不返回堆栈、SQL 与内部路径；
 * 2) HTTP 状态码与错误码的映射只由 {@link ErrorCode} 决定。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiResponse<Object>> handleBiz(BizException ex) {
        log.info("business error: code={}, message={}", ex.errorCode().code(), ex.getMessage());
        return ResponseEntity.status(ex.errorCode().httpStatus())
                .body(ApiResponse.error(ex.errorCode().code(), ex.getMessage(), ex.data()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Object>> handleArgumentNotValid(MethodArgumentNotValidException ex) {
        return validationFailureFromFieldErrors(ex.getBindingResult().getFieldErrors());
    }

    @ExceptionHandler(BindException.class)
    public ResponseEntity<ApiResponse<Object>> handleBind(BindException ex) {
        return validationFailureFromFieldErrors(ex.getBindingResult().getFieldErrors());
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiResponse<Object>> handleConstraintViolation(ConstraintViolationException ex) {
        List<FieldErrorItem> errors = ex.getConstraintViolations().stream()
                .map(v -> new FieldErrorItem(lastNode(v.getPropertyPath().toString()), v.getMessage()))
                .toList();
        return validationFailure(errors);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiResponse<Object>> handleUnreadable(Exception ex) {
        log.info("request not readable: {}", ex.getClass().getSimpleName());
        return validationFailure(List.of(new FieldErrorItem("request", "请求参数格式不正确")));
    }

    /** 未匹配到任何路由（含静态资源）：按「资源不存在」返回，避免暴露服务端结构。 */
    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class,
            HttpRequestMethodNotSupportedException.class})
    public ResponseEntity<ApiResponse<Object>> handleNotFound(Exception ex) {
        return ResponseEntity.status(ErrorCode.RESOURCE_NOT_FOUND.httpStatus())
                .body(ApiResponse.error(ErrorCode.RESOURCE_NOT_FOUND.code(),
                        ErrorCode.RESOURCE_NOT_FOUND.message(), null));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Object>> handleUnexpected(Exception ex) {
        // 堆栈只进服务端日志，不返回给调用方
        log.error("unexpected error", ex);
        return ResponseEntity.status(ErrorCode.SYSTEM_ERROR.httpStatus())
                .body(ApiResponse.error(ErrorCode.SYSTEM_ERROR.code(),
                        ErrorCode.SYSTEM_ERROR.message(), null));
    }

    private ResponseEntity<ApiResponse<Object>> validationFailureFromFieldErrors(List<FieldError> fieldErrors) {
        List<FieldErrorItem> errors = fieldErrors.stream()
                .map(e -> new FieldErrorItem(e.getField(), e.getDefaultMessage()))
                .toList();
        return validationFailure(errors);
    }

    private ResponseEntity<ApiResponse<Object>> validationFailure(List<FieldErrorItem> errors) {
        return ResponseEntity.status(ErrorCode.VALIDATION_FAILED.httpStatus())
                .body(ApiResponse.error(ErrorCode.VALIDATION_FAILED.code(),
                        ErrorCode.VALIDATION_FAILED.message(), new ValidationErrorData(errors)));
    }

    private static String lastNode(String propertyPath) {
        int idx = propertyPath.lastIndexOf('.');
        return idx >= 0 ? propertyPath.substring(idx + 1) : propertyPath;
    }

    public record FieldErrorItem(String field, String message) {
    }

    public record ValidationErrorData(List<FieldErrorItem> errors) {
    }
}
