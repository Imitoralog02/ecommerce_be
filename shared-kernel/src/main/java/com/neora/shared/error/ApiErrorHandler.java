package com.neora.shared.error;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class ApiErrorHandler {
    @ExceptionHandler(org.springframework.web.client.RestClientResponseException.class)
    ResponseEntity<ApiError> upstream(org.springframework.web.client.RestClientResponseException error,HttpServletRequest request) {
        int status=error.getStatusCode().value();
        HttpStatus mapped=status>=500?HttpStatus.SERVICE_UNAVAILABLE:HttpStatus.resolve(status);
        if(mapped==null)mapped=HttpStatus.BAD_GATEWAY;
        return body(mapped,"UPSTREAM_REQUEST_ERROR","Dịch vụ nghiệp vụ chưa thể hoàn tất yêu cầu; kiểm tra trạng thái và thử lại",request,Map.of());
    }
    @ExceptionHandler(org.springframework.web.client.RestClientException.class)
    ResponseEntity<ApiError> unavailable(org.springframework.web.client.RestClientException error,HttpServletRequest request) {
        return body(HttpStatus.SERVICE_UNAVAILABLE,"SERVICE_UNAVAILABLE","Dịch vụ nghiệp vụ tạm thời chưa sẵn sàng",request,Map.of());
    }
    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> malformed(org.springframework.http.converter.HttpMessageNotReadableException error, HttpServletRequest request) {
        // Handle binding errors here rather than forwarding to a protected /error route.
        // Do not echo input values, parser internals or personal details in the response.
        return body(HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "Dữ liệu yêu cầu không đúng định dạng", request, Map.of());
    }
    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    ResponseEntity<ApiError> denied(org.springframework.security.access.AccessDeniedException error,HttpServletRequest request) {return body(HttpStatus.FORBIDDEN,"FORBIDDEN",error.getMessage(),request,Map.of());}
    @ExceptionHandler(org.springframework.web.server.ResponseStatusException.class)
    ResponseEntity<ApiError> status(org.springframework.web.server.ResponseStatusException error,HttpServletRequest request) {return body(HttpStatus.valueOf(error.getStatusCode().value()),"REQUEST_ERROR",error.getReason()==null?"Yêu cầu không hợp lệ":error.getReason(),request,Map.of());}
    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    ResponseEntity<ApiError> integrity(org.springframework.dao.DataIntegrityViolationException ex,HttpServletRequest request) {
        return body(HttpStatus.CONFLICT,"DATA_CONFLICT","Dữ liệu đang được sử dụng hoặc không thỏa ràng buộc; vui lòng tải lại và kiểm tra",request,Map.of());
    }
    @ExceptionHandler(NotFoundException.class)
    ResponseEntity<ApiError> notFound(NotFoundException ex, HttpServletRequest request) {
        return body(HttpStatus.NOT_FOUND, "NOT_FOUND", ex.getMessage(), request, Map.of());
    }
    @ExceptionHandler(ConflictException.class)
    ResponseEntity<ApiError> conflict(ConflictException ex, HttpServletRequest request) {
        return body(HttpStatus.CONFLICT, "CONFLICT", ex.getMessage(), request, Map.of());
    }
    @ExceptionHandler(BadCredentialsException.class)
    ResponseEntity<ApiError> unauthorized(BadCredentialsException ex, HttpServletRequest request) {
        return body(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email hoặc mật khẩu không đúng", request, Map.of());
    }
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ApiError> badRequest(IllegalArgumentException ex, HttpServletRequest request) {
        return body(HttpStatus.BAD_REQUEST, "BAD_REQUEST", ex.getMessage(), request, Map.of());
    }
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> validation(MethodArgumentNotValidException ex, HttpServletRequest request) {
        Map<String,String> fields = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors().forEach(error -> fields.putIfAbsent(error.getField(), error.getDefaultMessage()));
        return body(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Dữ liệu không hợp lệ", request, fields);
    }
    private ResponseEntity<ApiError> body(HttpStatus status, String code, String message,
                                           HttpServletRequest request, Map<String,String> fields) {
        return ResponseEntity.status(status).body(new ApiError(java.time.Instant.now(), status.value(), code, message,
                request.getRequestURI(), fields));
    }
}
