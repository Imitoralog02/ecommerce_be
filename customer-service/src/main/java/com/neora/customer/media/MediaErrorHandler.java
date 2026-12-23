package com.neora.customer.media;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import java.util.Map;

@RestControllerAdvice
public class MediaErrorHandler {
    @ExceptionHandler(MediaException.class)
    public ResponseEntity<Map<String,Object>> media(MediaException error) {
        return error(error.status(), error.getMessage());
    }
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String,Object>> size(MaxUploadSizeExceededException error) {
        return error(HttpStatus.PAYLOAD_TOO_LARGE, "Ảnh tối đa 8 MB");
    }
    private ResponseEntity<Map<String,Object>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("status", status.value(), "code", "MEDIA_ERROR", "message", message));
    }
}
