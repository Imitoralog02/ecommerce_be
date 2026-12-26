package com.neora.customer.returns;

import com.neora.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.util.UUID;

@RestController
public class ReturnController {
    private final ReturnService service;
    private final ReturnRepository requests;
    public ReturnController(ReturnService service,ReturnRepository requests) { this.service=service;this.requests=requests; }
    @GetMapping("/api/v1/returns/eligibility")
    public ResponseEntity<ReturnResponse.Eligibility> eligibility(@AuthenticationPrincipal AuthenticatedUser user,Authentication auth,@RequestParam String orderId) {
        return privateResponse(service.eligibility(user.id(),auth.getCredentials().toString(),orderId));
    }
    @PostMapping("/api/v1/returns")
    public ResponseEntity<ReturnResponse> create(@AuthenticationPrincipal AuthenticatedUser user,Authentication auth,
            @RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody ReturnRequest request) {
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(service.create(user.id(),auth.getCredentials().toString(),key,request));
    }
    @GetMapping("/api/v1/returns")
    public ResponseEntity<ReturnResponse.Page> list(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(required=false) String orderId,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size) { return privateResponse(requests.list(user.id(),orderId,page,size)); }
    @GetMapping("/api/v1/returns/{id}")
    public ResponseEntity<ReturnResponse> get(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable UUID id) { return privateResponse(requests.get(user.id(),id)); }
    @PostMapping("/api/v1/returns/{id}/cancel")
    public ResponseEntity<ReturnResponse> cancel(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable UUID id) { return privateResponse(requests.cancel(user.id(),id)); }
    @GetMapping("/api/v1/returns/{id}/images/{image}")
    public ResponseEntity<byte[]> image(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable UUID id,@PathVariable UUID image) { return photo(requests.image(user.id(),id,image)); }
    public ResponseEntity<ReturnResponse.Page> adminList(AuthenticatedUser user,int page,int size) {return adminList(user,page,size,com.neora.shared.admin.ReportDataScope.ALL);}
    @GetMapping("/api/v1/admin/returns")
    public ResponseEntity<ReturnResponse.Page> adminList(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="ALL") com.neora.shared.admin.ReportDataScope dataScope) {
        admin(user); return privateResponse(requests.list(null,null,page,size,dataScope));
    }
    @GetMapping("/api/v1/admin/returns/{id}")
    public ResponseEntity<ReturnResponse> adminGet(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable UUID id) { admin(user);return privateResponse(requests.get(requests.owner(id),id)); }
    @PatchMapping("/api/v1/admin/returns/{id}/status")
    public ResponseEntity<ReturnResponse> advance(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable UUID id,@Valid @RequestBody StatusUpdate update) { admin(user);return privateResponse(requests.advance(id,user.id(),update)); }
    @GetMapping("/api/v1/admin/returns/{id}/images/{image}")
    public ResponseEntity<byte[]> adminImage(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable UUID id,@PathVariable UUID image) { admin(user);return photo(requests.image(requests.owner(id),id,image)); }
    public record StatusUpdate(@NotNull ReturnResponse.Status status,@NotBlank @Size(max=1000) String note,
                               @Size(max=100) String reference,@DecimalMin("1") @Digits(integer=19,fraction=0) BigDecimal amount) {}
    private void admin(AuthenticatedUser user) { if(user==null || !"ADMIN".equals(user.role())) throw new AccessDeniedException("Chỉ quản trị viên được xử lý đổi trả"); }
    private <T> ResponseEntity<T> privateResponse(T body) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body); }
    private ResponseEntity<byte[]> photo(byte[] bytes) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG).header("X-Content-Type-Options","nosniff").body(bytes); }
}
