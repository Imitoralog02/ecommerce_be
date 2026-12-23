package com.neora.customer.review;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
@RestControllerAdvice
public class ReviewErrorHandler {
    @ExceptionHandler(ReviewException.class)
    public ResponseEntity<Map<String,Object>> review(ReviewException error) {
        return ResponseEntity.status(error.status()).body(Map.of("status",error.status().value(),"code","REVIEW_ERROR","message",error.getMessage()));
    }
}
