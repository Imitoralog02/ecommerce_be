package com.neora.notification.admin;

import com.neora.shared.admin.AdminOperations;
import com.neora.shared.security.AuthenticatedUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/admin/campaigns")
public class CampaignController {
    private final CampaignRepository repo;private final CampaignRecipients customers;
    public CampaignController(CampaignRepository repo,CampaignRecipients customers){this.repo=repo;this.customers=customers;}
    public record Draft(@NotBlank @Size(max=150) String title,@NotBlank @Size(max=2000) String message,boolean allCustomers,@NotNull @Size(max=5000) List<@NotBlank @Size(max=100) String> customerIds){}
    @GetMapping public Object list(@AuthenticationPrincipal AuthenticatedUser user,@RequestParam(defaultValue="0") int page){AdminOperations.require(user);return repo.list(page);}
    @PostMapping public Object create(@AuthenticationPrincipal AuthenticatedUser user,@RequestHeader("Authorization") String bearer,@RequestHeader("Idempotency-Key") UUID key,@Valid @RequestBody Draft input){AdminOperations.require(user);if(input.allCustomers()&&!input.customerIds().isEmpty())throw new IllegalArgumentException("Chọn tất cả hoặc danh sách cụ thể");var old=repo.existing(user.id(),key,input);if(old!=null)return old;return repo.create(user.id(),key,input,customers.resolve(bearer,input.customerIds(),input.allCustomers()));}
    @PostMapping("/{id}/send") public Object send(@AuthenticationPrincipal AuthenticatedUser user,@RequestHeader("Authorization") String bearer,@PathVariable String id){AdminOperations.require(user);if("SENT".equals(repo.get(id).get("status")))return repo.get(id);return repo.send(user.id(),id,customers.resolve(bearer,repo.recipients(id),false));}
    @DeleteMapping("/{id}") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT) public void cancel(@AuthenticationPrincipal AuthenticatedUser user,@PathVariable String id){AdminOperations.require(user);repo.cancel(user.id(),id);}
}
