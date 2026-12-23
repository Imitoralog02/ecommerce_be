package com.neora.customer.returns;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
@RestControllerAdvice(assignableTypes=ReturnController.class)
public class ReturnErrorHandler {
    @ExceptionHandler(org.springframework.security.access.AccessDeniedException.class)
    public ResponseEntity<Map<String,Object>> forbidden(org.springframework.security.access.AccessDeniedException error) {
        return ResponseEntity.status(403).body(Map.of("status",403,"code","FORBIDDEN","message",error.getMessage()));
    }
    @ExceptionHandler(ReturnException.class)
    public ResponseEntity<Map<String,Object>> handle(ReturnException error) {
        return ResponseEntity.status(error.status()).body(Map.of("status",error.status().value(),"code","RETURN_ERROR","message",error.getMessage()));
    }
}
