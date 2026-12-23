package com.neora.customer.review;

import com.neora.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
public class ReviewController {
    private final ReviewService service;
    private final ReviewRepository reviews;
    public ReviewController(ReviewService service,ReviewRepository reviews) { this.service=service;this.reviews=reviews; }
    @GetMapping("/api/v1/products/{productId}/reviews")
    public ResponseEntity<ReviewResponse.Page> list(@PathVariable String productId,@AuthenticationPrincipal AuthenticatedUser user,
            @RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size,
            @RequestParam(defaultValue="ALL") ReviewResponse.Filter filter) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reviews.list(productId,user==null?null:user.id(),page,size,filter));
    }
    @PostMapping("/api/v1/products/{productId}/reviews") @ResponseStatus(HttpStatus.CREATED)
    public ReviewResponse create(@PathVariable String productId,@AuthenticationPrincipal AuthenticatedUser user,Authentication authentication,
                                  @Valid @RequestBody ReviewRequest request) {
        return service.create(user.id(),authentication.getCredentials().toString(),productId,request);
    }
    @PutMapping("/api/v1/reviews/{id}/helpful")
    public ReviewResponse helpful(@PathVariable UUID id,@AuthenticationPrincipal AuthenticatedUser user) { return reviews.helpful(id,user.id(),true); }
    @DeleteMapping("/api/v1/reviews/{id}/helpful")
    public ReviewResponse unhelpful(@PathVariable UUID id,@AuthenticationPrincipal AuthenticatedUser user) { return reviews.helpful(id,user.id(),false); }
    @DeleteMapping("/api/v1/reviews/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id,@AuthenticationPrincipal AuthenticatedUser user) { reviews.delete(id,user.id()); }
    @GetMapping("/api/v1/reviews/{reviewId}/images/{imageId}")
    public ResponseEntity<byte[]> image(@PathVariable UUID reviewId,@PathVariable UUID imageId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG)
                .header("X-Content-Type-Options","nosniff").body(reviews.image(reviewId,imageId));
    }
}
