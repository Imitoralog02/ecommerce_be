package com.neora.customer.admin;

import com.neora.customer.review.OrderReviewClient;
import com.neora.shared.admin.AdminOperations;
import com.neora.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
public class CustomerAdminController {
    private final CustomerAdminRepository repo;private final OrderReviewClient orders;
    public CustomerAdminController(CustomerAdminRepository repo,OrderReviewClient orders){this.repo=repo;this.orders=orders;}
    public enum ReviewStatus{PUBLISHED,PENDING,HIDDEN} public record ReviewEdit(@NotNull ReviewStatus status,@NotBlank @Size(min=3,max=1000) String reason){} public record Reply(@NotNull @Size(max=2000) String body){}
    public enum Topic{RETURN,SHIPPING,PAYMENT,PRODUCT,OTHER} public enum TicketStatus{OPEN,IN_PROGRESS,RESOLVED} public enum Priority{HIGH,MEDIUM,LOW}
    public record TicketCreate(@Size(max=100) String orderId,@NotBlank @Size(max=200) String subject,@NotNull Topic topic,@NotBlank @Size(max=4000) String message,@Size(max=5) List<@NotNull UUID> imageIds){}
    public record Message(@NotBlank @Size(max=4000) String body){} public record TicketUpdate(@NotNull TicketStatus status,@NotNull Priority priority){}
    @GetMapping("/api/v1/admin/reviews") public Object reviews(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(required=false) String productId,@RequestParam(required=false) String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){AdminOperations.require(user);return repo.reviews(productId,status,page,size);}
    @PatchMapping("/api/v1/admin/reviews/{id}/status") @ResponseStatus(HttpStatus.NO_CONTENT) public void moderate(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable UUID id,@Valid @RequestBody ReviewEdit edit){AdminOperations.require(user);repo.moderate(id,edit,user.id());}
    @PutMapping("/api/v1/admin/reviews/{id}/reply") @ResponseStatus(HttpStatus.NO_CONTENT) public void reply(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable UUID id,@Valid @RequestBody Reply input){AdminOperations.require(user);repo.reply(id,input.body(),user.id());}
    @GetMapping("/api/v1/admin/reviews/{id}/images/{image}") public ResponseEntity<byte[]> reviewImage(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable UUID id,@PathVariable UUID image){AdminOperations.require(user);return photo(repo.reviewImage(id,image));}
    @GetMapping("/api/v1/support/tickets") public Object own(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return repo.tickets(user.id(),null,page,size);}
    @PostMapping("/api/v1/support/tickets") public Object create(@AuthenticationPrincipal AuthenticatedUser user,Authentication authentication,@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody TicketCreate input){if(input.orderId()!=null&&!input.orderId().isBlank())orders.getOwnedOrder(input.orderId(),authentication.getCredentials().toString());return repo.createTicket(user.id(),key,input);}
    @GetMapping("/api/v1/support/tickets/{id}") public Object ownTicket(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id){return repo.ticket(id,user.id());}
    @PostMapping("/api/v1/support/tickets/{id}/messages") public Object ownMessage(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id,@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody Message input){return repo.message(id,user.id(),user.id(),false,key,input.body());}
    @GetMapping("/api/v1/support/tickets/{id}/images/{image}") public ResponseEntity<byte[]> ownImage(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id,@PathVariable String image){return photo(repo.ticketImage(id,image,user.id()));}
    @GetMapping("/api/v1/admin/tickets") public Object tickets(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(required=false) String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){AdminOperations.require(user);return repo.tickets(null,status,page,size);}
    @GetMapping("/api/v1/admin/tickets/{id}") public Object ticket(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id){AdminOperations.require(user);return repo.ticket(id,null);}
    @PostMapping("/api/v1/admin/tickets/{id}/messages") public Object message(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id,@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody Message input){AdminOperations.require(user);return repo.message(id,null,user.id(),true,key,input.body());}
    @PatchMapping("/api/v1/admin/tickets/{id}") public Object status(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id,@Valid @RequestBody TicketUpdate input){AdminOperations.require(user);return repo.status(id,input,user.id());}
    @GetMapping("/api/v1/admin/tickets/{id}/images/{image}") public ResponseEntity<byte[]> image(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id,@PathVariable String image){AdminOperations.require(user);return photo(repo.ticketImage(id,image,null));}
    @GetMapping("/api/v1/admin/audit/customer") public Object audit(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(defaultValue="0") int page){AdminOperations.require(user);return repo.audit(page);}
    private ResponseEntity<byte[]> photo(byte[] bytes){return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff").body(bytes);}
}
