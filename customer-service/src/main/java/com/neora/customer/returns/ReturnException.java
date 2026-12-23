package com.neora.customer.returns;
import org.springframework.http.HttpStatus;
public class ReturnException extends RuntimeException {
    private final HttpStatus status;
    public ReturnException(HttpStatus status,String message) { super(message); this.status=status; }
    public HttpStatus status() { return status; }
}
